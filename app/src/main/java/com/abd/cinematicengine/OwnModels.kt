package com.abd.cinematicengine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * v1.6 «نماذج عبد من الصفر» — pure logic for our own three models:
 * 1) صوت عبد العربي: Arabic G2P front-end for our own VITS-style voice.
 * 2) وجه عبد الواقعي: expression/viseme retargeting math for mesh warp.
 * 3) عمق عبد: depth post-processing (parallax, fg/bg, focus blur).
 * All code written by us; licences in docs/نماذج-عبد-من-الصفر.md.
 */

// ---------------------------------------------------------------- G2P
/** Arabic grapheme-to-phoneme rules (own pipeline, no GPL code). */
object ArabicG2P {
    private val diacritics = setOf('ً','ٌ','ٍ','َ','ُ','ِ','ّ','ْ','ٰ')
    private val sunLetters = setOf('ت','ث','د','ذ','ر','ز','س','ش','ص','ض','ط','ظ','ل','ن')

    private val base = mapOf(
        'ا' to "aː", 'ب' to "b", 'ت' to "t", 'ث' to "θ", 'ج' to "dʒ",
        'ح' to "ħ", 'خ' to "x", 'د' to "d", 'ذ' to "ð", 'ر' to "r",
        'ز' to "z", 'س' to "s", 'ش' to "ʃ", 'ص' to "sˤ", 'ض' to "dˤ",
        'ط' to "tˤ", 'ظ' to "ðˤ", 'ع' to "ʕ", 'غ' to "ɣ", 'ف' to "f",
        'ق' to "q", 'ك' to "k", 'ل' to "l", 'م' to "m", 'ن' to "n",
        'ه' to "h", 'و' to "w", 'ي' to "j", 'ء' to "ʔ", 'أ' to "ʔa",
        'إ' to "ʔi", 'آ' to "ʔaː", 'ؤ' to "ʔu", 'ئ' to "ʔi",
        'ة' to "a", 'ى' to "aː", 'ؤ' to "ʔu"
    )
    private val vowel = mapOf('َ' to "a", 'ُ' to "u", 'ِ' to "i",
        'ً' to "an", 'ٌ' to "un", 'ٍ' to "in", 'ْ' to "")

    fun normalize(text: String): String = text
        .replace('ٰ', 'ا').replace("ـ", "")
        .replace(Regex("\\s+"), " ").trim()

    /** Returns phoneme tokens; unknown chars become pause markers. */
    fun phonemes(text: String): List<String> {
        val s = normalize(text)
        val out = ArrayList<String>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == ' ' -> { out.add("|"); i++ }
                c in ".,!?؟،؛:" -> { out.add(if (c in ".!?؟") "‖" else "|"); i++ }
                // definite article with sun-letter assimilation: الشمس → aʃʃams
                c == 'ا' && i + 2 < s.length && s[i + 1] == 'ل' &&
                    s[i + 2] in sunLetters -> {
                    out.add("a"); out.add(base[s[i + 2]] ?: "l")
                    i += 2 // sun letter itself processed next (geminated)
                }
                c == 'ا' && i + 1 < s.length && s[i + 1] == 'ل' -> {
                    out.add("a"); out.add("l"); i += 2
                }
                c == 'ّ' -> { // shadda: geminate previous consonant
                    val vowels = setOf("a", "i", "u", "aː", "an", "un", "in")
                    val idx = out.indexOfLast { it !in vowels && it != "|" && it != "‖" }
                    if (idx >= 0) out.add(idx + 1, out[idx])
                    i++
                }
                c in vowel -> { vowel[c]?.takeIf { it.isNotEmpty() }?.let(out::add); i++ }
                c in diacritics -> i++
                base.containsKey(c) -> {
                    // long vowels after matching short vowel: بَا → baː (merge)
                    val ph = base[c]!!
                    if ((c == 'ا' && out.lastOrNull() == "a") ||
                        (c == 'و' && out.lastOrNull() == "u") ||
                        (c == 'ي' && out.lastOrNull() == "i")) {
                        out[out.size - 1] = out.last() + "ː"
                    } else out.add(ph)
                    i++
                }
                c.isDigit() -> { out.add("num"); i++ }
                else -> i++
            }
        }
        return out
    }

    /** Rough speaking duration estimate (seconds) for timing/captions. */
    fun estimateSeconds(text: String, rate: Float = 1f): Float {
        val ph = phonemes(text).count { it != "|" && it != "‖" }
        return max(0.4f, ph * 0.075f / max(0.5f, rate))
    }
}

// ---------------------------------------------------------------- Face
/** Expression parameter vector for «وجه عبد الواقعي» mesh warp. */
data class FaceExpression(
    val blinkL: Float = 0f, val blinkR: Float = 0f,
    val browRaise: Float = 0f, val browFurrow: Float = 0f,
    val smile: Float = 0f, val jawOpen: Float = 0f,
    val lipRound: Float = 0f, val lipSpread: Float = 0f,
    val gazeX: Float = 0f, val gazeY: Float = 0f,
    val headYaw: Float = 0f, val headPitch: Float = 0f, val headRoll: Float = 0f
) {
    fun clamped(): FaceExpression = copy(
        blinkL = blinkL.coerceIn(0f, 1f), blinkR = blinkR.coerceIn(0f, 1f),
        browRaise = browRaise.coerceIn(-1f, 1f), browFurrow = browFurrow.coerceIn(0f, 1f),
        smile = smile.coerceIn(-1f, 1f), jawOpen = jawOpen.coerceIn(0f, 1f),
        lipRound = lipRound.coerceIn(0f, 1f), lipSpread = lipSpread.coerceIn(0f, 1f),
        gazeX = gazeX.coerceIn(-1f, 1f), gazeY = gazeY.coerceIn(-1f, 1f),
        headYaw = headYaw.coerceIn(-35f, 35f), headPitch = headPitch.coerceIn(-25f, 25f),
        headRoll = headRoll.coerceIn(-25f, 25f))

    fun lerp(other: FaceExpression, t: Float): FaceExpression {
        val k = t.coerceIn(0f, 1f)
        fun m(a: Float, b: Float) = a + (b - a) * k
        return FaceExpression(
            m(blinkL, other.blinkL), m(blinkR, other.blinkR),
            m(browRaise, other.browRaise), m(browFurrow, other.browFurrow),
            m(smile, other.smile), m(jawOpen, other.jawOpen),
            m(lipRound, other.lipRound), m(lipSpread, other.lipSpread),
            m(gazeX, other.gazeX), m(gazeY, other.gazeY),
            m(headYaw, other.headYaw), m(headPitch, other.headPitch),
            m(headRoll, other.headRoll))
    }
}

object FaceRetarget {
    /** Arabic viseme targets: jaw/round/spread per phoneme group. */
    fun viseme(phoneme: String): Triple<Float, Float, Float> = when (phoneme) {
        "a", "aː" -> Triple(0.75f, 0.05f, 0.25f)
        "i", "iː", "j" -> Triple(0.30f, 0.0f, 0.85f)
        "u", "uː", "w" -> Triple(0.35f, 0.95f, 0.0f)
        "m", "b", "p" -> Triple(0.02f, 0.15f, 0.1f)
        "f", "v" -> Triple(0.18f, 0.05f, 0.45f)
        "s", "z", "sˤ", "ʃ", "dʒ" -> Triple(0.22f, 0.1f, 0.55f)
        "θ", "ð", "ðˤ" -> Triple(0.30f, 0.0f, 0.4f)
        "q", "x", "ɣ", "ħ", "ʕ", "h", "ʔ" -> Triple(0.45f, 0.1f, 0.15f)
        "|", "‖" -> Triple(0.05f, 0f, 0f)
        else -> Triple(0.35f, 0.1f, 0.3f)
    }

    /** Lip expression from audio envelope (0..1) + current phoneme. */
    fun lipFromAudio(envelope: Float, phoneme: String): FaceExpression {
        val (jaw, round, spread) = viseme(phoneme)
        val e = envelope.coerceIn(0f, 1f)
        return FaceExpression(
            jawOpen = jaw * (0.25f + 0.75f * e),
            lipRound = round * (0.4f + 0.6f * e),
            lipSpread = spread * (0.4f + 0.6f * e)).clamped()
    }

    /** Natural blink: 0..1 curve, blink every ~3.7s lasting ~0.22s. */
    fun blinkAt(timeSec: Float, seed: Float = 0f): Float {
        val period = 3.7f
        val t = ((timeSec + seed) % period + period) % period
        if (t > 0.22f) return 0f
        return sin(t / 0.22f * Math.PI).toFloat().coerceIn(0f, 1f)
    }

    /** Idle life: breathing sway + blink + micro gaze drift. */
    fun idle(timeSec: Float): FaceExpression = FaceExpression(
        blinkL = blinkAt(timeSec), blinkR = blinkAt(timeSec, 0.01f),
        headRoll = 1.2f * sin(timeSec * 0.5f),
        headPitch = 0.8f * sin(timeSec * 0.33f + 1f),
        gazeX = 0.25f * sin(timeSec * 0.21f),
        gazeY = 0.15f * sin(timeSec * 0.17f + 2f)).clamped()

    /**
     * Landmark displacement for mesh warp. Points are normalized face
     * coords (x right, y down, face box 0..1). Regions by position:
     * eyes y≈0.38, brows y≈0.30, nose y≈0.55, mouth y≈0.72, jaw y≈0.9.
     * Returns displaced point; magnitude bounded to avoid distortion.
     */
    fun displace(x: Float, y: Float, e: FaceExpression): Pair<Float, Float> {
        fun gauss(c: Float, w: Float, v: Float) =
            exp(-((v - c) * (v - c)) / (2 * w * w))
        var dx = 0f; var dy = 0f
        // blink: eyelids move toward eye line
        val eyeW = gauss(0.38f, 0.07f, y) * (gauss(0.32f, 0.16f, x) + gauss(0.68f, 0.16f, x))
        val blink = if (x < 0.5f) e.blinkL else e.blinkR
        dy += blink * 0.035f * eyeW * if (y < 0.38f) 1f else -0.6f
        // brows
        val browW = gauss(0.30f, 0.05f, y)
        dy -= e.browRaise * 0.03f * browW
        dy += e.browFurrow * 0.02f * browW
        dx += e.browFurrow * 0.015f * browW * if (x < 0.5f) 1f else -1f
        // smile: mouth corners up/out, cheeks lift
        val cornerW = gauss(0.72f, 0.06f, y) * (gauss(0.30f, 0.10f, x) + gauss(0.70f, 0.10f, x))
        dy -= e.smile * 0.035f * cornerW
        dx += e.smile * 0.02f * cornerW * if (x < 0.5f) -1f else 1f
        // jaw open: lower face down, strongest at chin
        val jawW = gauss(0.92f, 0.16f, y)
        dy += e.jawOpen * 0.07f * jawW
        val lipW = gauss(0.72f, 0.05f, y)
        dy += e.jawOpen * 0.03f * lipW * if (y >= 0.72f) 1f else -0.3f
        // lip round/spread: mouth width
        val mouthW = gauss(0.72f, 0.07f, y) * gauss(0.5f, 0.22f, x)
        dx += (e.lipSpread * 0.03f - e.lipRound * 0.035f) * mouthW *
            if (x < 0.5f) -1f else 1f
        // head pose approx: yaw compresses one side, pitch shifts features
        dx += e.headYaw / 35f * 0.05f * (0.5f - abs(x - 0.5f))
        dy += e.headPitch / 25f * 0.03f * gauss(0.5f, 0.35f, y)
        // roll rotation about center
        val rollRad = Math.toRadians(e.headRoll.toDouble()).toFloat()
        val cx = x - 0.5f; val cy = y - 0.5f
        val rx = cx * kotlin.math.cos(rollRad) - cy * sin(rollRad)
        val ry = cx * sin(rollRad) + cy * kotlin.math.cos(rollRad)
        return Pair(
            (0.5f + rx + dx).coerceIn(-0.1f, 1.1f),
            (0.5f + ry + dy).coerceIn(-0.1f, 1.1f))
    }
}

// ---------------------------------------------------------------- Depth
object DepthPost {
    /** Normalize raw depth/inverse-depth to 0..1 (1 = nearest). */
    fun normalize(raw: FloatArray, inverse: Boolean = true): FloatArray {
        if (raw.isEmpty()) return raw
        var mn = Float.MAX_VALUE; var mx = -Float.MAX_VALUE
        for (v in raw) { if (v < mn) mn = v; if (v > mx) mx = v }
        val span = max(1e-6f, mx - mn)
        return FloatArray(raw.size) {
            val t = (raw[it] - mn) / span
            if (inverse) t else 1f - t
        }
    }

    /** Foreground mask (1 = foreground) with soft edge. */
    fun foregroundMask(depth01: FloatArray, threshold: Float = 0.55f,
                       softness: Float = 0.12f): FloatArray {
        val s = max(0.01f, softness)
        return FloatArray(depth01.size) {
            ((depth01[it] - threshold) / s + 0.5f).coerceIn(0f, 1f)
        }
    }

    /** Horizontal parallax shift in pixels for a depth value. */
    fun parallaxShift(depth01: Float, amountPx: Float, phase: Float): Float =
        (depth01 - 0.5f) * 2f * amountPx * phase.coerceIn(-1f, 1f)

    /** Focus blur sigma: sharp at focusDepth, blurred away from it. */
    fun focusBlurSigma(depth01: Float, focusDepth: Float = 0.8f,
                       maxSigma: Float = 6f): Float =
        min(maxSigma, abs(depth01 - focusDepth) * maxSigma * 1.6f)

    /** Mean depth of masked region (for subject focus / separation). */
    fun maskedMean(depth01: FloatArray, mask: FloatArray): Float {
        var sum = 0f; var w = 0f
        for (i in depth01.indices) { sum += depth01[i] * mask[i]; w += mask[i] }
        return if (w <= 0f) 0.5f else sum / w
    }
}

// ---------------------------------------------------------------- Catalog
enum class OwnModelStatus { BUNDLED, DOWNLOADABLE, PILOT_SLOT }

data class OwnModelSpec(
    val id: String, val title: String, val subtitle: String,
    val licence: String, val sizeNote: String,
    val status: OwnModelStatus, val fallback: String
)

object OwnModels {
    val CATALOG = listOf(
        OwnModelSpec(
            "abd-voice", "🗣️ صوت عبد العربي",
            "صوت عربي بأسلوب Piper درّبناه من الصفر على بيانات مرخّصة تجارياً",
            "ClArTTS CC BY 4.0 (إسناد واجب) + كودنا، Pilot تجريبي", "مدمج 4MB، 2,550 خطوة تدريب",
            OwnModelStatus.BUNDLED,
            "صوت التلفون العربي أو تسجيلك"),
        OwnModelSpec(
            "abd-face", "😊 وجه عبد الواقعي",
            "تحريك وجه بشبكة معالم: غمزة، ابتسامة، مزامنة شفاه، ميلان رأس",
            "كودنا + بيانات اصطناعية منّا، MAE 0.035", "مدمج 381KB أوزان",
            OwnModelStatus.BUNDLED,
            "مزامنة فم من غلاف الصوت"),
        OwnModelSpec(
            "abd-depth", "🏔️ عمق عبد",
            "نموذج عمق صغير درّبناه من الصفر لبارالاكس حقيقي وفصل مقدمة/خلفية",
            "بيانات اصطناعية منّا + كودنا، AbsRel 0.20", "مدمج 566KB int8",
            OwnModelStatus.BUNDLED,
            "بارالاكس الطبقات من القص الذكي")
    )
}
