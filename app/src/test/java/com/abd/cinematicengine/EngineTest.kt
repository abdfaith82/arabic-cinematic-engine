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
    fun estimateDurationSane() {
        val d = CommandParser.estimateDuration("جملة متوسطة الطول فيها كلام يكفي لثوانٍ عدة", 1.0f)
        assertTrue(d in 2.2..14.0)
    }
}
