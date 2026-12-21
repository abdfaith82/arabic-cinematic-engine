package com.abd.cinematicengine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws one frame of the documentary: a single tall board carrying every
 * element, one continuous eased camera gliding over it, parallax grid and
 * dust, word-timed reveals, stamp slam, and burned karaoke captions.
 * Design space is 1080x1920; scaled to the output size.
 */
class BoardPainter {

    companion object {
        const val DESIGN_W = 1080f
        const val DESIGN_H = 1920f
        const val BLOCK_H = 1080f
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private var bgShader: LinearGradient? = null
    private var vignetteShader: RadialGradient? = null
    private var shaderW = 0
    private var shaderH = 0

    private fun clamp01(v: Double): Float = v.coerceIn(0.0, 1.0).toFloat()
    private fun easeOut(p: Float): Float = 1f - (1f - p) * (1f - p) * (1f - p)
    private fun smooth(p: Float): Float = p * p * (3f - 2f * p)

    /** Camera center Y on the board + zoom at time t. */
    private fun camera(plan: ScenePlan, t: Double): Pair<Float, Float> {
        val blocks = plan.blocks
        fun centerOf(i: Int) = i * BLOCK_H + BLOCK_H / 2f
        fun startOf(i: Int): Double = when (blocks[i].kind) {
            BlockKind.TITLE -> 0.0
            BlockKind.END_CARD -> plan.timeline.endCardStart
            else -> plan.timeline.segments[blocks[i].segmentIndex].start
        }
        var idx = 0
        for (i in blocks.indices) if (t >= startOf(i)) idx = i
        val glide = 1.15
        val localT = t - startOf(idx)
        val cy: Float
        if (idx > 0 && localT < glide) {
            val p = smooth(clamp01(localT / glide))
            cy = centerOf(idx - 1) + (centerOf(idx) - centerOf(idx - 1)) * p
        } else {
            cy = centerOf(idx) + (sin(t * 0.5) * 10).toFloat()
        }
        val seg = plan.timeline.segments.getOrNull(blocks[idx].segmentIndex)
        val zoom = if (seg != null) {
            val p = clamp01((t - seg.start) / max(1.0, seg.end - seg.start))
            0.96f + 0.05f * p
        } else {
            0.95f + 0.05f * clamp01(t / 2.2)
        }
        return cy to zoom
    }

    fun draw(canvas: Canvas, width: Int, height: Int, plan: ScenePlan, t: Double) {
        val scale = width / DESIGN_W
        drawBackground(canvas, width, height, plan, t)
        val (cy, zoom) = camera(plan, t)
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale * zoom, scale * zoom)
        canvas.translate(-DESIGN_W / 2f, -cy)
        // visible block range
        val viewTop = cy - DESIGN_H / 2f / zoom - BLOCK_H
        val viewBottom = cy + DESIGN_H / 2f / zoom + BLOCK_H
        for ((i, block) in plan.blocks.withIndex()) {
            val top = i * BLOCK_H
            if (top + BLOCK_H < viewTop || top > viewBottom) continue
            drawBlock(canvas, plan, block, i, t)
        }
        canvas.restore()
        drawVignette(canvas, width, height)
        canvas.save()
        canvas.scale(scale, scale)
        if (plan.captions) drawCaptions(canvas, plan, t)
        drawProgress(canvas, plan, t)
        canvas.restore()
    }

    private fun ensureShaders(width: Int, height: Int) {
        if (shaderW == width && shaderH == height && bgShader != null) return
        shaderW = width
        shaderH = height
        bgShader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            Color.parseColor("#0B1220"), Color.parseColor("#12233F"),
            Shader.TileMode.CLAMP
        )
        vignetteShader = RadialGradient(
            width / 2f, height / 2f, height * 0.72f,
            intArrayOf(Color.TRANSPARENT, Color.argb(115, 0, 0, 0)),
            floatArrayOf(0.55f, 1f), Shader.TileMode.CLAMP
        )
    }

    private fun drawBackground(canvas: Canvas, width: Int, height: Int, plan: ScenePlan, t: Double) {
        ensureShaders(width, height)
        fill.shader = bgShader
        fill.alpha = 255
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        fill.shader = null
        val scale = width / DESIGN_W
        val (cy, _) = camera(plan, t)
        canvas.save()
        canvas.scale(scale, scale)
        // parallax dot grid
        val spacing = 90f
        val offY = -((cy * 0.25f) % spacing)
        fill.color = Color.WHITE
        fill.alpha = 22
        var y = offY
        while (y < DESIGN_H + spacing) {
            var x = spacing / 2f
            while (x < DESIGN_W) {
                canvas.drawCircle(x, y, 3f, fill)
                x += spacing
            }
            y += spacing
        }
        // dust motes, deterministic positions
        for (i in 0 until 42) {
            val hx = frac(sin(i * 127.1) * 43758.5453)
            val hy = frac(sin(i * 311.7) * 12543.123)
            val px = (hx * DESIGN_W).toFloat()
            var py = ((hy * DESIGN_H - cy * 0.45f) % DESIGN_H).toFloat()
            if (py < 0) py += DESIGN_H
            val tw = 0.5f + 0.5f * sin(t * 1.3 + i).toFloat()
            fill.color = if (i % 5 == 0) plan.accentArgb else Color.WHITE
            fill.alpha = (26 + 44 * tw).toInt()
            canvas.drawCircle(px, py, 2f + (i % 3), fill)
        }
        fill.alpha = 255
        canvas.restore()
    }

    private fun frac(v: Double): Double = v - kotlin.math.floor(v)

    private fun drawVignette(canvas: Canvas, width: Int, height: Int) {
        ensureShaders(width, height)
        fill.shader = vignetteShader
        fill.alpha = 255
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        fill.shader = null
    }

    // ------------------------------------------------------------ text utils

    private fun wrap(textStr: String, paint: Paint, maxWidth: Float): List<String> {
        val words = textStr.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val lines = ArrayList<String>()
        var cur = ""
        for (w in words) {
            val trial = if (cur.isEmpty()) w else "$cur $w"
            if (paint.measureText(trial) <= maxWidth || cur.isEmpty()) {
                cur = trial
            } else {
                lines.add(cur)
                cur = w
            }
        }
        if (cur.isNotEmpty()) lines.add(cur)
        return lines
    }

    /** Set paint size so text wraps within maxLines; return the lines. */
    private fun fitLines(
        textStr: String, paint: Paint, baseSize: Float, maxWidth: Float, maxLines: Int
    ): List<String> {
        var size = baseSize
        while (size > 26f) {
            paint.textSize = size
            val lines = wrap(textStr, paint, maxWidth)
            if (lines.size <= maxLines) return lines
            size -= 6f
        }
        paint.textSize = size
        return wrap(textStr, paint, maxWidth).take(maxLines)
    }

    private fun drawLinesCenter(
        canvas: Canvas, lines: List<String>, cx: Float, topY: Float,
        paint: Paint, lineHeight: Float
    ): Float {
        paint.textAlign = Paint.Align.CENTER
        var y = topY
        for (line in lines) {
            y += lineHeight
            canvas.drawText(line, cx, y - lineHeight * 0.28f, paint)
        }
        return y
    }

    private fun alpha(color: Int, factor: Float): Int {
        val a = (Color.alpha(color) * factor.coerceIn(0f, 1f)).toInt()
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    // ------------------------------------------------------------ blocks

    private fun drawBlock(canvas: Canvas, plan: ScenePlan, block: Block, index: Int, t: Double) {
        val centerY = index * BLOCK_H + BLOCK_H / 2f
        val revealP = easeOut(clamp01((t - block.revealAt) / 0.7))
        val fade = if (t < block.revealAt) 0.16f else 0.16f + 0.84f * revealP
        canvas.save()
        canvas.translate(0f, (1f - revealP) * 56f)
        val rect = RectF(90f, centerY - 430f, DESIGN_W - 90f, centerY + 430f)
        when (block.kind) {
            BlockKind.TITLE -> drawTitle(canvas, plan, block, rect, fade, t)
            BlockKind.DOCUMENT -> drawDocument(canvas, plan, block, rect, fade, t)
            BlockKind.CARD -> drawCard(canvas, plan, block, rect, fade)
            BlockKind.COUNTER -> drawCounter(canvas, plan, block, rect, fade, t)
            BlockKind.MAP -> drawMap(canvas, plan, block, rect, fade, t)
            BlockKind.TIMELINE -> drawTimeline(canvas, plan, block, rect, fade, t)
            BlockKind.QUOTE -> drawQuote(canvas, plan, block, rect, fade)
            BlockKind.END_CARD -> drawEndCard(canvas, plan, block, rect, fade, t)
        }
        if (block.segmentIndex >= 0) {
            drawSceneChip(canvas, plan, block, rect, fade)
        }
        if (block.stampText != null && t >= block.stampAt) {
            drawStamp(canvas, block, rect, t)
        }
        canvas.restore()
    }

    private fun cardBg(canvas: Canvas, rect: RectF, fade: Float, color: Int = Color.parseColor("#16263F")) {
        fill.color = alpha(color, fade)
        canvas.drawRoundRect(rect, 36f, 36f, fill)
        stroke.color = alpha(Color.argb(70, 255, 255, 255), fade)
        stroke.strokeWidth = 2f
        canvas.drawRoundRect(rect, 36f, 36f, stroke)
    }

    private fun drawSceneChip(canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float) {
        val label = "${block.segmentIndex + 1}/${plan.timeline.segments.size}"
        bold.textSize = 34f
        val w = bold.measureText(label) + 44f
        val chip = RectF(rect.left + 28f, rect.top + 26f, rect.left + 28f + w, rect.top + 84f)
        fill.color = alpha(plan.accentArgb, fade * 0.92f)
        canvas.drawRoundRect(chip, 29f, 29f, fill)
        bold.color = alpha(Color.parseColor("#141414"), fade)
        bold.textAlign = Paint.Align.CENTER
        canvas.drawText(label, chip.centerX(), chip.centerY() + 12f, bold)
    }

    private fun headingText(
        canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float, topOffset: Float = 150f
    ) {
        bold.color = alpha(plan.accentArgb, fade)
        val lines = fitLines(block.heading, bold, 52f, rect.width() - 160f, 1)
        drawLinesCenter(canvas, lines, rect.centerX(), rect.top + topOffset - 52f, bold, 64f)
    }

    private fun drawTitle(canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float, t: Double) {
        // kicker chip
        bold.textSize = 44f
        val kw = bold.measureText(block.heading) + 72f
        val chip = RectF(rect.centerX() - kw / 2, rect.top + 60f, rect.centerX() + kw / 2, rect.top + 142f)
        fill.color = alpha(plan.accentArgb, fade)
        canvas.drawRoundRect(chip, 41f, 41f, fill)
        bold.color = alpha(Color.parseColor("#141414"), fade)
        bold.textAlign = Paint.Align.CENTER
        canvas.drawText(block.heading, chip.centerX(), chip.centerY() + 16f, bold)
        // title
        bold.color = alpha(Color.parseColor("#F2F5FA"), fade)
        val lines = fitLines(block.body, bold, 104f, rect.width() - 40f, 4)
        val lh = bold.textSize * 1.32f
        val startY = rect.centerY() - (lines.size * lh) / 2f - 30f
        val bottom = drawLinesCenter(canvas, lines, rect.centerX(), startY, bold, lh)
        // accent rule grows in
        val ruleP = easeOut(clamp01((t - 0.5) / 0.8))
        val ruleW = 340f * ruleP
        fill.color = alpha(plan.accentArgb, fade)
        canvas.drawRoundRect(
            RectF(rect.centerX() - ruleW / 2, bottom + 36f, rect.centerX() + ruleW / 2, bottom + 48f),
            6f, 6f, fill
        )
        text.color = alpha(Color.parseColor("#A8B2CD"), fade)
        text.textSize = 42f
        text.textAlign = Paint.Align.CENTER
        canvas.drawText("وثائقي عمودي مرسوم بالكود", rect.centerX(), bottom + 130f, text)
    }

    private fun drawDocument(canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float, t: Double) {
        val paper = RectF(rect.left + 40f, rect.top + 70f, rect.right - 40f, rect.bottom - 70f)
        fill.color = alpha(Color.parseColor("#F3EAD8"), fade)
        canvas.drawRoundRect(paper, 22f, 22f, fill)
        // heading ink
        bold.color = alpha(Color.parseColor("#8A5A12"), fade)
        val hLines = fitLines(block.heading, bold, 50f, paper.width() - 120f, 1)
        drawLinesCenter(canvas, hLines, paper.centerX(), paper.top + 56f, bold, 62f)
        // body lines with highlighter sweep on the first line
        text.color = alpha(Color.parseColor("#22304A"), fade)
        val lines = fitLines(block.body, text, 56f, paper.width() - 130f, 6)
        val lh = text.textSize * 1.45f
        val seg = plan.timeline.segments.getOrNull(block.segmentIndex)
        val sweep = if (seg != null) clamp01((t - seg.start) / max(1.0, (seg.end - seg.start) * 0.7)) else 1f
        var y = paper.top + 190f
        text.textAlign = Paint.Align.CENTER
        for ((li, line) in lines.withIndex()) {
            if (li == 0 && sweep > 0f) {
                val lw = text.measureText(line)
                fill.color = alpha(Color.argb(120, 255, 214, 64), fade)
                val hx = paper.centerX() + lw / 2f // RTL: sweep from the right
                canvas.drawRoundRect(
                    RectF(hx - lw * sweep, y + lh * 0.18f, hx, y + lh * 0.92f), 10f, 10f, fill
                )
            }
            canvas.drawText(line, paper.centerX(), y + lh * 0.72f, text)
            y += lh
        }
        text.color = alpha(Color.parseColor("#7A6A4A"), fade)
        text.textSize = 34f
        canvas.drawText(
            "وثيقة معاد بناؤها بالكود، ليست صورة أرشيفية",
            paper.centerX(), paper.bottom - 44f, text
        )
    }

    private fun drawCard(canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float) {
        cardBg(canvas, rect, fade)
        // accent bar on the RTL start side (right)
        fill.color = alpha(plan.accentArgb, fade)
        canvas.drawRoundRect(RectF(rect.right - 26f, rect.top + 60f, rect.right - 12f, rect.bottom - 60f), 7f, 7f, fill)
        headingText(canvas, plan, block, rect, fade)
        bold.color = alpha(Color.parseColor("#F2F5FA"), fade)
        val lines = fitLines(block.body, bold, 64f, rect.width() - 150f, 6)
        val lh = bold.textSize * 1.42f
        val startY = rect.centerY() - (lines.size * lh) / 2f + 60f
        drawLinesCenter(canvas, lines, rect.centerX(), startY, bold, lh)
    }

    private fun drawCounter(canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float, t: Double) {
        cardBg(canvas, rect, fade)
        headingText(canvas, plan, block, rect, fade)
        val target = block.numberValue ?: 0L
        val p = easeOut(clamp01((t - block.revealAt) / 2.2))
        val value = (target * p).toLong()
        val formatted = NumberFormat.getNumberInstance(Locale.US).format(value)
        bold.color = alpha(plan.accentArgb, fade)
        // shrink until it fits one line
        var size = 150f
        bold.textSize = size
        while (bold.measureText(formatted) > rect.width() - 110f && size > 44f) {
            size -= 8f
            bold.textSize = size
        }
        bold.textAlign = Paint.Align.CENTER
        val pop = 1f + 0.06f * sin(min(1f, p) * PI).toFloat()
        canvas.save()
        canvas.scale(pop, pop, rect.centerX(), rect.centerY() - 30f)
        canvas.drawText(formatted, rect.centerX(), rect.centerY() + size * 0.36f - 30f, bold)
        canvas.restore()
        text.color = alpha(Color.parseColor("#D7DEEE"), fade)
        val lines = fitLines(block.body, text, 46f, rect.width() - 150f, 3)
        drawLinesCenter(canvas, lines, rect.centerX(), rect.centerY() + 130f, text, text.textSize * 1.4f)
    }

    private fun drawMap(canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float, t: Double) {
        cardBg(canvas, rect, fade)
        headingText(canvas, plan, block, rect, fade)
        val mapRect = RectF(rect.left + 60f, rect.top + 210f, rect.right - 60f, rect.bottom - 210f)
        // dotted land grid
        fill.color = alpha(Color.WHITE, fade * 0.35f)
        var gy = mapRect.top + 30f
        while (gy < mapRect.bottom) {
            var gx = mapRect.left + 30f
            while (gx < mapRect.right) {
                canvas.drawCircle(gx, gy, 4f, fill)
                gx += 56f
            }
            gy += 56f
        }
        val startPt = Pair(mapRect.left + mapRect.width() * 0.24f, mapRect.top + mapRect.height() * 0.72f)
        val endPt = Pair(mapRect.left + mapRect.width() * 0.76f, mapRect.top + mapRect.height() * 0.28f)
        val seg = plan.timeline.segments.getOrNull(block.segmentIndex)
        val p = if (seg != null) clamp01((t - seg.start) / max(1.0, (seg.end - seg.start) * 0.85)) else 1f
        val path = Path().apply {
            moveTo(startPt.first, startPt.second)
            quadTo(
                (startPt.first + endPt.first) / 2f, min(startPt.second, endPt.second) - 130f,
                endPt.first, endPt.second
            )
        }
        val measure = PathMeasure(path, false)
        val partial = Path()
        measure.getSegment(0f, measure.length * easeOut(p), partial, true)
        stroke.color = alpha(plan.accentArgb, fade)
        stroke.strokeWidth = 9f
        stroke.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(partial, stroke)
        // pins
        for ((pt, label) in listOf(startPt to "البداية", endPt to "النهاية")) {
            val pulse = 1f + 0.18f * sin(t * 3.0).toFloat()
            fill.color = alpha(plan.accentArgb, fade * 0.35f)
            canvas.drawCircle(pt.first, pt.second, 34f * pulse, fill)
            fill.color = alpha(plan.accentArgb, fade)
            canvas.drawCircle(pt.first, pt.second, 17f, fill)
            fill.color = alpha(Color.WHITE, fade)
            canvas.drawCircle(pt.first, pt.second, 7f, fill)
            bold.color = alpha(Color.parseColor("#F2F5FA"), fade)
            bold.textSize = 42f
            bold.textAlign = Paint.Align.CENTER
            canvas.drawText(label, pt.first, pt.second + 78f, bold)
        }
        text.color = alpha(Color.parseColor("#D7DEEE"), fade)
        val lines = fitLines(block.body, text, 44f, rect.width() - 150f, 2)
        drawLinesCenter(canvas, lines, rect.centerX(), rect.bottom - 190f, text, text.textSize * 1.35f)
    }

    private fun drawTimeline(canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float, t: Double) {
        cardBg(canvas, rect, fade)
        headingText(canvas, plan, block, rect, fade)
        val total = max(1, plan.timeline.segments.size)
        val current = block.segmentIndex
        val lineY = rect.centerY() - 60f
        val left = rect.left + 90f
        val right = rect.right - 90f
        stroke.color = alpha(Color.argb(90, 255, 255, 255), fade)
        stroke.strokeWidth = 7f
        stroke.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(left, lineY, right, lineY, stroke)
        for (i in 0 until total) {
            // RTL: first station on the right
            val fracX = if (total == 1) 0.5f else i.toFloat() / (total - 1)
            val x = right - (right - left) * fracX
            val done = i <= current
            val isCurrent = i == current
            val r = if (isCurrent) 44f + 5f * sin(t * 4.0).toFloat() else 34f
            fill.color = alpha(if (done) plan.accentArgb else Color.parseColor("#2A3C5C"), fade)
            canvas.drawCircle(x, lineY, r, fill)
            bold.color = alpha(if (done) Color.parseColor("#141414") else Color.parseColor("#A8B2CD"), fade)
            bold.textSize = 38f
            bold.textAlign = Paint.Align.CENTER
            canvas.drawText("${i + 1}", x, lineY + 14f, bold)
        }
        bold.color = alpha(Color.parseColor("#F2F5FA"), fade)
        val lines = fitLines(block.body, bold, 54f, rect.width() - 150f, 4)
        drawLinesCenter(canvas, lines, rect.centerX(), rect.centerY() + 70f, bold, bold.textSize * 1.4f)
    }

    private fun drawQuote(canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float) {
        cardBg(canvas, rect, fade, Color.parseColor("#1B2A47"))
        bold.color = alpha(plan.accentArgb, fade)
        bold.textSize = 170f
        bold.textAlign = Paint.Align.CENTER
        canvas.drawText("«", rect.centerX(), rect.top + 230f, bold)
        bold.color = alpha(Color.parseColor("#F2F5FA"), fade)
        val lines = fitLines(block.body, bold, 62f, rect.width() - 160f, 5)
        val lh = bold.textSize * 1.45f
        val startY = rect.centerY() - (lines.size * lh) / 2f + 110f
        val bottom = drawLinesCenter(canvas, lines, rect.centerX(), startY, bold, lh)
        text.color = alpha(Color.parseColor("#A8B2CD"), fade)
        val src = fitLines(plan.title, text, 40f, rect.width() - 200f, 1)
        drawLinesCenter(canvas, src, rect.centerX(), bottom + 30f, text, 52f)
    }

    private fun drawEndCard(canvas: Canvas, plan: ScenePlan, block: Block, rect: RectF, fade: Float, t: Double) {
        val p = easeOut(clamp01((t - block.revealAt) / 0.8))
        canvas.save()
        canvas.scale(0.92f + 0.08f * p, 0.92f + 0.08f * p, rect.centerX(), rect.centerY())
        bold.color = alpha(plan.accentArgb, fade)
        bold.textSize = 92f
        bold.textAlign = Paint.Align.CENTER
        canvas.drawText("Arab AI Lab", rect.centerX(), rect.centerY() - 90f, bold)
        fill.color = alpha(plan.accentArgb, fade)
        canvas.drawRoundRect(
            RectF(rect.centerX() - 170f, rect.centerY() - 40f, rect.centerX() + 170f, rect.centerY() - 28f),
            6f, 6f, fill
        )
        text.color = alpha(Color.parseColor("#F2F5FA"), fade)
        val lines = fitLines(block.body, text, 54f, rect.width() - 120f, 3)
        val bottom = drawLinesCenter(canvas, lines, rect.centerX(), rect.centerY() + 10f, text, text.textSize * 1.4f)
        text.color = alpha(Color.parseColor("#A8B2CD"), fade)
        text.textSize = 42f
        canvas.drawText("صُنع بمحرك الوثائقي العربي", rect.centerX(), bottom + 84f, text)
        canvas.restore()
    }

    private fun drawStamp(canvas: Canvas, block: Block, rect: RectF, t: Double) {
        val stampText = block.stampText ?: return
        val p = clamp01((t - block.stampAt) / 0.28)
        val scale = 1.75f - 0.75f * easeOut(p)
        bold.textSize = 66f
        var w = bold.measureText(stampText) + 90f
        if (w > rect.width() - 60f) {
            bold.textSize = 66f * (rect.width() - 60f) / w
            w = bold.measureText(stampText) + 90f
        }
        val h = bold.textSize * 1.9f
        canvas.save()
        canvas.translate(rect.centerX(), rect.bottom - 150f)
        canvas.rotate(-8f)
        canvas.scale(scale, scale)
        val box = RectF(-w / 2, -h / 2, w / 2, h / 2)
        val red = Color.parseColor("#FF5A4E")
        fill.color = alpha(Color.argb(36, 255, 90, 78), p)
        canvas.drawRoundRect(box, 18f, 18f, fill)
        stroke.color = alpha(red, p)
        stroke.strokeWidth = 7f
        canvas.drawRoundRect(box, 18f, 18f, stroke)
        val inner = RectF(box.left + 12f, box.top + 12f, box.right - 12f, box.bottom - 12f)
        stroke.strokeWidth = 3f
        canvas.drawRoundRect(inner, 12f, 12f, stroke)
        bold.color = alpha(red, p)
        bold.textAlign = Paint.Align.CENTER
        canvas.drawText(stampText, 0f, bold.textSize * 0.36f, bold)
        canvas.restore()
    }

    // ------------------------------------------------------------ captions

    private fun drawCaptions(canvas: Canvas, plan: ScenePlan, t: Double) {
        val seg = plan.timeline.segments.firstOrNull { t >= it.start - 0.05 && t <= it.end + 0.25 }
            ?: return
        val words = seg.words
        if (words.isEmpty()) return
        bold.textSize = 46f
        val spaceW = bold.measureText(" ")
        val maxW = DESIGN_W - 150f
        // greedy wrap into lines of word indices
        val lines = ArrayList<List<Int>>()
        var cur = ArrayList<Int>()
        var curW = 0f
        for (i in words.indices) {
            val ww = bold.measureText(words[i].word)
            val add = if (cur.isEmpty()) ww else ww + spaceW
            if (curW + add > maxW && cur.isNotEmpty()) {
                lines.add(cur)
                cur = ArrayList()
                curW = 0f
            }
            cur.add(i)
            curW += if (cur.size == 1) ww else ww + spaceW
        }
        if (cur.isNotEmpty()) lines.add(cur)
        val shown = lines.takeLast(3)
        val lineH = 66f
        val bandH = shown.size * lineH + 44f
        val band = RectF(45f, DESIGN_H - 120f - bandH, DESIGN_W - 45f, DESIGN_H - 120f)
        fill.color = Color.argb(178, 5, 10, 20)
        canvas.drawRoundRect(band, 28f, 28f, fill)
        var baseline = band.top + 44f + 40f
        for (line in shown) {
            val widths = line.map { bold.measureText(words[it].word) }
            val totalW = widths.sum() + spaceW * (line.size - 1)
            var x = DESIGN_W / 2f + totalW / 2f // RTL start from the right
            for ((k, wi) in line.withIndex()) {
                val wt = words[wi]
                val active = t >= wt.start && t < wt.end
                val spoken = t >= wt.end
                x -= widths[k]
                bold.color = when {
                    active -> plan.accentArgb
                    spoken -> Color.parseColor("#F2F5FA")
                    else -> Color.argb(165, 242, 245, 250)
                }
                bold.textAlign = Paint.Align.LEFT
                canvas.drawText(wt.word, x, baseline, bold)
                if (active) {
                    fill.color = plan.accentArgb
                    canvas.drawRoundRect(
                        RectF(x, baseline + 14f, x + widths[k], baseline + 21f), 4f, 4f, fill
                    )
                }
                x -= spaceW
            }
            baseline += lineH
        }
    }

    private fun drawProgress(canvas: Canvas, plan: ScenePlan, t: Double) {
        val p = clamp01(t / max(0.1, plan.totalDur))
        fill.color = Color.argb(60, 255, 255, 255)
        canvas.drawRect(0f, 0f, DESIGN_W, 10f, fill)
        fill.color = plan.accentArgb
        // RTL progress: fills from the right
        canvas.drawRect(DESIGN_W * (1f - p), 0f, DESIGN_W, 10f, fill)
    }
}
