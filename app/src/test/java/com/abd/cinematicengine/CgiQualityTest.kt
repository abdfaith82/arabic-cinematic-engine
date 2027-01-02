package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v2.1 realism round: explicit quality modes, export estimate
 * grounded in a measured preview frame, deterministic grain and
 * texture placement, heavier impact timing, and every scene in
 * the library still parsing exactly as before.
 */
class CgiQualityTest {

    @Test fun twoExplicitQualityModes() {
        assertEquals(3, CgiQuality.values().size)
        assertEquals("معاينة سريعة", CgiQuality.FAST.ar)
        assertEquals(720, CgiQuality.FAST.exportW)
        assertEquals(1280, CgiQuality.FAST.exportH)
        assertEquals("جودة عالية", CgiQuality.HIGH.ar)
        assertEquals(1080, CgiQuality.HIGH.exportW)
        assertEquals(1920, CgiQuality.HIGH.exportH)
        // high is genuinely denser, not just a bigger canvas
        assertTrue(CgiQuality.HIGH.textureDensity >
            CgiQuality.FAST.textureDensity)
        assertTrue(CgiQuality.HIGH.particleScale >
            CgiQuality.FAST.particleScale)
        assertTrue(CgiQuality.HIGH.shadowLayers >
            CgiQuality.FAST.shadowLayers)
        assertTrue(CgiQuality.HIGH.scaledCount(10) >
            CgiQuality.FAST.scaledCount(10))
        assertTrue(CgiQuality.HIGH.scaledParticles(72) > 72)
        assertEquals(10, CgiQuality.FAST.scaledCount(10))
    }

    @Test fun estimateScalesWithMeasuredFrameAndQuality() {
        val fast = CgiQualityModel.estimate(6f, CgiQuality.FAST, 9f)
        val high = CgiQualityModel.estimate(6f, CgiQuality.HIGH, 9f)
        assertEquals(144, fast.frames)
        assertEquals(144, high.frames)
        assertTrue("high slower", high.seconds > fast.seconds * 2f)
        assertTrue(high.msPerFrame > fast.msPerFrame)
        assertTrue(fast.lowSeconds < fast.seconds)
        assertTrue(fast.highSeconds > fast.seconds)
        // a slower measured phone frame raises the estimate
        val slowPhone = CgiQualityModel.estimate(6f, CgiQuality.HIGH, 18f)
        assertTrue(slowPhone.seconds > high.seconds)
        // longer film, more frames, more time
        val longer = CgiQualityModel.estimate(12f, CgiQuality.FAST, 9f)
        assertEquals(288, longer.frames)
        assertTrue(longer.seconds > fast.seconds)
        // estimate label is Arabic and names the basis
        val label = high.labelAr(CgiQuality.HIGH, measured = true)
        assertTrue(label.contains("جودة عالية"))
        assertTrue(label.contains("1080×1920"))
        assertTrue(label.contains("قياس إطار معاينة فعلي"))
        assertTrue(CgiQualityModel.estimate(6f, CgiQuality.FAST)
            .labelAr(CgiQuality.FAST, measured = false)
            .contains("تقدير أولي"))
    }

    @Test fun grainAndTextureHashAreDeterministic() {
        for (frame in listOf(0, 1, 57, 144)) {
            for (i in 0 until 40) {
                val a = CgiQualityModel.grainValue(frame, i, i * 3)
                val b = CgiQualityModel.grainValue(frame, i, i * 3)
                assertEquals(a, b)
                assertTrue(a in 0..255)
            }
        }
        // grain changes between frames (film-like, not a fixed overlay)
        val same = (0 until 40).count {
            CgiQualityModel.grainValue(10, it, it) ==
                CgiQualityModel.grainValue(11, it, it)
        }
        assertTrue("grain varies per frame", same < 20)
        for (seed in -50..200) {
            val v = CgiQualityModel.hash01(seed)
            assertTrue(v in 0f..1f)
            assertEquals(v, CgiQualityModel.hash01(seed), 0f)
        }
    }

    @Test fun cameraShakeOnlyAfterContactAndDecays() {
        val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
        val first = CgiWing.contactTimes(plan).first()
        assertEquals(0f, CgiWing.cameraShakeAt(plan, first - 0.05f), 0f)
        var peak = 0f
        var t = first
        while (t < first + 0.4f) {
            peak = maxOf(peak, abs(CgiWing.cameraShakeAt(plan, t)))
            t += 0.005f
        }
        assertTrue("shake present $peak", peak > 0.004f)
        assertTrue("shake small $peak", peak < 0.03f)
        assertEquals(0f, CgiWing.cameraShakeAt(plan, first + 0.45f), 0.001f)
    }

    @Test fun sparksScaleWithQualityParticles() {
        val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
        val at = CgiWing.contactTimes(plan).first() + 0.12f
        assertEquals(plan.sparks.count, CgiWing.sparksAt(plan, at).size)
        val high = CgiWing.sparksAt(
            plan, at, CgiQuality.HIGH.particleScale)
        assertTrue(high.size > plan.sparks.count)
        assertTrue(high.all { it.pos.y >= 0.02f })
    }

    @Test fun everySceneStillParsesAndSounds() {
        for (scene in CgiScene.values()) {
            val plan = CgiWing.parse(scene.exampleAr)
            assertEquals(scene.exampleAr, scene, plan.scene)
            assertTrue(plan.matched)
            assertEquals("", plan.title)
            assertTrue(plan.understoodAr().contains("شو فهمت من وصفك"))
            val pcm = CgiWing.synthPcm(plan, 22050)
            assertTrue(pcm.isNotEmpty())
            assertTrue(pcm.maxOf { abs(it.toInt()) } > 4000)
            // both quality estimates exist for every scene
            for (q in CgiQuality.values()) {
                val est = CgiQualityModel.estimate(plan.durationSec, q, 9f)
                assertTrue(est.frames > 0 && est.seconds > 0f)
            }
        }
    }

    @Test fun honestLimitNamesCloserNotEqual() {
        assertTrue(CgiWing.HONEST_AR.contains("مش مساوٍ"))
        assertTrue(CgiWing.HONEST_AR.contains("مش فوتوغرافي"))
        assertTrue(CgiWing.HONEST_AR.contains("2.2"))
        assertTrue(CgiWing.HONEST_AR.contains("طبقات مخبوزة"))
        assertEquals("جودة قصوى", CgiQuality.MAX.ar)
        assertEquals(1440, CgiQuality.MAX.exportW)
        assertEquals(2560, CgiQuality.MAX.exportH)
    }

    @Test fun bakedWarpLandsEveryContactOnBakedContact() {
        for (strikes in listOf(1, 3, 5, 8, 12)) {
            val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
                .copy(strikes = strikes, durationSec = 8f)
            val contacts = CgiWing.contactTimes(plan)
            contacts.forEachIndexed { i, c ->
                val baked = CgiWing.bakedTimeSec(plan, c)
                val expected = when {
                    i == contacts.size - 1 && plan.inspect ->
                        CgiWing.BAKED_CONTACTS[4]
                    i < 4 -> CgiWing.BAKED_CONTACTS[i]
                    else -> CgiWing.BAKED_CONTACTS[i % 4]
                }
                // last contact maps to its own baked cycle start
                if (i < contacts.size - 1 || strikes <= 5) {
                    assertEquals("strikes=$strikes i=$i",
                        expected, baked, 0.02f)
                }
            }
            assertEquals(0f, CgiWing.bakedTimeSec(plan, 0f), 0.001f)
            val end = CgiWing.bakedTimeSec(plan, plan.durationSec)
            assertTrue(end in 4.4f..5.01f)
            // monotonic inside the strike span for the default five
            if (strikes == 5) {
                var prev = -1f
                var t = 0f
                while (t <= plan.durationSec) {
                    val b = CgiWing.bakedTimeSec(plan, t)
                    assertTrue("monotonic t=$t", b >= prev - 0.001f)
                    prev = b; t += 0.1f
                }
            }
        }
    }
}
