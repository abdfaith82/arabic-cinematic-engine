package com.abd.cinematicengine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class RenderCancelledException : Exception("أُلغي الإخراج")

/**
 * On-phone video rendering: frames drawn with Canvas onto a Bitmap,
 * presented through OpenGL to a MediaCodec H.264 surface encoder with
 * exact presentation timestamps, AAC audio from the mixed PCM, both
 * muxed into one MP4. 720x1280 default (light), 1080x1920 optional.
 */
object VideoRenderer {

    private const val SAMPLE_RATE = 44100

    fun render(
        plan: ScenePlan,
        pcm: FloatArray,
        outFile: File,
        width: Int,
        height: Int,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean,
        fps: Int = 30,
        bitrateMbps: Int = 8,
        photoBitmap: Bitmap? = null
    ) {
        val painter = BoardPainter().apply { this.photoBitmap = photoBitmap }
        renderCustom(plan.totalDur, pcm, outFile, width, height, onProgress,
            isCancelled, fps, bitrateMbps) { canvas, w, h, t ->
            painter.draw(canvas, w, h, plan, t)
        }
    }

    /** Generic frame renderer used by the character studio as well. */
    fun renderCustom(
        totalDur: Double,
        pcm: FloatArray,
        outFile: File,
        width: Int,
        height: Int,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean,
        fps: Int = 30,
        bitrateMbps: Int = 8,
        drawFrame: (Canvas, Int, Int, Double) -> Unit
    ) {
        outFile.parentFile?.mkdirs()
        if (outFile.exists()) outFile.delete()

        val videoFormat = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC, width, height
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateMbps * 1_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(
                MediaFormat.KEY_BITRATE_MODE,
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
            )
        }
        val audioFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1
        ).apply {
            setInteger(
                MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC
            )
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }

        val videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var inputSurface: Surface? = null
        var gl: GlPresenter? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoTrack = -1
        var audioTrack = -1
        val pending = ArrayList<PendingSample>()
        var videoEos = false
        var audioEos = false

        fun startMuxerIfReady() {
            if (!muxerStarted && videoTrack >= 0 && audioTrack >= 0) {
                muxer?.start()
                muxerStarted = true
                for (s in pending) {
                    val track = if (s.isVideo) videoTrack else audioTrack
                    muxer?.writeSampleData(track, s.data, s.info)
                }
                pending.clear()
            }
        }

        fun drain(codec: MediaCodec, isVideo: Boolean, timeoutUs: Long): Boolean {
            var sawEos = false
            val info = MediaCodec.BufferInfo()
            while (true) {
                val idx = codec.dequeueOutputBuffer(info, timeoutUs)
                when {
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> return sawEos
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val track = muxer!!.addTrack(codec.outputFormat)
                        if (isVideo) videoTrack = track else audioTrack = track
                        startMuxerIfReady()
                    }
                    idx >= 0 -> {
                        val buf = codec.getOutputBuffer(idx)
                        if (buf != null && info.size > 0) {
                            if (muxerStarted) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                muxer?.writeSampleData(
                                    if (isVideo) videoTrack else audioTrack, buf, info
                                )
                            } else {
                                val copy = ByteBuffer.allocate(info.size)
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                copy.put(buf)
                                copy.flip()
                                val infoCopy = MediaCodec.BufferInfo()
                                infoCopy.set(0, info.size, info.presentationTimeUs, info.flags)
                                pending.add(PendingSample(isVideo, copy, infoCopy))
                            }
                        }
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        codec.releaseOutputBuffer(idx, false)
                        if (eos) {
                            sawEos = true
                            return sawEos
                        }
                    }
                    else -> return sawEos
                }
            }
        }

        try {
            videoCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = videoCodec.createInputSurface()
            videoCodec.start()
            audioCodec.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            audioCodec.start()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            gl = GlPresenter(inputSurface, width, height)

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val totalFrames = max(1, ceil(totalDur * fps).toInt())
            var audioFed = 0 // samples

            fun feedAudio(upToSample: Int, eos: Boolean = false) {
                while (audioFed < min(upToSample, pcm.size) || eos) {
                    val idx = audioCodec.dequeueInputBuffer(10_000)
                    if (idx < 0) {
                        if (drain(audioCodec, false, 0)) audioEos = true
                        if (!eos && audioFed >= min(upToSample, pcm.size)) break
                        continue
                    }
                    val buf = audioCodec.getInputBuffer(idx) ?: break
                    buf.clear()
                    if (eos && audioFed >= pcm.size) {
                        val pts = audioFed * 1_000_000L / SAMPLE_RATE
                        audioCodec.queueInputBuffer(
                            idx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                        return
                    }
                    val chunk = min(4096, min(upToSample, pcm.size) - audioFed)
                    if (chunk <= 0) {
                        // nothing to feed now; return buffer empty is not allowed,
                        // so feed a tiny silence chunk only when eos path needs it
                        audioCodec.queueInputBuffer(
                            idx, 0, 0, audioFed * 1_000_000L / SAMPLE_RATE, 0
                        )
                        break
                    }
                    val shorts = ShortArray(chunk)
                    for (i in 0 until chunk) {
                        val v = (pcm[audioFed + i] * 32767f).toInt().coerceIn(-32768, 32767)
                        shorts[i] = v.toShort()
                    }
                    buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(shorts)
                    val pts = audioFed * 1_000_000L / SAMPLE_RATE
                    audioCodec.queueInputBuffer(idx, 0, chunk * 2, pts, 0)
                    audioFed += chunk
                    if (!eos && audioFed >= min(upToSample, pcm.size)) break
                }
            }

            for (frame in 0 until totalFrames) {
                if (isCancelled()) throw RenderCancelledException()
                val t = frame.toDouble() / fps
                feedAudio(((t + 0.6) * SAMPLE_RATE).toInt())
                drawFrame(canvas, width, height, t)
                gl.present(bitmap, (t * 1_000_000_000.0).toLong())
                if (drain(videoCodec, true, 0)) videoEos = true
                if (drain(audioCodec, false, 0)) audioEos = true
                if (frame % 12 == 0 || frame == totalFrames - 1) {
                    onProgress(frame.toFloat() / totalFrames)
                }
            }
            // finish audio then video
            feedAudio(pcm.size)
            feedAudio(pcm.size, eos = true)
            videoCodec.signalEndOfInputStream()
            var guard = 0
            while ((!videoEos || !audioEos) && guard < 600) {
                if (!videoEos && drain(videoCodec, true, 10_000)) videoEos = true
                if (!audioEos && drain(audioCodec, false, 10_000)) audioEos = true
                guard++
            }
            onProgress(1f)
            bitmap.recycle()
        } catch (e: Exception) {
            try {
                outFile.delete()
            } catch (ignored: Exception) {
            }
            throw e
        } finally {
            try { gl?.release() } catch (ignored: Exception) {}
            try { videoCodec.stop() } catch (ignored: Exception) {}
            try { videoCodec.release() } catch (ignored: Exception) {}
            try { audioCodec.stop() } catch (ignored: Exception) {}
            try { audioCodec.release() } catch (ignored: Exception) {}
            try { inputSurface?.release() } catch (ignored: Exception) {}
            try {
                if (muxerStarted) muxer?.stop()
            } catch (ignored: Exception) {}
            try { muxer?.release() } catch (ignored: Exception) {}
        }
        if (!outFile.exists() || outFile.length() < 10_000) {
            throw IllegalStateException("لم يُنتج ملف فيديو صالح، جرّب جودة 720")
        }
    }

    private class PendingSample(
        val isVideo: Boolean,
        val data: ByteBuffer,
        val info: MediaCodec.BufferInfo
    )
}

/** Minimal EGL/GLES2 presenter: uploads the Canvas bitmap as a texture. */
private class GlPresenter(surface: Surface, private val width: Int, private val height: Int) {

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var textureId = 0
    private var posHandle = 0
    private var texHandle = 0
    private var samplerHandle = 0

    private val quad: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            // x, y, u, v  (v flipped: bitmap origin is top-left)
            put(floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f))
            position(0)
        }

    init {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL init failed" }
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        check(
            EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, numConfigs, 0)
                && numConfigs[0] > 0
        ) { "EGL config failed" }
        val config = configs[0]
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, surfAttribs, 0)
        check(
            EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
        ) { "EGL makeCurrent failed" }
        program = buildProgram()
        posHandle = GLES20.glGetAttribLocation(program, "aPosition")
        texHandle = GLES20.glGetAttribLocation(program, "aTexCoord")
        samplerHandle = GLES20.glGetUniformLocation(program, "uTexture")
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        textureId = tex[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glViewport(0, 0, width, height)
    }

    fun present(bitmap: Bitmap, ptsNs: Long) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glUniform1i(samplerHandle, 0)
        quad.position(0)
        GLES20.glVertexAttribPointer(posHandle, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(posHandle)
        quad.position(2)
        GLES20.glVertexAttribPointer(texHandle, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(texHandle)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posHandle)
        GLES20.glDisableVertexAttribArray(texHandle)
        android.opengl.EGLExt.eglPresentationTimeANDROID(display, eglSurface, ptsNs)
        EGL14.eglSwapBuffers(display, eglSurface)
    }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(
                display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
            )
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
    }

    private fun buildProgram(): Int {
        val vs = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = aTexCoord;
            }
        """.trimIndent()
        val fs = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D uTexture;
            void main() {
                gl_FragColor = texture2D(uTexture, vTexCoord);
            }
        """.trimIndent()
        val vShader = compile(GLES20.GL_VERTEX_SHADER, vs)
        val fShader = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vShader)
        GLES20.glAttachShader(prog, fShader)
        GLES20.glLinkProgram(prog)
        val status = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] != 0) { "GL program link failed" }
        return prog
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] != 0) { "GL shader compile failed" }
        return shader
    }
}
