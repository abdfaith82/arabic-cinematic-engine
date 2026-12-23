package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CharacterStudioTest {

    @Test fun waveRaisesRightArmAndKeepsHead() {
        val pose = poseAt(listOf(ActionSeg(ActionKind.WAVE, 3f)), 1.5f)
        assertTrue(pose.shR < -100f)
        assertTrue(abs(pose.head) < 10f)
    }

    @Test fun walkLegsOppositePhase() {
        val pose = poseAt(listOf(ActionSeg(ActionKind.WALK, 4f)), 0.4f, speed = 0.8f)
        assertTrue(pose.hipL * pose.hipR <= 0.01f)
        assertTrue(pose.kneeL >= 0f && pose.kneeR >= 0f)
    }

    @Test fun halfBodyHasNoLegMotion() {
        val pose = poseAt(listOf(ActionSeg(ActionKind.WALK, 4f)), 0.4f, halfBody = true)
        assertEquals(0f, pose.hipL, 0.001f)
        assertEquals(0f, pose.hipR, 0.001f)
    }

    @Test fun rotateOnlyForCat() {
        val cat = poseAt(listOf(ActionSeg(ActionKind.ROTATE, 3f)), 1.5f, isCat = true)
        val other = poseAt(listOf(ActionSeg(ActionKind.ROTATE, 3f)), 1.5f, isCat = false)
        assertTrue(cat.rotateView >= 0)
        assertEquals(-1, other.rotateView)
    }

    @Test fun fkKeepsSegmentLengths() {
        val def = builtinCat()
        val pose = poseAt(listOf(ActionSeg(ActionKind.DANCE, 4f)), 1.2f)
        val cur = fkJoints(def, pose)
        fun len(a: Joint, b: Joint, map: Map<Joint, Pt>) = map[a]!!.dist(map[b]!!)
        val before = len(Joint.SHOULDER_R, Joint.ELBOW_R, def.joints)
        val after = len(Joint.SHOULDER_R, Joint.ELBOW_R, cur)
        assertEquals(before, after, 0.01f)
        val legBefore = len(Joint.HIP_L, Joint.KNEE_L, def.joints)
        val legAfter = len(Joint.HIP_L, Joint.KNEE_L, cur)
        assertEquals(legBefore, legAfter, 0.01f)
    }

    @Test fun characterCodecRoundTrip() {
        val def = CharacterDef("c1", "شخصيتي الحلوة", CharKind.DESIGNED,
            design = DesignSpec(DesignType.RABBIT, 123, 456, 1, 0, 2, 3, 1),
            joints = defaultJoints(), halfBody = true)
        val back = StudioCodec.decodeCharacter(StudioCodec.encodeCharacter(def))
        assertNotNull(back)
        assertEquals(def.name, back!!.name)
        assertEquals(DesignType.RABBIT, back.design.type)
        assertTrue(back.halfBody)
        assertEquals(def.joint(Joint.NECK).x, back.joint(Joint.NECK).x, 0.001f)
    }

    @Test fun placeCodecRoundTrip() {
        val place = PlaceDef("p1", "متجري", PlaceKind.SHOP, DayTime.NIGHT,
            111, 222, setOf("رفوف", "لافتة"))
        val back = StudioCodec.decodePlace(StudioCodec.encodePlace(place))
        assertNotNull(back)
        assertEquals(place.name, back!!.name)
        assertEquals(DayTime.NIGHT, back.dayTime)
        assertEquals(place.elements, back.elements)
    }

    @Test fun projectCodecRoundTripMultiActor() {
        val scene = SceneDef("s1", "مشهد", "place-nature", 9f, listOf(
            ActorScene("builtin-cat", 0.3f, dialogue = "مرحباً بالعالم",
                actions = listOf(ActionSeg(ActionKind.WAVE, 3f))),
            ActorScene("tpl-rabbit", 0.7f, dialogue = "أهلاً وسهلاً", flip = true,
                expression = Expression.HAPPY, voicePitch = 1.3f)
        ), weather = WeatherKind.RAIN, props = listOf(PropKind.TREE))
        val project = StoryProject("pr1", "مسلسلي", ProjectKind.SERIES,
            episodes = listOf(EpisodeDef("e1", "الحلقة 1", listOf(scene))),
            openingTitle = "البداية", logoText = "شعاري")
        val back = StudioCodec.decodeProject(StudioCodec.encodeProject(project))
        assertNotNull(back)
        assertEquals("مسلسلي", back!!.name)
        assertEquals(2, back.episodes[0].scenes[0].actors.size)
        assertEquals("أهلاً وسهلاً", back.episodes[0].scenes[0].actors[1].dialogue)
        assertEquals(WeatherKind.RAIN, back.episodes[0].scenes[0].weather)
        assertTrue(back.totalDuration(back.episodes[0]) > 9f)
    }

    @Test fun templatesHaveScenesAndDialogue() {
        val templates = storyTemplates()
        assertTrue(templates.size >= 4)
        templates.forEach { tpl ->
            assertTrue(tpl.episodes.isNotEmpty())
            assertTrue(tpl.episodes[0].scenes.isNotEmpty())
            assertTrue(tpl.episodes[0].scenes[0].actors.isNotEmpty())
        }
    }

    @Test fun newActionsProducePoses() {
        for (kind in listOf(ActionKind.LAUGH, ActionKind.THINK, ActionKind.POINT,
            ActionKind.CARRY, ActionKind.SIT)) {
            val pose = poseAt(listOf(ActionSeg(kind, 3f)), 1.5f)
            assertTrue("$kind should move something",
                abs(pose.shL) + abs(pose.shR) + abs(pose.hipL) + abs(pose.head) > 1f)
        }
    }
}
