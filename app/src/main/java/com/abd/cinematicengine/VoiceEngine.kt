package com.abd.cinematicengine

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Integrated voiceover via the phone's own Arabic TextToSpeech.
 * Honest limit: this is the device TTS voice (Google TTS Arabic if
 * installed), not Gemini Achird. Each segment is synthesized to a WAV
 * file, its real duration measured, and the film timeline is built
 * from the actual voice so visual hits land on spoken words.
 */
class VoiceEngine(context: Context) {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    var ready: Boolean = false
        private set
    var arabicAvailable: Boolean = false
        private set
    var arabicVoices: List<Voice> = emptyList()
        private set
    var allVoices: List<Voice> = emptyList()
        private set
    var engineName: String = ""
        private set

    suspend fun init(): Boolean {
        if (ready) return arabicAvailable
        val ok = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val engine = TextToSpeech(appContext) { status ->
                    if (cont.isActive) cont.resume(status == TextToSpeech.SUCCESS)
                }
                tts = engine
            }
        } ?: false
        ready = ok
        if (!ok) return false
        val engine = tts ?: return false
        engineName = engine.defaultEngine ?: ""
        // Try Arabic locales in order of usefulness for Abd.
        val candidates = listOf(
            Locale("ar", "SA"), Locale("ar", "EG"), Locale("ar", "JO"),
            Locale("ar", "LB"), Locale("ar")
        )
        for (loc in candidates) {
            val res = engine.isLanguageAvailable(loc)
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = loc
                arabicAvailable = true
                break
            }
        }
        allVoices = try {
            (engine.voices ?: emptySet()).sortedWith(
                compareBy<Voice> { if (it.locale?.language == "ar") 0 else 1 }
                    .thenBy { it.locale?.language ?: "" }
                    .thenByDescending { it.quality }
                    .thenBy { it.name }
            )
        } catch (e: Exception) { emptyList() }
        arabicVoices = allVoices.filter { it.locale?.language == "ar" }
        return arabicAvailable
    }

    fun voiceLabel(voice: Voice): String {
        val loc = voice.locale
        val country = loc?.getDisplayCountry(Locale("ar")) ?: ""
        val quality = when (voice.quality) {
            Voice.QUALITY_VERY_HIGH -> "عالية جداً"
            Voice.QUALITY_HIGH -> "عالية"
            Voice.QUALITY_NORMAL -> "عادية"
            else -> "أساسية"
        }
        val network = if (voice.isNetworkConnectionRequired) "، تحتاج إنترنت" else "، على الهاتف"
        val lang = loc?.getDisplayLanguage(Locale("ar")) ?: ""
        val tag = loc?.toLanguageTag() ?: ""
        return "$lang $country [$tag] ($quality$network) ${voice.name}".trim()
    }

    private fun applySettings(voice: Voice?, rate: Float, pitch: Float) {
        val engine = tts ?: return
        if (voice != null) {
            try {
                engine.voice = voice
            } catch (e: Exception) {
                // keep default voice
            }
        }
        engine.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
        engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
    }

    fun speakTest(voice: Voice?, rate: Float, pitch: Float) {
        val engine = tts ?: return
        applySettings(voice, rate, pitch)
        val isArabic = voice == null || voice.locale?.language == "ar"
        engine.speak(
            if (isArabic) "أهلاً فيك بمحرك الوثائقي العربي. هيك رح يكون صوت التعليق بفيديوك."
            else "Hello from the Arabic Documentary Engine. This is how this voice sounds.",
            TextToSpeech.QUEUE_FLUSH, null, "test-voice"
        )
    }
    fun stopSpeaking() { try { tts?.stop() } catch (e: Exception) {} }

    data class SegmentAudio(val pcm: FloatArray, val durationSec: Double)

    /**
     * Synthesize every segment to file and return 44.1kHz mono float PCM
     * plus the real measured duration of each segment.
     */
    suspend fun synthesizeSegments(
        texts: List<String>,
        voice: Voice?,
        rate: Float,
        pitch: Float,
        onProgress: (Int, Int) -> Unit
    ): List<SegmentAudio> {
        val engine = tts ?: throw IllegalStateException("محرك الصوت غير جاهز")
        applySettings(voice, rate, pitch)
        val out = ArrayList<SegmentAudio>(texts.size)
        val dir = File(appContext.cacheDir, "voice").apply { mkdirs() }
        for ((i, text) in texts.withIndex()) {
            onProgress(i + 1, texts.size)
            val file = File(dir, "seg-$i.wav")
            if (file.exists()) file.delete()
            synthesizeOne(engine, text, file, "seg-$i")
            val wav = WavIo.read(file)
                ?: throw IllegalStateException("تعذّرت قراءة صوت الجملة ${i + 1}")
            val pcm = WavIo.resampleTo44100(wav)
            val trimmed = WavIo.trimSilence(pcm, 44100)
            out.add(SegmentAudio(trimmed, trimmed.size / 44100.0))
        }
        return out
    }

    private suspend fun synthesizeOne(
        engine: TextToSpeech, text: String, file: File, utteranceId: String
    ) {
        withTimeoutOrNull(90_000) {
            suspendCancellableCoroutine<Unit> { cont ->
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {
                        if (id == utteranceId && cont.isActive) cont.resume(Unit)
                    }
                    @Deprecated("deprecated in API")
                    override fun onError(id: String?) {
                        if (id == utteranceId && cont.isActive) {
                            cont.resumeWithException(
                                IllegalStateException("فشل توليد الصوت، تأكد من صوت عربي مثبّت")
                            )
                        }
                    }
                    override fun onError(id: String?, errorCode: Int) {
                        if (id == utteranceId && cont.isActive) {
                            cont.resumeWithException(
                                IllegalStateException("فشل توليد الصوت (رمز $errorCode)")
                            )
                        }
                    }
                })
                val params = Bundle()
                params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                val res = engine.synthesizeToFile(text, params, file, utteranceId)
                if (res != TextToSpeech.SUCCESS && cont.isActive) {
                    cont.resumeWithException(
                        IllegalStateException("محرك الصوت رفض توليد الجملة")
                    )
                }
            }
        } ?: throw IllegalStateException("انتهت مهلة توليد الصوت، جرّب مرة ثانية")
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
            // ignore
        }
        tts = null
        ready = false
    }
}

/** Minimal WAV reader (PCM 8/16/24/32-bit and float) + resampler. */
object WavIo {

    class Wav(val samples: FloatArray, val sampleRate: Int)

    fun read(file: File): Wav? {
        if (!file.exists() || file.length() < 44) return null
        val bytes = file.readBytes()
        if (bytes.size < 44) return null
        fun u32(off: Int): Long =
            (bytes[off].toLong() and 0xFF) or
                ((bytes[off + 1].toLong() and 0xFF) shl 8) or
                ((bytes[off + 2].toLong() and 0xFF) shl 16) or
                ((bytes[off + 3].toLong() and 0xFF) shl 24)
        fun u16(off: Int): Int =
            (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        var audioFormat = 1
        var channels = 1
        var sampleRate = 22050
        var bitsPerSample = 16
        var dataOff = -1
        var dataLen = 0
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = u32(pos + 4).toInt()
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    audioFormat = u16(body)
                    channels = maxOf(1, u16(body + 2))
                    sampleRate = u32(body + 4).toInt()
                    bitsPerSample = u16(body + 14)
                }
                "data" -> {
                    dataOff = body
                    dataLen = minOf(size, bytes.size - body)
                }
            }
            if (size < 0) break
            pos = body + size + (size % 2)
        }
        if (dataOff < 0 || dataLen <= 0) return null
        val bytesPerSample = maxOf(1, bitsPerSample / 8)
        val frameSize = bytesPerSample * channels
        val frames = dataLen / frameSize
        val out = FloatArray(frames)
        for (f in 0 until frames) {
            var sum = 0f
            for (ch in 0 until channels) {
                val off = dataOff + f * frameSize + ch * bytesPerSample
                sum += when {
                    audioFormat == 3 && bitsPerSample == 32 -> {
                        val bits = u32(off).toInt()
                        java.lang.Float.intBitsToFloat(bits)
                    }
                    bitsPerSample == 16 -> {
                        val v = (bytes[off].toInt() and 0xFF) or (bytes[off + 1].toInt() shl 8)
                        v / 32768f
                    }
                    bitsPerSample == 8 -> ((bytes[off].toInt() and 0xFF) - 128) / 128f
                    bitsPerSample == 24 -> {
                        val v = (bytes[off].toInt() and 0xFF) or
                            ((bytes[off + 1].toInt() and 0xFF) shl 8) or
                            (bytes[off + 2].toInt() shl 16)
                        v / 8388608f
                    }
                    bitsPerSample == 32 -> u32(off).toInt() / 2147483648f
                    else -> 0f
                }
            }
            out[f] = (sum / channels).coerceIn(-1f, 1f)
        }
        return Wav(out, sampleRate)
    }

    fun resampleTo44100(wav: Wav): FloatArray {
        if (wav.sampleRate == 44100) return wav.samples
        val ratio = 44100.0 / wav.sampleRate
        val outLen = (wav.samples.size * ratio).toInt()
        val out = FloatArray(outLen)
        for (i in 0 until outLen) {
            val src = i / ratio
            val idx = src.toInt()
            val frac = (src - idx).toFloat()
            val a = wav.samples[minOf(idx, wav.samples.lastIndex)]
            val b = wav.samples[minOf(idx + 1, wav.samples.lastIndex)]
            out[i] = a + (b - a) * frac
        }
        return out
    }

    /** Write mono float PCM as 16-bit WAV (cleanup preview). */
    fun write16(file: File, pcm: FloatArray, sampleRate: Int = 44100) {
        val dataLen = pcm.size * 2
        val buf = java.nio.ByteBuffer.allocate(44 + dataLen)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII)); buf.putInt(36 + dataLen)
        buf.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)); buf.putInt(16)
        buf.putShort(1); buf.putShort(1); buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2); buf.putShort(2); buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII)); buf.putInt(dataLen)
        for (v in pcm) buf.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        file.parentFile?.mkdirs()
        file.writeBytes(buf.array())
    }

    /** Trim leading/trailing near-silence, keep a small pad. */
    fun trimSilence(pcm: FloatArray, sampleRate: Int): FloatArray {
        if (pcm.isEmpty()) return pcm
        val threshold = 0.01f
        var first = 0
        while (first < pcm.size && kotlin.math.abs(pcm[first]) < threshold) first++
        var last = pcm.lastIndex
        while (last > first && kotlin.math.abs(pcm[last]) < threshold) last--
        val pad = sampleRate / 20
        val from = maxOf(0, first - pad)
        val to = minOf(pcm.size, last + 1 + pad)
        return pcm.copyOfRange(from, to)
    }
}
