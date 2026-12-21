package com.abd.cinematicengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {

    @Test
    fun parsesHistoryCommand() {
        val cfg = CommandParser.parse(
            "وثائقي تاريخي، العنوان: أول طائرة بالعالم، اللون ذهبي، الختم: طار الإنسان أخيراً، مع ترجمة"
        )
        assertEquals(TemplateKind.HISTORY, cfg.template)
        assertEquals("أول طائرة بالعالم", cfg.title)
        assertEquals("طار الإنسان أخيراً", cfg.stampText)
        assertTrue(cfg.captions)
        assertTrue(cfg.voiceEnabled)
    }

    @Test
    fun parsesTechCommandWithRateAndQuality() {
        val cfg = CommandParser.parse(
            "شرح تقني، العنوان: شو هو الذكاء الاصطناعي، اللون سماوي، سرعة الصوت 1.1، جودة عالية 1080"
        )
        assertEquals(TemplateKind.TECH, cfg.template)
        assertEquals(1.1f, cfg.speechRate, 0.001f)
        assertTrue(cfg.quality1080)
    }

    @Test
    fun parsesProductAndNoCaptions() {
        val cfg = CommandParser.parse("منتج وخدمة، اللون أخضر، بدون ترجمة، بدون تعليق")
        assertEquals(TemplateKind.PRODUCT, cfg.template)
        assertFalse(cfg.captions)
        assertFalse(cfg.voiceEnabled)
    }

    @Test
    fun parsesDurationAndBigNumber() {
        val cfg = CommandParser.parse("وثائقي مدته 45 ثانية، الرقم الكبير 200000000")
        assertEquals(45, cfg.durationSec)
        assertEquals("200000000", cfg.bigNumber)
        val cfg2 = CommandParser.parse("قصة قصيرة مدتها دقيقة")
        assertEquals(60, cfg2.durationSec)
        assertEquals(TemplateKind.STORY, cfg2.template)
    }

    @Test
    fun parsesArabicIndicDigits() {
        val cfg = CommandParser.parse("وثائقي ٦٠ ثانية، الرقم الكبير ٤٨٠")
        assertEquals(60, cfg.durationSec)
        assertEquals("480", cfg.bigNumber)
    }

    @Test
    fun splitScriptSentencesAndLines() {
        val segs = CommandParser.splitScript(
            "الجملة الأولى هون طويلة شوي.\nالجملة الثانية كمان واضحة؟ والثالثة بعدها مباشرة!"
        )
        assertEquals(3, segs.size)
    }

    @Test
    fun splitScriptMergesTinyAndCaps() {
        val script = (1..30).joinToString("\n") { "هذه جملة رقم $it وفيها كلام كافٍ لتكون مشهداً." }
        val segs = CommandParser.splitScript(script)
        assertTrue(segs.size <= 14)
        assertTrue(segs.isNotEmpty())
    }

    @Test
    fun timelineWordTimingsMonotonic() {
        val texts = listOf("أول جملة فيها كلمات كتيرة للتجربة", "ثاني جملة أقصر")
        val tl = TimelineBuilder.build(texts, listOf(4.0, 2.0))
        assertEquals(2, tl.segments.size)
        assertTrue(tl.totalDur > tl.endCardStart)
        for (seg in tl.segments) {
            var prev = seg.start
            for (w in seg.words) {
                assertTrue(w.start >= prev - 0.001)
                assertTrue(w.end > w.start)
                prev = w.start
            }
            assertTrue(seg.words.last().end <= seg.end + 0.001)
        }
    }

    @Test
    fun numberInSegmentWithMultiplier() {
        assertEquals(200_000_000L, CommandParser.numberInSegment("يفحص 200 مليون وضعية"))
        assertEquals(480L, CommandParser.numberInSegment("عدد الشرائح 480 شريحة"))
        assertEquals(null, CommandParser.numberInSegment("ما في أرقام هون أبداً"))
    }

    @Test
    fun scenePlanHasTitleStampAndEnd() {
        val cfg = CommandParser.parse("وثائقي تاريخي، الختم: استسلم كاسباروف")
        val texts = listOf(
            "بدأت القصة من زمان بعيد",
            "واجه البطل آلة قوية جداً",
            "بعد نقلات قليلة استسلم كاسباروف أخيراً",
            "وهيك بلّش عصر جديد كلياً"
        )
        val tl = TimelineBuilder.build(texts, listOf(3.0, 3.0, 3.0, 3.0))
        val plan = ScenePlanner.plan(cfg, "عنوان تجريبي", tl)
        assertEquals(BlockKind.TITLE, plan.blocks.first().kind)
        assertEquals(BlockKind.END_CARD, plan.blocks.last().kind)
        val stampBlock = plan.blocks.firstOrNull { it.stampText != null }
        assertTrue(stampBlock != null)
        // stamp lands on the spoken word «استسلم» inside its segment
        val seg = tl.segments[stampBlock!!.segmentIndex]
        assertTrue(stampBlock.stampAt >= seg.start && stampBlock.stampAt < seg.end)
    }

    @Test
    fun parsesProfessionalEffectsAndPreset() {
        val cfg = CommandParser.parse(
            "وثائقي تاريخي، ريلز، تدرج سينمائي، شرر، انتقال وميض، كاميرا دفع للداخل، " +
                "موسيقى حماسية، صوت وثائقي عميق، مؤثرات أكثر، ترجمة كبيرة"
        )
        assertEquals(ExportPreset.REELS, cfg.preset)
        assertEquals(AspectKind.VERTICAL, cfg.aspect)
        assertEquals(ParticleKind.SPARKS, cfg.particles)
        assertEquals(TransitionKind.FLASH, cfg.transition)
        assertEquals(CameraStyle.PUSH, cfg.cameraStyle)
        assertEquals(MusicMood.EPIC, cfg.musicMood)
        assertEquals(VoiceCharacter.DEEP_DOC, cfg.voiceCharacter)
        assertTrue(cfg.sfxIntensity > 1.0f)
        assertEquals(CaptionSize.LARGE, cfg.captionSize)
        assertEquals(1080 to 1920, cfg.outputSize())
    }

    @Test
    fun parsesWideYoutubeAndMono() {
        val cfg = CommandParser.parse("شرح تقني، يوتيوب، أبيض وأسود، نجوم، بلا موسيقى")
        assertEquals(AspectKind.WIDE, cfg.aspect)
        assertEquals(ColorGrade.MONO, cfg.grade)
        assertEquals(ParticleKind.STARS, cfg.particles)
        assertEquals(MusicMood.NONE, cfg.musicMood)
        assertEquals(1920 to 1080, cfg.outputSize())
    }

    @Test
    fun srtAndProjectCodecRoundTrip() {
        val tl = TimelineBuilder.build(listOf("جملة أولى للتجربة", "جملة ثانية"), listOf(3.0, 2.0))
        val srt = SubtitleBuilder.srt(tl)
        assertTrue(srt.contains("-->"))
        assertTrue(srt.contains("جملة أولى"))
        val project = ProjectData("مشروعي", "أمر, فيه فواصل", "عنوان", "نص\nسطر", "aspect=WIDE", 123L)
        assertEquals(project, ProjectCodec.decode(ProjectCodec.encode(project)))
    }

    @Test
    fun estimateDurationSane() {
        val d = CommandParser.estimateDuration("جملة متوسطة الطول فيها كلام يكفي لثوانٍ عدة", 1.0f)
        assertTrue(d in 2.2..14.0)
    }

    @Test
    fun sceneEditorOps() {
        var scenes = SceneEditor.fromScript("الجملة الأولى فيها كلام كافٍ هنا.\nالجملة الثانية كمان واضحة تماماً.\nالجملة الثالثة أخيرة وخاتمة.")
        assertEquals(3, scenes.size)
        scenes = SceneEditor.move(scenes, 2, -1)
        assertTrue(scenes[1].text.contains("الثالثة"))
        scenes = SceneEditor.duplicate(scenes, 0)
        assertEquals(4, scenes.size)
        scenes = SceneEditor.delete(scenes, 1)
        assertEquals(3, scenes.size)
        val split = SceneEditor.split(
            listOf(SceneItem("هذه جملة طويلة فيها كلمات كثيرة، وبعد الفاصلة كلام آخر يكمل الفكرة بوضوح تام")), 0
        )
        assertEquals(2, split.size)
        val merged = SceneEditor.mergeWithNext(split, 0)
        assertEquals(1, merged.size)
        val withPause = listOf(SceneItem("نص", 1.5, TransitionKind.FLASH, CameraStyle.PUSH))
        assertEquals(withPause, SceneEditor.decode(SceneEditor.encode(withPause)))
        assertEquals("أ\nب", SceneEditor.toScript(listOf(SceneItem("أ"), SceneItem("ب"))))
    }

    @Test
    fun voiceCleanupTrimsSilenceAndNormalizes() {
        val sr = 44100
        val pcm = FloatArray(sr * 4)
        // 1s silence, 1s tone, 1.5s silence, 0.5s tone
        for (i in sr until sr * 2) pcm[i] = 0.2f * kotlin.math.sin(i * 0.05).toFloat()
        for (i in (sr * 3.5).toInt() until sr * 4) pcm[i] = 0.2f * kotlin.math.sin(i * 0.05).toFloat()
        val r = VoiceCleanup.clean(pcm, sr, CleanupSettings(threshold = 0.012f, maxGapSec = 0.4))
        assertTrue(r.afterSec < r.beforeSec - 1.0)
        assertTrue(r.removedSilenceSec > 1.0)
        assertTrue(r.peakAfter > 0.5f)
        assertTrue(r.peakAfter <= 0.99f)
        val silent = VoiceCleanup.clean(FloatArray(sr), sr)
        assertTrue(silent.afterSec <= 1.0)
    }

    @Test
    fun batchPlannerOrdersAndDedupes() {
        val jobs = BatchPlanner.allAspects(AspectKind.SQUARE, false)
        assertEquals(3, jobs.size)
        assertEquals(AspectKind.SQUARE, jobs.first().aspect)
        assertEquals(3, jobs.map { it.aspect }.distinct().size)
        val two = BatchPlanner.aspectJobs(
            setOf(AspectKind.VERTICAL, AspectKind.WIDE), AspectKind.VERTICAL, true
        )
        assertEquals(2, two.size)
        assertTrue(two.all { it.quality1080 })
    }

    @Test
    fun parsesNewTemplatesFontCleanupBatch() {
        assertEquals(TemplateKind.BLACKSMITH, CommandParser.parse("إعلان حدادة وخدمة، شرر").template)
        assertEquals(TemplateKind.NEWS, CommandParser.parse("خبر عاجل وتغطية").template)
        assertEquals(TemplateKind.KIDS, CommandParser.parse("قصة أطفال عن عصفور").template)
        assertEquals(TemplateKind.LESSON, CommandParser.parse("درس تعليمي بسيط").template)
        val cfg = CommandParser.parse("وثائقي تاريخي، خط نسخ، نظّف الصوت، كل المقاسات")
        assertEquals(FontKind.NASKH, cfg.font)
        assertTrue(cfg.cleanupVoice)
        assertTrue(cfg.batchAllAspects)
        assertFalse(CommandParser.parse("وثائقي، صوت خام").cleanupVoice)
    }

    @Test
    fun timelineHonoursScenePauses() {
        val tl = TimelineBuilder.build(listOf("جملة أولى", "جملة ثانية"), listOf(2.0, 2.0), listOf(1.5, 0.0))
        val gap = tl.segments[1].start - tl.segments[0].end
        assertTrue(gap > 1.8)
    }
}
