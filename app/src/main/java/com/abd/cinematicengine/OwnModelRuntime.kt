package com.abd.cinematicengine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * v1.6 runtime for our own models (ONNX Runtime Mobile, Apache-2.0):
 * - «عمق عبد» abd-depth.ort (1.36MB, fp32 — int8 ConvInteger unsupported on ORT Mobile, fixed v1.6.1): Bitmap -> disparity 256x192.
 * - «صوت عبد العربي» abd-voice.ort (3.99MB pilot): phoneme ids ->
 *   log-mel -> own Griffin-Lim vocoder -> 16kHz PCM.
 * Models are bundled assets, copied once to filesDir. All on-device.
 */
object OwnModelRuntime {
    private var env: OrtEnvironment? = null
    private var depthSession: OrtSession? = null
    private var voiceSession: OrtSession? = null

    private fun assetFile(context: Context, name: String): File {
        val dir = File(context.filesDir, "ownmodels").apply { mkdirs() }
        val f = File(dir, name)
        if (!f.exists() || f.length() == 0L) {
            context.assets.open("ownmodels/$name").use { input ->
                f.outputStream().use { input.copyTo(it) }
            }
        }
        return f
    }

    private fun session(context: Context, name: String): OrtSession {
        val e = env ?: OrtEnvironment.getEnvironment().also { env = it }
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
        return e.createSession(assetFile(context, name).absolutePath, opts)
    }

    /** Depth disparity 0..1 (1=near), row-major 256x192. Blocking. */
    fun depthMap(context: Context, bmp: Bitmap): FloatArray {
        val s = depthSession ?: session(context, "abd-depth.ort")
            .also { depthSession = it }
        val scaled = Bitmap.createScaledBitmap(bmp, 256, 192, true)
        val px = IntArray(256 * 192)
        scaled.getPixels(px, 0, 256, 0, 0, 256, 192)
        val data = FloatArray(3 * 256 * 192)
        for (i in px.indices) {
            val c = px[i]
            data[i] = ((c shr 16) and 0xFF) / 255f
            data[256 * 192 + i] = ((c shr 8) and 0xFF) / 255f
            data[2 * 256 * 192 + i] = (c and 0xFF) / 255f
        }
        val e = env!!
        OnnxTensor.createTensor(
            e, FloatBuffer.wrap(data), longArrayOf(1, 3, 192, 256)).use { input ->
            s.run(mapOf("input" to input)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val arr = out[0].value as Array<Array<Array<FloatArray>>>
                val flat = FloatArray(256 * 192)
                for (y in 0 until 192) for (x in 0 until 256)
                    flat[y * 256 + x] = arr[0][0][y][x].coerceIn(0f, 1f)
                return DepthPost.normalize(flat, inverse = true)
            }
        }
    }

    /** Pilot voice: diacritized Arabic -> 16kHz mono PCM float. Blocking. */
    fun synthesizeVoice(context: Context, text: String): FloatArray {
        val s = voiceSession ?: session(context, "abd-voice.ort")
            .also { voiceSession = it }
        val ids = VoiceG2P.textToIds(text)
        val e = env!!
        val mel: Array<FloatArray> // [80][T]
        OnnxTensor.createTensor(
            e, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong())).use { idsT ->
            OnnxTensor.createTensor(
                e, LongBuffer.wrap(longArrayOf(ids.size.toLong())),
                longArrayOf(1)).use { lenT ->
                s.run(mapOf("phoneme_ids" to idsT, "ids_len" to lenT)).use { out ->
                    @Suppress("UNCHECKED_CAST")
                    val arr = out[0].value as Array<Array<FloatArray>>
                    mel = arr[0]
                }
            }
        }
        return GriffinLim.vocode(context, mel)
    }
}

/** Port of models-v16/voice/src/g2p.py (own rules, 39 phonemes). */
object VoiceG2P {
    val PHONEMES = listOf(
        "<pad>", "<bos>", "<eos>", "<sil>", "a", "i", "u", "aa", "ii", "uu",
        "aw", "ay", "b", "t", "th", "j", "H", "kh", "d", "dh", "r", "z",
        "s", "sh", "S", "D", "T", "Z", "3", "gh", "f", "q", "k", "l", "m",
        "n", "h", "w", "y", "'")
    private val p2i = PHONEMES.withIndex().associate { it.value to it.index }
    private val cons = mapOf(
        'ب' to "b", 'ت' to "t", 'ث' to "th", 'ج' to "j", 'ح' to "H",
        'خ' to "kh", 'د' to "d", 'ذ' to "dh", 'ر' to "r", 'ز' to "z",
        'س' to "s", 'ش' to "sh", 'ص' to "S", 'ض' to "D", 'ط' to "T",
        'ظ' to "Z", 'ع' to "3", 'غ' to "gh", 'ف' to "f", 'ق' to "q",
        'ك' to "k", 'ل' to "l", 'م' to "m", 'ن' to "n", 'ه' to "h",
        'ء' to "'", 'ؤ' to "'", 'ئ' to "'", 'أ' to "'", 'إ' to "'")
    private val diacritics = "ًٌٍَُِّْٰٕٓٔ".toSet()

    fun g2p(text: String): List<String> {
        val norm = text.replace("ـ", "").replace('ٱ', 'ا')
        data class Unit(val ch: Char, val ds: MutableList<Char>)
        val units = ArrayList<Unit>()
        for (ch in norm) {
            if (ch in diacritics) { units.lastOrNull()?.ds?.add(ch); continue }
            units.add(Unit(ch, ArrayList()))
        }
        val ph = ArrayList<String>()
        var prevVowel: String? = null
        fun vowelOf(ds: List<Char>): String? = when {
            'ٰ' in ds -> "aa"; 'َ' in ds -> "a"; 'ُ' in ds -> "u"
            'ِ' in ds -> "i"; else -> null
        }
        fun tanwinOf(ds: List<Char>): String? = when {
            'ً' in ds -> "an"; 'ٌ' in ds -> "un"; 'ٍ' in ds -> "in"; else -> null
        }
        for ((idx, u) in units.withIndex()) {
            val (ch, ds) = u
            val shadda = 'ّ' in ds; val vowel = vowelOf(ds)
            val tanwin = tanwinOf(ds); val sukoon = 'ْ' in ds
            val nxt = units.getOrNull(idx + 1)?.ch
            when {
                ch in " \t\n" || ch in ".,،؛:؟?!…" -> {
                    if (ph.isNotEmpty() && ph.last() != "<sil>") ph.add("<sil>")
                    prevVowel = null
                }
                ch == 'آ' -> { ph.add("'"); ph.add("aa"); prevVowel = "aa" }
                ch == 'ا' -> {
                    if (prevVowel == "a" && ph.lastOrNull() == "a") {
                        ph[ph.size - 1] = "aa"; prevVowel = "aa"
                    } else if (vowel != null) {
                        ph.add("'"); ph.add(vowel); prevVowel = vowel
                    }
                }
                ch == 'ى' -> {
                    if (prevVowel == "a" && ph.lastOrNull() == "a")
                        ph[ph.size - 1] = "aa" else ph.add("aa")
                    prevVowel = "aa"
                }
                ch == 'و' -> {
                    if (prevVowel == "u" && ph.lastOrNull() == "u" &&
                        vowel == null && !shadda) {
                        ph[ph.size - 1] = "uu"; prevVowel = "uu"
                    } else if (prevVowel == "a" && ph.lastOrNull() == "a" &&
                        (sukoon || vowel == null) && !shadda) {
                        ph[ph.size - 1] = "aw"; prevVowel = "aw"
                    } else {
                        ph.add("w"); if (shadda) ph.add("w")
                        if (vowel != null) ph.add(vowel)
                        if (tanwin != null) { ph.add(tanwin[0].toString()); ph.add("n") }
                        prevVowel = vowel
                    }
                }
                ch == 'ي' -> {
                    if (prevVowel == "i" && ph.lastOrNull() == "i" &&
                        vowel == null && !shadda) {
                        ph[ph.size - 1] = "ii"; prevVowel = "ii"
                    } else if (prevVowel == "a" && ph.lastOrNull() == "a" &&
                        (sukoon || vowel == null) && !shadda) {
                        ph[ph.size - 1] = "ay"; prevVowel = "ay"
                    } else {
                        ph.add("y"); if (shadda) ph.add("y")
                        if (vowel != null) ph.add(vowel)
                        if (tanwin != null) { ph.add(tanwin[0].toString()); ph.add("n") }
                        prevVowel = vowel
                    }
                }
                ch == 'ة' -> {
                    if (vowel != null || tanwin != null) {
                        ph.add("t")
                        if (vowel != null) ph.add(vowel)
                        if (tanwin != null) { ph.add(tanwin[0].toString()); ph.add("n") }
                        prevVowel = vowel
                    } else { ph.add("a"); prevVowel = "a" }
                }
                cons.containsKey(ch) -> {
                    val dropLam = ch == 'ل' && nxt != null && idx > 0 &&
                        'ّ' in units[idx + 1].ds && units[idx - 1].ch == 'ا' &&
                        vowel == null
                    if (!dropLam) {
                        ph.add(cons[ch]!!)
                        if (shadda) ph.add(cons[ch]!!)
                        if (vowel != null) ph.add(vowel)
                        if (tanwin != null) { ph.add(tanwin[0].toString()); ph.add("n") }
                        prevVowel = vowel ?: tanwin?.get(0)?.toString()
                    }
                }
            }
        }
        while (ph.firstOrNull() == "<sil>") ph.removeAt(0)
        while (ph.lastOrNull() == "<sil>") ph.removeAt(ph.size - 1)
        return ph
    }

    fun textToIds(text: String): LongArray {
        val ph = g2p(text)
        val ids = LongArray(ph.size + 2)
        ids[0] = p2i["<bos>"]!!.toLong()
        ph.forEachIndexed { i, p -> ids[i + 1] = (p2i[p] ?: 3).toLong() }
        ids[ids.size - 1] = p2i["<eos>"]!!.toLong()
        return ids
    }
}

/** Own Griffin-Lim vocoder (port of models-v16/voice/src/audio.py). */
object GriffinLim {
    private const val NFFT = 1024
    private const val HOP = 256
    private const val NMEL = 80
    private const val BINS = NFFT / 2 + 1
    private var melInv: FloatArray? = null // [513*80] row-major

    private fun loadInv(context: Context): FloatArray {
        melInv?.let { return it }
        val bytes = context.assets.open("ownmodels/mel_inv.bin").readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            .asFloatBuffer()
        val arr = FloatArray(BINS * NMEL); buf.get(arr)
        melInv = arr; return arr
    }

    /** log-mel [80][T] -> PCM float 16kHz. */
    fun vocode(context: Context, logMel: Array<FloatArray>,
               iters: Int = 30): FloatArray {
        val inv = loadInv(context)
        val t = logMel[0].size
        // magnitude spectrogram [BINS][T]
        val mag = Array(BINS) { FloatArray(t) }
        for (b in 0 until BINS) for (f in 0 until t) {
            var sum = 0f
            for (m in 0 until NMEL) sum += inv[b * NMEL + m] * exp(logMel[m][f])
            mag[b][f] = max(0f, sum)
        }
        val rng = Random(0)
        var phase = Array(BINS) { FloatArray(t) { (rng.nextFloat() * 2 * PI).toFloat() } }
        var wav = FloatArray(0)
        repeat(iters) {
            wav = istft(mag, phase, t)
            phase = stftPhase(wav, t)
        }
        wav = istft(mag, phase, t)
        var peak = 1e-9f
        for (v in wav) peak = max(peak, abs(v))
        for (i in wav.indices) wav[i] = wav[i] / peak * 0.95f
        return wav
    }

    private val window = FloatArray(NFFT) {
        (0.5 - 0.5 * cos(2 * PI * it / NFFT)).toFloat()
    }

    private fun istft(mag: Array<FloatArray>, phase: Array<FloatArray>,
                      frames: Int): FloatArray {
        val len = (frames - 1) * HOP + NFFT
        val out = FloatArray(len); val norm = FloatArray(len)
        val re = FloatArray(NFFT); val im = FloatArray(NFFT)
        for (f in 0 until frames) {
            for (b in 0 until BINS) {
                re[b] = mag[b][f] * cos(phase[b][f])
                im[b] = mag[b][f] * sin(phase[b][f])
            }
            for (b in 1 until BINS - 1) {
                re[NFFT - b] = re[b]; im[NFFT - b] = -im[b]
            }
            fft(re, im, inverse = true)
            val start = f * HOP
            for (i in 0 until NFFT) {
                out[start + i] += re[i] * window[i]
                norm[start + i] += window[i] * window[i]
            }
        }
        for (i in out.indices) if (norm[i] > 1e-8f) out[i] /= norm[i]
        // center trim like torch istft center=True
        val trim = NFFT / 2
        return if (out.size > 2 * trim) out.copyOfRange(trim, out.size - trim)
        else out
    }

    private fun stftPhase(wav: FloatArray, frames: Int): Array<FloatArray> {
        val padded = FloatArray(wav.size + NFFT)
        wav.copyInto(padded, NFFT / 2)
        val phase = Array(BINS) { FloatArray(frames) }
        val re = FloatArray(NFFT); val im = FloatArray(NFFT)
        for (f in 0 until frames) {
            val start = f * HOP
            for (i in 0 until NFFT) {
                val v = if (start + i < padded.size) padded[start + i] else 0f
                re[i] = v * window[i]; im[i] = 0f
            }
            fft(re, im, inverse = false)
            for (b in 0 until BINS)
                phase[b][f] = kotlin.math.atan2(im[b], re[b])
        }
        return phase
    }

    /** Iterative radix-2 FFT in place. */
    private fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) {
                var tmp = re[i]; re[i] = re[j]; re[j] = tmp
                tmp = im[i]; im[i] = im[j]; im[j] = tmp
            }
        }
        var len = 2
        while (len <= n) {
            val ang = 2 * PI / len * if (inverse) 1 else -1
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cwr = 1f; var cwi = 0f
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cwr - im[i + k + len / 2] * cwi
                    val vi = re[i + k + len / 2] * cwi + im[i + k + len / 2] * cwr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nwr = cwr * wr - cwi * wi; cwi = cwr * wi + cwi * wr; cwr = nwr
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
        // silence unused warning for sqrt import in some compilers
        sqrt(1.0)
    }
}
