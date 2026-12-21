package com.abd.cinematicengine

import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin core of the Arabic cinematic documentary engine.
 * No Android dependencies here so the command parser, script splitter,
 * timeline builder and scene planner are unit-testable on the JVM.
 * Ported in spirit from motion_code's cinematic mode (one board, one
 * continuous camera, word-timed visual hits), rebuilt for the phone.
 */

enum class TemplateKind(val label: String, val kicker: String) {
    HISTORY("وثائقي تاريخي", "من التاريخ"),
    TECH("شرح تقني", "شرح مبسّط"),
    PRODUCT("منتج وخدمة", "تعرّف على الخدمة"),
    STORY("قصة قصيرة", "قصة قصيرة")
}

data class CommandConfig(
    val template: TemplateKind = TemplateKind.HISTORY,
    val title: String? = null,
    val durationSec: Int? = null,
    val accentArgb: Int = 0xFFFFB020.toInt(),
    val accentName: String = "ذهبي",
    val stampText: String? = null,
    val bigNumber: String? = null,
    val captions: Boolean = true,
    val voiceEnabled: Boolean = true,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val quality1080: Boolean = false
)

object CommandParser {

    private val colors = listOf(
        "ذهبي" to 0xFFFFB020.toInt(),
        "أحمر" to 0xFFFF5A4E.toInt(),
        "احمر" to 0xFFFF5A4E.toInt(),
        "أزرق" to 0xFF40C8FF.toInt(),
        "ازرق" to 0xFF40C8FF.toInt(),
        "سماوي" to 0xFF40C8FF.toInt(),
        "أخضر" to 0xFF40D28C.toInt(),
        "اخضر" to 0xFF40D28C.toInt(),
        "بنفسجي" to 0xFFB388FF.toInt(),
        "برتقالي" to 0xFFFF8A3D.toInt(),
        "وردي" to 0xFFFF7EB6.toInt()
    )

    /** Arabic-Indic digits to western so regexes and numbers work. */
    fun normalizeDigits(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    private fun lineValue(command: String, vararg keys: String): String? {
        for (rawLine in command.lines()) {
            val line = rawLine.trim()
            for (key in keys) {
                if (line.startsWith(key)) {
                    val rest = line.removePrefix(key).trim()
                        .removePrefix(":").removePrefix("：").trim()
                        .trim('«', '»', '"', '“', '”')
                    if (rest.isNotEmpty()) return rest
                }
            }
        }
        return null
    }

    private fun quotedAfter(command: String, vararg keys: String): String? {
        for (key in keys) {
            val idx = command.indexOf(key)
            if (idx >= 0) {
                val tail = command.substring(idx + key.length)
                val m = Regex("[«\"“](.+?)[»\"”]").find(tail)
                if (m != null) return m.groupValues[1].trim()
            }
        }
        return null
    }

    fun parse(command: String): CommandConfig {
        val cmd = command.trim()
        val norm = normalizeDigits(cmd)
        var cfg = CommandConfig()

        // Template
        cfg = cfg.copy(
            template = when {
                listOf("منتج", "خدمة", "إعلان", "اعلان", "تسويق", "زبائن").any { cmd.contains(it) } ->
                    TemplateKind.PRODUCT
                listOf("تقني", "شرح", "كيف يعمل", "كيف تشتغل", "تعليمي").any { cmd.contains(it) } ->
                    TemplateKind.TECH
                listOf("قصة", "حكاية", "أطفال", "اطفال").any { cmd.contains(it) } ->
                    TemplateKind.STORY
                else -> TemplateKind.HISTORY
            }
        )

        // Title: «العنوان: X» line, or بعنوان «X», or first quoted phrase
        val title = lineValue(cmd, "العنوان", "عنوانه", "عنوانها")
            ?: quotedAfter(cmd, "بعنوان", "العنوان")
            ?: Regex("(?:العنوان|عنوانه|عنوانها|بعنوان)\\s*[:：]?\\s*([^،\\n]+)")
                .find(cmd)?.groupValues?.get(1)?.trim()?.trim('«', '»', '"')
            ?: Regex("[«\"“](.+?)[»\"”]").find(cmd)?.groupValues?.get(1)?.trim()
        if (!title.isNullOrEmpty()) cfg = cfg.copy(title = title)

        // Stamp: «الختم: X» / «اختم بـ X» / ختم «X»
        var stamp = lineValue(cmd, "الختم", "اختم بـ", "اختم ب", "اختم")
            ?: quotedAfter(cmd, "الختم", "اختم", "ختم")
            ?: Regex("(?:الختم|اختم\\s*بـ|اختم\\s*ب|اختم)\\s*[:：]?\\s*([^،\\n]+)")
                .find(cmd)?.groupValues?.get(1)?.trim()?.trim('«', '»', '"')
        if (stamp != null) {
            stamp = stamp.removePrefix("بـ").removePrefix("ب").trim()
            if (stamp.isNotEmpty()) cfg = cfg.copy(stampText = stamp)
        }

        // Duration: 45 ثانية / دقيقة / دقيقتين
        val durMatch = Regex("(\\d+)\\s*(ثانية|ثواني|ثوانٍ|دقيقة|دقائق)").find(norm)
        if (durMatch != null) {
            val n = durMatch.groupValues[1].toIntOrNull() ?: 0
            val sec = if (durMatch.groupValues[2].startsWith("دق")) n * 60 else n
            if (sec in 10..600) cfg = cfg.copy(durationSec = sec)
        } else if (cmd.contains("دقيقتين")) {
            cfg = cfg.copy(durationSec = 120)
        } else if (cmd.contains("دقيقة")) {
            cfg = cfg.copy(durationSec = 60)
        }

        // Accent color
        for ((name, argb) in colors) {
            if (cmd.contains(name)) {
                cfg = cfg.copy(accentArgb = argb, accentName = name)
                break
            }
        }

        // Big number: الرقم الكبير 200000000 / الرقم: 480
        val numMatch = Regex("(?:الرقم الكبير|رقم كبير|الرقم)\\s*[:：]?\\s*([0-9][0-9,\\. ]*[0-9]|[0-9])")
            .find(norm)
        if (numMatch != null) {
            val cleaned = numMatch.groupValues[1].replace(" ", "").trim(',', '.')
            if (cleaned.isNotEmpty()) cfg = cfg.copy(bigNumber = cleaned)
        }

        // Captions on/off
        if (listOf("بدون ترجمة", "بلا ترجمة", "أطفئ الترجمة", "اطفئ الترجمة", "بدون كلمات")
                .any { cmd.contains(it) }
        ) {
            cfg = cfg.copy(captions = false)
        } else if (cmd.contains("مع ترجمة") || cmd.contains("ترجمة كلمة")) {
            cfg = cfg.copy(captions = true)
        }

        // Voice on/off
        if (listOf("بدون تعليق", "بلا تعليق", "بدون صوت", "بلا صوت").any { cmd.contains(it) }) {
            cfg = cfg.copy(voiceEnabled = false)
        }

        // Speech rate / pitch
        val rateMatch = Regex("سرعة الصوت\\s*[:：]?\\s*([0-9]+(?:\\.[0-9]+)?)").find(norm)
        if (rateMatch != null) {
            val r = rateMatch.groupValues[1].toFloatOrNull()
            if (r != null) cfg = cfg.copy(speechRate = r.coerceIn(0.5f, 2.0f))
        } else if (cmd.contains("أسرع") || cmd.contains("اسرع")) {
            cfg = cfg.copy(speechRate = 1.15f)
        } else if (cmd.contains("أبطأ") || cmd.contains("ابطأ") || cmd.contains("على مهل")) {
            cfg = cfg.copy(speechRate = 0.85f)
        }
        if (cmd.contains("أعمق") || cmd.contains("اعمق") || cmd.contains("صوت رجالي")) {
            cfg = cfg.copy(pitch = 0.85f)
        } else if (cmd.contains("أرفع") || cmd.contains("ارفع") || cmd.contains("أحدّ")) {
            cfg = cfg.copy(pitch = 1.15f)
        }

        // Quality
        if (norm.contains("1080") || cmd.contains("جودة عالية") || cmd.contains("عالي الجودة")) {
            cfg = cfg.copy(quality1080 = true)
        } else if (norm.contains("720") || cmd.contains("خفيف") || cmd.contains("بيانات أقل")) {
            cfg = cfg.copy(quality1080 = false)
        }

        return cfg
    }

    /** Split narration script into spoken segments (sentences / lines). */
    fun splitScript(script: String): List<String> {
        val raw = ArrayList<String>()
        for (line in script.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            // split on sentence enders, keep the pieces
            var start = 0
            for (i in trimmed.indices) {
                val c = trimmed[i]
                if (c == '.' || c == '؟' || c == '!' || c == '…' || c == '?') {
                    val piece = trimmed.substring(start, i + 1).trim()
                    if (piece.isNotEmpty()) raw.add(piece)
                    start = i + 1
                }
            }
            val rest = trimmed.substring(start).trim()
            if (rest.isNotEmpty()) raw.add(rest)
        }
        // split very long segments on Arabic commas
        val split = ArrayList<String>()
        for (seg in raw) {
            if (seg.length > 220 && seg.contains('،')) {
                var cur = ""
                for (part in seg.split('،')) {
                    val p = part.trim()
                    if (p.isEmpty()) continue
                    cur = if (cur.isEmpty()) p else "$cur، $p"
                    if (cur.length >= 110) {
                        split.add(cur)
                        cur = ""
                    }
                }
                if (cur.isNotEmpty()) split.add(cur)
            } else {
                split.add(seg)
            }
        }
        // merge very short segments into the next one
        val merged = ArrayList<String>()
        var pending = ""
        for (seg in split) {
            val s = if (pending.isEmpty()) seg else "$pending $seg"
            if (s.length < 14) {
                pending = s
            } else {
                merged.add(s)
                pending = ""
            }
        }
        if (pending.isNotEmpty()) {
            if (merged.isEmpty()) merged.add(pending)
            else merged[merged.lastIndex] = merged.last() + " " + pending
        }
        // cap at 14 segments by merging neighbours
        var result: List<String> = merged
        while (result.size > 14) {
            val next = ArrayList<String>()
            var i = 0
            while (i < result.size) {
                if (i + 1 < result.size && result.size - next.size > 14 - next.size) {
                    next.add(result[i] + " " + result[i + 1])
                    i += 2
                } else {
                    next.add(result[i])
                    i += 1
                }
            }
            if (next.size == result.size) break
            result = next
        }
        return result
    }

    /** Rough spoken duration estimate when there is no voice track. */
    fun estimateDuration(text: String, speechRate: Float): Double {
        val charsPerSec = 13.0 * max(0.5f, speechRate)
        return (text.length / charsPerSec).coerceIn(2.2, 14.0)
    }

    /** First standalone number in a segment, with مليون/ألف multiplier. */
    fun numberInSegment(text: String): Long? {
        val norm = normalizeDigits(text)
        val m = Regex("([0-9][0-9,]*)\\s*(مليون|ألف|الف|مليار)?").find(norm) ?: return null
        val base = m.groupValues[1].replace(",", "").toLongOrNull() ?: return null
        val mult = when (m.groupValues[2]) {
            "مليون" -> 1_000_000L
            "مليار" -> 1_000_000_000L
            "ألف", "الف" -> 1_000L
            else -> 1L
        }
        val value = base * mult
        return if (value >= 10) value else null
    }

    /** Longest meaningful word — used for highlighter / stamp timing. */
    fun keywordOf(text: String): String {
        val words = text.split(Regex("\\s+")).map { it.trim('،', '.', '؟', '!', ':', '«', '»') }
            .filter { it.length >= 3 }
        return words.maxByOrNull { it.length } ?: text.take(12)
    }
}

// ---------------------------------------------------------------- timeline

data class WordTiming(val word: String, val start: Double, val end: Double)

data class SegmentTiming(
    val index: Int,
    val text: String,
    val start: Double,
    val end: Double,
    val words: List<WordTiming>
)

data class Timeline(
    val introDur: Double,
    val segments: List<SegmentTiming>,
    val endCardStart: Double,
    val totalDur: Double
)

object TimelineBuilder {
    const val INTRO_DUR = 2.2
    const val GAP = 0.35
    const val TAIL_DUR = 2.6

    fun build(texts: List<String>, durations: List<Double>): Timeline {
        require(texts.size == durations.size) { "texts/durations size mismatch" }
        val segments = ArrayList<SegmentTiming>()
        var t = INTRO_DUR
        for (i in texts.indices) {
            val dur = max(1.2, durations[i])
            val words = distributeWords(texts[i], t, t + dur)
            segments.add(SegmentTiming(i, texts[i], t, t + dur, words))
            t += dur + GAP
        }
        val endStart = if (segments.isEmpty()) INTRO_DUR else t - GAP + 0.3
        return Timeline(INTRO_DUR, segments, endStart, endStart + TAIL_DUR)
    }

    /** Word timings distributed inside a segment proportional to word length. */
    fun distributeWords(text: String, start: Double, end: Double): List<WordTiming> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val weights = words.map { it.length + 1.0 }
        val totalWeight = weights.sum()
        val span = max(0.1, end - start)
        val out = ArrayList<WordTiming>(words.size)
        var cursor = start
        for (i in words.indices) {
            val wDur = span * weights[i] / totalWeight
            out.add(WordTiming(words[i], cursor, min(end, cursor + wDur)))
            cursor += wDur
        }
        return out
    }

    fun segmentAt(timeline: Timeline, t: Double): SegmentTiming? =
        timeline.segments.firstOrNull { t >= it.start - GAP && t < it.end + GAP }
}

// ---------------------------------------------------------------- scene plan

enum class BlockKind { TITLE, DOCUMENT, CARD, COUNTER, MAP, TIMELINE, QUOTE, END_CARD }

data class Block(
    val kind: BlockKind,
    val segmentIndex: Int, // -1 for title / end card
    val revealAt: Double,
    val heading: String,
    val body: String,
    val keyword: String,
    val numberValue: Long?,
    val stampText: String?,
    val stampAt: Double
)

data class ScenePlan(
    val title: String,
    val kicker: String,
    val template: TemplateKind,
    val accentArgb: Int,
    val captions: Boolean,
    val blocks: List<Block>,
    val timeline: Timeline
) {
    val totalDur: Double get() = timeline.totalDur
}

object ScenePlanner {

    fun plan(config: CommandConfig, title: String, timeline: Timeline): ScenePlan {
        val blocks = ArrayList<Block>()
        blocks.add(
            Block(
                kind = BlockKind.TITLE, segmentIndex = -1, revealAt = 0.25,
                heading = config.template.kicker, body = title,
                keyword = "", numberValue = null, stampText = null, stampAt = 0.0
            )
        )
        val cycle = listOf(
            BlockKind.DOCUMENT, BlockKind.CARD, BlockKind.COUNTER, BlockKind.MAP,
            BlockKind.TIMELINE, BlockKind.CARD, BlockKind.DOCUMENT, BlockKind.QUOTE
        )
        val segs = timeline.segments
        // stamp lands on the second-to-last segment (or the one containing its word)
        var stampSeg = if (segs.size >= 2) segs.size - 2 else segs.size - 1
        if (config.stampText != null) {
            val firstWord = config.stampText.split(Regex("\\s+")).firstOrNull() ?: ""
            val found = segs.indexOfFirst { it.text.contains(firstWord) && firstWord.length >= 3 }
            if (found >= 0) stampSeg = found
        }
        for ((i, seg) in segs.withIndex()) {
            var kind = cycle[i % cycle.size]
            val number = CommandParser.numberInSegment(seg.text)
                ?: config.bigNumber?.replace(",", "")?.toLongOrNull()
            if (kind == BlockKind.COUNTER && number == null) kind = BlockKind.CARD
            if (i == segs.lastIndex && segs.size >= 3) kind = BlockKind.QUOTE
            val keyword = CommandParser.keywordOf(seg.text)
            val stamp = if (i == stampSeg) config.stampText else null
            var stampAt = seg.start + (seg.end - seg.start) * 0.45
            if (stamp != null) {
                val firstWord = stamp.split(Regex("\\s+")).firstOrNull() ?: ""
                val wt = seg.words.firstOrNull {
                    it.word.trim('،', '.', '؟', '!') == firstWord
                }
                if (wt != null) stampAt = wt.start
            }
            blocks.add(
                Block(
                    kind = kind, segmentIndex = i, revealAt = seg.start,
                    heading = headingFor(kind, config.template, i),
                    body = seg.text, keyword = keyword,
                    numberValue = if (kind == BlockKind.COUNTER) number else null,
                    stampText = stamp, stampAt = stampAt
                )
            )
        }
        blocks.add(
            Block(
                kind = BlockKind.END_CARD, segmentIndex = -1,
                revealAt = timeline.endCardStart + 0.2,
                heading = "Arab AI Lab", body = title,
                keyword = "", numberValue = null, stampText = null, stampAt = 0.0
            )
        )
        return ScenePlan(
            title = title, kicker = config.template.kicker,
            template = config.template, accentArgb = config.accentArgb,
            captions = config.captions, blocks = blocks, timeline = timeline
        )
    }

    private fun headingFor(kind: BlockKind, template: TemplateKind, index: Int): String =
        when (kind) {
            BlockKind.DOCUMENT -> when (template) {
                TemplateKind.HISTORY -> "من السجل"
                TemplateKind.TECH -> "الخطوة الأساسية"
                TemplateKind.PRODUCT -> "المشكلة والحل"
                TemplateKind.STORY -> "بداية الحكاية"
            }
            BlockKind.COUNTER -> "الرقم اللي بيحكي"
            BlockKind.MAP -> "الرحلة"
            BlockKind.TIMELINE -> "المحطات"
            BlockKind.QUOTE -> "الخلاصة"
            else -> "المشهد ${index + 1}"
        }
}
