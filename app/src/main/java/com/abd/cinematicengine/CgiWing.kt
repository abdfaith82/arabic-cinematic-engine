package com.abd.cinematicengine

import java.util.Base64
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * «🎥 جناح CGI — الحدّاد» (v1.9) — an original, on-phone, real-time
 * 3D blacksmith scene, description-first like every wing.
 *
 * Engine choice, honestly named: a software 3D rasterizer written in
 * our own Kotlin on Android Canvas (perspective projection, painter
 * depth sort, shaded 3D boxes/prisms, capsule limbs). It was chosen
 * over OpenGL ES / WebGL because both apps already export through a
 * Canvas drawFrame callback into MediaCodec, so the exact same frame
 * code serves the live preview and the 720x1280 background export,
 * with no external assets, no GPU surface readback and no new
 * dependency. It is light stylized CGI, not photoreal and not the
 * Blender render Abd approved (5s, 120 frames, hours on نهى's
 * machine) — that limit is stated inside the wing in Arabic.
 *
 * This file is pure logic (no Android imports) so the parser, the
 * whole-body strike chain, contact timing, sparks and the code-made
 * sound are JVM-unit-testable. [CgiPainter] draws it.
 */

enum class CgiCamera(val ar: String) {
    WIDE("واسعة"), CLOSE("قريبة"), DOLLY("تقترب تدريجياً")
}

enum class CgiTimeOfDay(val ar: String) {
    DAY("نهار"), SUNSET("غروب"), NIGHT("ليل")
}

enum class CgiSparks(val ar: String, val count: Int) {
    LIGHT("خفيف", 26), STRONG("قوي", 72)
}

/**
 * v2.1 two explicit quality modes. [FAST] is the quick preview and
 * the normal 720x1280 export; [HIGH] keeps the same fast preview
 * but exports slower at 1080x1920 with denser procedural texture,
 * more particles and finer layered shadows. Honestly still the
 * same fixed library and software rasterizer — closer in texture,
 * light and grade to the Blender final, never equal to it.
 */
enum class CgiQuality(
    val ar: String, val exportW: Int, val exportH: Int,
    val textureDensity: Float, val particleScale: Float,
    val shadowLayers: Int, val grainAlpha: Int,
    val detailFactor: Float, val bitrateMbps: Int,
    val encoderMsPerFrame: Float
) {
    FAST("معاينة سريعة", 720, 1280, 1.0f, 1.0f, 3, 7, 1.0f, 7, 6f),
    HIGH("جودة عالية", 1080, 1920, 2.2f, 1.8f, 5, 10, 1.9f, 14, 14f),
    MAX("جودة قصوى", 1440, 2560, 3.4f, 2.6f, 7, 12, 3.1f, 20, 22f);

    val exportLabelAr: String get() = "$exportW×$exportH"
    fun scaledCount(base: Int): Int =
        max(1, kotlin.math.round(base * textureDensity).toInt())
    fun scaledParticles(base: Int): Int =
        max(1, kotlin.math.round(base * particleScale).toInt())
}

object CgiQualityModel {
    const val PREVIEW_W = 360
    const val PREVIEW_H = 640
    const val EXPORT_FPS = 24
    /** Fallback only until the wing measures a real preview frame
     *  on the user's phone; the UI then replaces it. */
    const val ASSUMED_PREVIEW_MS = 9f

    fun frameCount(durationSec: Float): Int =
        max(1, kotlin.math.ceil(durationSec * EXPORT_FPS).toInt())

    /** Estimated export frame cost, scaled from a measured
     *  360x640 preview frame by pixel count and detail factor,
     *  plus a fixed encoder allowance per frame. */
    fun msPerExportFrame(quality: CgiQuality, measuredPreviewMs: Float): Float {
        val previewMs = measuredPreviewMs.coerceIn(0.5f, 120f)
        val pixelRatio = (quality.exportW.toFloat() * quality.exportH) /
            (PREVIEW_W.toFloat() * PREVIEW_H)
        return previewMs * pixelRatio * quality.detailFactor +
            quality.encoderMsPerFrame
    }

    data class Estimate(
        val frames: Int, val msPerFrame: Float,
        val seconds: Float, val lowSeconds: Float, val highSeconds: Float
    ) {
        fun labelAr(quality: CgiQuality, measured: Boolean): String {
            fun fmt(sec: Float): String =
                if (sec < 90f) "${max(1, kotlin.math.round(sec).toInt())} ثانية"
                else String.format("%.1f دقيقة", sec / 60f)
            val basis = if (measured)
                "مبني على قياس إطار معاينة فعلي على هاتفك"
            else "تقدير أولي قبل قياس هاتفك"
            return "تقدير زمن تصدير ${quality.ar} ${quality.exportLabelAr}: " +
                "حوالي ${fmt(lowSeconds)}–${fmt(highSeconds)} " +
                "($frames إطاراً، ${String.format("%.0f", msPerFrame)} مللي/إطار، $basis). " +
                "الزمن الفعلي بيختلف حسب حرارة الهاتف وبطاريته."
        }
    }

    fun estimate(
        durationSec: Float, quality: CgiQuality,
        measuredPreviewMs: Float = ASSUMED_PREVIEW_MS
    ): Estimate {
        val frames = frameCount(durationSec)
        val ms = msPerExportFrame(quality, measuredPreviewMs)
        val sec = frames * ms / 1000f + 1.2f // sound synth + guards
        return Estimate(frames, ms, sec, sec * 0.75f, sec * 1.45f)
    }

    /** Deterministic film grain: same frame+cell, same value, on
     *  every render — no flickering random noise between exports. */
    fun grainValue(frame: Int, cellX: Int, cellY: Int): Int {
        var h = frame * 374761393 + cellX * 668265263 + cellY * 1274126177
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFF)
    }

    /** Deterministic 0..1 hash for texture placement. */
    fun hash01(seed: Int): Float {
        var h = seed * 1103515245 + 12345
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFF) / 65535f
    }
}

data class CgiVec(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: CgiVec) = CgiVec(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: CgiVec) = CgiVec(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = CgiVec(x * s, y * s, z * s)
    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun lerp(o: CgiVec, t: Float): CgiVec = this + (o - this) * t.coerceIn(0f, 1f)
}

data class CgiPlan(
    val title: String = "",
    val description: String = "",
    val strikes: Int = 5,
    val camera: CgiCamera = CgiCamera.DOLLY,
    val timeOfDay: CgiTimeOfDay = CgiTimeOfDay.SUNSET,
    val sparks: CgiSparks = CgiSparks.STRONG,
    val inspect: Boolean = true,
    val durationSec: Float = 5f,
    val scene: CgiScene = CgiScene.FORGE,
    val weather: CgiWeather = CgiWeather.CLEAR,
    val variant: String = "",
    val matched: Boolean = true
) {
    fun summaryAr(): String {
        val base = "${scene.emoji} ${scene.ar} • كاميرا ${camera.ar} • " +
            "${timeOfDay.ar} • طقس ${weather.ar} • " +
            "حوالي ${durationSec.toInt()} ثوانٍ"
        return if (scene == CgiScene.FORGE)
            base + " • 🔨 $strikes ضربات • شرر ${sparks.ar} • " +
                (if (inspect) "فحص أخير للحديد" else "بلا فحص أخير")
        else base
    }

    fun understoodAr(): String {
        val common = "الكاميرا ${camera.ar}، الوقت ${timeOfDay.ar}، " +
            "الطقس ${weather.ar}، حوالي ${durationSec.toInt()} ثوانٍ."
        if (!matched) {
            return "شو فهمت من وصفك: ما لقيت بمكتبة المشاهد مشهد " +
                "يطابق وصفك تماماً، فاخترت أقرب مشهد متاح: " +
                "${scene.emoji} ${scene.ar} — ${CgiScenes.elementsAr(this)}. " +
                "هيدا مش توليد حر، المشاهد من مكتبة أصلية ثابتة. " +
                "إذا بدك غيره اختار أي مشهد من قائمة المشاهد تحت. " + common
        }
        if (scene == CgiScene.FORGE) {
            return "شو فهمت من وصفك: مشهد ${scene.emoji} ${scene.ar} — " +
                "حدّاد بيضرب الحديد $strikes " +
                (if (strikes == 1) "ضربة" else "ضربات") +
                "، الشرر ${sparks.ar}، " + common +
                (if (inspect) " وبآخر المشهد بيرفع الحديد وبيفحصه." else "") +
                (if (weather != CgiWeather.CLEAR)
                    " الطقس ${weather.ar} برّا الورشة، والمشهد جوّا." else "") +
                " مصدر المشهد: ${CgiWing.sourceAr(this)}."
        }
        return "شو فهمت من وصفك: مشهد ${scene.emoji} ${scene.ar} — " +
            "${CgiScenes.elementsAr(this)}. " + common +
            " مصدر المشهد: ${CgiWing.sourceAr(this)}."
    }
}

object CgiWing {
    const val WING_AR = "🎥 جناح CGI — مشاهد بالوصف"
    const val EXAMPLE_AR = "حدّاد يضرب الحديد خمس ضربات والشرر يتطاير ثم يفحصه"
    const val HONEST_AR =
        "تعميم الطبقات المخبوزة بالإصدار 2.3: المشاهد الثمانية " +
            "كلها صارت طبقات مخبوزة من مشاهد Blender أصلية " +
            "بنبناها إلنا (الحدّاد من رندر الأصلي المعتمد 61 " +
            "وضعية، والقلعة والبحر والسفينة والسماء والحمامة " +
            "والصحراء والقافلة والجبل والوادي والغابة والغزال " +
            "والمدينة والشارع 49 وضعية لكل مشهد جوّا التطبيق) " +
            "بتنعاد بمزج ناعم، والوصف بيتحكم بالحدث والكاميرا " +
            "قصّ وتقريب من نفس الصورة مش زاوية جديدة، والوقت " +
            "والطقس تدرّج فوقها، والصوت مولّد بالكود ومتزامن. " +
            "أقرب بكثير للأصلي، بس مش مساوٍ له ومش رندر Blender حيّ ومش " +
            "فوتوغرافي: الصورة مضغوطة والحركة 12 وضعية " +
            "بالثانية ممزوجة. المتغيرات غير المخبوزة (قارب، " +
            "طائرة، شلال، أرنب/ثعلب، جمل وحيد) ضلّت إجرائية " +
            "بالكود وبيقلك «شو فهمت من وصفك» مصدر كل مشهد " +
            "بصراحة. ثلاثة أوضاع: «معاينة سريعة» 720×1280، " +
            "و«جودة عالية» 1080×1920 و«جودة قصوى» 1440×2560 أبطأ " +
            "بالخلفية مع تقدير وقت، والمعاينة سريعة دايماً. " +
            "مكتبة أصلية بالوصف مش توليد حر، لا توليد حر كامل: المحلّل " +
            "محلي بقواعد صريحة مش LLM، وإذا وصفك ما طابق " +
            "مشهداً بيقلك بصراحة شو فهم وأقرب مشهد اختاره. " +
            "بلا أصول خارجية وبلا حساب."
    /**
     * Which scenes are baked Blender layers in this release, said
     * out loud per scene; null = procedural code drawing.
     */
    fun bakedSourceAr(plan: CgiPlan): String? = when (plan.scene) {
        CgiScene.FORGE -> "طبقات مخبوزة من رندر Blender الأصلي المعتمد"
        CgiScene.CASTLE -> "طبقات مخبوزة من مشهد قلعة Blender أصلي"
        CgiScene.SEA ->
            if (plan.variant == "boat") null
            else "طبقات مخبوزة من مشهد بحر وسفينة Blender أصلي"
        CgiScene.SKY ->
            if (plan.variant == "dove")
                "طبقات مخبوزة من مشهد سماء وحمامة Blender أصلي"
            else null
        CgiScene.DESERT ->
            if (plan.variant == "caravan")
                "طبقات مخبوزة من مشهد صحراء وقافلة Blender أصلي"
            else null
        CgiScene.MOUNTAIN ->
            if (plan.variant == "waterfall") null
            else "طبقات مخبوزة من مشهد جبل ووادٍ ونهر Blender أصلي"
        CgiScene.FOREST ->
            if (plan.variant == "deer")
                "طبقات مخبوزة من مشهد غابة وغزال Blender أصلي"
            else null
        CgiScene.CITY -> "طبقات مخبوزة من مشهد مدينة وشارع Blender أصلي"
    }

    fun sourceAr(plan: CgiPlan): String =
        bakedSourceAr(plan) ?: "رسم إجرائي بالكود على التلفون"

    const val INTRO_SEC = 0.35f

    private val numberWords = listOf(
        "عشر" to 10, "تسع" to 9, "ثمان" to 8, "سبع" to 7, "ست" to 6,
        "خمس" to 5, "أربع" to 4, "اربع" to 4, "ثلاث" to 3, "تلات" to 3,
        "ضربتين" to 2, "مرتين" to 2, "ضربة واحدة" to 1, "واحدة" to 1
    )

    private fun arabicDigitsToLatin(s: String): String = buildString {
        for (c in s) append(
            when (c) {
                in '٠'..'٩' -> ('0' + (c - '٠'))
                in '۰'..'۹' -> ('0' + (c - '۰'))
                else -> c
            }
        )
    }

    /** Local rule parser — explicit, offline, honestly not an LLM. */
    fun parse(description: String, title: String = ""): CgiPlan {
        val raw = description.trim()
        val d = arabicDigitsToLatin(raw)
        var strikes = 5
        val digitStrike = Regex("(\\d{1,2})\\s*(?:ضرب|مرات|مرة|طرق)").find(d)
        if (digitStrike != null) {
            strikes = digitStrike.groupValues[1].toIntOrNull() ?: 5
        } else {
            for ((word, value) in numberWords) {
                if (d.contains(word)) { strikes = value; break }
            }
        }
        strikes = strikes.coerceIn(1, 12)
        val camera = when {
            d.contains("تقترب") || d.contains("اقتراب") || d.contains("زوم") ->
                CgiCamera.DOLLY
            d.contains("قريبة") || d.contains("قريب") || d.contains("لقطة قريبة") ->
                CgiCamera.CLOSE
            d.contains("واسعة") || d.contains("واسع") || d.contains("بعيدة") ->
                CgiCamera.WIDE
            else -> CgiCamera.DOLLY
        }
        val timeOfDay = when {
            d.contains("ليل") || d.contains("ليلي") -> CgiTimeOfDay.NIGHT
            d.contains("نهار") || d.contains("صباح") || d.contains("ظهر") ->
                CgiTimeOfDay.DAY
            else -> CgiTimeOfDay.SUNSET
        }
        val sparks = when {
            d.contains("شرر خفيف") || d.contains("شرار خفيف") ||
                d.contains("بلا شرر") || d.contains("بدون شرر") -> CgiSparks.LIGHT
            else -> CgiSparks.STRONG
        }
        val inspect = !(d.contains("بلا فحص") || d.contains("بدون فحص") ||
            d.contains("ما يفحص"))
        val detection = CgiScenes.detect(raw)
        val weather = CgiScenes.weatherFor(raw)
        val digitDur = Regex("(\\d{1,2})\\s*(?:ثوان|ثانية|ثواني)").find(d)
        val duration = digitDur?.groupValues?.get(1)?.toFloatOrNull()
            ?: if (detection.scene == CgiScene.FORGE)
                max(5f, 1.35f + strikes * 0.75f + if (inspect) 0.9f else 0.3f)
            else 6f
        return CgiPlan(
            title = title.trim(),
            description = raw,
            strikes = strikes,
            camera = camera,
            timeOfDay = timeOfDay,
            sparks = sparks,
            inspect = inspect,
            durationSec = duration.coerceIn(3f, 15f),
            scene = detection.scene,
            weather = weather,
            variant = detection.variant,
            matched = detection.matched
        )
    }

    // ---------- timeline ----------

    fun tailSec(plan: CgiPlan): Float = if (plan.inspect) 1.05f else 0.4f

    fun strikeSpan(plan: CgiPlan): Float =
        max(0.8f, plan.durationSec - INTRO_SEC - tailSec(plan))

    fun strikePeriod(plan: CgiPlan): Float =
        strikeSpan(plan) / max(1, plan.strikes)

    /** Exact hammer-on-iron contact instants, one per strike. */
    fun contactTimes(plan: CgiPlan): List<Float> =
        (0 until plan.strikes).map {
            INTRO_SEC + strikePeriod(plan) * (it + CONTACT_PHASE)
        }

    const val CONTACT_PHASE = 0.62f

    fun inspectStart(plan: CgiPlan): Float = INTRO_SEC + strikeSpan(plan)

    // ---------- baked blacksmith time-warp (قفزة الواقعية) ----------
    // Contact instants inside the baked Blender final (frames
    // 15/39/63/87/111 at 24fps), seconds from its start.
    val BAKED_CONTACTS = listOf(14f, 38f, 62f, 86f, 110f).map { it / 24f }
    const val BAKED_DURATION_SEC = 5f

    /**
     * Map plan time onto baked-original time so every plan contact
     * lands exactly on a baked contact (sound/sparks stay synced for
     * any strike count). Fewer strikes use the first baked cycles
     * then the inspection tail; more strikes reuse cycles 1-4.
     * Pure logic, JVM-tested.
     */
    fun bakedTimeSec(plan: CgiPlan, timeSec: Float): Float {
        val contacts = contactTimes(plan)
        if (contacts.isEmpty()) return 0f
        val t = timeSec.coerceIn(0f, plan.durationSec)
        val first = contacts.first()
        val last = contacts.last()
        if (t < first) {
            val k = if (first <= 0f) 1f else (t / first).coerceIn(0f, 1f)
            return BAKED_CONTACTS[0] * k
        }
        if (t >= last) {
            val tail = max(0.1f, plan.durationSec - last)
            val k = ((t - last) / tail).coerceIn(0f, 1f)
            return if (plan.inspect) {
                BAKED_CONTACTS[4] + (BAKED_DURATION_SEC - BAKED_CONTACTS[4]) * k
            } else {
                val from = BAKED_CONTACTS[(plan.strikes - 1).coerceIn(0, 4)]
                from + min(0.32f, BAKED_DURATION_SEC - from) * k
            }
        }
        var i = 0
        while (i < contacts.size - 2 && t >= contacts[i + 1]) i++
        val span = max(0.01f, contacts[i + 1] - contacts[i])
        val k = ((t - contacts[i]) / span).coerceIn(0f, 1f)
        val cycle = i % 4
        return BAKED_CONTACTS[cycle] +
            (BAKED_CONTACTS[cycle + 1] - BAKED_CONTACTS[cycle]) * k
    }

    // ---------- pose: whole-body strike chain ----------

    data class Pose(
        val hip: CgiVec, val chest: CgiVec, val head: CgiVec,
        val shoulderR: CgiVec, val elbowR: CgiVec, val gripR: CgiVec,
        val shoulderL: CgiVec, val elbowL: CgiVec, val gripL: CgiVec,
        val kneeR: CgiVec, val footR: CgiVec,
        val kneeL: CgiVec, val footL: CgiVec,
        val hammerHead: CgiVec, val hammerGrip: CgiVec,
        val contactPoint: CgiVec,
        val inContact: Boolean,
        val strikeIndex: Int,
        val strikesDone: Int,
        val ironFlat: Float,
        val ironHeat: Float,
        val tongsTurn: Float,
        val inspectLift: Float,
        val lean: Float,
        val effort: Float
    )

    /** Iron top surface point the hammer must touch on strike [i]. */
    fun contactPoint(plan: CgiPlan, i: Int): CgiVec =
        CgiVec(0.16f + 0.09f * (i % 3), 1.10f, 0.25f)

    private fun easeOut(t: Float): Float = 1f - (1f - t) * (1f - t)
    private fun easeIn(t: Float): Float = t * t
    private fun smooth(t: Float): Float {
        val c = t.coerceIn(0f, 1f); return c * c * (3f - 2f * c)
    }

    /** Two-bone IK in the XY plane; elbow bends down/back. */
    fun elbowFor(shoulder: CgiVec, grip: CgiVec, upper: Float, fore: Float): CgiVec {
        val dx = grip.x - shoulder.x
        val dy = grip.y - shoulder.y
        var dist = sqrt(dx * dx + dy * dy)
        dist = dist.coerceIn(0.08f, upper + fore - 0.015f)
        val a = (upper * upper - fore * fore + dist * dist) / (2f * dist)
        val h = sqrt(max(0f, upper * upper - a * a))
        val ux = dx / max(0.001f, sqrt(dx * dx + dy * dy))
        val uy = dy / max(0.001f, sqrt(dx * dx + dy * dy))
        // perpendicular pointing down-back for a natural elbow
        return CgiVec(
            shoulder.x + ux * a + uy * h * 0.9f,
            shoulder.y + uy * a - ux * h * 0.9f - 0.04f,
            (shoulder.z + grip.z) / 2f + 0.05f
        )
    }

    fun poseAt(plan: CgiPlan, timeSec: Float): Pose {
        val t = timeSec.coerceIn(0f, plan.durationSec)
        val contacts = contactTimes(plan)
        val strikesDone = contacts.count { it <= t }
        val period = strikePeriod(plan)
        val spanEnd = inspectStart(plan)

        var strikeIndex = min(plan.strikes - 1,
            max(0, ((t - INTRO_SEC) / period).toInt()))
        var hammerHead: CgiVec
        var inContact = false
        var effort = 0.25f
        var raiseAmt = 0.4f
        var inspectLift = 0f

        if (t < INTRO_SEC) {
            // settle in: hammer rises from rest to first wind-up
            val p = smooth(t / INTRO_SEC)
            val contact = contactPoint(plan, 0)
            val raised = contact + CgiVec(-0.52f, 0.82f, 0f)
            val rest = CgiVec(-0.10f, 1.28f, 0.25f)
            hammerHead = rest.lerp(raised, p)
            raiseAmt = 0.3f + 0.7f * p
            effort = 0.25f + 0.45f * p
            strikeIndex = 0
        } else if (t >= spanEnd) {
            // inspection (or calm tail): hammer lowers, iron lifts
            val p = smooth((t - spanEnd) / max(0.2f, tailSec(plan)))
            val contact = contactPoint(plan, plan.strikes - 1)
            val rebound = contact + CgiVec(-0.34f, 0.42f, 0f)
            val rest = CgiVec(-0.08f, 1.22f, 0.25f)
            hammerHead = rebound.lerp(rest, p)
            inspectLift = if (plan.inspect) p else 0f
            raiseAmt = 0.45f * (1f - p)
            effort = 0.35f * (1f - p) + 0.1f
            strikeIndex = plan.strikes - 1
        } else {
            val local = (t - INTRO_SEC) / period
            strikeIndex = min(plan.strikes - 1, local.toInt())
            val p = (local - strikeIndex).coerceIn(0f, 1f)
            val contact = contactPoint(plan, strikeIndex)
            val raised = contact + CgiVec(-0.52f, 0.82f, 0f)
            val rebound = contact + CgiVec(-0.34f, 0.42f, 0f)
            when {
                p < 0.45f -> {
                    // wind-up: hips coil, hammer climbs. Start exactly
                    // where the previous phase ended (intro raised /
                    // previous rebound) so the pose never jumps.
                    // heavier: slow coil, brief dwell at the top
                    val rawQ = (p / 0.45f).coerceIn(0f, 1f)
                    val q = easeOut(rawQ * rawQ * (3f - 2f * rawQ))
                    val start = if (strikeIndex == 0) raised
                        else contactPoint(plan, strikeIndex - 1) +
                            CgiVec(-0.34f, 0.42f, 0f)
                    hammerHead = start.lerp(raised, q)
                    raiseAmt = 0.45f + 0.55f * q
                    effort = 0.4f + 0.6f * q
                }
                p < CONTACT_PHASE -> {
                    // strike: whole chain uncoils, accelerating down
                    val q = easeIn((p - 0.45f) / (CONTACT_PHASE - 0.45f))
                    hammerHead = raised.lerp(contact, q)
                    raiseAmt = 1f - q
                    effort = 1f
                }
                p < 0.70f -> {
                    // contact hold: head pressed on the iron, exact point
                    hammerHead = contact + CgiVec(0f, -0.008f, 0f)
                    inContact = true
                    raiseAmt = 0f
                    effort = 0.9f
                }
                else -> {
                    // rebound with a small overshoot, wrist snaps back
                    val q = easeOut((p - 0.70f) / 0.30f)
                    // heavier rebound: overshoot then settle
                    val over = sin(q * PI.toFloat()) * 0.075f -
                        sin(q * 2f * PI.toFloat()) * 0.018f * (1f - q)
                    hammerHead = contact.lerp(rebound, q) +
                        CgiVec(-over * 0.4f, over, 0f)
                    raiseAmt = 0.45f * q
                    effort = 0.9f - 0.5f * q
                }
            }
        }

        val contact = contactPoint(plan, strikeIndex)
        // firm grip: handle end stays a fixed length from the head
        val gripOffset = CgiVec(-0.50f, -0.20f + 0.34f * raiseAmt, 0.02f)
        val gripLen = gripOffset.length()
        val hammerGrip = hammerHead + gripOffset * (0.56f / max(0.01f, gripLen))

        // body chain: hip bob + torso lean follow the strike
        // impact settle: body dips and recovers after each contact
        val lastContact = contacts.lastOrNull { it <= t }
        val settle = if (lastContact == null) 0f else {
            val age = t - lastContact
            if (age > 0.45f) 0f
            else -0.028f * sin(age * 22f) * exp(-age * 9f).toFloat()
        }
        val bob = -0.035f * effort + 0.02f * raiseAmt + settle
        val lean = -0.10f + 0.30f * (1f - raiseAmt) * effort +
            0.06f * inspectLift
        val hip = CgiVec(-0.62f + 0.05f * (1f - raiseAmt), 0.98f + bob, 0.02f)
        val chest = hip + CgiVec(sin(lean) * 0.56f, cos(lean) * 0.56f, 0f)
        val head = chest + CgiVec(0.10f + 0.05f * inspectLift, 0.34f, 0f)
        val shoulderR = chest + CgiVec(0.04f, -0.04f, 0.14f)
        val shoulderL = chest + CgiVec(0.02f, -0.04f, -0.14f)
        val elbowR = elbowFor(shoulderR, hammerGrip, 0.34f, 0.36f)
        // tongs hand: grips the tongs, turns the iron between strikes
        val turnBase = strikesDone * 0.6f
        val tongsGrip = CgiVec(-0.18f, 1.04f + 0.30f * inspectLift, 0.10f)
        val elbowL = elbowFor(shoulderL, tongsGrip, 0.34f, 0.36f)
        val footR = CgiVec(-0.34f, 0.03f, 0.30f)
        val footL = CgiVec(-0.88f, 0.03f, -0.14f)
        val kneeR = CgiVec(-0.48f + 0.04f * effort, 0.52f, 0.24f)
        val kneeL = CgiVec(-0.78f, 0.52f, -0.08f)

        val flatProgress = if (plan.strikes == 0) 0f else {
            val partial = if (inContact) 0.6f else 0f
            min(1f, (strikesDone + partial) / plan.strikes.toFloat())
        }
        val heat = (1f - 0.55f * (t / max(0.1f, plan.durationSec)))
            .coerceIn(0.35f, 1f)
        return Pose(
            hip = hip, chest = chest, head = head,
            shoulderR = shoulderR, elbowR = elbowR, gripR = hammerGrip,
            shoulderL = shoulderL, elbowL = elbowL, gripL = tongsGrip,
            kneeR = kneeR, footR = footR, kneeL = kneeL, footL = footL,
            hammerHead = hammerHead, hammerGrip = hammerGrip,
            contactPoint = contact,
            inContact = inContact,
            strikeIndex = strikeIndex,
            strikesDone = strikesDone,
            ironFlat = flatProgress,
            ironHeat = heat,
            tongsTurn = turnBase,
            inspectLift = inspectLift,
            lean = lean,
            effort = effort
        )
    }

    /** Deterministic camera micro-shake after hammer contact:
     *  zero before contact, decaying oscillation after it. */
    fun cameraShakeAt(plan: CgiPlan, timeSec: Float): Float {
        val last = contactTimes(plan).lastOrNull { it <= timeSec }
            ?: return 0f
        val age = timeSec - last
        if (age > 0.4f) return 0f
        return 0.012f * sin(age * 55f) * exp(-age * 11f).toFloat()
    }

    // ---------- sparks: ballistic, only from contact ----------

    data class Spark(val pos: CgiVec, val vel: CgiVec, val life: Float)

    fun sparksAt(
        plan: CgiPlan, timeSec: Float, particleScale: Float = 1f
    ): List<Spark> {
        val contacts = contactTimes(plan)
        val idx = contacts.indexOfLast { it <= timeSec }
        if (idx < 0) return emptyList()
        val dt = timeSec - contacts[idx]
        if (dt > 0.6f) return emptyList()
        val origin = contactPoint(plan, idx)
        val rnd = Random(1000L + idx * 977L)
        val count = max(1,
            kotlin.math.round(plan.sparks.count * particleScale).toInt())
        val out = ArrayList<Spark>(count)
        for (i in 0 until count) {
            val ang = rnd.nextFloat() * 2f * PI.toFloat()
            val speed = 0.7f + rnd.nextFloat() * 1.9f
            val vx = cos(ang) * speed * 0.75f
            val vz = sin(ang) * speed * 0.55f
            val vy = 0.8f + rnd.nextFloat() * 1.8f
            var x = origin.x + vx * dt
            var z = origin.z + vz * dt
            var y = origin.y + vy * dt - 4.4f * dt * dt
            var vyNow = vy - 8.8f * dt
            // bounce once off anvil top / floor
            val floorY = if (x in -0.1f..0.75f && z in -0.05f..0.55f) 1.04f else 0.03f
            if (y < floorY && vyNow < 0f) {
                y = floorY + (floorY - y) * 0.45f
                vyNow = -vyNow * 0.45f
            }
            val life = (1f - dt / 0.6f).coerceIn(0f, 1f)
            out.add(Spark(CgiVec(x, max(0.02f, y), z), CgiVec(vx, vyNow, vz), life))
        }
        return out
    }

    // ---------- code-made sound, synced to contacts ----------

    fun synthPcm(plan: CgiPlan, sampleRate: Int = 44100): ShortArray =
        if (plan.scene == CgiScene.FORGE) synthForgePcm(plan, sampleRate)
        else CgiScenes.synthPcm(plan, sampleRate)

    private fun synthForgePcm(plan: CgiPlan, sampleRate: Int): ShortArray {
        val n = max(1, (plan.durationSec * sampleRate).toInt())
        val mix = FloatArray(n)
        val rnd = Random(4242L)
        // fire bed: filtered noise, breathing with the bellows
        var lp = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / sampleRate
            val bellows = 0.55f + 0.45f * sin(2f * PI.toFloat() * 0.45f * t)
            val white = rnd.nextFloat() * 2f - 1f
            lp += 0.06f * (white - lp)
            val crackle = if (rnd.nextFloat() > 0.9993f) (rnd.nextFloat() - 0.5f) * 0.5f else 0f
            mix[i] += (lp * 0.30f * bellows + crackle) *
                min(1f, t / 0.25f) * min(1f, (plan.durationSec - t) / 0.3f + 0.2f)
        }
        // hammer clang exactly on each contact instant
        for (ct in contactTimes(plan)) {
            val start = (ct * sampleRate).toInt()
            val dur = (0.55f * sampleRate).toInt()
            val partials = floatArrayOf(1244f, 1866f, 2637f, 3520f, 4978f)
            val gains = floatArrayOf(0.55f, 0.38f, 0.30f, 0.20f, 0.12f)
            for (k in 0 until dur) {
                val idx = start + k
                if (idx >= n) break
                val tt = k.toFloat() / sampleRate
                var s = 0f
                for (p in partials.indices) {
                    s += gains[p] * sin(2f * PI.toFloat() * partials[p] * tt) *
                        exp(-tt * (9f + p * 5f)).toFloat()
                }
                if (k < sampleRate / 50) {
                    s += (rnd.nextFloat() * 2f - 1f) * 0.35f *
                        exp(-tt * 160f).toFloat()
                }
                mix[idx] += s * 0.85f
            }
        }
        // soft steam hiss while inspecting
        if (plan.inspect) {
            val start = (inspectStart(plan) * sampleRate).toInt()
            var hp = 0f
            for (i in start until n) {
                val white = rnd.nextFloat() * 2f - 1f
                hp += 0.35f * (white - hp)
                val env = min(1f, (i - start).toFloat() / (0.2f * sampleRate)) *
                    min(1f, (n - i).toFloat() / (0.4f * sampleRate))
                mix[i] += (white - hp) * 0.05f * env
            }
        }
        var peak = 0.001f
        for (v in mix) peak = max(peak, kotlin.math.abs(v))
        val gain = 0.92f / peak
        return ShortArray(n) {
            (mix[it] * gain * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    // ---------- draft persistence (no secrets, plain fields) ----------

    fun serialize(plan: CgiPlan): String {
        fun enc(s: String): String =
            Base64.getUrlEncoder().withoutPadding()
                .encodeToString(s.toByteArray(Charsets.UTF_8))
        return listOf(
            enc(plan.title), enc(plan.description),
            plan.strikes.toString(), plan.camera.name, plan.timeOfDay.name,
            plan.sparks.name, if (plan.inspect) "1" else "0",
            plan.durationSec.toString(),
            plan.scene.name, plan.weather.name, enc(plan.variant),
            if (plan.matched) "1" else "0"
        ).joinToString("|")
    }

    fun deserialize(raw: String?): CgiPlan? {
        if (raw.isNullOrBlank()) return null
        return try {
            val p = raw.split("|")
            if (p.size < 8) return null
            fun dec(s: String): String =
                String(Base64.getUrlDecoder().decode(s), Charsets.UTF_8)
            // v1.9 drafts have 8 fields (forge only); v2.0 appends
            // scene/weather/variant/matched. Old drafts keep working.
            CgiPlan(
                title = dec(p[0]),
                description = dec(p[1]),
                strikes = p[2].toInt().coerceIn(1, 12),
                camera = CgiCamera.valueOf(p[3]),
                timeOfDay = CgiTimeOfDay.valueOf(p[4]),
                sparks = CgiSparks.valueOf(p[5]),
                inspect = p[6] == "1",
                durationSec = p[7].toFloat().coerceIn(3f, 15f),
                scene = if (p.size > 8)
                    runCatching { CgiScene.valueOf(p[8]) }
                        .getOrDefault(CgiScene.FORGE)
                else CgiScene.FORGE,
                weather = if (p.size > 9)
                    runCatching { CgiWeather.valueOf(p[9]) }
                        .getOrDefault(CgiWeather.CLEAR)
                else CgiWeather.CLEAR,
                variant = if (p.size > 10) dec(p[10]) else "",
                matched = if (p.size > 11) p[11] == "1" else true
            )
        } catch (_: Exception) {
            null
        }
    }
}
