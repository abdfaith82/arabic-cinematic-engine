package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v1.9 «🎥 جناح CGI — الحدّاد»: Arabic rule parser, whole-body
 * strike chain with exact hammer-on-iron contact, no pose jumps,
 * ballistic sparks only from contact, code-made synced sound,
 * blank title, draft round-trip and the back stack.
 */
class CgiWingTest {

    @Test fun parsesExampleDescription() {
        val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
        assertEquals(5, plan.strikes)
        assertEquals(CgiSparks.STRONG, plan.sparks)
        assertTrue(plan.inspect)
        assertEquals("", plan.title)
        assertTrue(plan.understoodAr().contains("شو فهمت من وصفك"))
    }

    @Test fun parsesVariantsDigitsAndWords() {
        val a = CgiWing.parse("حداد يضرب الحديد ٧ ضربات ليلاً بكاميرا قريبة وشرر خفيف بلا فحص في ٨ ثوانٍ")
        assertEquals(7, a.strikes)
        assertEquals(CgiTimeOfDay.NIGHT, a.timeOfDay)
        assertEquals(CgiCamera.CLOSE, a.camera)
        assertEquals(CgiSparks.LIGHT, a.sparks)
        assertFalse(a.inspect)
        assertEquals(8f, a.durationSec, 0.01f)
        val b = CgiWing.parse("ثلاث ضربات نهاراً وكاميرا واسعة")
        assertEquals(3, b.strikes)
        assertEquals(CgiTimeOfDay.DAY, b.timeOfDay)
        assertEquals(CgiCamera.WIDE, b.camera)
        val c = CgiWing.parse("الكاميرا تقترب عند الغروب")
        assertEquals(CgiCamera.DOLLY, c.camera)
        assertEquals(CgiTimeOfDay.SUNSET, c.timeOfDay)
    }

    @Test fun hammerContactsIronOnEveryStrike() {
        val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
        val contacts = CgiWing.contactTimes(plan)
        assertEquals(plan.strikes, contacts.size)
        contacts.forEachIndexed { i, ct ->
            val pose = CgiWing.poseAt(plan, ct + 0.02f)
            assertTrue("strike $i in contact", pose.inContact)
            val d = (pose.hammerHead - CgiWing.contactPoint(plan, i)).length()
            assertTrue("strike $i head on iron, d=$d", d < 0.03f)
            assertEquals(i + 1, pose.strikesDone)
        }
    }

    @Test fun poseHasNoJumpsAndGripStaysFirm() {
        val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
        var prev = CgiWing.poseAt(plan, 0f)
        var t = 1f / 240f
        while (t <= plan.durationSec) {
            val pose = CgiWing.poseAt(plan, t)
            val jump = (pose.hammerHead - prev.hammerHead).length()
            assertTrue("jump at $t: $jump", jump < 0.09f)
            val gripLen = (pose.hammerHead - pose.hammerGrip).length()
            assertEquals(0.56f, gripLen, 0.02f)
            prev = pose
            t += 1f / 240f
        }
    }

    @Test fun ironFlattensAndCoolsAndInspectLifts() {
        val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
        val early = CgiWing.poseAt(plan, 0.2f)
        val late = CgiWing.poseAt(plan, plan.durationSec - 0.05f)
        assertTrue(late.ironFlat > early.ironFlat)
        assertTrue(late.ironHeat < early.ironHeat)
        assertTrue(late.inspectLift > 0.8f)
    }

    @Test fun sparksOnlyFromContactAndBounceAboveFloor() {
        val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
        val first = CgiWing.contactTimes(plan).first()
        assertTrue(CgiWing.sparksAt(plan, first - 0.05f).isEmpty())
        val sparks = CgiWing.sparksAt(plan, first + 0.12f)
        assertEquals(plan.sparks.count, sparks.size)
        assertTrue(sparks.all { it.pos.y >= 0.02f })
        assertTrue(CgiWing.sparksAt(plan, first + 0.8f).isEmpty() ||
            CgiWing.contactTimes(plan).any { abs(it - (first + 0.8f)) < 0.6f })
    }

    @Test fun soundIsAudibleAndPeaksAtContact() {
        val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
        val sr = 44100
        val pcm = CgiWing.synthPcm(plan, sr)
        assertEquals((plan.durationSec * sr).toInt(), pcm.size)
        val peak = pcm.maxOf { abs(it.toInt()) }
        assertTrue("peak $peak", peak > 12000)
        val first = CgiWing.contactTimes(plan).first()
        fun windowPeak(from: Float, to: Float): Int {
            val a = (from * sr).toInt().coerceIn(0, pcm.size - 1)
            val b = (to * sr).toInt().coerceIn(a + 1, pcm.size)
            return (a until b).maxOf { abs(pcm[it].toInt()) }
        }
        assertTrue(windowPeak(first, first + 0.15f) >
            windowPeak(0.05f, maxOf(0.1f, first - 0.25f)))
    }

    @Test fun draftRoundTripKeepsBlankTitle() {
        val plan = CgiWing.parse(CgiWing.EXAMPLE_AR)
        val restored = CgiWing.deserialize(CgiWing.serialize(plan))
        assertNotNull(restored)
        assertEquals(plan, restored)
        assertEquals("", restored!!.title)
    }

    @Test fun honestLimitIsStated() {
        assertTrue(CgiWing.HONEST_AR.contains("مش فوتوغرافي"))
        assertTrue(CgiWing.HONEST_AR.contains("Blender"))
    }

    @Test fun bakedScenesAreLabelledAndProceduralVariantsHonest() {
        for (scene in CgiScene.values()) {
            val plan = CgiWing.parse(scene.exampleAr)
            assertTrue(scene.name, CgiWing.bakedSourceAr(plan) != null)
            assertTrue(plan.understoodAr().contains("مصدر المشهد"))
        }
        val boat = CgiPlan(scene = CgiScene.SEA, variant = "boat")
        assertEquals(null, CgiWing.bakedSourceAr(boat))
        assertTrue(CgiWing.sourceAr(boat).contains("إجرائي"))
        val plane = CgiPlan(scene = CgiScene.SKY, variant = "plane")
        assertEquals(null, CgiWing.bakedSourceAr(plane))
        val fox = CgiPlan(scene = CgiScene.FOREST, variant = "fox")
        assertEquals(null, CgiWing.bakedSourceAr(fox))
    }
}
