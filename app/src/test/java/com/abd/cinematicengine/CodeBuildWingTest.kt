package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.8 code-build wing: model, example, guards, audio, motion maths. */
class CodeBuildWingTest {

    @Test fun exampleHasEightScenesOnTemplate() {
        val p = WingExample.ibnFirnas()
        assertEquals(8, p.scenes.size)
        assertEquals(52.0, p.totalSec, 0.001)
        assertEquals("الجناح بلا ذيل", p.title)
    }

    @Test fun exampleUsesSourcesWordingAndNoInventedQuote() {
        val p = WingExample.ibnFirnas()
        val all = p.scenes.joinToString(" ") { it.text } + " " + p.note
        assertTrue(all.contains("تروي المصادر"))
        assertTrue(all.contains("تروي الرواية"))
        assertFalse(all.contains("قال ابن فرناس"))
        assertFalse(all.contains("قال عباس"))
        assertTrue(p.note.contains("875"))
        assertTrue(p.note.contains("مختلفة بالتفاصيل"))
    }

    @Test fun exampleOneSentencePerSceneAndPassesGuards() {
        val p = WingExample.ibnFirnas()
        for (s in p.scenes) {
            assertTrue(s.text.isNotBlank())
            assertTrue(WingGuards.estimatedLines(s.text) <= 3)
        }
        assertEquals(emptyList<String>(), WingGuards.problems(p))
    }

    @Test fun identityIsOneFixedCharacterForAllScenes() {
        val p = WingExample.ibnFirnas()
        assertEquals(WingHair.TURBAN, p.character.hair)
        assertTrue(p.character.beard)
        // poses/expressions vary, identity fields do not exist per-scene
        assertTrue(p.scenes.map { it.pose }.toSet().size >= 4)
        assertTrue(p.scenes.map { it.expression }.toSet().size >= 4)
    }

    @Test fun allPlacesSkiesWeatherFxAvailableInArabic() {
        assertEquals(9, WingPlace.values().size)
        assertEquals(
            listOf("ورشة", "بيت", "سور", "برج", "قبة", "شارع/سوق", "جبل", "بحر", "شجرة"),
            WingPlace.values().map { it.label })
        assertEquals(listOf("نهار", "غروب", "ليل"), WingSky.values().map { it.label })
        assertEquals(listOf("صافي", "غيوم", "مطر", "ضباب"), WingWeather.values().map { it.label })
        assertTrue(WingFx.values().map { it.label }.containsAll(listOf("شرر", "نار", "دخان", "غبار")))
        assertTrue(WingPlace.values().all { it.paramLabel.isNotBlank() })
    }

    @Test fun codecRoundTripPreservesProject() {
        val p = WingExample.ibnFirnas()
        val back = WingCodec.decode(WingCodec.encode(p))!!
        assertEquals(p.title, back.title)
        assertEquals(p.character, back.character)
        assertEquals(p.sound, back.sound)
        assertEquals(p.note, back.note)
        assertEquals(p.scenes, back.scenes)
    }

    @Test fun codecRejectsBlankAndClampsParams() {
        assertEquals(null, WingCodec.decode(""))
        val raw = WingCodec.encode(WingExample.blank())
            .replace("|3|DAY|", "|99|DAY|")
        assertEquals(5, WingCodec.decode(raw)!!.scenes[0].placeParam)
    }

    @Test fun timelineSceneAtBoundaries() {
        val p = WingExample.ibnFirnas()
        assertEquals(0, p.sceneAt(0.0).first)
        assertEquals(1, p.sceneAt(6.0).first)
        assertEquals(7, p.sceneAt(51.9).first)
        assertEquals(7, p.sceneAt(999.0).first)
        assertTrue(p.sceneAt(3.0).second in 0.49..0.51)
    }

    @Test fun sceneOpsAddRemoveDuplicateMove() {
        var p = WingExample.blank()
        p = WingProjectOps.addScene(p, 0)
        assertEquals(2, p.scenes.size)
        p = WingProjectOps.duplicateScene(p, 0)
        assertEquals(3, p.scenes.size)
        val firstText = p.scenes[0].text
        p = WingProjectOps.moveScene(p, 0, 1)
        assertEquals(firstText, p.scenes[1].text)
        p = WingProjectOps.removeScene(p, 0)
        assertEquals(2, p.scenes.size)
        val single = WingExample.blank()
        assertEquals(1, WingProjectOps.removeScene(single, 0).scenes.size)
    }

    @Test fun overlapGuardRejectsLongFastText() {
        val long = WingProject(scenes = listOf(
            WingScene(text = "جملة طويلة جداً ".repeat(12), durationSec = 2.0)))
        val problems = WingGuards.problems(long)
        assertTrue(problems.any { it.contains("يتصادم") || it.contains("سريع") })
        val blank = WingProject(title = "", scenes = listOf(WingScene(text = "")))
        assertTrue(WingGuards.problems(blank).size >= 2)
    }

    @Test fun blackAndSilentGuards() {
        val black = IntArray(100) { 0xFF000000.toInt() }
        val bright = IntArray(100) { 0xFF87CEEB.toInt() }
        assertTrue(WingGuards.isBlackFrame(black))
        assertFalse(WingGuards.isBlackFrame(bright))
        assertTrue(WingGuards.isSilent(FloatArray(4410)))
        assertFalse(WingGuards.isSilent(FloatArray(4410) { 0.2f }))
    }

    @Test fun synthesisedAudioIsAudibleAndRightLength() {
        val p = WingProject(
            sound = WingSound.WORKSHOP,
            scenes = listOf(
                WingScene(durationSec = 3.0, fx = WingFx.SPARKS),
                WingScene(durationSec = 3.0, fx = WingFx.FIRE)
            )
        )
        val pcm = WingAudio.synth(p)
        assertEquals((6.0 * 44100).toInt(), pcm.size)
        assertFalse(WingGuards.isSilent(pcm))
        assertTrue(pcm.maxOf { kotlin.math.abs(it) } <= 0.93f)
    }

    @Test fun everySoundModeIsAudible() {
        for (sound in WingSound.values()) {
            val pcm = WingAudio.synth(WingProject(
                sound = sound, scenes = listOf(WingScene(durationSec = 2.0))))
            assertFalse("silent: $sound", WingGuards.isSilent(pcm))
        }
    }

    @Test fun cameraAndTransitionMaths() {
        assertEquals(1.0, WingMotion.camera(WingCamera.STATIC, 0.5).first, 0.001)
        assertTrue(WingMotion.camera(WingCamera.ZOOM_IN, 1.0).first >
            WingMotion.camera(WingCamera.ZOOM_IN, 0.0).first)
        assertTrue(WingMotion.camera(WingCamera.ZOOM_OUT, 1.0).first <
            WingMotion.camera(WingCamera.ZOOM_OUT, 0.0).first)
        assertTrue(WingMotion.camera(WingCamera.PAN, 1.0).second >
            WingMotion.camera(WingCamera.PAN, 0.0).second)
        assertEquals(1.0, WingMotion.transitionProgress(WingTransition.CUT, 0.0), 0.001)
        assertEquals(0.0, WingMotion.transitionProgress(WingTransition.FADE, 0.0), 0.001)
        assertEquals(1.0, WingMotion.transitionProgress(WingTransition.FADE, 2.0), 0.001)
    }

    @Test fun palettesCoverIdentityChoices() {
        assertEquals(WingCharacter.SKINS.size, WingCharacter.SKIN_LABELS.size)
        assertEquals(WingCharacter.HAIR_COLORS.size, WingCharacter.HAIR_LABELS.size)
        assertEquals(WingCharacter.SHIRTS.size, WingCharacter.SHIRT_LABELS.size)
        assertEquals(WingCharacter.PANTS.size, WingCharacter.PANTS_LABELS.size)
        assertTrue(WingHair.values().map { it.label }
            .containsAll(listOf("شعر قصير", "عمامة", "قبعة")))
    }
}
