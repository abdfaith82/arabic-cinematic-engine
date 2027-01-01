package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v2.0 «🎥 جناح CGI — مشاهد بالوصف»: every library scene is
 * detected from its example and from variants, camera/time/weather
 * parse per scene, an unmatched description is reported honestly
 * with the closest scene (never a silent forge fallback), each
 * scene's code-made sound is audible with synced events, drafts
 * round-trip and v1.9 drafts still load.
 */
class CgiScenesTest {

    @Test fun everyExampleDetectsItsScene() {
        for (scene in CgiScene.values()) {
            val plan = CgiWing.parse(scene.exampleAr)
            assertEquals(scene.exampleAr, scene, plan.scene)
            assertTrue(scene.exampleAr, plan.matched)
            assertEquals("", plan.title)
            assertTrue(plan.understoodAr().contains("شو فهمت من وصفك"))
            assertTrue(plan.understoodAr().contains(scene.ar))
        }
    }

    @Test fun detectsScenesAndVariants() {
        assertEquals(CgiScene.SEA,
            CgiWing.parse("قارب صياد في البحر مع موج عالٍ").scene)
        assertEquals("boat",
            CgiWing.parse("قارب صياد في البحر مع موج عالٍ").variant)
        assertEquals("ship",
            CgiWing.parse("سفينة شراعية تبحر في البحر").variant)
        assertEquals(CgiScene.MOUNTAIN,
            CgiWing.parse("شلال ينزل من الجبل إلى النهر").scene)
        assertEquals("waterfall",
            CgiWing.parse("شلال ينزل من الجبل إلى النهر").variant)
        assertEquals(CgiScene.CITY,
            CgiWing.parse("رجل ماشي يعبر الشارع في المدينة").scene)
        assertEquals("walker",
            CgiWing.parse("رجل ماشي يعبر الشارع في المدينة").variant)
        assertEquals("car",
            CgiWing.parse("سيارة سريعة في شارع المدينة").variant)
        assertEquals("fox",
            CgiWing.parse("ثعلب يمشي بين شجر الغابة").variant)
        assertEquals("horse",
            CgiWing.parse("حصان في الغابة بين الأشجار").variant)
        assertEquals("caravan",
            CgiWing.parse("قافلة جمال في الصحراء").variant)
        assertEquals("camel",
            CgiWing.parse("جمل واحد يمشي في الصحراء").variant)
        assertEquals("plane",
            CgiWing.parse("طائرة تطير في السماء").variant)
        assertEquals("dove",
            CgiWing.parse("حمامة تطير بين الغيوم في السماء").variant)
        assertEquals("knight",
            CgiWing.parse("فارس أمام بوابة القلعة التاريخية").variant)
        assertEquals(CgiScene.FORGE,
            CgiWing.parse("حدّاد في الورشة يضرب الحديد على السندان").scene)
    }

    @Test fun cameraTimeWeatherAndDurationPerScene() {
        val sea = CgiWing.parse(
            "سفينة في البحر ليلاً بكاميرا قريبة مع مطر في ٩ ثوانٍ")
        assertEquals(CgiTimeOfDay.NIGHT, sea.timeOfDay)
        assertEquals(CgiCamera.CLOSE, sea.camera)
        assertEquals(CgiWeather.RAIN, sea.weather)
        assertEquals(9f, sea.durationSec, 0.01f)
        val desert = CgiWing.parse("قافلة في الصحراء نهاراً وكاميرا واسعة ورياح")
        assertEquals(CgiTimeOfDay.DAY, desert.timeOfDay)
        assertEquals(CgiCamera.WIDE, desert.camera)
        assertEquals(CgiWeather.WIND, desert.weather)
        assertEquals(6f, desert.durationSec, 0.01f)
        val forest = CgiWing.parse("غزال في الغابة والكاميرا تقترب مع ضباب")
        assertEquals(CgiCamera.DOLLY, forest.camera)
        assertEquals(CgiWeather.FOG, forest.weather)
        assertEquals(CgiWeather.SNOW,
            CgiWing.parse("نهر في الوادي مع ثلج يتساقط").weather)
        assertEquals(CgiWeather.CLEAR,
            CgiWing.parse("حمامة في السماء").weather)
    }

    @Test fun unmatchedDescriptionIsHonestNotSilentForge() {
        val plan = CgiWing.parse("روبوت يرقص في مطبخ على سطح المريخ")
        assertFalse(plan.matched)
        val understood = plan.understoodAr()
        assertTrue(understood.contains("ما لقيت"))
        assertTrue(understood.contains("أقرب مشهد"))
        assertTrue(understood.contains(plan.scene.ar))
        assertTrue(understood.contains("مش توليد حر"))
        // a lone weak hint names the closest scene, still no match
        val weak = CgiWing.parse("ماء يجري بهدوء")
        assertFalse(weak.matched)
        assertEquals(CgiScene.SEA, weak.scene)
    }

    @Test fun honestLimitNamesLibraryNotFreeGeneration() {
        assertTrue(CgiWing.HONEST_AR.contains("مش فوتوغرافي"))
        assertTrue(CgiWing.HONEST_AR.contains("Blender"))
        assertTrue(CgiWing.HONEST_AR.contains("مش توليد حر"))
        assertTrue(CgiWing.HONEST_AR.contains("مكتبة أصلية"))
    }

    @Test fun everySceneSoundIsAudibleWithSyncedEvents() {
        val sr = 44100
        for (scene in CgiScene.values()) {
            val plan = CgiWing.parse(scene.exampleAr)
            val pcm = CgiWing.synthPcm(plan, sr)
            assertEquals(scene.ar, (plan.durationSec * sr).toInt(), pcm.size)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue("${scene.ar} peak $peak", peak > 12000)
            val events = CgiScenes.eventTimes(plan)
            assertTrue("${scene.ar} has events", events.isNotEmpty())
            assertTrue(events.all { it in 0f..plan.durationSec })
            // signature event window is clearly audible
            val et = events.first()
            val a = (et * sr).toInt().coerceIn(0, pcm.size - 1)
            val b = ((et + 0.3f) * sr).toInt().coerceIn(a + 1, pcm.size)
            val windowPeak = (a until b).maxOf { abs(pcm[it].toInt()) }
            assertTrue("${scene.ar} event peak $windowPeak", windowPeak > 6000)
        }
    }

    @Test fun sceneSoundsDifferFromEachOther() {
        val sea = CgiWing.synthPcm(CgiWing.parse(CgiScene.SEA.exampleAr), 22050)
        val city = CgiWing.synthPcm(CgiWing.parse(CgiScene.CITY.exampleAr), 22050)
        val castle = CgiWing.synthPcm(CgiWing.parse(CgiScene.CASTLE.exampleAr), 22050)
        assertNotEquals(sea.toList(), city.toList())
        assertNotEquals(sea.toList(), castle.toList())
    }

    @Test fun draftRoundTripKeepsSceneAndOldDraftLoads() {
        val plan = CgiWing.parse("قافلة جمال في الصحراء ليلاً مع رياح")
        val restored = CgiWing.deserialize(CgiWing.serialize(plan))
        assertNotNull(restored)
        assertEquals(plan, restored)
        // v1.9 draft: 8 fields, forge only
        val old = CgiWing.deserialize(
            "||5|DOLLY|SUNSET|STRONG|1|5.6")
        assertNotNull(old)
        assertEquals(CgiScene.FORGE, old!!.scene)
        assertEquals(CgiWeather.CLEAR, old.weather)
        assertTrue(old.matched)
    }

    @Test fun elementsAndSoundNamedPerScene() {
        for (scene in CgiScene.values()) {
            val plan = CgiWing.parse(scene.exampleAr)
            assertTrue(CgiScenes.elementsAr(plan).isNotBlank())
            assertTrue(CgiScenes.soundAr(plan).contains("مولّد بالكود"))
            assertTrue(plan.summaryAr().contains(scene.ar))
        }
    }
}
