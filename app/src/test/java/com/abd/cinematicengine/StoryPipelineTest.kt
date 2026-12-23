package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class StoryPipelineTest {

    private val goodJson = """
        إليك القصة:
        ```json
        {"title":"القط والباب","opening":"القط والباب","ending":"النهاية",
         "credits":"عبد","characters":["القط الحداد","لولو"],
         "scenes":[
          {"title":"الورشة","place":"ورشة حدادة","durationSec":8,"camera":"MOVE",
           "weather":"NONE","caption":"باب جديد","effects":["شرر"],
           "lines":[{"speaker":"القط الحداد","text":"اليوم رح نصنع باباً قوياً!",
                     "action":"WAVE","expression":"HAPPY","voicePitch":0.9},
                    {"speaker":"لولو","text":"وأنا بساعدك يا صديقي!",
                     "action":"DANCE","expression":"HAPPY","voicePitch":1.3}]},
          {"title":"النهاية","place":"حديقة","durationSec":99,"camera":"WRONG",
           "lines":[{"speaker":"لولو","text":"نجحنا!","action":"JUMP",
                     "expression":"HAPPY","voicePitch":9}]}]}
        ```
    """.trimIndent()

    @Test fun parsesModelJsonWithChatterAndClamps() {
        val d = StoryJson.parseDraft(goodJson, "test")
        assertNotNull(d)
        assertEquals("القط والباب", d!!.title)
        assertEquals(2, d.scenes.size)
        assertEquals(20f, d.scenes[1].durationSec, 0.01f) // clamped
        assertEquals("WIDE", d.scenes[1].camera)           // invalid repaired
        assertEquals("TALK", d.scenes[1].lines[0].action)  // invalid repaired
        assertEquals(1.6f, d.scenes[1].lines[0].voicePitch, 0.01f)
    }

    @Test fun repairsTruncatedJson() {
        val truncated = goodJson.substringBefore("```\n").dropLast(30)
        val d = StoryJson.parseDraft(truncated, "test")
        // either repaired into a usable draft or honestly null, never crash
        if (d != null) assertTrue(d.scenes.isNotEmpty())
    }

    @Test fun rejectsGarbage() {
        assertNull(StoryJson.parseDraft("ما في قصة هون", "test"))
        assertNull(StoryJson.parseDraft("{\"title\":\"x\",\"scenes\":[]}", "test"))
    }

    @Test fun draftJsonRoundTrip() {
        val d = TemplateStory.generate("قط يتعلم الحدادة", "أطفال", "أطفال", "شامي", 60)
        val back = StoryJson.parseDraft(MiniJson.draftToJson(d), "roundtrip")
        assertNotNull(back)
        assertEquals(d.title, back!!.title)
        assertEquals(d.scenes.size, back.scenes.size)
        assertEquals(d.characters.toSet(), back.characters.toSet())
    }

    @Test fun templateStoryIsStructuredAndLabelled() {
        val d = TemplateStory.generate("إعلان حدادة أبواب", "إعلان", "زبائن", "شامي", 30)
        assertEquals(4, d.scenes.size)
        assertTrue(d.engineLabel.contains("مو ذكاء"))
        assertTrue(d.scenes.all { it.lines.size == 2 })
        assertEquals("ورشة حدادة", d.scenes[0].place)
    }

    @Test fun draftToProjectAssignsCharactersAndPlaces() {
        val d = TemplateStory.generate("مغامرة بالبحر", "قصة", "عائلة", "شامي", 60)
        val project = draftToProject(
            d, mapOf(d.characters[0] to "builtin-cat", d.characters[1] to "tpl-rabbit"),
            builtinPlaces(), listOf(builtinCat()))
        val scenes = project.episodes[0].scenes
        assertEquals(4, scenes.size)
        assertTrue(scenes.all { it.actors.size == 2 })
        assertEquals("place-sea", scenes[0].placeId)
        assertTrue(scenes[0].actors[0].dialogue.isNotBlank())
    }

    @Test fun poseMappingKeepsLowConfidenceManualJoint() {
        val prev = defaultJoints()
        val points = mapOf(
            11 to Triple(0.35f, 0.42f, 0.95f), 12 to Triple(0.65f, 0.42f, 0.95f),
            13 to Triple(0.28f, 0.55f, 0.9f), 15 to Triple(0.25f, 0.68f, 0.2f),
            23 to Triple(0.44f, 0.66f, 0.9f), 24 to Triple(0.56f, 0.66f, 0.9f),
            27 to Triple(0.43f, 0.95f, 0.9f), 28 to Triple(0.57f, 0.95f, 0.9f))
        val r = PoseMapping.map(points, prev)
        assertEquals(0.35f, r.joints[Joint.SHOULDER_L]!!.x, 0.001f)
        // wrist confidence 0.2 < 0.45: manual value preserved
        assertEquals(prev[Joint.WRIST_L]!!.x, r.joints[Joint.WRIST_L]!!.x, 0.001f)
        assertEquals(0.5f, r.joints[Joint.NECK]!!.x, 0.001f)
        assertTrue(!r.halfBody)
        assertTrue(r.meanConfidence > 0.7f)
    }

    @Test fun poseMappingDetectsHalfBody() {
        val points = mapOf(
            11 to Triple(0.35f, 0.30f, 0.95f), 12 to Triple(0.65f, 0.30f, 0.95f),
            23 to Triple(0.44f, 0.85f, 0.8f), 24 to Triple(0.56f, 0.85f, 0.8f),
            27 to Triple(0.43f, 0.99f, 0.1f), 28 to Triple(0.57f, 0.99f, 0.1f))
        assertTrue(PoseMapping.map(points, defaultJoints()).halfBody)
    }

    @Test fun lipEnvelopeFollowsAudioAndGatesSilence() {
        val pcm = FloatArray(44100) { i ->
            if (i < 22050) (sin(i * 0.3) * 0.8).toFloat() else 0f
        }
        val env = LipSync.envelope(pcm)
        assertTrue(env.isNotEmpty())
        assertTrue(LipSync.ampAt(env, 0.0, 0.2) > 0.3f)
        assertEquals(0f, LipSync.ampAt(env, 0.0, 0.9), 0.001f)
        assertEquals(0f, LipSync.ampAt(env, 5.0, 4.9), 0.001f)
    }

    @Test fun parallaxForegroundMovesMoreThanBackground() {
        val drift = Parallax25.cameraDrift(10f, 10f)
        assertEquals(1f, drift, 0.001f)
        val bg = abs(Parallax25.backgroundOffsetPx(drift, 720))
        val fg = abs(Parallax25.layerOffsetPx(drift, 2, 720))
        assertTrue(fg > bg * 2)
        assertTrue(Parallax25.shadowAlpha(0f) > Parallax25.shadowAlpha(-0.02f))
    }
}
