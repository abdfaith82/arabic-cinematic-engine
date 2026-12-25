package com.abd.cinematicengine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Rect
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
    private var designW = DESIGN_W
    private var designH = DESIGN_H
    var photoBitmap: Bitmap? = null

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
        val p = if (seg != null) clamp01((t - seg.start) / max(1.0, seg.end - seg.start))
            else clamp01(t / 2.2)
        val base = when (plan.config.aspect) {
            AspectKind.VERTICAL -> 0.96f
            AspectKind.SQUARE -> 0.82f
            AspectKind.WIDE -> 0.62f
        }
        val camStyle = blocks[idx].cameraOverride ?: plan.config.cameraStyle
        val zoom = when (camStyle) {
            CameraStyle.PUSH -> base + 0.14f * p
            CameraStyle.PULL -> base + 0.14f * (1f - p)
            CameraStyle.LIVING -> base + 0.02f * sin(t * 0.7).toFloat()
            CameraStyle.ORBIT -> base + 0.05f * p
            CameraStyle.GLIDE -> base + 0.05f * p
        }
        return cy to zoom
    }

    fun draw(canvas: Canvas, width: Int, height: Int, plan: ScenePlan, t: Double) {
        val tf = Fonts.typeface(plan.config.font)
        text.typeface = tf
        bold.typeface = tf
        designW = when (plan.config.aspect) {
            AspectKind.VERTICAL, AspectKind.SQUARE -> 1080f
            AspectKind.WIDE -> 1920f
        }
        designH = when (plan.config.aspect) {
            AspectKind.VERTICAL -> 1920f
            AspectKind.SQUARE, AspectKind.WIDE -> 1080f
        }
        val scale = min(width / designW, height / designH)
        if (plan.config.visualStyle != VisualStyleKind.BOARD) {
            drawStyledFrame(canvas, width, height, plan, t, scale)
            return
        }
        drawBackground(canvas, width, height, plan, t)
        val (cy, zoom) = camera(plan, t)
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        if ((plan.blocks.getOrNull(plan.timeline.segments.indexOfFirst { t >= it.start && t < it.end } + 1)?.cameraOverride ?: plan.config.cameraStyle) == CameraStyle.ORBIT) {
            canvas.rotate((sin(t * 0.35) * 1.1).toFloat())
        }
        canvas.scale(scale * zoom, scale * zoom)
        canvas.translate(-designW / 2f, -cy)
        // visible block range
        val viewTop = cy - designH / 2f / zoom - BLOCK_H
        val viewBottom = cy + designH / 2f / zoom + BLOCK_H
        for ((i, block) in plan.blocks.withIndex()) {
            val top = i * BLOCK_H
            if (top + BLOCK_H < viewTop || top > viewBottom) continue
            drawBlock(canvas, plan, block, i, t)
        }
        canvas.restore()
        drawGradeAndEffects(canvas, width, height, plan, t)
        drawVignette(canvas, width, height, plan)
        canvas.save()
        canvas.scale(scale, scale)
        if (plan.captions) drawCaptions(canvas, plan, t)
        drawLowerThirdAndWatermark(canvas, plan, t)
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
        val scale = min(width / designW, height / designH)
        val (cy, _) = camera(plan, t)
        canvas.save()
        canvas.scale(scale, scale)
        val spacing = 90f
        val offY = -((cy * 0.25f) % spacing)
        when (plan.config.pattern) {
            BackgroundPattern.DOTS -> {
                fill.color = Color.WHITE; fill.alpha = 22
                var y = offY
                while (y < designH + spacing) {
                    var x = spacing / 2f
                    while (x < designW) { canvas.drawCircle(x, y, 3f, fill); x += spacing }
                    y += spacing
                }
            }
            BackgroundPattern.GRID -> {
                stroke.color = Color.argb(26, 255, 255, 255); stroke.strokeWidth = 2f
                var x = 0f; while (x <= designW) { canvas.drawLine(x, 0f, x, designH, stroke); x += spacing }
                var y = offY; while (y < designH + spacing) { canvas.drawLine(0f, y, designW, y, stroke); y += spacing }
            }
            BackgroundPattern.DIAGONAL -> {
                stroke.color = Color.argb(20, 255, 255, 255); stroke.strokeWidth = 3f
                var x = -designH; while (x < designW) { canvas.drawLine(x, designH, x + designH, 0f, stroke); x += 110f }
            }
            BackgroundPattern.NONE -> Unit
        }
        // particles, deterministic positions
        val pCount = when (plan.config.particles) {
            ParticleKind.NONE -> 0; ParticleKind.SPARKS -> 70; ParticleKind.STARS -> 90
            ParticleKind.SNOW -> 80; ParticleKind.DUST -> 42
        }
        for (i in 0 until pCount) {
            val hx = frac(sin(i * 127.1) * 43758.5453)
            val hy = frac(sin(i * 311.7) * 12543.123)
            var px = (hx * designW).toFloat()
            var py = ((hy * designH - cy * 0.45f) % designH).toFloat()
            if (py < 0) py += designH
            val tw = 0.5f + 0.5f * sin(t * 1.3 + i).toFloat()
            when (plan.config.particles) {
                ParticleKind.SPARKS -> {
                    py = (py - (t * 90 + i * 37) % designH).toFloat(); if (py < 0) py += designH
                    fill.color = Color.rgb(255, 170, 60); fill.alpha = (90 + 140 * tw).toInt()
                    canvas.drawCircle(px, py, 2.5f + (i % 3), fill)
                }
                ParticleKind.STARS -> {
                    fill.color = Color.WHITE; fill.alpha = (60 + 170 * tw).toInt()
                    canvas.drawCircle(px, py, 1.8f + (i % 3), fill)
                    if (i % 9 == 0) {
                        stroke.color = Color.argb((90 * tw).toInt(), 255, 255, 255); stroke.strokeWidth = 2f
                        canvas.drawLine(px - 12f, py, px + 12f, py, stroke)
                        canvas.drawLine(px, py - 12f, px, py + 12f, stroke)
                    }
                }
                ParticleKind.SNOW -> {
                    py = ((py + t * 55 + i * 23) % designH).toFloat()
                    px += (sin(t + i) * 18).toFloat()
                    fill.color = Color.WHITE; fill.alpha = (80 + 120 * tw).toInt()
                    canvas.drawCircle(px, py, 3f + (i % 4), fill)
                }
                else -> {
                    fill.color = if (i % 5 == 0) plan.accentArgb else Color.WHITE
                    fill.alpha = (26 + 44 * tw).toInt()
                    canvas.drawCircle(px, py, 2f + (i % 3), fill)
                }
            }
        }
        fill.alpha = 255
        canvas.restore()
    }

    private fun frac(v: Double): Double = v - kotlin.math.floor(v)

    private fun drawVignette(canvas: Canvas, width: Int, height: Int, plan: ScenePlan? = null) {
        ensureShaders(width, height)
        fill.shader = vignetteShader
        fill.alpha = ((plan?.config?.vignette ?: 0.65f).coerceIn(0f, 1.2f) * 255).toInt().coerceIn(0, 255)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        fill.shader = null
    }


    private fun drawGradeAndEffects(canvas: Canvas, width: Int, height: Int, plan: ScenePlan, t: Double) {
        // color grade tint / mono wash
        val tint = when (plan.config.grade) {
            ColorGrade.WARM -> Color.argb(34, 255, 140, 40)
            ColorGrade.COOL -> Color.argb(34, 60, 140, 255)
            ColorGrade.GOLDEN -> Color.argb(42, 255, 190, 60)
            ColorGrade.CINEMATIC -> Color.argb(20, 20, 80, 120)
            ColorGrade.VIVID -> Color.argb(18, 255, 60, 160)
            ColorGrade.MONO -> Color.argb(150, 128, 128, 128)
            ColorGrade.NONE -> 0
        }
        if (tint != 0) {
            fill.color = tint; fill.alpha = Color.alpha(tint)
            if (plan.config.grade == ColorGrade.MONO) {
                val paint = Paint().apply {
                    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                }
                // desaturate via translucent gray is cheap; full saveLayer per frame is costly on phone
                fill.alpha = 90
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            fill.alpha = 255
        }
        // light leak glow top corner, breathing
        if (plan.config.lightLeak) {
            val cx = width * 0.92f; val cy = height * 0.06f
            val r = width * (0.55f + 0.08f * sin(t * 0.8).toFloat())
            val shader = RadialGradient(
                cx, cy, r,
                intArrayOf(Color.argb(70, 255, 180, 80), Color.TRANSPARENT),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
            fill.shader = shader; fill.alpha = 255
            canvas.drawCircle(cx, cy, r, fill)
            fill.shader = null
        }
        // film grain, deterministic per frame
        val grain = plan.config.grain
        if (grain > 0.02f) {
            val frame = (t * 30).toInt()
            val count = (260 * grain).toInt()
            for (i in 0 until count) {
                val hx = frac(sin((i + frame * 131) * 127.1) * 43758.5453)
                val hy = frac(sin((i + frame * 57) * 311.7) * 12543.123)
                fill.color = if (i % 2 == 0) Color.WHITE else Color.BLACK
                fill.alpha = (26 * grain + 10).toInt()
                canvas.drawRect(
                    (hx * width).toFloat(), (hy * height).toFloat(),
                    (hx * width + 2).toFloat(), (hy * height + 2).toFloat(), fill
                )
            }
            fill.alpha = 255
        }
        // transition flash at scene starts
        run {
            for (seg in plan.timeline.segments) {
                val segTransition = plan.blocks.getOrNull(seg.index + 1)?.transitionOverride
                    ?: plan.config.transition
                if (segTransition != TransitionKind.FLASH) continue
                val dt = t - seg.start
                if (dt in 0.0..0.28) {
                    fill.color = Color.argb(((1 - dt / 0.28) * 150).toInt(), 255, 255, 255)
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
                }
            }
            fill.alpha = 255
        }
        // v1.7 unified effects: rain + flash on the beat
        if (plan.config.fxRain) drawRain(canvas, width, height, t, plan.config.sfxIntensity)
        if (plan.config.fxFlashBeat && plan.config.beatSync) {
            val bpm = if (plan.config.beatBpm > 0f) plan.config.beatBpm else plan.config.manualBpm
            val phase = if (plan.config.beatBpm > 0f) plan.config.beatPhase else plan.config.manualPhase
            val period = 60.0 / max(40f, bpm)
            val dt = (t - phase) % period
            if (dt in 0.0..0.16) {
                fill.color = Color.argb(((1 - dt / 0.16) * 90).toInt(), 255, 255, 255)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
                fill.alpha = 255
            }
        }
        // stamp flash
        for (block in plan.blocks) {
            if (block.stampText != null) {
                val dt = t - block.stampAt
                if (dt in 0.0..0.22) {
                    fill.color = Color.argb(((1 - dt / 0.22) * 80).toInt(), 255, 90, 78)
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
                }
            }
        }
        fill.alpha = 255
    }

    private fun drawLowerThirdAndWatermark(canvas: Canvas, plan: ScenePlan, t: Double) {
        val wm = plan.watermark
        if (!wm.isNullOrBlank()) {
            bold.textSize = 36f; bold.textAlign = Paint.Align.LEFT
            bold.color = Color.argb(150, 255, 255, 255)
            canvas.drawText(wm, 42f, 70f, bold)
        }
        val lt = plan.lowerThird
        val seg = plan.timeline.segments.firstOrNull { t >= it.start && t <= it.end }
        if (!lt.isNullOrBlank() && seg != null && seg.index == 0) {
            val p = easeOut(clamp01((t - seg.start) / 0.6))
            val w = min(designW - 160f, bold.measureText(lt) + 260f)
            val x = designW - 60f - w * p
            val y = designH * 0.68f
            fill.color = alpha(plan.accentArgb, 0.95f)
            canvas.drawRoundRect(RectF(x, y, x + w, y + 92f), 18f, 18f, fill)
            bold.textSize = 44f; bold.textAlign = Paint.Align.CENTER
            bold.color = Color.parseColor("#141414")
            canvas.drawText(lt, x + w / 2f, y + 60f, bold)
        }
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
        val transP = clamp01((t - block.revealAt) / 0.7)
        when (block.transitionOverride ?: plan.config.transition) {
            TransitionKind.SLIDE -> canvas.translate((1f - easeOut(transP)) * 260f, 0f)
            TransitionKind.ZOOM -> {
                val sc = 0.86f + 0.14f * easeOut(transP)
                canvas.scale(sc, sc, designW / 2f, centerY)
            }
            else -> canvas.translate(0f, (1f - revealP) * 56f)
        }
        val blockW = min(900f, designW - 120f)
        val rect = RectF(
            designW / 2f - blockW / 2f, centerY - 430f,
            designW / 2f + blockW / 2f, centerY + 430f
        )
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
        if (photoBitmap != null && block.segmentIndex == 1) {
            drawPhotoFrame(canvas, plan, rect, fade, t)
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
        canvas.drawText(plan.endCardText, rect.centerX(), bottom + 84f, text)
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
        val shake = if (p < 1f) sin(p * 40f) * 10f * (1f - p) else 0f
        canvas.translate(rect.centerX() + shake, rect.bottom - 150f + shake * 0.4f)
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


    private fun drawPhotoFrame(canvas: Canvas, plan: ScenePlan, rect: RectF, fade: Float, t: Double) {
        val bmp = photoBitmap ?: return
        val frame = RectF(rect.left + 70f, rect.top + 120f, rect.right - 70f, rect.top + 470f)
        fill.color = alpha(Color.WHITE, fade)
        canvas.drawRoundRect(RectF(frame.left - 14f, frame.top - 14f, frame.right + 14f, frame.bottom + 54f), 20f, 20f, fill)
        val seg = plan.timeline.segments.getOrNull(1)
        val p = if (seg != null) clamp01((t - seg.start) / max(1.0, seg.end - seg.start)) else 0f
        val zoom = 1.0f + 0.12f * p // Ken Burns
        val srcW = (bmp.width / zoom).toInt(); val srcH = (bmp.height / zoom).toInt()
        val srcX = ((bmp.width - srcW) * (0.3f + 0.4f * p)).toInt()
        val srcY = ((bmp.height - srcH) / 2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = (fade * 255).toInt() }
        canvas.save()
        val clip = android.graphics.Path().apply { addRoundRect(frame, 14f, 14f, android.graphics.Path.Direction.CW) }
        canvas.clipPath(clip)
        canvas.drawBitmap(bmp, Rect(srcX, srcY, srcX + srcW, srcY + srcH), frame, paint)
        canvas.restore()
        text.color = alpha(Color.parseColor("#44506A"), fade)
        text.textSize = 32f; text.textAlign = Paint.Align.CENTER
        canvas.drawText("صورة من عندك أو مرخّصة لك", frame.centerX(), frame.bottom + 40f, text)
    }

    // ------------------------------------------------------------ captions

    private fun drawCaptions(canvas: Canvas, plan: ScenePlan, t: Double) {
        val seg = plan.timeline.segments.firstOrNull { t >= it.start - 0.05 && t <= it.end + 0.25 }
            ?: return
        val words = seg.words
        if (words.isEmpty()) return
        bold.textSize = 46f * plan.config.captionSize.scale
        val spaceW = bold.measureText(" ")
        val maxW = designW - 150f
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
        val lineH = 66f * plan.config.captionSize.scale
        val bandH = shown.size * lineH + 44f
        val bandTop = when (plan.config.captionPosition) {
            CaptionPosition.BOTTOM -> designH - 120f - bandH
            CaptionPosition.CENTER -> designH * 0.72f - bandH
            CaptionPosition.TOP -> 90f
        }
        val band = RectF(45f, bandTop, designW - 45f, bandTop + bandH)
        if (plan.config.captionBackground) {
            fill.color = Color.argb(178, 5, 10, 20)
            canvas.drawRoundRect(band, 28f, 28f, fill)
        }
        var baseline = band.top + 44f + 40f
        for (line in shown) {
            val widths = line.map { bold.measureText(words[it].word) }
            val totalW = widths.sum() + spaceW * (line.size - 1)
            var x = designW / 2f + totalW / 2f // RTL start from the right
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
        canvas.drawRect(0f, 0f, designW, 10f, fill)
        fill.color = plan.accentArgb
        canvas.drawRect(designW * (1f - p), 0f, designW, 10f, fill)
    }

    // ------------------------------------------------ v1.7 merged skills
    // Editorial paper / Motion Glass / geometric draw / beat promo,
    // rebuilt in our own code from Abd's adopted reel templates.
    // Safe zones (vertical): content x 90..990, y 260..1520,
    // progress near y 150, karaoke near y 1660.

    private fun drawRain(canvas: Canvas, width: Int, height: Int, t: Double, intensity: Float) {
        stroke.color = Color.argb(120, 170, 210, 255)
        stroke.strokeWidth = max(1.5f, width / 540f)
        stroke.strokeCap = Paint.Cap.ROUND
        val count = (90 * intensity.coerceIn(0.2f, 2f)).toInt()
        for (i in 0 until count) {
            val hx = frac(sin(i * 91.7) * 24634.63)
            val speed = 0.55 + 0.35 * frac(sin(i * 47.3) * 12345.6)
            val x = (hx * (width + 200) - 100).toFloat()
            val y = (((frac(sin(i * 311.7) * 12543.12) + t * speed) % 1.0) * (height + 160) - 80).toFloat()
            val len = height * 0.035f
            canvas.drawLine(x, y, x - len * 0.28f, y + len, stroke)
        }
    }

    private fun beatPulse(plan: ScenePlan, t: Double): Float {
        val bpm = if (plan.config.beatBpm > 0f) plan.config.beatBpm else plan.config.manualBpm
        val phase = if (plan.config.beatBpm > 0f) plan.config.beatPhase else plan.config.manualPhase
        val period = 60.0 / max(40f, bpm)
        val dt = ((t - phase) % period + period) % period
        return (1.0 - min(1.0, dt / 0.22)).toFloat()
    }

    private fun drawStyledFrame(canvas: Canvas, width: Int, height: Int, plan: ScenePlan, t: Double, scale: Float) {
        val style = plan.config.visualStyle
        val seg = plan.timeline.segments.firstOrNull { t >= it.start - 0.05 && t < it.end + 0.3 }
        val block = if (seg != null) plan.blocks.getOrNull(seg.index + 1) else null
        val isIntro = t < plan.timeline.introDur
        val isEnd = t >= plan.timeline.endCardStart
        val heading = when {
            isIntro -> plan.kicker
            isEnd -> plan.brandName
            else -> block?.heading ?: "المشهد"
        }
        val body = when {
            isIntro -> plan.title
            isEnd -> plan.endCardText
            else -> seg?.text ?: plan.title
        }
        val segP = if (seg != null) clamp01((t - seg.start) / max(1.0, seg.end - seg.start)) else clamp01(t / 2.2)
        val reveal = easeOut(clamp01(((seg?.start ?: 0.0).let { t - it }) / 0.55))

        canvas.save()
        canvas.scale(scale, scale)
        if (plan.config.fxShake > 0f) {
            val amp = 14f * plan.config.fxShake
            canvas.translate((sin(t * 47.0) * amp).toFloat(), (cos(t * 39.0) * amp * 0.7f).toFloat())
        }
        val mx = designW * 0.083f
        val contentTop = designH * 0.135f
        val contentBottom = designH * 0.79f
        val card = RectF(mx, contentTop + designH * 0.10f, designW - mx, contentBottom)

        when (style) {
            VisualStyleKind.EDITORIAL_PAPER -> drawEditorial(canvas, plan, t, heading, body, card, reveal, segP, seg?.index ?: 0)
            VisualStyleKind.MOTION_GLASS -> drawGlass(canvas, plan, t, heading, body, card, reveal, seg?.index ?: 0)
            VisualStyleKind.GEOMETRIC -> drawGeometric(canvas, plan, t, heading, body, card, segP, seg?.index ?: 0)
            VisualStyleKind.PROMO_BEAT -> drawPromo(canvas, plan, t, heading, body, card, reveal, seg?.index ?: 0)
            VisualStyleKind.BOARD -> Unit
        }

        // hook title: big in the first 3 seconds, then a quiet header
        val hookP = clamp01(t / 3.0)
        bold.textAlign = Paint.Align.CENTER
        val titleColor = if (style == VisualStyleKind.EDITORIAL_PAPER) Color.parseColor("#22304A") else Color.parseColor("#F2F5FA")
        bold.color = titleColor
        val titleSize = if (t < 3.0) 84f else 52f
        val titleLines = fitLines(plan.title, bold, titleSize, designW - mx * 2 - 40f, 2)
        drawLinesCenter(canvas, titleLines, designW / 2f, contentTop - 30f, bold, bold.textSize * 1.25f)
        if (hookP < 1f) {
            fill.color = plan.accentArgb
            val w = (designW - mx * 2) * (1f - hookP)
            canvas.drawRoundRect(RectF(designW / 2f - w / 2, card.top - 34f, designW / 2f + w / 2, card.top - 22f), 6f, 6f, fill)
        }
        canvas.restore()

        drawGradeAndEffects(canvas, width, height, plan, t)
        drawVignette(canvas, width, height, plan)
        canvas.save()
        canvas.scale(scale, scale)
        if (plan.captions) drawCaptions(canvas, plan, t)
        drawLowerThirdAndWatermark(canvas, plan, t)
        // progress inside the safe zone, near y=150 on vertical
        val p = clamp01(t / max(0.1, plan.totalDur))
        val py = designH * 0.078f
        fill.color = Color.argb(70, 255, 255, 255)
        canvas.drawRoundRect(RectF(mx, py, designW - mx, py + 12f), 6f, 6f, fill)
        fill.color = plan.accentArgb
        canvas.drawRoundRect(RectF(designW - mx - (designW - mx * 2) * p, py, designW - mx, py + 12f), 6f, 6f, fill)
        canvas.restore()
    }

    private fun drawEditorial(canvas: Canvas, plan: ScenePlan, t: Double, heading: String, body: String, card: RectF, reveal: Float, segP: Float, segIndex: Int) {
        fill.color = Color.parseColor("#F7F1E3")
        canvas.drawRect(0f, 0f, designW, designH, fill)
        stroke.color = Color.argb(46, 90, 130, 200); stroke.strokeWidth = 2f
        var gy = 60f
        while (gy < designH) { canvas.drawLine(0f, gy, designW, gy, stroke); gy += 72f }
        stroke.color = Color.argb(120, 255, 90, 78); stroke.strokeWidth = 3f
        canvas.drawLine(designW - 70f, 0f, designW - 70f, designH, stroke)
        canvas.save()
        canvas.translate(0f, (1f - reveal) * 70f)
        fill.color = Color.argb(38, 60, 50, 30)
        canvas.drawRoundRect(RectF(card.left + 10f, card.top + 16f, card.right + 10f, card.bottom + 16f), 26f, 26f, fill)
        fill.color = Color.WHITE
        canvas.drawRoundRect(card, 26f, 26f, fill)
        // heading with highlighter sweep
        bold.color = Color.parseColor("#22304A")
        val hLines = fitLines(heading, bold, 64f, card.width() - 140f, 2)
        val hW = hLines.maxOfOrNull { bold.measureText(it) } ?: 0f
        val sweep = easeOut(clamp01(segP / 0.5))
        fill.color = Color.argb(140, 255, 214, 64)
        val hx = card.centerX() + hW / 2f + 24f
        canvas.drawRoundRect(RectF(hx - (hW + 48f) * sweep, card.top + 54f, hx, card.top + 54f + bold.textSize * 1.5f), 12f, 12f, fill)
        drawLinesCenter(canvas, hLines, card.centerX(), card.top + 56f, bold, bold.textSize * 1.3f)
        // wrong / right / why chip by scene role
        val role = listOf("الغلط", "الصح", "ليش")[segIndex % 3]
        val roleColor = listOf(Color.parseColor("#FF5A4E"), Color.parseColor("#2E9E5B"), Color.parseColor("#E8A020"))[segIndex % 3]
        bold.textSize = 44f
        val chipW = bold.measureText(role) + 64f
        val chip = RectF(card.right - 44f - chipW, card.top + 200f, card.right - 44f, card.top + 272f)
        fill.color = roleColor
        canvas.drawRoundRect(chip, 36f, 36f, fill)
        bold.color = Color.WHITE; bold.textAlign = Paint.Align.CENTER
        canvas.drawText(role, chip.centerX(), chip.centerY() + 16f, bold)
        // check / cross mark drawn by code
        stroke.color = roleColor; stroke.strokeWidth = 14f; stroke.strokeCap = Paint.Cap.ROUND
        val cx = card.left + 110f; val cy = card.top + 236f
        if (segIndex % 3 == 0) {
            canvas.drawLine(cx - 34f, cy - 34f, cx + 34f, cy + 34f, stroke)
            canvas.drawLine(cx + 34f, cy - 34f, cx - 34f, cy + 34f, stroke)
        } else {
            val drawP = easeOut(clamp01(segP / 0.45))
            canvas.drawLine(cx - 42f, cy + 4f, cx - 12f + 30f * drawP, cy + 36f * drawP, stroke)
            if (drawP > 0.4f) canvas.drawLine(cx - 12f, cy + 36f, cx - 12f + 62f * (drawP - 0.4f) / 0.6f, cy + 36f - 78f * (drawP - 0.4f) / 0.6f, stroke)
        }
        text.color = Color.parseColor("#22304A")
        val lines = fitLines(body, text, 58f, card.width() - 150f, 6)
        drawLinesCenter(canvas, lines, card.centerX(), card.top + 320f, text, text.textSize * 1.45f)
        // before / after bars
        val barY = card.bottom - 210f
        val labels = listOf("قبل" to 0.35f, "بعد" to 0.88f)
        for ((i, pair) in labels.withIndex()) {
            val y = barY + i * 86f
            text.color = Color.parseColor("#5A6A8A"); text.textSize = 40f; text.textAlign = Paint.Align.RIGHT
            canvas.drawText(pair.first, card.right - 44f, y + 44f, text)
            val track = RectF(card.left + 60f, y, card.right - 190f, y + 52f)
            fill.color = Color.argb(30, 34, 48, 74)
            canvas.drawRoundRect(track, 26f, 26f, fill)
            fill.color = if (i == 0) Color.parseColor("#B9C2D4") else plan.accentArgb
            val w = track.width() * pair.second * easeOut(clamp01(segP / 0.8))
            canvas.drawRoundRect(RectF(track.right - w, track.top, track.right, track.bottom), 26f, 26f, fill)
        }
        canvas.restore()
        // red stamp
        val stampText = plan.config.stampText ?: "سرّ التعلّم السريع"
        val stampBlock = plan.blocks.firstOrNull { it.stampText != null }
        if (stampBlock == null || t >= stampBlock.stampAt - 0.01) {
            val fake = Block(BlockKind.CARD, segIndex, 0.0, heading, body, "", null, stampText, max(0.0, t - 0.3))
            drawStamp(canvas, fake, RectF(card.left, card.top, card.right, card.bottom + 120f), t)
        }
    }

    private fun drawGlass(canvas: Canvas, plan: ScenePlan, t: Double, heading: String, body: String, card: RectF, reveal: Float, segIndex: Int) {
        fill.color = Color.parseColor("#0B1220")
        canvas.drawRect(0f, 0f, designW, designH, fill)
        for (i in 0..2) {
            val gx = designW * (0.2f + 0.3f * i)
            val gy = designH * (0.18f + 0.16f * i) + (sin(t * 0.6 + i) * 26).toFloat()
            val r = designW * 0.42f
            val shader = RadialGradient(gx, gy, r,
                intArrayOf(alpha(plan.accentArgb, 0.30f), Color.TRANSPARENT),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            fill.shader = shader
            canvas.drawCircle(gx, gy, r, fill)
            fill.shader = null
        }
        stroke.color = Color.argb(26, 255, 255, 255); stroke.strokeWidth = 2f
        var gx2 = 0f
        while (gx2 <= designW) { canvas.drawLine(gx2, 0f, gx2, designH, stroke); gx2 += 90f }
        val dir = if (segIndex % 2 == 0) 1f else -1f
        val wobble = sin(reveal * PI).toFloat() * 10f * (1f - reveal)
        canvas.save()
        canvas.translate(dir * (1f - reveal) * 320f, wobble)
        fill.color = Color.argb(40, 255, 255, 255)
        canvas.drawRoundRect(card, 44f, 44f, fill)
        stroke.color = alpha(plan.accentArgb, 0.9f); stroke.strokeWidth = 3f
        canvas.drawRoundRect(card, 44f, 44f, stroke)
        // diagonal shine passing over the glass
        canvas.save()
        val clip = Path().apply { addRoundRect(card, 44f, 44f, Path.Direction.CW) }
        canvas.clipPath(clip)
        val shineX = card.left - card.width() * 0.4f + (card.width() * 1.8f) * ((t * 0.22) % 1.0).toFloat()
        val shine = Path().apply {
            moveTo(shineX, card.bottom); lineTo(shineX + 190f, card.bottom)
            lineTo(shineX + 190f + card.height() * 0.45f, card.top); lineTo(shineX + card.height() * 0.45f, card.top)
            close()
        }
        fill.color = Color.argb(34, 255, 255, 255)
        canvas.drawPath(shine, fill)
        canvas.restore()
        // number bubble
        fill.color = plan.accentArgb
        canvas.drawCircle(card.right - 96f, card.top + 96f, 56f, fill)
        bold.color = Color.parseColor("#141414"); bold.textSize = 58f; bold.textAlign = Paint.Align.CENTER
        canvas.drawText("${segIndex + 1}", card.right - 96f, card.top + 118f, bold)
        bold.color = plan.accentArgb
        val hLines = fitLines(heading, bold, 62f, card.width() - 280f, 2)
        drawLinesCenter(canvas, hLines, card.centerX() - 40f, card.top + 66f, bold, bold.textSize * 1.3f)
        bold.color = Color.parseColor("#F2F5FA")
        val lines = fitLines(body, bold, 62f, card.width() - 150f, 7)
        val lh = bold.textSize * 1.45f
        drawLinesCenter(canvas, lines, card.centerX(), card.centerY() - (lines.size * lh) / 2f + 90f, bold, lh)
        canvas.restore()
    }

    private fun shapeSegments(name: String): List<List<Pair<Float, Float>>> = when (name) {
        "bridge" -> listOf(
            listOf(0.05f to 0.62f, 0.95f to 0.62f),
            listOf(0.18f to 0.62f, 0.18f to 0.22f, 0.82f to 0.22f, 0.82f to 0.62f),
            listOf(0.18f to 0.22f, 0.34f to 0.62f), listOf(0.5f to 0.22f, 0.5f to 0.62f),
            listOf(0.82f to 0.22f, 0.66f to 0.62f), listOf(0.05f to 0.78f, 0.95f to 0.78f)
        )
        "stairs" -> listOf(
            listOf(0.08f to 0.85f, 0.28f to 0.85f, 0.28f to 0.68f, 0.48f to 0.68f, 0.48f to 0.51f,
                0.68f to 0.51f, 0.68f to 0.34f, 0.88f to 0.34f),
            listOf(0.08f to 0.95f, 0.92f to 0.95f)
        )
        "car" -> listOf(
            listOf(0.08f to 0.66f, 0.14f to 0.5f, 0.3f to 0.46f, 0.42f to 0.3f, 0.66f to 0.3f,
                0.78f to 0.46f, 0.9f to 0.52f, 0.92f to 0.66f),
            listOf(0.08f to 0.66f, 0.92f to 0.66f)
        )
        "plane" -> listOf(
            listOf(0.08f to 0.55f, 0.55f to 0.45f, 0.9f to 0.38f, 0.94f to 0.46f, 0.6f to 0.58f, 0.2f to 0.66f, 0.08f to 0.55f),
            listOf(0.45f to 0.52f, 0.35f to 0.78f, 0.52f to 0.76f, 0.6f to 0.56f),
            listOf(0.14f to 0.58f, 0.08f to 0.34f, 0.2f to 0.4f)
        )
        else -> listOf( // iron gate, Abd's craft
            listOf(0.14f to 0.9f, 0.14f to 0.18f, 0.5f to 0.1f, 0.86f to 0.18f, 0.86f to 0.9f),
            listOf(0.14f to 0.9f, 0.86f to 0.9f), listOf(0.5f to 0.1f, 0.5f to 0.9f),
            listOf(0.32f to 0.15f, 0.32f to 0.9f), listOf(0.68f to 0.15f, 0.68f to 0.9f),
            listOf(0.14f to 0.42f, 0.86f to 0.42f), listOf(0.14f to 0.68f, 0.86f to 0.68f)
        )
    }

    private fun drawGeometric(canvas: Canvas, plan: ScenePlan, t: Double, heading: String, body: String, card: RectF, segP: Float, segIndex: Int) {
        fill.color = Color.parseColor("#0D3B66")
        canvas.drawRect(0f, 0f, designW, designH, fill)
        stroke.color = Color.argb(34, 255, 255, 255); stroke.strokeWidth = 2f
        var gx = 0f
        while (gx <= designW) { canvas.drawLine(gx, 0f, gx, designH, stroke); gx += 72f }
        var gy = 0f
        while (gy <= designH) { canvas.drawLine(0f, gy, designW, gy, stroke); gy += 72f }
        // dark panel with clipped corners
        val cut = 64f
        val panel = Path().apply {
            moveTo(card.left + cut, card.top); lineTo(card.right, card.top)
            lineTo(card.right, card.bottom - cut); lineTo(card.right - cut, card.bottom)
            lineTo(card.left, card.bottom); lineTo(card.left, card.top + cut); close()
        }
        fill.color = Color.argb(215, 8, 28, 52)
        canvas.drawPath(panel, fill)
        stroke.color = Color.argb(200, 255, 255, 255); stroke.strokeWidth = 3f
        canvas.drawPath(panel, stroke)
        bold.color = plan.accentArgb
        val hLines = fitLines(heading, bold, 58f, card.width() - 140f, 2)
        drawLinesCenter(canvas, hLines, card.centerX(), card.top + 52f, bold, bold.textSize * 1.3f)
        val hay = plan.title + " " + body
        val (shape, label) = when {
            listOf("جسر").any { hay.contains(it) } -> "bridge" to "جسر معلّق"
            listOf("درج", "سلّم", "سلم").any { hay.contains(it) } -> "stairs" to "درج"
            listOf("سيارة").any { hay.contains(it) } -> "car" to "سيارة"
            listOf("طيارة", "طائرة").any { hay.contains(it) } -> "plane" to "طيارة"
            else -> "gate" to "بوابة حديد"
        }
        val box = RectF(card.left + 90f, card.top + 240f, card.right - 90f, card.top + 240f + card.height() * 0.42f)
        val segs = shapeSegments(shape)
        val totalLen = segs.sumOf { line ->
            line.zipWithNext().sumOf { (a, b) ->
                val dx = (b.first - a.first) * box.width(); val dy = (b.second - a.second) * box.height()
                kotlin.math.hypot(dx.toDouble(), dy.toDouble())
            }
        }
        var budget = totalLen * easeOut(clamp01(segP / 0.75))
        stroke.color = Color.WHITE; stroke.strokeWidth = 7f; stroke.strokeCap = Paint.Cap.ROUND
        for (line in segs) {
            for ((a, b) in line.zipWithNext()) {
                if (budget <= 0) break
                val ax = box.left + a.first * box.width(); val ay = box.top + a.second * box.height()
                val bx = box.left + b.first * box.width(); val by = box.top + b.second * box.height()
                val len = kotlin.math.hypot((bx - ax).toDouble(), (by - ay).toDouble())
                val f = min(1.0, budget / max(1.0, len)).toFloat()
                canvas.drawLine(ax, ay, ax + (bx - ax) * f, ay + (by - ay) * f, stroke)
                budget -= len
            }
        }
        if (shape == "car") {
            stroke.color = Color.WHITE; stroke.strokeWidth = 6f
            canvas.drawCircle(box.left + box.width() * 0.28f, box.top + box.height() * 0.7f, 42f, stroke)
            canvas.drawCircle(box.left + box.width() * 0.74f, box.top + box.height() * 0.7f, 42f, stroke)
        }
        // measurement line + Arabic name under the element
        val my = box.bottom + 54f
        stroke.color = plan.accentArgb; stroke.strokeWidth = 4f
        canvas.drawLine(box.left, my, box.right, my, stroke)
        canvas.drawLine(box.left, my - 18f, box.left, my + 18f, stroke)
        canvas.drawLine(box.right, my - 18f, box.right, my + 18f, stroke)
        bold.color = Color.WHITE; bold.textSize = 50f; bold.textAlign = Paint.Align.CENTER
        canvas.drawText(label, card.centerX(), my + 84f, bold)
        text.color = Color.parseColor("#D7E6F5")
        val lines = fitLines(body, text, 50f, card.width() - 150f, 4)
        drawLinesCenter(canvas, lines, card.centerX(), my + 130f, text, text.textSize * 1.4f)
    }

    private fun drawPromo(canvas: Canvas, plan: ScenePlan, t: Double, heading: String, body: String, card: RectF, reveal: Float, segIndex: Int) {
        fill.color = Color.parseColor("#14100C")
        canvas.drawRect(0f, 0f, designW, designH, fill)
        val pulse = beatPulse(plan, t)
        val glowR = designW * (0.5f + 0.08f * pulse)
        val shader = RadialGradient(designW / 2f, designH * 0.42f, glowR,
            intArrayOf(alpha(plan.accentArgb, 0.34f), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        fill.shader = shader
        canvas.drawCircle(designW / 2f, designH * 0.42f, glowR, fill)
        fill.shader = null
        canvas.save()
        val pop = (0.94f + 0.06f * reveal) * (1f + 0.022f * pulse)
        canvas.scale(pop, pop, card.centerX(), card.centerY())
        fill.color = Color.parseColor("#221A12")
        canvas.drawRoundRect(card, 48f, 48f, fill)
        stroke.color = alpha(plan.accentArgb, 0.55f + 0.45f * pulse); stroke.strokeWidth = 4f + 4f * pulse
        canvas.drawRoundRect(card, 48f, 48f, stroke)
        bold.textSize = 42f
        val chipLabel = "برومو على الإيقاع"
        val chipW = bold.measureText(chipLabel) + 64f
        val chip = RectF(card.centerX() - chipW / 2, card.top + 48f, card.centerX() + chipW / 2, card.top + 122f)
        fill.color = plan.accentArgb
        canvas.drawRoundRect(chip, 37f, 37f, fill)
        bold.color = Color.parseColor("#141414"); bold.textAlign = Paint.Align.CENTER
        canvas.drawText(chipLabel, chip.centerX(), chip.centerY() + 15f, bold)
        bold.color = plan.accentArgb
        val hLines = fitLines(heading, bold, 66f, card.width() - 140f, 2)
        drawLinesCenter(canvas, hLines, card.centerX(), card.top + 170f, bold, bold.textSize * 1.3f)
        bold.color = Color.parseColor("#F2F5FA")
        val lines = fitLines(body, bold, 66f, card.width() - 150f, 7)
        val lh = bold.textSize * 1.45f
        drawLinesCenter(canvas, lines, card.centerX(), card.centerY() - (lines.size * lh) / 2f + 110f, bold, lh)
        // beat dots: four dots, the current beat lit
        val bpm = if (plan.config.beatBpm > 0f) plan.config.beatBpm else plan.config.manualBpm
        val phase = if (plan.config.beatBpm > 0f) plan.config.beatPhase else plan.config.manualPhase
        val beatIdx = kotlin.math.floor((t - phase) / (60.0 / max(40f, bpm))).toInt()
        for (i in 0..3) {
            val x = card.centerX() + (i - 1.5f) * 92f
            val y = card.bottom - 96f
            val active = ((beatIdx % 4) + 4) % 4 == i
            fill.color = if (active) plan.accentArgb else Color.argb(80, 255, 255, 255)
            canvas.drawCircle(x, y, if (active) 26f + 8f * pulse else 18f, fill)
        }
        text.color = Color.parseColor("#A8B2CD"); text.textSize = 38f; text.textAlign = Paint.Align.CENTER
        canvas.drawText("${bpm.toInt()} نبضة بالدقيقة، القصّات على الضربات", card.centerX(), card.bottom - 170f, text)
        canvas.restore()
    }

}
