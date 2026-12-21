package com.abd.cinematicengine

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/** Decode imported/recorded audio to 44.1kHz mono float PCM; record own voice. */
object AudioImport {

    fun decodeUri(context: Context, uri: Uri): FloatArray {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            return decode(extractor)
        } finally { extractor.release() }
    }

    fun decodeFile(file: File): FloatArray {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            return decode(extractor)
        } finally { extractor.release() }
    }

    private fun decode(extractor: MediaExtractor): FloatArray {
        var track = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("audio/")) { track = i; format = f; break }
        }
        if (track < 0 || format == null) throw IllegalStateException("الملف ما فيه مسار صوت")
        extractor.selectTrack(track)
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE))
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
        val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
            max(1, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)) else 1
        val codec = MediaCodec.createDecoderByType(mime)
        val out = ArrayList<Float>(sampleRate * 30)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var guard = 0
            while (!outputDone && guard < 200000) {
                guard++
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(idx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10000)
                if (outIdx >= 0) {
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        buf.order(ByteOrder.LITTLE_ENDIAN)
                        val shorts = ShortArray(info.size / 2)
                        buf.asShortBuffer().get(shorts)
                        var i = 0
                        while (i + channels - 1 < shorts.size) {
                            var sum = 0f
                            for (c in 0 until channels) sum += shorts[i + c] / 32768f
                            out.add((sum / channels).coerceIn(-1f, 1f))
                            i += channels
                        }
                    }
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(outIdx, false)
                    if (eos) outputDone = true
                }
                if (out.size > 44100 * 900) break // 15 min safety cap
            }
        } finally {
            try { codec.stop() } catch (e: Exception) {}
            codec.release()
        }
        if (out.isEmpty()) throw IllegalStateException("تعذّر فكّ ترميز الصوت، جرّب ملف MP3 أو WAV أو M4A")
        val raw = FloatArray(out.size) { out[it] }
        val resampled = if (sampleRate == 44100) raw else {
            val ratio = 44100.0 / sampleRate
            val len = (raw.size * ratio).toInt()
            FloatArray(len) { i ->
                val src = i / ratio; val idx = src.toInt(); val frac = (src - idx).toFloat()
                val a = raw[min(idx, raw.lastIndex)]; val b = raw[min(idx + 1, raw.lastIndex)]
                a + (b - a) * frac
            }
        }
        return WavIo.trimSilence(resampled, 44100)
    }

    /** Record microphone PCM to a WAV file; returns recorder handle via callback object. */
    class Recorder(private val file: File) {
        @Volatile private var recording = false
        private var thread: Thread? = null
        fun start(): Boolean {
            val rate = 44100
            val minBuf = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return false
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    max(minBuf, rate)
                )
            } catch (e: Exception) { return false }
            if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); return false }
            recording = true
            file.parentFile?.mkdirs()
            thread = Thread {
                val pcm = ArrayList<Short>(rate * 60)
                val buf = ShortArray(4096)
                try {
                    record.startRecording()
                    while (recording) {
                        val n = record.read(buf, 0, buf.size)
                        if (n > 0) for (i in 0 until n) pcm.add(buf[i])
                        if (pcm.size > rate * 600) break
                    }
                } catch (e: Exception) {
                } finally {
                    try { record.stop() } catch (e: Exception) {}
                    record.release()
                    writeWav(file, pcm, rate)
                }
            }.apply { start() }
            return true
        }
        fun stop() {
            recording = false
            try { thread?.join(3000) } catch (e: Exception) {}
        }
        private fun writeWav(file: File, pcm: List<Short>, rate: Int) {
            val dataLen = pcm.size * 2
            val bytes = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
            bytes.put("RIFF".toByteArray(Charsets.US_ASCII)); bytes.putInt(36 + dataLen)
            bytes.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)); bytes.putInt(16)
            bytes.putShort(1); bytes.putShort(1); bytes.putInt(rate); bytes.putInt(rate * 2)
            bytes.putShort(2); bytes.putShort(16)
            bytes.put("data".toByteArray(Charsets.US_ASCII)); bytes.putInt(dataLen)
            for (v in pcm) bytes.putShort(v)
            file.writeBytes(bytes.array())
        }
    }
}
