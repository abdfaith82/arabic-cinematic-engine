package com.abd.cinematicengine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// مهارات 17: كشف إيقاع ومزامنة قصّات + محرك مخرج + حارس تداخل + كتالوج مؤثرات.
// Pure Kotlin, no Android imports: JVM-testable. Method mirrors our promo.py
// (onset envelope -> autocorrelation tempo -> grid fit -> least squares).

/** أساليب بصرية ثابتة للريلات والبرومو. */
enum class VisualStyleKind(val label: String, val desc: String) {
    BOARD("لوح وثائقي", "لوح داكن وبطاقات معلومات واضحة، مناسب للشرح والوثائقي"),
    EDITORIAL_PAPER("تحريري ورقي", "ورق فاتح وخطوط تحريرية هادئة، مناسب للقصص والمقالات"),
    MOTION_GLASS("زجاج متحرّك", "بطاقات زجاجية شفافة تنزلق فوق خلفية حيّة، قالب ريلات عبد الأول"),
    GEOMETRIC("رسم هندسي", "خطوط وأشكال هندسية تُرسم تدريجياً، قالب ريلات عبد الثاني"),
    PROMO_BEAT("برومو على الإيقاع", "قصّات ووميض ونبض على ضربات الموسيقى، للإعلانات القصيرة")
}

/** شبكة ضربات: أول ضربة عند [phase] ثم كل [period] ثانية. */
data class BeatGrid(
    val bpm: Double,
    val phase: Double,
    val period: Double,
    val residMaxMs: Double,
    val residRmsMs: Double,
    val confidence: Double
) {
    /** كل الضربات من الطور حتى قبل [duration] ثانية. */
    fun beatsIn(duration: Double): List<Double> {
        if (duration <= 0.0 || period <= 0.0) return emptyList()
        val out = ArrayList<Double>()
        var t = phase
        while (t < duration) {
            if (t >= 0.0) out.add(t)
            t += period
        }
        return out
    }

    /** أقرب ضربة على الشبكة للزمن [t] (لا ترجع زمناً سالباً). */
    fun nearestBeat(t: Double): Double {
        if (period <= 0.0) return t
        val k = ((t - phase) / period).roundToInt().coerceAtLeast(0)
        return phase + k * period
    }

    /** لصق زمن قصّة على أقرب ضربة. */
    fun snap(t: Double): Double = nearestBeat(t)

    /** ملخص عربي بالأرقام: BPM والطور والبقايا والثقة. */
    fun summaryArabic(): String =
        "الإيقاع ${fmt(bpm, 1)} BPM، أول ضربة عند ${fmt(phase, 2)} ثانية، " +
            "دورة الضربة ${fmt(period, 3)} ثانية، بقايا الشبكة: أقصى ${fmt(residMaxMs, 1)}ms " +
            "وRMS ${fmt(residRmsMs, 1)}ms، الثقة ${fmt(confidence * 100.0, 0)}٪"
}

/**
 * كاشف إيقاع من PCM أحادي القناة.
 * مغلف بدايات من طاقة إطارات قصيرة وفروق موجبة، مع ترجيح الترددات المنخفضة
 * تقريبياً بمرشح تمرير منخفض (متوسط متحرك أسي) حتى لا تسرق القبعات الطور،
 * ثم ارتباط ذاتي لتمبو 60..180 BPM وبحث شبكة على الطور وتنقية بأقل المربعات.
 * يرجع null لصوت قصير (أقل من ثانيتين) أو صامت.
 */
object BeatDetector {

    fun detect(pcm: FloatArray, sampleRate: Int = 44100): BeatGrid? {
        if (sampleRate < 8000 || pcm.isEmpty()) return null
        val duration = pcm.size.toDouble() / sampleRate
        if (duration < 2.0) return null

        var peak = 0.0
        var sumSq = 0.0
        for (v in pcm) {
            val a = abs(v.toDouble())
            if (a > peak) peak = a
            sumSq += v.toDouble() * v.toDouble()
        }
        if (peak < 1e-4 || sqrt(sumSq / pcm.size) < 1e-5) return null

        // إطارات قصيرة: hop ≈ 5.8ms ونافذة أربعة أضعافه عند 44.1kHz
        val hop = max(64, (sampleRate * 256.0 / 44100.0).roundToInt())
        val win = hop * 4
        if (pcm.size <= win) return null

        // فصل تقريبي: منخفض (كيك/باس) بمرشح ~250Hz، والباقي عالٍ (قبعات)
        val alpha = 1.0 - exp(-2.0 * PI * 250.0 / sampleRate)
        val lowSq = DoubleArray(pcm.size + 1)
        val highSq = DoubleArray(pcm.size + 1)
        var acc = 0.0
        for (i in pcm.indices) {
            acc += alpha * (pcm[i].toDouble() - acc)
            val high = pcm[i].toDouble() - acc
            lowSq[i + 1] = lowSq[i] + acc * acc
            highSq[i + 1] = highSq[i] + high * high
        }

        val frames = 1 + (pcm.size - win) / hop
        if (frames < 64) return null
        fun frameRms(prefix: DoubleArray, frame: Int): Double {
            val start = frame * hop
            return sqrt(max(0.0, prefix[start + win] - prefix[start]) / win)
        }

        // مغلف البدايات: فروق موجبة فقط، المنخفض مرجّح ×3 والعالي ×0.35
        val flux = DoubleArray(frames)
        var prevLow = frameRms(lowSq, 0)
        var prevHigh = frameRms(highSq, 0)
        var maxFlux = 0.0
        for (f in 1 until frames) {
            val low = frameRms(lowSq, f)
            val high = frameRms(highSq, f)
            flux[f] = 3.0 * max(0.0, low - prevLow) + 0.35 * max(0.0, high - prevHigh)
            if (flux[f] > maxFlux) maxFlux = flux[f]
            prevLow = low
            prevHigh = high
        }
        if (maxFlux <= 1e-9) return null
        for (f in flux.indices) flux[f] /= maxFlux

        val fpsEnv = sampleRate.toDouble() / hop
        val mean = flux.average()
        val centered = DoubleArray(frames) { flux[it] - mean }
        var ac0 = 0.0
        for (v in centered) ac0 += v * v
        ac0 /= frames
        if (ac0 <= 0.0) return null

        // ارتباط ذاتي لتمبو 60..180 BPM، تطبيع غير متحيز وتفضيل خفيف للضربة
        // الأقصر حتى لا يفوز نصف التمبو عند 180 (غموض الأوكتاف)
        val lagMin = floor(fpsEnv * 60.0 / 180.0).toInt().coerceAtLeast(1)
        val lagMax = floor(fpsEnv * 60.0 / 60.0).toInt()
        if (lagMax >= frames) return null
        var bestLag = lagMin
        var bestWeighted = Double.NEGATIVE_INFINITY
        var acAtBest = 0.0
        for (lag in lagMin..lagMax) {
            var s = 0.0
            for (i in 0 until frames - lag) s += centered[i] * centered[i + lag]
            val ac = s / (frames - lag)
            val weighted = ac / sqrt(lag.toDouble())
            if (weighted > bestWeighted) {
                bestWeighted = weighted
                bestLag = lag
                acAtBest = ac
            }
        }
        val period0 = bestLag / fpsEnv

        // بحث شبكة: فترة ±3٪ وطور كامل، تعظيم متوسط طاقة البدايات على الشبكة
        var gridScore = -1.0
        var bestPeriod = period0
        var bestPhase = 0.0
        for (pi in 0..120) {
            val period = period0 * (0.97 + 0.06 * pi / 120.0)
            for (phi in 0 until 100) {
                val phase = period * phi / 100.0
                var sum = 0.0
                var count = 0
                var t = phase
                while (t < duration) {
                    val idx = (t * fpsEnv).roundToInt()
                    if (idx in 0 until frames) {
                        sum += flux[idx]
                        count++
                    }
                    t += period
                }
                if (count >= 4 && sum / count > gridScore) {
                    gridScore = sum / count
                    bestPeriod = period
                    bestPhase = phase
                }
            }
        }
        if (gridScore < 0.0) return null

        // تنقية: قمة المغلف قرب كل ضربة شبكة، ثم خط أقل مربعات (فترة وطور)
        // إزاحة 0.8 من النافذة: قمة التدفق تسبق البداية الحقيقية بهذا القدر تقريباً
        val peaks = ArrayList<Double>()
        var gt = bestPhase
        while (gt < duration) {
            val c = (gt * fpsEnv).roundToInt()
            val r = (0.06 * fpsEnv).roundToInt()
            val a = max(0, c - r)
            val b = min(frames - 1, c + r)
            var peakIdx = a
            for (i in a..b) if (flux[i] > flux[peakIdx]) peakIdx = i
            peaks.add(peakIdx / fpsEnv + 0.8 * win / sampleRate)
            gt += bestPeriod
        }
        if (peaks.size < 4) return null

        val n = peaks.size.toDouble()
        var sumK = 0.0
        var sumY = 0.0
        var sumKK = 0.0
        var sumKY = 0.0
        for (k in peaks.indices) {
            sumK += k
            sumY += peaks[k]
            sumKK += k.toDouble() * k
            sumKY += k * peaks[k]
        }
        val denom = n * sumKK - sumK * sumK
        if (denom == 0.0) return null
        val period = (n * sumKY - sumK * sumY) / denom
        val intercept = (sumY - period * sumK) / n
        if (period <= 0.0) return null

        var residMax = 0.0
        var residSq = 0.0
        for (k in peaks.indices) {
            val resid = peaks[k] - (intercept + k * period)
            residMax = max(residMax, abs(resid))
            residSq += resid * resid
        }
        val phase = ((intercept % period) + period) % period
        val acRatio = (acAtBest / ac0).coerceIn(0.0, 1.0)
        val confidence = (0.55 * gridScore + 0.45 * acRatio).coerceIn(0.0, 1.0)
        return BeatGrid(
            bpm = 60.0 / period,
            phase = phase,
            period = period,
            residMaxMs = residMax * 1000.0,
            residRmsMs = sqrt(residSq / peaks.size) * 1000.0,
            confidence = confidence
        )
    }
}

/** مزامنة مدد مشاهد وقصّات على شبكة ضربات. */
object BeatSyncPlanner {

    /**
     * يلصق نهاية كل مشهد على أقرب ضربة، بدءاً من [startAt]، مع حد أدنى
     * [minDur] لكل مشهد (يُدفع للضربة التالية عند الحاجة).
     */
    fun snapDurations(
        durations: List<Double>,
        grid: BeatGrid,
        startAt: Double,
        minDur: Double = 1.2
    ): List<Double> {
        if (durations.isEmpty() || grid.period <= 0.0) return durations
        val floor = max(0.0, minDur)
        val out = ArrayList<Double>(durations.size)
        var cursor = startAt
        for (d in durations) {
            var cut = grid.snap(cursor + max(0.0, d))
            if (cut < cursor + floor) {
                val k = ceil((cursor + floor - grid.phase) / grid.period)
                    .toInt().coerceAtLeast(0)
                cut = grid.phase + k * grid.period
            }
            out.add(cut - cursor)
            cursor = cut
        }
        return out
    }

    /** خطأ كل قصّة عن أقرب ضربة بالميلي ثانية (موقّع: موجب = بعد الضربة). */
    fun cutErrorsMs(cuts: List<Double>, grid: BeatGrid): List<Double> =
        cuts.map { (it - grid.nearestBeat(it)) * 1000.0 }
}

/** مشهد واحد في حزمة المخرج. */
data class DirectorScene(
    val durationSec: Double,
    val shot: String,
    val camera: String,
    val screenText: String,
    val narration: String,
    val prompt: String
)

/** حزمة مخرج كاملة من فكرة واحدة. */
data class DirectorPack(
    val idea: String,
    val goal: String,
    val hook: String,
    val whyShare: String,
    val commentQuestion: String,
    val style: VisualStyleKind,
    val characterSheet: String,
    val scenes: List<DirectorScene>,
    val soundPlan: String,
    val warnings: List<String>
) {
    /** عنوان قصير من كلمات الفكرة نفسها (بلا ادعاءات مرفوضة). */
    fun title(): String {
        val words = cleanClaims(idea).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return "فكرة جديدة"
        return words.take(6).joinToString(" ").trim('،', '.', ':', '؟', '!')
    }

    /** جمل التعليق سطراً سطراً، جاهزة للصق في المحرك. */
    fun script(): String = scenes.joinToString("\n") { it.narration }

    /** أمر عربي بصيغة يفهمها محلل التطبيق، ويشمل اسم الأسلوب حرفياً. */
    fun commandArabic(): String {
        val template = when {
            goal.contains("حدادة") -> "إعلان حدادة"
            goal.contains("إعلان") -> "منتج وخدمة"
            goal.contains("قصة") -> "قصة قصيرة"
            goal.contains("نصيحة") -> "درس تعليمي"
            goal.contains("شرح") -> "شرح تقني"
            else -> "وثائقي"
        }
        val totalSec = scenes.sumOf { it.durationSec }.roundToInt().coerceAtLeast(1)
        val safeTitle = title().replace("،", " ").replace("\n", " ")
        val stamp = when {
            goal.contains("إعلان") || goal.contains("حدادة") -> "جرّبه بنفسك"
            goal.contains("قصة") -> "وهيك خلصت الحكاية"
            else -> "جرّبها وقولّي"
        }
        val fx = when (style) {
            VisualStyleKind.PROMO_BEAT -> "انتقال وميض، موسيقى حماسية"
            VisualStyleKind.GEOMETRIC -> "شرر، موسيقى حماسية"
            VisualStyleKind.MOTION_GLASS -> "انتقال انزلاق، موسيقى حماسية"
            VisualStyleKind.EDITORIAL_PAPER -> "انتقال تلاشي، موسيقى هادئة"
            VisualStyleKind.BOARD -> "انتقال تلاشي، موسيقى هادئة"
        }
        return "$template، ريلز عمودي، الأسلوب: ${style.label}، العنوان: $safeTitle، " +
            "مدته $totalSec ثانية، مع ترجمة، $fx، الختم: $stamp"
    }

    /** الحزمة كاملة كنص عربي مقروء. */
    fun summaryArabic(): String {
        val sb = StringBuilder()
        sb.appendLine("🎬 ${title()}")
        sb.appendLine("الهدف: $goal | الأسلوب: ${style.label} — ${style.desc}")
        sb.appendLine("الخطّاف (أول ٣ ثوانٍ): $hook")
        sb.appendLine("ليش بينشارك: $whyShare")
        sb.appendLine("سؤال التعليقات: $commentQuestion")
        sb.appendLine()
        sb.appendLine("👤 ورقة الشخصية الثابتة:")
        sb.appendLine(characterSheet)
        sb.appendLine()
        sb.appendLine("🎞️ المشاهد (${scenes.size}، المجموع ${fmt(scenes.sumOf { it.durationSec }, 1)} ثانية):")
        scenes.forEachIndexed { i, s ->
            sb.appendLine("${i + 1}. [${fmt(s.durationSec, 1)}ث] ${s.shot} | كاميرا: ${s.camera}")
            sb.appendLine("   نص الشاشة: ${s.screenText}")
            sb.appendLine("   التعليق: ${s.narration}")
            sb.appendLine("   البرومبت: ${s.prompt}")
        }
        sb.appendLine()
        sb.appendLine("🔊 خطة الصوت والمونتاج: $soundPlan")
        sb.appendLine()
        sb.appendLine("⌨️ أمر التطبيق: ${commandArabic()}")
        if (warnings.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("⚠️ تحذيرات:")
            warnings.forEach { sb.appendLine("- $it") }
        }
        return sb.toString().trimEnd()
    }
}

/**
 * محرك مخرج: فكرة عربية واحدة ← حزمة منظمة (هدف وخطّاف ومشاهد وصوت).
 * لا يخترع حقائق عن منتج عبد: يستعمل كلمات الفكرة نفسها، ويرفض الادعاءات
 * غير المثبتة بتحذير ويشيلها من النصوص المولّدة.
 */
object DirectorEngine {

    private enum class GoalKind { AD, TIP, STORY, EXPLAIN, BLACKSMITH, GENERAL }

    fun build(idea: String, seconds: Int = 18, style: VisualStyleKind? = null): DirectorPack {
        val raw = idea.trim()
        val warnings = ArrayList<String>()

        for (claim in BANNED_CLAIMS) {
            if (raw.contains(claim)) {
                warnings.add(
                    "ادعاء «$claim» غير مثبت ومرفوض: شلناه من كل النصوص، " +
                        "استبدله بنتيجة حقيقية يقدر المشاهد يشوفها بعينه."
                )
            }
        }
        val clean = cleanClaims(raw).replace(Regex("\\s+"), " ").trim(' ', '،', '.')
        if (clean.length < 8) {
            warnings.add("الفكرة فارغة أو قصيرة جداً: اكتب جملة واحدة واضحة فيها المنتج أو الموضوع والفائدة، وبعدين أعد التوليد.")
        }
        if (raw.length > 160) {
            warnings.add("الفكرة طويلة (${raw.length} حرف): اختصرها لجملة واحدة حتى يضل الخطّاف واضحاً بأول ٣ ثوانٍ.")
        }
        val totalSec = when {
            seconds < 8 -> { warnings.add("المدة $seconds ثوانٍ قصيرة جداً: رفعناها لـ8 ثوانٍ كحد أدنى."); 8 }
            seconds > 90 -> { warnings.add("المدة $seconds ثانية طويلة لريل: خفضناها لـ90 ثانية."); 90 }
            else -> seconds
        }

        val kind = detectKind(clean)
        val isAd = kind == GoalKind.AD ||
            listOf("إعلان", "اعلان", "منتج", "خدمة", "اشترك", "حمّل").any { clean.contains(it) }
        val goal = when (kind) {
            GoalKind.BLACKSMITH -> if (isAd) "إعلان حدادة" else "حدادة"
            GoalKind.AD -> "إعلان"
            GoalKind.TIP -> "نصيحة"
            GoalKind.STORY -> "قصة"
            GoalKind.EXPLAIN -> "شرح"
            GoalKind.GENERAL -> "عام"
        }
        val chosenStyle = style ?: when {
            isAd -> VisualStyleKind.PROMO_BEAT
            kind == GoalKind.BLACKSMITH -> VisualStyleKind.GEOMETRIC
            kind == GoalKind.STORY -> VisualStyleKind.EDITORIAL_PAPER
            kind == GoalKind.EXPLAIN -> VisualStyleKind.BOARD
            else -> VisualStyleKind.MOTION_GLASS
        }

        val subject = subjectOf(clean)
        val hook = hookFor(kind, subject)
        val whyShare = whyShareFor(kind)
        val commentQuestion = commentQuestionFor(kind, subject)
        val characterSheet = characterSheetFor(kind)
        val scenes = scenesFor(kind, chosenStyle, subject, hook, commentQuestion, totalSec)
        val soundPlan = soundPlanFor(kind, chosenStyle, totalSec)

        return DirectorPack(
            idea = raw,
            goal = goal,
            hook = hook,
            whyShare = whyShare,
            commentQuestion = commentQuestion,
            style = chosenStyle,
            characterSheet = characterSheet,
            scenes = scenes,
            soundPlan = soundPlan,
            warnings = warnings
        )
    }

    private fun detectKind(text: String): GoalKind {
        fun any(vararg words: String) = words.any { text.contains(it) }
        return when {
            any("حدادة", "حدّاد", "حديد", "لحام", "بوابة", "درابزين", "ورشة") -> GoalKind.BLACKSMITH
            any("نصيحة", "غلط", "خطأ", "انتبه", "لا تعمل", "سرّ", "سر ") -> GoalKind.TIP
            any("إعلان", "اعلان", "تطبيق", "منتج", "خدمة", "اشترك", "حمّل", "حمل التطبيق",
                "جرّب", "عرض", "سعر", "تسويق", "ديوان", "معمار", "مِعمار") -> GoalKind.AD
            any("قصة", "حكاية", "كان يا ما كان", "عصفور", "طفل") -> GoalKind.STORY
            any("شرح", "شو هو", "شو هي", "ما هو", "يعني", "درس", "كيف يعمل", "كيف تشتغل", "مفهوم") ->
                GoalKind.EXPLAIN
            else -> GoalKind.GENERAL
        }
    }

    /** موضوع الفكرة: أول كلماتها بعد شيل كلمات الافتتاح الإعلانية. */
    private fun subjectOf(clean: String): String {
        if (clean.isBlank()) return "فكرتك الجديدة"
        var s = clean
        for (prefix in listOf("إعلان عن ", "اعلان عن ", "إعلان ", "شرح عن ", "قصة عن ",
            "نصيحة عن ", "فيديو عن ", "ريل عن ")) {
            if (s.startsWith(prefix)) { s = s.removePrefix(prefix); break }
        }
        val words = s.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return words.take(7).joinToString(" ").trim('،', '.', ':', '؟', '!')
            .ifBlank { "فكرتك الجديدة" }
    }

    private fun hookFor(kind: GoalKind, subject: String): String = when (kind) {
        GoalKind.AD -> "وقف شوي! $subject — شوفه بعينك قبل ما تحكم"
        GoalKind.BLACKSMITH -> "هيدا الحديد ما بينعمل بالحكي... شوف الشغل بعينك"
        GoalKind.TIP -> "إذا بتعمل هيك، وقّف! هيدي الغلطة عم تكلّفك"
        GoalKind.STORY -> "كان في شي صغير... وغيّر كل شي بعده"
        GoalKind.EXPLAIN -> "شو يعني $subject؟ بثلاث ثواني بتفهم"
        GoalKind.GENERAL -> "شفت هيك شي من قبل؟ كمّل للآخر وبتشوف"
    }

    private fun whyShareFor(kind: GoalKind): String = when (kind) {
        GoalKind.AD -> "لأنه بيري المشاهد النتيجة بعينه بلا مبالغة، فبيبعته لحدا بيحتاج نفس الحل"
        GoalKind.BLACKSMITH -> "لأن شغل الحديد النضيف بينشاف وينحفظ، وكل صاحب بيت أو ورشة بيبعته لغيره"
        GoalKind.TIP -> "لأنه بيوفّر على المشاهد غلطة شائعة، فبيحفظه وبيبعته لرفيقه اللي بيعملها"
        GoalKind.STORY -> "لأن النهاية فيها عبرة بتنحس، والمشاهد بيبعتها لحدا بتشبهه القصة"
        GoalKind.EXPLAIN -> "لأنه بيبسّط فكرة معقدة بجمل قصيرة، فبينحفظ كمرجع وبينبعت وقت الحاجة"
        GoalKind.GENERAL -> "لأنه قصير وواضح وفيه لحظة مفاجأة، فبينحفظ وبينبعت بسهولة"
    }

    private fun commentQuestionFor(kind: GoalKind, subject: String): String = when (kind) {
        GoalKind.AD -> "شو أول شي بتجرّبه بـ$subject؟ اكتبلي بالتعليقات"
        GoalKind.BLACKSMITH -> "بتفضّل البوابة سودا مطفية ولا لمعة؟ قولّي بالتعليقات"
        GoalKind.TIP -> "إنت بتعمل هيدي الغلطة ولا لا؟ جاوب بصراحة"
        GoalKind.STORY -> "شو كنت عملت لو كنت محله؟ اكتبلي رأيك"
        GoalKind.EXPLAIN -> "وصلتك الفكرة ولا أبسّطها أكتر؟ قولّي بالتعليقات"
        GoalKind.GENERAL -> "شو رأيك؟ اكتبلي بالتعليقات وخلّينا نتناقش"
    }

    private fun characterSheetFor(kind: GoalKind): String {
        val who = when (kind) {
            GoalKind.BLACKSMITH ->
                "حدّاد عربي بالثلاثينات، لحية قصيرة مرتبة، قميص عمل كحلي ومريول جلد بني، " +
                    "قفازات عمل، يقف بورشة دافئة الإضاءة وشرر خفيف خلفه"
            GoalKind.STORY ->
                "راوٍ عربي بالثلاثينات، وجه ودود، كنزة بيج بسيطة، يجلس قرب نافذة " +
                    "بإضاءة صباحية ناعمة وكتاب مغلق بجانبه"
            else ->
                "مقدّم عربي بالثلاثينات، لحية قصيرة مرتبة، قميص كحلي بلا شعارات، " +
                    "خلفية مكتب بسيطة بإضاءة ناعمة من اليسار"
        }
        val imgPrompt = when (kind) {
            GoalKind.BLACKSMITH ->
                "original fictional Arab blacksmith in his 30s, short neat beard, navy work shirt, " +
                    "brown leather apron, work gloves, warm workshop, soft sparks behind, " +
                    "vertical 9:16, photorealistic, no text, no logos"
            GoalKind.STORY ->
                "original fictional Arab storyteller in his 30s, friendly face, plain beige sweater, " +
                    "morning window light, closed book beside him, vertical 9:16, " +
                    "photorealistic, no text, no logos"
            else ->
                "original fictional Arab presenter in his 30s, short neat beard, plain navy shirt, " +
                    "simple office background, soft light from the left, vertical 9:16, " +
                    "photorealistic, no text, no logos"
        }
        return "الوصف: $who.\n" +
            "برومبت الصورة: $imgPrompt\n" +
            "قواعد الثبات: نفس الوجه والشعر والملابس والألوان بكل مشهد، نفس زاوية " +
            "الكاميرا تقريباً، بلا شبه أي شخص مشهور، وبلا أي نص داخل الصورة — " +
            "النص العربي يُرسم بالكود فوقها."
    }

    private data class Spec(
        val shot: String, val camera: String, val screen: String,
        val narration: String, val visual: String, val tool: String
    )

    private fun scenesFor(
        kind: GoalKind, style: VisualStyleKind, subject: String,
        hook: String, commentQuestion: String, totalSec: Int
    ): List<DirectorScene> {
        val showLine = when (kind) {
            GoalKind.AD -> "هون منشوف $subject متل ما هو، خطوة خطوة وبلا مبالغة"
            GoalKind.BLACKSMITH -> "هون بيبلّش الشغل: قياس، قص، ولحام نضيف على مهل"
            GoalKind.TIP -> "الغلطة هي إنك تستعجل، والصح إنك تعملها هيك بالضبط"
            GoalKind.STORY -> "وبيوم من الأيام، صار الشي اللي ما كان بالحسبان"
            GoalKind.EXPLAIN -> "الفكرة ببساطة: كل جزء إله شغل واحد واضح"
            GoalKind.GENERAL -> "خلّينا نشوف $subject من قريب، تفصيل ورا تفصيل"
        }
        val detailLine = when (kind) {
            GoalKind.AD -> "ولاحظ هيدا التفصيل، هو اللي بيفرّق بالاستعمال اليومي"
            GoalKind.BLACKSMITH -> "ولاحظ اللحام والتشطيب، هون بيبين شغل المعلم"
            GoalKind.TIP -> "وإذا عملتها هيك، بتوفر وقت وبتطلع النتيجة أنضف"
            GoalKind.STORY -> "ولحظة بلحظة، بلّش كل شي يتغيّر حواليه"
            GoalKind.EXPLAIN -> "وإذا ربطنا الأجزاء ببعضها، بتصير الصورة كاملة"
            GoalKind.GENERAL -> "وهيدا التفصيل الصغير هو سرّ الموضوع كله"
        }
        val resultLine = when (kind) {
            GoalKind.AD -> "وهيدي النتيجة قدامك، احكم بنفسك إذا بتناسبك"
            GoalKind.BLACKSMITH -> "وهيدي النتيجة بعد التشطيب، جاهزة تركّب وتخدم سنين"
            GoalKind.TIP -> "هيك بتخلص بسرعة وبلا ما تعيد الشغل مرتين"
            GoalKind.STORY -> "ومن يومها، ما عاد شي متل ما كان قبل"
            GoalKind.EXPLAIN -> "هيك صارت الفكرة واضحة، وبتقدر تشرحها لغيرك"
            GoalKind.GENERAL -> "وهيك بتكمل الصورة، من أول لقطة لآخر لقطة"
        }
        val specs = listOf(
            Spec("لقطة قريبة على الشخصية ونص الخطّاف كبير", "دفع للداخل سريع",
                "وقف شوي!", hook, "الشخصية الثابتة تنظر للكاميرا وترفع يدها إشارة توقف", "motion_code"),
            Spec("لقطة واسعة تري المشكلة أو السياق", "سحب للخارج بطيء",
                subject.take(26), "المشكلة معروفة: $subject وبدّك نتيجة تشوفها بعينك",
                "مشهد سياق بسيط يري الموضوع من بعيد", "محرك الوثائقي"),
            Spec("لقطة متوسطة على الشغل أو الاستعمال الفعلي", "ثبات حي مع حركة خفيفة",
                "شوف بعينك", showLine, "الشخصية الثابتة تستعمل الموضوع فعلياً بلا نص بالصورة", "توليد صورة"),
            Spec("لقطة قريبة جداً على التفصيل المهم", "دفع للداخل بطيء",
                "لاحظ التفصيل", detailLine, "تفصيل قريب واضح بإضاءة جانبية", "توليد صورة"),
            Spec("لقطة النتيجة كاملة قبل وبعد إن أمكن", "دوران خفيف",
                "هيدي النتيجة", resultLine, "النتيجة النهائية كاملة بإطار نظيف", "محرك الوثائقي"),
            Spec("الشخصية تخاطب الكاميرا وسؤال التعليقات", "ثبات حي",
                "شو رأيك؟", commentQuestion, "الشخصية الثابتة تبتسم وتشير لأسفل نحو التعليقات", "motion_code")
        )
        val chosen = if (totalSec >= 15) specs else specs.filterIndexed { i, _ -> i != 3 }
        val weights = if (chosen.size == 6)
            listOf(0.16, 0.20, 0.20, 0.18, 0.14, 0.12)
        else listOf(0.18, 0.22, 0.22, 0.20, 0.18)
        val durations = ArrayList<Double>()
        var acc = 0.0
        for (i in chosen.indices) {
            if (i == chosen.lastIndex) {
                durations.add(((totalSec - acc) * 10).roundToInt() / 10.0)
            } else {
                val d = (totalSec * weights[i] * 10).roundToInt() / 10.0
                durations.add(d)
                acc += d
            }
        }
        return chosen.mapIndexed { i, s ->
            DirectorScene(
                durationSec = durations[i],
                shot = s.shot,
                camera = s.camera,
                screenText = s.screen,
                narration = s.narration,
                prompt = "أداة: ${s.tool} بأسلوب ${style.label} — ${s.visual}. " +
                    "نفس الشخصية الثابتة من ورقة الشخصية بكل مشهد. " +
                    "النص العربي «${s.screen}» يُرسم بالكود (motion_code/المحرك) ولا يُولّد داخل الصورة."
            )
        }
    }

    private fun soundPlanFor(kind: GoalKind, style: VisualStyleKind, totalSec: Int): String {
        val music = when (kind) {
            GoalKind.STORY -> "موسيقى قصصية هادئة تحت الصوت"
            GoalKind.EXPLAIN -> "موسيقى تقنية خفيفة تحت الصوت"
            else -> "موسيقى حماسية تحت الصوت"
        }
        val beat = if (style == VisualStyleKind.PROMO_BEAT)
            "حلّل الموسيقى بـBeatDetector واللصق كل قصّة على ضربة (BeatSyncPlanner)، " +
                "وميض ونبض تكبير على الضربة، وخطأ القصّات أقل من 30ms. "
        else "قصّات على نهاية كل جملة تعليق، وانتقالات ناعمة بين المشاهد. "
        return "تعليق لبناني بصوت واحد ثابت من أول ثانية، $music بمستوى منخفض " +
            "وينخفض أكثر وقت الكلام (ducking). $beat" +
            "مؤثرات مصنعة خفيفة: نقرة عند ظهور كل بطاقة وwhoosh عند الانتقال، " +
            "بلا مؤثرات فوق الكلمات المهمة. ترجمة كلمة كلمة أسفل الشاشة بعيداً عن " +
            "نص الشاشة. المدة الكلية $totalSec ثانية والخطّاف بأول ٣ ثوانٍ."
    }
}

/**
 * حارس تداخل: يقدّر أسطر نص الشاشة لكل أسلوب قبل الرندر.
 * قائمة فارغة = سليم. كل رسالة عربية تقول المشهد ورقمه وكيف يُصلح.
 */
object OverlapGuard {

    private data class Capacity(val charsPerLine: Int, val maxLines: Int, val titleMax: Int)

    private fun capacityOf(style: VisualStyleKind): Capacity = when (style) {
        VisualStyleKind.BOARD -> Capacity(36, 4, 64)
        VisualStyleKind.EDITORIAL_PAPER -> Capacity(32, 4, 56)
        VisualStyleKind.MOTION_GLASS -> Capacity(24, 3, 44)
        VisualStyleKind.GEOMETRIC -> Capacity(26, 3, 48)
        VisualStyleKind.PROMO_BEAT -> Capacity(24, 3, 40)
    }

    fun check(
        title: String,
        segments: List<String>,
        style: VisualStyleKind,
        captions: Boolean
    ): List<String> {
        val cap = capacityOf(style)
        val cardChars = cap.charsPerLine * cap.maxLines
        val problems = ArrayList<String>()

        if (title.isBlank()) {
            problems.add("العنوان فارغ: اكتب عنواناً قصيراً يظهر بأول مشهد.")
        } else if (title.trim().length > cap.titleMax) {
            problems.add(
                "العنوان طويل (${title.trim().length} حرف، حد أسلوب ${style.label} " +
                    "${cap.titleMax}): اختصره لـ${cap.titleMax} حرفاً أو أقل حتى ما يغطي المشهد."
            )
        }
        if (segments.isEmpty()) {
            problems.add("ما في مشاهد: أضف مشهداً واحداً على الأقل قبل الرندر.")
            return problems
        }
        if ((style == VisualStyleKind.MOTION_GLASS || style == VisualStyleKind.GEOMETRIC) &&
            segments.size > 8
        ) {
            problems.add(
                "عدد المشاهد ${segments.size} كبير لأسلوب ${style.label} (الحد المريح 8): " +
                    "ادمج المشاهد المتقاربة أو قسّم الفيديو لجزأين حتى ما تزحم البطاقات."
            )
        }

        segments.forEachIndexed { i, seg ->
            val text = seg.trim()
            val sceneNo = i + 1
            if (text.isEmpty()) {
                problems.add("المشهد $sceneNo فارغ: اكتب نصه أو احذفه من القائمة.")
                return@forEachIndexed
            }
            val longWord = text.split(Regex("\\s+")).firstOrNull { it.length > cap.charsPerLine }
            if (longWord != null) {
                problems.add(
                    "المشهد $sceneNo فيه كلمة أطول من سطر البطاقة (${longWord.length} حرف، " +
                        "السطر ${cap.charsPerLine}): اكسرها أو استبدلها بكلمة أقصر."
                )
            }
            val lines = wrapLines(text, cap.charsPerLine)
            if (lines > cap.maxLines || text.length > cardChars) {
                problems.add(
                    "المشهد $sceneNo نصه طويل على بطاقة ${style.label}: ${text.length} حرف " +
                        "≈ $lines أسطر، والسعة $cardChars حرفاً (${cap.maxLines} أسطر × " +
                        "${cap.charsPerLine}). اختصره لـ$cardChars حرفاً أو قسّمه لمشهدين."
                )
            } else if (captions && text.length > (cardChars * 0.7).toInt()) {
                problems.add(
                    "المشهد $sceneNo: نص الشاشة طويل (${text.length} حرف) ومع الترجمة " +
                        "بيتزاحموا أسفل الشاشة. اختصر نص الشاشة لـ${(cardChars * 0.7).toInt()} " +
                        "حرفاً أو أطفئ الترجمة لهذا المشهد."
                )
            }
        }
        return problems
    }

    /** تقدير أسطر التفاف كلمات بسطر من [charsPerLine] حرفاً. */
    private fun wrapLines(text: String, charsPerLine: Int): Int {
        var lines = 1
        var lineLen = 0
        for (word in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            val add = if (lineLen == 0) word.length else lineLen + 1 + word.length
            if (add > charsPerLine && lineLen > 0) {
                lines++
                lineLen = word.length
            } else {
                lineLen = add
            }
        }
        return lines
    }
}

/** مخطط برومو: قصّات على كل N ضربات من الشبكة. */
object PromoPlanner {

    /**
     * أزمنة قصّ تبدأ من 0 ثم على ضربات الشبكة كل [everyBeats] ضربات،
     * وكلها قبل [duration]. قائمة فارغة لمدة غير صالحة.
     */
    fun cutTimes(grid: BeatGrid, duration: Double, everyBeats: Int = 4): List<Double> {
        if (duration <= 0.0 || grid.period <= 0.0) return emptyList()
        val step = max(1, everyBeats)
        val cuts = ArrayList<Double>()
        cuts.add(0.0)
        grid.beatsIn(duration).forEachIndexed { i, beat ->
            if (i % step == 0 && beat > 0.001) cuts.add(beat)
        }
        return cuts
    }
}

/** مؤثر واحد بالكتالوج مع توقيته. */
data class FxItem(val name: String, val desc: String)

/** كتالوج مؤثرات بصرية وصوتية مصنعة، كلها قابلة للرسم/التصنيع بالكود. */
object FxCatalog {
    val items: List<FxItem> = listOf(
        FxItem("جسيمات غبار ذهبي", "نقط ضوئية صغيرة تطفو ببطء فوق المشهد؛ طوال المشهد وبكثافة خفيفة"),
        FxItem("مطر", "خطوط مطر مائلة مع رذاذ خفيف؛ للمشاهد الحزينة أو الليلية، يبدأ مع أول كلمة"),
        FxItem("ثلج", "ندف بيضاء تنزل بتمايل؛ للمشاهد الشتوية والقصص، طوال المشهد"),
        FxItem("شرر حدادة", "شرر برتقالي يتطاير من نقطة اللحام؛ على لحظة اللحام أو ضرب المطرقة بالضبط"),
        FxItem("اهتزاز كاميرا", "اهتزاز قصير وحاد بالإطار؛ على كلمة التأكيد أو الضربة القوية فقط"),
        FxItem("وميض على الضربة", "فلاش أبيض سريع يخفت خلال إطارين؛ على ضربة الموسيقى عند كل قصّة"),
        FxItem("نبض تكبير على الضربة", "تكبير خفيف للبطاقة أو الشعار يرجع مكانه؛ على كل ضربة بالبرومو"),
        FxItem("تدرج لوني سينمائي", "ألوان دافئة بظلال عميقة أو باردة حسب المزاج؛ ثابت طوال الفيديو"),
        FxItem("حبيبات فيلم", "غرين خفيف يعطي ملمس فيلم؛ طوال الفيديو وبقوة منخفضة حتى ما يزعج النص"),
        FxItem("تسريب ضوئي", "وهج دافئ من زاوية الشاشة؛ عند الانتقالات أو لحظات الذكريات"),
        FxItem("انتقال انزلاق", "المشهد الجديد ينزلق فوق القديم؛ على نهاية الجملة أو الضربة"),
        FxItem("انتقال تكبير", "تكبير سريع داخل المشهد الجديد؛ على كلمة المفاجأة أو الضربة"),
        FxItem("انتقال تلاشي", "ذوبان ناعم بين مشهدين؛ للمشاهد الهادئة والقصص، على نهاية الجملة"),
        FxItem("مؤثرات صوتية مصنعة", "نقرة عند ظهور البطاقة، whoosh عند الانتقال، ضربة خفيفة على الختم؛ مصنعة بالكود بلا ملفات خارجية")
    )
}

// ادعاءات غير مثبتة تُرفض دائماً وتُشال من النصوص المولّدة
private val BANNED_CLAIMS = listOf(
    "مضمون الربح", "ربح مضمون", "بلا عيوب", "بدون عيوب", "١٠٠٪", "100٪", "100%",
    "مضمون ١٠٠", "الأفضل بالعالم", "رقم واحد بالعالم", "علاج مضمون", "يشفي تماماً"
)

private fun cleanClaims(text: String): String {
    var out = text
    for (claim in BANNED_CLAIMS) out = out.replace(claim, "")
    return out
}

/** تنسيق رقم بعدد خانات ثابت، بلا اعتماد على لغة الجهاز. */
private fun fmt(value: Double, decimals: Int): String {
    var factor = 1.0
    repeat(decimals) { factor *= 10.0 }
    val rounded = (value * factor).roundToInt() / factor
    val whole = floor(abs(rounded)).toLong()
    val sign = if (rounded < 0) "-" else ""
    if (decimals == 0) return "$sign$whole"
    val frac = ((abs(rounded) - whole) * factor).roundToInt()
        .toString().padStart(decimals, '0')
    return "$sign$whole.$frac"
}
