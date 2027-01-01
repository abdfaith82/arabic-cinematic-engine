package com.abd.cinematicengine

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * «🎥 جناح CGI — مشاهد بالوصف» (v2.0): the original scene library
 * behind the wing. Eight fixed, hand-built scenes (the v1.9 forge
 * plus sea, mountain valley, city, forest, desert, sky and castle),
 * each with a fixed character, real motion, camera/time/weather and
 * code-made synced sound. Description-first with an explicit local
 * rule parser — honestly not an LLM and not free generation: a
 * description that matches nothing says so inside the wing, names
 * the closest library scene it picked, and offers every scene.
 *
 * This file is pure logic (no Android imports) so scene detection,
 * variants, weather, event timing and sound are JVM-unit-testable.
 * [CgiScenesPainter] draws the new scenes on the same software 3D
 * rasterizer family as the forge ([CgiPainter]).
 */

enum class CgiScene(val ar: String, val emoji: String, val exampleAr: String) {
    FORGE("الحدّاد والورشة", "🔨",
        "حدّاد يضرب الحديد خمس ضربات والشرر يتطاير ثم يفحصه"),
    SEA("البحر والسفينة", "⛵",
        "سفينة تبحر في البحر والموج يتحرك عند الغروب"),
    MOUNTAIN("الجبل والوادي والنهر", "🏔️",
        "نهر يجري في وادٍ بين الجبال ومتنزّه يمشي على الضفة نهاراً"),
    CITY("المدينة والشارع", "🏙️",
        "سيارة تمشي في شارع المدينة ليلاً ورجل يعبر على الرصيف"),
    FOREST("الغابة والحيوان", "🌲",
        "غزال يمشي بين شجر الغابة نهاراً"),
    DESERT("الصحراء والقافلة", "🐪",
        "قافلة جمال تمشي في الصحراء عند الغروب"),
    SKY("السماء والحمامة", "🕊️",
        "حمامة تطير في السماء بين الغيوم نهاراً"),
    CASTLE("القلعة والبوابة", "🏰",
        "بوابة قلعة تاريخية تفتح وحارس يمشي أمامها عند الغروب")
}

enum class CgiWeather(val ar: String) {
    CLEAR("صافٍ"), RAIN("مطر"), SNOW("ثلج"), WIND("رياح"), FOG("ضباب")
}

object CgiScenes {

    /** Arabic normalisation for matching: diacritics/tatweel out,
     *  hamza/ya/ta-marbuta folded, so «سفينة» and «سفينه» both hit. */
    fun normalize(s: String): String {
        val out = StringBuilder()
        for (c in s) {
            when {
                c in 'ً'..'ٟ' || c == 'ٰ' || c == 'ـ' -> Unit
                c == 'إ' || c == 'أ' || c == 'آ' -> out.append('ا')
                c == 'ة' -> out.append('ه')
                c == 'ى' -> out.append('ي')
                c == 'ؤ' -> out.append('و')
                c == 'ئ' -> out.append('ي')
                else -> out.append(c)
            }
        }
        return out.toString()
    }

    // Weighted keyword table (normalised spellings). Strong scene
    // words score 3, supporting words 2, weak hints 1 — a weak hint
    // alone names the closest scene but is not claimed as a match.
    private val keywords: Map<CgiScene, List<Pair<String, Int>>> = mapOf(
        CgiScene.FORGE to listOf(
            "حداد" to 3, "ورشه" to 3, "سندان" to 3, "مطرقه" to 3,
            "يضرب الحديد" to 3, "يطرق الحديد" to 3, "فرن" to 2,
            "شرر" to 2, "شرار" to 2, "ملقط" to 2, "حديد" to 1
        ),
        CgiScene.SEA to listOf(
            "بحر" to 3, "سفينه" to 3, "قارب" to 3, "موج" to 3,
            "امواج" to 3, "يبحر" to 3, "تبحر" to 3, "شراع" to 2,
            "ميناء" to 2, "شاطي" to 2, "صياد" to 2, "ماء" to 1,
            "مياه" to 1
        ),
        CgiScene.MOUNTAIN to listOf(
            "جبل" to 3, "جبال" to 3, "وادي" to 3, "نهر" to 3,
            "شلال" to 3, "قمه" to 2, "قمم" to 2, "ضفه" to 2,
            "متنزه" to 1, "واد" to 2
        ),
        CgiScene.CITY to listOf(
            "مدينه" to 3, "شارع" to 3, "سياره" to 3, "رصيف" to 2,
            "مباني" to 2, "عماره" to 2, "عمارات" to 2, "ماشي" to 2,
            "يعبر" to 2, "مشاه" to 2, "سوق" to 1, "حي" to 1
        ),
        CgiScene.FOREST to listOf(
            "غابه" to 3, "شجر" to 3, "اشجار" to 3, "شجره" to 3,
            "غزال" to 3, "ثعلب" to 3, "ذيب" to 3, "ذئب" to 3,
            "ارنب" to 3, "حصان" to 2, "حيوان" to 2, "طبيعه" to 1
        ),
        CgiScene.DESERT to listOf(
            "صحراء" to 3, "جمل" to 3, "جمال" to 3, "قافله" to 3,
            "كثبان" to 3, "رمال" to 2, "واحه" to 2, "بدوي" to 2,
            "رمل" to 2
        ),
        CgiScene.SKY to listOf(
            "سماء" to 3, "طائره" to 3, "طياره" to 3, "حمامه" to 3,
            "يطير" to 3, "تطير" to 3, "غيوم" to 2, "سحاب" to 2,
            "جناح" to 2, "عصفور" to 2, "فضاء" to 1, "قمر" to 1,
            "نجوم" to 1
        ),
        CgiScene.CASTLE to listOf(
            "قلعه" to 3, "بوابه" to 3, "حصن" to 3, "تاريخي" to 2,
            "برج" to 2, "حارس" to 2, "فارس" to 2, "سور" to 2,
            "ملك" to 1
        )
    )

    data class Detection(
        val scene: CgiScene,
        val matched: Boolean,
        val variant: String,
        val score: Int
    )

    fun detect(description: String): Detection {
        val d = normalize(description)
        var best = CgiScene.FORGE
        var bestScore = 0
        for ((scene, words) in keywords) {
            var score = 0
            for ((word, weight) in words) {
                if (d.contains(normalize(word))) score += weight
            }
            if (score > bestScore) {
                bestScore = score
                best = scene
            }
        }
        // A strong word (3) or two supporting hints (2+2 / 2+1)
        // count as a real match; a lone weak hint only names the
        // closest scene and is reported as no match.
        val matched = bestScore >= 3
        val variant = variantFor(best, d)
        return Detection(best, matched, variant, bestScore)
    }

    fun variantFor(scene: CgiScene, normalized: String): String {
        val d = normalized
        return when (scene) {
            CgiScene.SEA ->
                if (d.contains("قارب") || d.contains("صياد")) "boat" else "ship"
            CgiScene.MOUNTAIN ->
                if (d.contains("شلال")) "waterfall" else "river"
            CgiScene.CITY ->
                if (!d.contains("سياره") &&
                    (d.contains("ماشي") || d.contains("يعبر") ||
                        d.contains("مشاه") || d.contains("يمشي"))
                ) "walker" else "car"
            CgiScene.FOREST -> when {
                d.contains("ثعلب") -> "fox"
                d.contains("حصان") -> "horse"
                d.contains("ذيب") || d.contains("ذئب") -> "wolf"
                d.contains("ارنب") -> "rabbit"
                else -> "deer"
            }
            CgiScene.DESERT ->
                if (d.contains("قافله") || d.contains("جمال")) "caravan"
                else "camel"
            CgiScene.SKY ->
                if (d.contains("طائره") || d.contains("طياره")) "plane"
                else "dove"
            CgiScene.CASTLE ->
                if (d.contains("فارس")) "knight" else "guard"
            CgiScene.FORGE -> ""
        }
    }

    fun weatherFor(description: String): CgiWeather {
        val d = normalize(description)
        return when {
            d.contains("مطر") || d.contains("ممطر") -> CgiWeather.RAIN
            d.contains("ثلج") -> CgiWeather.SNOW
            d.contains("ضباب") -> CgiWeather.FOG
            d.contains("رياح") || d.contains("عاصفه") ||
                d.contains("هواء قوي") -> CgiWeather.WIND
            else -> CgiWeather.CLEAR
        }
    }

    /** Elements the wing honestly names in «شو فهمت من وصفك». */
    fun elementsAr(plan: CgiPlan): String = when (plan.scene) {
        CgiScene.FORGE ->
            "ورشة حجر وخشب، فرن نار وجمر، سندان، وحدّاد ثابت " +
                "بيضرب الحديد ${plan.strikes} " +
                (if (plan.strikes == 1) "ضربة" else "ضربات") +
                " بشرر ${plan.sparks.ar}" +
                (if (plan.inspect) " وفحص أخير للحديد" else "")
        CgiScene.SEA ->
            if (plan.variant == "boat")
                "قارب صيّاد بيجدّف، موج بيتحرّك وبيهزّ القارب، ونوارس"
            else
                "سفينة شراعية ببحّار ثابت، موج بيتحرّك وبيهزّ السفينة، ونوارس"
        CgiScene.MOUNTAIN ->
            if (plan.variant == "waterfall")
                "جبال بقمم ثلجية، شلّال بينزل على النهر، ومتنزّه بيمشي على الضفة"
            else
                "جبال بقمم ثلجية، نهر بيجري بالوادي، شجر صنوبر، ومتنزّه بيمشي على الضفة"
        CgiScene.CITY ->
            if (plan.variant == "walker")
                "ماشي ثابت بيعبر الشارع، مباني وشبابيك مضوية، فوانيس وإشارة مرور"
            else
                "سيارة بتمشي بالشارع وعجلاتها بتدور، مباني، فوانيس، وماشي على الرصيف"
        CgiScene.FOREST -> when (plan.variant) {
            "fox" -> "ثعلب ثابت بيمشي بين شجر الغابة وعشب وزهور"
            "horse" -> "حصان ثابت بيمشي بين شجر الغابة وعشب وزهور"
            "wolf" -> "ذئب ثابت بيمشي بين شجر الغابة وعشب وزهور"
            "rabbit" -> "أرنب ثابت بينطّ بين شجر الغابة وعشب وزهور"
            else -> "غزال ثابت بيمشي بين شجر الغابة وعشب وزهور"
        }
        CgiScene.DESERT ->
            if (plan.variant == "caravan")
                "قافلة ثلاث جمال ثابتة بتمشي بالرمل مع دليل، كثبان وواحة نخيل"
            else
                "جمل ثابت بيمشي بالرمل مع دليله، كثبان وواحة نخيل"
        CgiScene.SKY ->
            if (plan.variant == "plane")
                "طائرة ثابتة بتطير بين الغيوم ومروحة بتدور"
            else
                "حمامة ثابتة بتطير وبترفرف بين الغيوم مع سرب صغير"
        CgiScene.CASTLE ->
            if (plan.variant == "knight")
                "قلعة حجر بأبراج ورايات، بوابة بتفتح، وفارس ثابت بدرع ورمح"
            else
                "قلعة حجر بأبراج ورايات، بوابة بتفتح، وحارس ثابت بيمشي قدامها"
    }

    fun soundAr(plan: CgiPlan): String = when (plan.scene) {
        CgiScene.FORGE -> "طرق ومنفاخ ونار مولّد بالكود ومتزامن مع الضربات"
        CgiScene.SEA -> "موج ونوارس مولّد بالكود ومتزامن مع هزّة السفينة"
        CgiScene.MOUNTAIN -> "خرير نهر وزقزقة عصافير مولّد بالكود"
        CgiScene.CITY ->
            if (plan.variant == "walker") "خطوات وشارع مولّد بالكود ومتزامن مع المشي"
            else "محرك سيارة وزمّور مولّد بالكود ومتزامن مع مرورها"
        CgiScene.FOREST -> "عصافير وحفيف شجر مولّد بالكود"
        CgiScene.DESERT -> "رياح وأجراس جمال مولّد بالكود ومتزامن مع الخطوات"
        CgiScene.SKY ->
            if (plan.variant == "plane") "محرك طائرة ورياح مولّد بالكود"
            else "هديل حمامة ورياح مولّد بالكود ومتزامن مع الرفرفة"
        CgiScene.CASTLE -> "جرس قلعة وصريف بوابة مولّد بالكود ومتزامن مع فتحها"
    }

    // ---------- synced event timing (painter + sound share it) ----------

    /** Instants the scene's signature sound fires; the painter's
     *  motion uses the same periods, so sound and picture sync. */
    fun eventTimes(plan: CgiPlan): List<Float> {
        val dur = plan.durationSec
        return when (plan.scene) {
            CgiScene.FORGE -> CgiWing.contactTimes(plan)
            CgiScene.SEA -> listOf(1.2f, 3.4f, 5.2f).filter { it < dur - 0.2f }
            CgiScene.MOUNTAIN -> listOf(0.8f, 2.6f, 4.4f).filter { it < dur - 0.2f }
            CgiScene.CITY ->
                if (plan.variant == "walker")
                    generateSequence(0.45f) { it + 0.45f }
                        .takeWhile { it < dur - 0.1f }.toList()
                else listOf(dur * 0.45f)
            CgiScene.FOREST -> listOf(0.7f, 2.4f, 4.1f).filter { it < dur - 0.2f }
            CgiScene.DESERT ->
                generateSequence(0.55f) { it + 0.55f }
                    .takeWhile { it < dur - 0.1f }.toList()
            CgiScene.SKY ->
                if (plan.variant == "plane") listOf(dur * 0.5f)
                else listOf(1.0f, 3.0f, 4.8f).filter { it < dur - 0.2f }
            CgiScene.CASTLE -> listOf(0.6f, 2.2f, 3.8f).filter { it < dur - 0.2f }
        }
    }

    // ---------- code-made sound per scene ----------

    fun synthPcm(plan: CgiPlan, sampleRate: Int = 44100): ShortArray {
        val n = max(1, (plan.durationSec * sampleRate).toInt())
        val mix = FloatArray(n)
        val rnd = Random(777L + plan.scene.ordinal * 131L)
        fun env(t: Float): Float =
            min(1f, t / 0.25f) * min(1f, (plan.durationSec - t) / 0.35f + 0.15f)

        // Ambient bed per scene: filtered noise with its own rhythm.
        var lp = 0f
        var lp2 = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / sampleRate
            val white = rnd.nextFloat() * 2f - 1f
            lp += 0.05f * (white - lp)
            lp2 += 0.012f * (white - lp2)
            val bed = when (plan.scene) {
                CgiScene.SEA -> {
                    // wave swell on the same 1.6s period as the bob
                    val swell = 0.55f + 0.45f *
                        sin(2f * PI.toFloat() * t / 1.6f - 1.2f)
                    lp * 0.42f * swell + lp2 * 0.25f
                }
                CgiScene.MOUNTAIN -> lp * 0.30f + (white - lp) * 0.045f
                CgiScene.CITY -> {
                    val pass = if (plan.variant == "walker") 0.35f
                    else {
                        val p = t / plan.durationSec
                        0.35f + 0.85f * exp(-((p - 0.5f) * (p - 0.5f)) / 0.03f)
                            .toFloat()
                    }
                    lp2 * 0.55f * pass +
                        0.05f * pass * sin(2f * PI.toFloat() * 82f * t) +
                        0.03f * pass * sin(2f * PI.toFloat() * 164f * t)
                }
                CgiScene.FOREST ->
                    lp2 * 0.35f * (0.7f + 0.3f * sin(2f * PI.toFloat() * 0.3f * t)) +
                        lp * 0.06f
                CgiScene.DESERT ->
                    lp2 * 0.6f * (0.65f + 0.35f * sin(2f * PI.toFloat() * 0.22f * t + 1f))
                CgiScene.SKY -> {
                    val base = lp2 * 0.55f *
                        (0.7f + 0.3f * sin(2f * PI.toFloat() * 0.4f * t))
                    if (plan.variant == "plane")
                        base + 0.07f * sin(2f * PI.toFloat() * 96f * t) +
                            0.045f * sin(2f * PI.toFloat() * 192f * t) +
                            (white - lp) * 0.05f
                    else base
                }
                CgiScene.CASTLE ->
                    lp2 * 0.45f * (0.7f + 0.3f * sin(2f * PI.toFloat() * 0.18f * t))
                CgiScene.FORGE -> 0f
            }
            var s = bed
            // Weather layer, same weather the painter draws.
            s += when (plan.weather) {
                CgiWeather.RAIN -> (white - lp) * 0.14f
                CgiWeather.WIND -> lp2 * 0.5f *
                    (0.5f + 0.5f * sin(2f * PI.toFloat() * 0.5f * t + 2f))
                CgiWeather.SNOW -> lp2 * 0.12f
                CgiWeather.FOG -> lp2 * 0.18f
                CgiWeather.CLEAR -> 0f
            }
            mix[i] += s * env(t)
        }

        fun addTone(
            startSec: Float, durSec: Float,
            freqAt: (Float) -> Float, gain: Float, decay: Float
        ) {
            val start = (startSec * sampleRate).toInt()
            val count = (durSec * sampleRate).toInt()
            var phase = 0f
            for (k in 0 until count) {
                val idx = start + k
                if (idx >= n) break
                val tt = k.toFloat() / sampleRate
                phase += 2f * PI.toFloat() * freqAt(tt) / sampleRate
                mix[idx] += gain * sin(phase) * exp(-tt * decay).toFloat() *
                    min(1f, tt / 0.012f)
            }
        }

        fun addBell(startSec: Float, base: Float, gain: Float) {
            val partials = floatArrayOf(1f, 2.02f, 2.74f, 3.76f)
            val gains = floatArrayOf(1f, 0.55f, 0.35f, 0.18f)
            for (p in partials.indices) {
                addTone(startSec, 1.4f, { base * partials[p] },
                    gain * gains[p], 2.2f + p * 1.4f)
            }
        }

        fun addThump(startSec: Float, gain: Float) {
            addTone(startSec, 0.16f, { 95f - 45f * it }, gain, 16f)
            val start = (startSec * sampleRate).toInt()
            for (k in 0 until sampleRate / 40) {
                val idx = start + k
                if (idx >= n) break
                val tt = k.toFloat() / sampleRate
                mix[idx] += (rnd.nextFloat() * 2f - 1f) * gain * 0.5f *
                    exp(-tt * 90f).toFloat()
            }
        }

        // Signature events, exactly on eventTimes(plan).
        for (et in eventTimes(plan)) {
            when (plan.scene) {
                CgiScene.SEA -> {
                    // gull cry: two falling chirps
                    addTone(et, 0.28f, { 2100f - 2600f * it }, 0.16f, 3f)
                    addTone(et + 0.32f, 0.24f, { 1950f - 2400f * it }, 0.13f, 3f)
                }
                CgiScene.MOUNTAIN, CgiScene.FOREST -> {
                    // bird chirps
                    addTone(et, 0.14f, { 3200f + 1800f * it }, 0.13f, 4f)
                    addTone(et + 0.18f, 0.12f, { 3800f - 1500f * it }, 0.11f, 4f)
                    addTone(et + 0.34f, 0.16f, { 3000f + 2200f * it }, 0.10f, 4f)
                }
                CgiScene.CITY ->
                    if (plan.variant == "walker") addThump(et, 0.30f)
                    else {
                        // horn: two close tones
                        addTone(et, 0.45f, { 392f }, 0.22f, 1.2f)
                        addTone(et, 0.45f, { 494f }, 0.18f, 1.2f)
                    }
                CgiScene.DESERT -> {
                    // camel bell on each step
                    addBell(et, 1560f, 0.14f)
                    addThump(et, 0.10f)
                }
                CgiScene.SKY ->
                    if (plan.variant == "plane") {
                        // whoosh peak as it passes the camera
                        val start = (et * sampleRate).toInt() - sampleRate / 2
                        var hp = 0f
                        for (k in 0 until sampleRate) {
                            val idx = start + k
                            if (idx !in 0 until n) continue
                            val white = rnd.nextFloat() * 2f - 1f
                            hp += 0.25f * (white - hp)
                            val swell = sin(PI.toFloat() * k / sampleRate)
                            mix[idx] += (white - hp) * 0.16f * swell
                        }
                    } else {
                        // dove coo: soft low pulses
                        addTone(et, 0.30f, { 520f + 60f * sin(2f * PI.toFloat() * 9f * it) }, 0.20f, 2.5f)
                        addTone(et + 0.38f, 0.34f, { 470f + 50f * sin(2f * PI.toFloat() * 8f * it) }, 0.17f, 2.5f)
                    }
                CgiScene.CASTLE -> addBell(et, 330f, 0.34f)
                CgiScene.FORGE -> Unit
            }
        }
        // Gate creak while the castle doors open (0.5s..2.6s).
        if (plan.scene == CgiScene.CASTLE) {
            addTone(0.5f, 2.1f,
                { 140f + 90f * sin(2f * PI.toFloat() * 1.7f * it) + 60f * it },
                0.05f, 0.35f)
        }
        // Oar splashes for the fishing boat, on the bob period.
        if (plan.scene == CgiScene.SEA && plan.variant == "boat") {
            var t = 0.8f
            while (t < plan.durationSec - 0.2f) {
                addThump(t, 0.16f)
                t += 1.6f
            }
        }

        var peak = 0.001f
        for (v in mix) peak = max(peak, kotlin.math.abs(v))
        val gain = 0.92f / peak
        return ShortArray(n) {
            (mix[it] * gain * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        }
    }
}
