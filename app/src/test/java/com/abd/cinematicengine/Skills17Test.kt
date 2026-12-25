package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class Skills17Test {

    /** موسيقى مصنعة: كيك وباس على الضربة وقبعة خفيفة على النصف. */
    private fun synthBeatPcm(
        bpm: Double = 120.0,
        phase: Double = 0.25,
        durationSec: Double = 8.0,
        sampleRate: Int = 44100
    ): FloatArray {
        val n = (durationSec * sampleRate).toInt()
        val y = FloatArray(n)
        val beat = 60.0 / bpm
        var b = phase
        while (b < durationSec) {
            val start = (b * sampleRate).toInt()
            // kick: sine يهبط تردده ويخفت
            val kickLen = (0.22 * sampleRate).toInt()
            var phaseAcc = 0.0
            for (i in 0 until kickLen) {
                val idx = start + i
                if (idx >= n) break
                val t = i.toDouble() / sampleRate
                val f = 130.0 * exp(-t * 18.0) + 45.0
                phaseAcc += 2.0 * PI * f / sampleRate
                y[idx] += (0.9 * sin(phaseAcc) * exp(-t * 14.0)).toFloat()
            }
            // bass على نفس الضربة
            val bassLen = (beat * sampleRate).toInt()
            for (i in 0 until bassLen) {
                val idx = start + i
                if (idx >= n) break
                val t = i.toDouble() / sampleRate
                val seg = (sin(2.0 * PI * 55.0 * t) + 0.35 * sin(2.0 * PI * 110.0 * t)) *
                    exp(-t * 3.2)
                y[idx] += (0.34 * seg).toFloat()
            }
            // قبعة خفيفة على نصف الضربة (عالية التردد، يجب ألا تسرق الطور)
            val hatStart = ((b + beat / 2.0) * sampleRate).toInt()
            val hatLen = (0.05 * sampleRate).toInt()
            for (i in 0 until hatLen) {
                val idx = hatStart + i
                if (idx >= n) break
                val t = i.toDouble() / sampleRate
                y[idx] += (0.16 * sin(2.0 * PI * 8000.0 * t) * exp(-t * 90.0)).toFloat()
            }
            b += beat
        }
        return y
    }

    @Test
    fun detects120BpmPhaseQuarter() {
        val grid = BeatDetector.detect(synthBeatPcm(bpm = 120.0, phase = 0.25))
        assertNotNull(grid)
        grid!!
        assertEquals(120.0, grid.bpm, 1.5)
        assertEquals(0.25, grid.phase, 0.03)
        assertTrue(grid.confidence > 0.5)
        assertTrue(grid.residMaxMs < 30.0)
        assertTrue(grid.summaryArabic().contains("BPM"))
    }

    @Test
    fun silenceAndShortReturnNull() {
        assertNull(BeatDetector.detect(FloatArray(44100 * 4)))
        assertNull(BeatDetector.detect(synthBeatPcm(durationSec = 1.0)))
        assertNull(BeatDetector.detect(FloatArray(0)))
    }

    @Test
    fun beatGridHelpers() {
        val grid = BeatGrid(120.0, 0.25, 0.5, 2.0, 1.0, 0.9)
        assertEquals(listOf(0.25, 0.75, 1.25, 1.75), grid.beatsIn(2.0))
        assertEquals(0.75, grid.nearestBeat(0.9), 1e-9)
        assertEquals(0.25, grid.snap(0.1), 1e-9)
        assertTrue(grid.beatsIn(0.0).isEmpty())
    }

    @Test
    fun snapDurationsPutsCutsOnBeats() {
        val grid = BeatGrid(120.0, 0.25, 0.5, 0.0, 0.0, 1.0)
        val snapped = BeatSyncPlanner.snapDurations(
            listOf(2.1, 1.7, 3.3), grid, startAt = 0.25
        )
        assertEquals(3, snapped.size)
        var cursor = 0.25
        val cuts = snapped.map { cursor += it; cursor }
        val errors = BeatSyncPlanner.cutErrorsMs(cuts, grid)
        assertTrue(errors.all { abs(it) < 30.0 })
        assertTrue(snapped.all { it >= 1.2 })
    }

    @Test
    fun directorPackForDiwanAd() {
        val pack = DirectorEngine.build("إعلان عن تطبيق ديوان لمجالس الوكلاء", seconds = 18)
        assertTrue(pack.scenes.size >= 5)
        assertEquals(18.0, pack.scenes.sumOf { it.durationSec }, 0.6)
        assertTrue(pack.hook.isNotBlank())
        assertTrue(pack.whyShare.isNotBlank())
        assertTrue(pack.commentQuestion.isNotBlank())
        assertEquals(VisualStyleKind.PROMO_BEAT, pack.style)
        assertTrue(pack.commandArabic().contains(pack.style.label))
        assertEquals(pack.scenes.size, pack.script().lines().size)
        assertTrue(pack.characterSheet.contains("بلا شبه"))
        assertTrue(pack.summaryArabic().contains(pack.hook))
        assertTrue(pack.scenes.all { it.prompt.contains("يُرسم بالكود") })
    }

    @Test
    fun directorWarnsAndStripsGuaranteedProfitClaim() {
        val pack = DirectorEngine.build("إعلان عن تطبيق ربحه مضمون الربح وبلا عيوب ١٠٠٪")
        assertTrue(pack.warnings.any { it.contains("مضمون الربح") })
        assertTrue(pack.warnings.any { it.contains("بلا عيوب") })
        assertTrue(!pack.script().contains("مضمون الربح"))
        assertTrue(!pack.hook.contains("مضمون الربح"))
        val empty = DirectorEngine.build("")
        assertTrue(empty.warnings.isNotEmpty())
        assertTrue(empty.scenes.isNotEmpty())
    }

    @Test
    fun directorStyleOverrideAndGoalDetection() {
        val story = DirectorEngine.build("قصة عصفور صغير تعلّم يطير", seconds = 12)
        assertEquals("قصة", story.goal)
        assertEquals(VisualStyleKind.EDITORIAL_PAPER, story.style)
        assertEquals(12.0, story.scenes.sumOf { it.durationSec }, 0.6)
        val forced = DirectorEngine.build(
            "شرح شو هو الذكاء الاصطناعي", style = VisualStyleKind.GEOMETRIC
        )
        assertEquals(VisualStyleKind.GEOMETRIC, forced.style)
        assertTrue(forced.commandArabic().contains("رسم هندسي"))
    }

    @Test
    fun overlapGuardRejectsTooLongGlassSentence() {
        val long = "هذه جملة طويلة جداً ".repeat(10).trim()
        val problems = OverlapGuard.check(
            "عنوان قصير", listOf(long), VisualStyleKind.MOTION_GLASS, captions = false
        )
        assertTrue(problems.isNotEmpty())
        assertTrue(problems.any { it.contains("المشهد 1") })
    }

    @Test
    fun overlapGuardAcceptsSaneText() {
        val problems = OverlapGuard.check(
            "ديوان بمجلس واحد",
            listOf("وقف شوي!", "شوف بعينك", "هيدي النتيجة", "شو رأيك؟"),
            VisualStyleKind.MOTION_GLASS,
            captions = true
        )
        assertTrue(problems.isEmpty())
    }

    @Test
    fun overlapGuardFlagsLongTitleAndCaptionConflict() {
        val problems = OverlapGuard.check(
            "عنوان طويل جداً ".repeat(6).trim(),
            listOf("نص شاشة متوسط الطول بيقرب من سعة البطاقة الزجاجية هون"),
            VisualStyleKind.MOTION_GLASS,
            captions = true
        )
        assertTrue(problems.any { it.contains("العنوان") })
        assertTrue(problems.any { it.contains("الترجمة") })
    }

    @Test
    fun promoPlannerCutsOnGrid() {
        val grid = BeatGrid(120.0, 0.25, 0.5, 0.0, 0.0, 1.0)
        val cuts = PromoPlanner.cutTimes(grid, duration = 16.0, everyBeats = 4)
        assertEquals(0.0, cuts.first(), 1e-9)
        assertTrue(cuts.size >= 6)
        assertTrue(cuts.zipWithNext().all { (a, b) -> b > a })
        val errors = BeatSyncPlanner.cutErrorsMs(cuts.drop(1), grid)
        assertTrue(errors.all { abs(it) < 30.0 })
        assertTrue(PromoPlanner.cutTimes(grid, 0.0).isEmpty())
    }

    @Test
    fun fxCatalogComplete() {
        assertTrue(FxCatalog.items.size >= 12)
        assertEquals(FxCatalog.items.size, FxCatalog.items.map { it.name }.distinct().size)
        assertTrue(FxCatalog.items.any { it.name.contains("شرر") })
        assertTrue(FxCatalog.items.any { it.name.contains("وميض") })
        assertTrue(FxCatalog.items.all { it.desc.isNotBlank() })
    }
}
