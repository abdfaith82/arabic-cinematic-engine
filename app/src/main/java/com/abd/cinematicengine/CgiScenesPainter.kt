package com.abd.cinematicengine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Painter for the v2.0 scene library (sea, mountain valley, city,
 * forest, desert, sky, castle) on the same software 3D rasterizer
 * family as the forge: perspective projection, painter depth sort,
 * shaded boxes/prisms and capsule limbs, original code on Canvas,
 * no external assets. The identical frame code serves the live
 * preview and the 720x1280 background export. Light stylized CGI,
 * not photoreal — that limit is stated inside the wing.
 */

internal fun cgiShade(color: Int, f: Float): Int {
    val r = (((color shr 16) and 0xFF) * f).toInt().coerceIn(0, 255)
    val g = (((color shr 8) and 0xFF) * f).toInt().coerceIn(0, 255)
    val b = ((color and 0xFF) * f).toInt().coerceIn(0, 255)
    return Color.rgb(r, g, b)
}

internal fun cgiMix(c1: Int, c2: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    fun ch(shift: Int): Int {
        val a = (c1 shr shift) and 0xFF
        val b = (c2 shr shift) and 0xFF
        return (a + (b - a) * k).toInt().coerceIn(0, 255)
    }
    return Color.rgb(ch(16), ch(8), ch(0))
}

/**
 * v2.1 cinematic grade shared by every scene incl. the forge:
 * warm/cool split toning, directional light wash, atmospheric
 * haze, vignette and deterministic light film grain. Drawn before
 * the title so text stays clean. Same frame code for preview and
 * export; [CgiQuality.HIGH] only raises grain/texture density.
 */
internal fun cgiCinematicFinish(
    canvas: Canvas, w: Float, h: Float, plan: CgiPlan, t: Float,
    quality: CgiQuality, paint: Paint
) {
    paint.style = Paint.Style.FILL
    // directional wash: light from upper right, shade lower left
    paint.shader = LinearGradient(
        w, 0f, 0f, h,
        Color.argb(30, 255, 236, 200), Color.argb(34, 8, 12, 28),
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w, h, paint)
    // warm highlights / cool shadows split tone
    paint.shader = android.graphics.RadialGradient(
        w * 0.82f, h * 0.16f, w * 1.05f,
        Color.argb(34, 255, 166, 88), Color.TRANSPARENT,
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w, h, paint)
    paint.shader = LinearGradient(
        0f, h * 0.55f, 0f, h,
        Color.TRANSPARENT, Color.argb(38, 36, 62, 96),
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w, h, paint)
    // atmospheric depth haze near the horizon band
    val hazeAlpha = when (plan.timeOfDay) {
        CgiTimeOfDay.DAY -> 26
        CgiTimeOfDay.SUNSET -> 40
        CgiTimeOfDay.NIGHT -> 30
    } + if (plan.weather == CgiWeather.FOG) 46 else 0
    paint.shader = LinearGradient(
        0f, h * 0.34f, 0f, h * 0.68f,
        Color.TRANSPARENT,
        Color.argb(hazeAlpha, 216, 222, 235),
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, h * 0.34f, w, h * 0.68f, paint)
    paint.shader = null
    // deterministic film grain (sparse cells, seeded by frame)
    val frame = (t * CgiQualityModel.EXPORT_FPS).toInt()
    val dots = quality.scaledCount(520)
    val cell = max(1.4f, w / 420f)
    for (i in 0 until dots) {
        val gx = CgiQualityModel.hash01(frame * 100003 + i * 37) * w
        val gy = CgiQualityModel.hash01(frame * 99991 + i * 53 + 7) * h
        val v = CgiQualityModel.grainValue(frame, i % 97, i / 97)
        paint.color = if (v > 127) Color.WHITE else Color.BLACK
        paint.alpha = (quality.grainAlpha * (0.35f +
            0.65f * kotlin.math.abs(v - 127) / 127f)).toInt()
        canvas.drawRect(gx, gy, gx + cell, gy + cell, paint)
    }
    paint.alpha = 255
    // v2.2 multi-source light: scene key + opposite rim + floor AO
    val keyX = when (plan.scene) {
        CgiScene.SEA, CgiScene.SKY -> 0.72f
        CgiScene.CITY, CgiScene.CASTLE -> 0.24f
        else -> 0.66f
    }
    val keyAlpha = when (plan.timeOfDay) {
        CgiTimeOfDay.DAY -> 34
        CgiTimeOfDay.SUNSET -> 48
        CgiTimeOfDay.NIGHT -> 26
    }
    paint.shader = android.graphics.RadialGradient(
        w * keyX, h * 0.20f, w * 0.95f,
        Color.argb(keyAlpha, 255, 196, 120), Color.TRANSPARENT,
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w, h, paint)
    paint.shader = android.graphics.RadialGradient(
        w * (1f - keyX), h * 0.42f, w * 0.80f,
        Color.argb(24, 130, 170, 230), Color.TRANSPARENT,
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w, h, paint)
    paint.shader = LinearGradient(
        0f, h * 0.80f, 0f, h,
        Color.TRANSPARENT, Color.argb(58, 0, 0, 0),
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, h * 0.80f, w, h, paint)
    // vignette
    paint.shader = android.graphics.RadialGradient(
        w / 2f, h / 2f, h * 0.70f,
        Color.TRANSPARENT, Color.argb(118, 0, 0, 0),
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w, h, paint)
    paint.shader = null
}

internal class SceneRaster(
    private val canvas: Canvas,
    val w: Float,
    val h: Float,
    val plan: CgiPlan,
    val t: Float,
    heroX: Float,
    val quality: CgiQuality = CgiQuality.FAST
) {
    /** Texture/particle count for this quality mode. */
    fun n(base: Int): Int = quality.scaledCount(base)
    fun np(base: Int): Int = quality.scaledParticles(base)
    val progress: Float = (t / max(0.1f, plan.durationSec)).coerceIn(0f, 1f)
    private val dollyEase = progress * progress * (3f - 2f * progress)
    private val camZ = when (plan.camera) {
        CgiCamera.WIDE -> 9.8f
        CgiCamera.CLOSE -> 5.4f
        CgiCamera.DOLLY -> 9.4f - 2.9f * dollyEase
    }
    private val targetX = when (plan.camera) {
        CgiCamera.WIDE -> 0f
        CgiCamera.CLOSE -> heroX * 0.72f
        CgiCamera.DOLLY -> heroX * (0.25f + 0.35f * dollyEase)
    }
    private val targetY = when (plan.scene) {
        CgiScene.SKY -> 1.85f
        CgiScene.CITY -> 1.35f
        else -> 1.22f
    }
    private val yaw = -0.06f + 0.04f * sin(t * 0.3f)
    private val focal = h * 1.45f
    private val cx = w * 0.50f
    private val cy = h * 0.60f
    val ambient = when (plan.timeOfDay) {
        CgiTimeOfDay.DAY -> 1.06f
        CgiTimeOfDay.SUNSET -> 0.94f
        CgiTimeOfDay.NIGHT -> 0.74f
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private data class Pt(val x: Float, val y: Float, val depth: Float, val scale: Float)
    private data class Item(val depth: Float, val draw: () -> Unit)
    private val items = mutableListOf<Item>()

    private fun project(p: CgiVec): Pt {
        val dx = p.x - targetX
        val dz = p.z + 0.30f
        val rx = dx * cos(yaw) - dz * sin(yaw)
        val rz = dx * sin(yaw) + dz * cos(yaw)
        val depth = max(0.6f, camZ - rz)
        val scale = focal / depth
        return Pt(cx + rx * scale, cy - (p.y - targetY) * scale, depth, scale)
    }

    fun poly(points: List<CgiVec>, color: Int, alpha: Int = 255) {
        val pts = points.map { project(it) }
        val depth = pts.map { it.depth }.average().toFloat()
        items.add(Item(depth) {
            val path = Path()
            pts.forEachIndexed { i, pt ->
                if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            path.close()
            paint.style = Paint.Style.FILL
            // v2.1 directional light: every face grades light at
            // the top to shade at the bottom instead of flat fill
            val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
            if (maxY - minY > 6f) {
                fun argb(c: Int): Int = Color.argb(
                    alpha, (c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
                paint.shader = LinearGradient(
                    0f, minY, 0f, maxY,
                    argb(cgiShade(color, 1.10f)),
                    argb(cgiShade(color, 0.86f)),
                    Shader.TileMode.CLAMP
                )
            } else {
                paint.color = color; paint.alpha = alpha
            }
            canvas.drawPath(path, paint)
            paint.shader = null
            paint.alpha = 255
        })
    }

    fun box(center: CgiVec, sx: Float, sy: Float, sz: Float, color: Int, light: Float = 1f) {
        val x0 = center.x - sx / 2; val x1 = center.x + sx / 2
        val y0 = center.y - sy / 2; val y1 = center.y + sy / 2
        val z0 = center.z - sz / 2; val z1 = center.z + sz / 2
        poly(listOf(
            CgiVec(x0, y0, z1), CgiVec(x1, y0, z1),
            CgiVec(x1, y1, z1), CgiVec(x0, y1, z1)
        ), cgiShade(color, ambient * light * 0.92f))
        poly(listOf(
            CgiVec(x0, y1, z1), CgiVec(x1, y1, z1),
            CgiVec(x1, y1, z0), CgiVec(x0, y1, z0)
        ), cgiShade(color, ambient * light * 1.14f))
        poly(listOf(
            CgiVec(x1, y0, z1), CgiVec(x1, y0, z0),
            CgiVec(x1, y1, z0), CgiVec(x1, y1, z1)
        ), cgiShade(color, ambient * light * 0.64f))
        poly(listOf(
            CgiVec(x0, y0, z0), CgiVec(x0, y0, z1),
            CgiVec(x0, y1, z1), CgiVec(x0, y1, z0)
        ), cgiShade(color, ambient * light * 0.74f))
        // contact AO at the base + lit top edge (v2.1 realism)
        val aoH = min(0.10f, sy * 0.22f)
        poly(listOf(
            CgiVec(x0, y0, z1 + 0.002f), CgiVec(x1, y0, z1 + 0.002f),
            CgiVec(x1, y0 + aoH, z1 + 0.002f), CgiVec(x0, y0 + aoH, z1 + 0.002f)
        ), 0xFF000000.toInt(), alpha = 52)
        capsule(CgiVec(x0, y1, z1 + 0.002f), CgiVec(x1, y1, z1 + 0.002f),
            0.010f, cgiMix(color, 0xFFFFFFFF.toInt(), 0.45f), alpha = 120)
        // faint surface grain lines on the front face
        val grainLines = n(3)
        for (i in 1..grainLines) {
            val gy = y0 + sy * i / (grainLines + 1f)
            val jitter = (CgiQualityModel.hash01(
                (center.x * 91 + center.y * 57 + i * 13).toInt()) - 0.5f) * sy * 0.05f
            capsule(CgiVec(x0 + sx * 0.04f, gy + jitter, z1 + 0.002f),
                CgiVec(x1 - sx * 0.04f, gy - jitter, z1 + 0.002f),
                0.006f, cgiShade(color, 0.78f), alpha = 70)
        }
    }

    fun capsule(a: CgiVec, b: CgiVec, radius: Float, color: Int, alpha: Int = 255) {
        val pa = project(a); val pb = project(b)
        val depth = (pa.depth + pb.depth) / 2f
        items.add(Item(depth) {
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = max(2f, radius * 2f * pa.scale)
            paint.color = color
            paint.alpha = alpha
            canvas.drawLine(pa.x, pa.y, pb.x, pb.y, paint)
            // cylindrical shading: lit rim offset toward the light
            if (radius >= 0.035f && alpha > 200) {
                val dx = pb.x - pa.x; val dy = pb.y - pa.y
                val len = max(1f, kotlin.math.sqrt(dx * dx + dy * dy))
                val off = paint.strokeWidth * 0.24f
                val ox = -dy / len * off; val oy = dx / len * off - off * 0.4f
                paint.strokeWidth = max(1.5f, paint.strokeWidth * 0.34f)
                paint.color = cgiMix(color, 0xFFFFFFFF.toInt(), 0.30f)
                paint.alpha = 88
                canvas.drawLine(pa.x + ox, pa.y + oy, pb.x + ox, pb.y + oy, paint)
            }
            paint.alpha = 255
        })
    }

    fun disc(center: CgiVec, radius: Float, color: Int, alpha: Int = 255, ry: Float = 1f) {
        val p = project(center)
        items.add(Item(p.depth) {
            paint.style = Paint.Style.FILL
            paint.color = color
            paint.alpha = alpha
            canvas.drawOval(RectF(
                p.x - radius * p.scale, p.y - radius * ry * p.scale,
                p.x + radius * p.scale, p.y + radius * ry * p.scale
            ), paint)
            if (radius >= 0.09f && alpha > 200) {
                paint.color = cgiMix(color, 0xFFFFFFFF.toInt(), 0.38f)
                paint.alpha = 52
                val hr = radius * p.scale * 0.52f
                canvas.drawOval(RectF(
                    p.x - hr * 1.25f, p.y - radius * ry * p.scale * 0.78f,
                    p.x + hr * 0.35f, p.y - radius * ry * p.scale * 0.05f
                ), paint)
            }
            paint.alpha = 255
        })
    }

    fun shadow(center: CgiVec, rx: Float, rz: Float, alpha: Int, groundY: Float = 0.015f) {
        val p = project(CgiVec(center.x, groundY, center.z))
        items.add(Item(p.depth + 0.4f) {
            paint.style = Paint.Style.FILL
            paint.color = Color.BLACK
            // v2.1 multi-layer contact shadow: wide faint penumbra
            // down to a dark contact core, offset from the light
            val layers = quality.shadowLayers
            for (i in layers downTo 1) {
                val f = i.toFloat() / layers
                val grow = 1f + (f - 0.35f) * 0.85f
                paint.alpha = (alpha * (0.16f + 0.84f * (1f - f) *
                    (1f - f))).toInt().coerceIn(4, 255)
                val ox = rx * p.scale * 0.14f * f
                canvas.drawOval(RectF(
                    p.x - rx * grow * p.scale + ox,
                    p.y - rz * grow * p.scale * 0.42f,
                    p.x + rx * grow * p.scale + ox,
                    p.y + rz * grow * p.scale * 0.42f
                ), paint)
            }
            paint.alpha = 255
        })
    }

    fun sky(top: Int, bottom: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    fun flush() {
        items.sortByDescending { it.depth }
        for (item in items) item.draw()
        items.clear()
    }

    fun weatherAndFinish() {
        // Weather drawn over the scene, deterministic per index+time.
        when (plan.weather) {
            CgiWeather.RAIN -> {
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = max(1.5f, w * 0.0035f)
                paint.color = 0xFFBFD8F2.toInt()
                for (i in 0 until np(90)) {
                    val seed = (i * 37 % 100) / 100f
                    val seed2 = (i * 53 % 100) / 100f
                    val x = ((seed + t * 0.06f) % 1f) * w
                    val y = ((seed2 + t * 0.85f) % 1f) * h
                    paint.alpha = 110
                    canvas.drawLine(x, y, x - w * 0.012f, y + h * 0.028f, paint)
                }
                paint.alpha = 255
            }
            CgiWeather.SNOW -> {
                paint.style = Paint.Style.FILL
                paint.color = Color.WHITE
                for (i in 0 until np(80)) {
                    val seed = (i * 41 % 100) / 100f
                    val seed2 = (i * 59 % 100) / 100f
                    val x = ((seed + 0.02f * sin(t + i)) % 1f) * w
                    val y = ((seed2 + t * 0.09f) % 1f) * h
                    paint.alpha = 190
                    canvas.drawCircle(x, y, max(1.5f, w * 0.006f), paint)
                }
                paint.alpha = 255
            }
            CgiWeather.WIND -> {
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = max(1.5f, w * 0.003f)
                paint.color = Color.WHITE
                for (i in 0 until np(26)) {
                    val seed = (i * 47 % 100) / 100f
                    val seed2 = (i * 31 % 100) / 100f
                    val x = ((seed + t * 0.55f) % 1.2f - 0.1f) * w
                    val y = (0.12f + seed2 * 0.7f) * h
                    paint.alpha = 70
                    canvas.drawLine(x, y, x + w * 0.10f, y - h * 0.008f, paint)
                }
                paint.alpha = 255
            }
            CgiWeather.FOG -> {
                paint.style = Paint.Style.FILL
                paint.color = 0xFFD8DEE8.toInt()
                for (i in 0 until 5) {
                    val y = h * (0.30f + i * 0.14f) + 8f * sin(t * 0.4f + i * 1.7f)
                    paint.alpha = 52
                    canvas.drawRect(0f, y, w, y + h * 0.09f, paint)
                }
                paint.alpha = 255
            }
            CgiWeather.CLEAR -> Unit
        }
        // v2.1 cinematic grade + vignette + grain, then title.
        cgiCinematicFinish(canvas, w, h, plan, t, quality, paint)
        paint.style = Paint.Style.FILL
        if (plan.title.isNotBlank()) {
            paint.color = Color.WHITE
            paint.alpha = 235
            paint.textSize = w * 0.052f
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
            paint.setShadowLayer(6f, 0f, 2f, Color.BLACK)
            canvas.drawText(plan.title, w / 2f, h * 0.065f, paint)
            paint.clearShadowLayer()
            paint.alpha = 255
        }
    }
}

object CgiScenesPainter {

    fun heroX(plan: CgiPlan, t: Float): Float {
        val p = (t / max(0.1f, plan.durationSec)).coerceIn(0f, 1f)
        return when (plan.scene) {
            CgiScene.SEA -> -0.25f + 0.5f * p
            CgiScene.MOUNTAIN -> 0.95f // hiker walks the bank path toward camera
            CgiScene.CITY ->
                if (plan.variant == "walker") -1.2f + 2.4f * p
                else -1.25f + 2.5f * p
            CgiScene.FOREST -> -1.05f + 2.1f * p
            CgiScene.DESERT ->
                if (plan.variant == "caravan") -0.95f + 0.85f * p
                else -1.45f + 1.3f * p
            CgiScene.SKY -> -1.2f + 2.4f * p
            CgiScene.CASTLE -> -1.05f + 2.1f * p
            CgiScene.FORGE -> 0f
        }
    }

    fun draw(
        canvas: Canvas, w: Float, h: Float, plan: CgiPlan, timeSec: Float,
        quality: CgiQuality = CgiQuality.FAST
    ) {
        val r = SceneRaster(canvas, w, h, plan, timeSec,
            heroX(plan, timeSec), quality)
        when (plan.scene) {
            CgiScene.SEA -> drawSea(r)
            CgiScene.MOUNTAIN -> drawMountain(r)
            CgiScene.CITY -> drawCity(r)
            CgiScene.FOREST -> drawForest(r)
            CgiScene.DESERT -> drawDesert(r)
            CgiScene.SKY -> drawSky(r)
            CgiScene.CASTLE -> drawCastle(r)
            CgiScene.FORGE -> Unit
        }
        r.flush()
        r.weatherAndFinish()
    }

    // ---------- shared pieces ----------

    private fun skyColors(r: SceneRaster): Pair<Int, Int> = when (r.plan.timeOfDay) {
        CgiTimeOfDay.DAY -> 0xFF7EC3EE.toInt() to 0xFFDFF2FA.toInt()
        CgiTimeOfDay.SUNSET -> 0xFF4A3568.toInt() to 0xFFFF9A5C.toInt()
        CgiTimeOfDay.NIGHT -> 0xFF0D1730.toInt() to 0xFF24304E.toInt()
    }

    private fun sunMoonStars(r: SceneRaster, sunX: Float, sunY: Float) {
        when (r.plan.timeOfDay) {
            CgiTimeOfDay.DAY -> {
                r.disc(CgiVec(sunX, sunY, -3.2f), 0.34f, 0xFFFFE9A0.toInt(), alpha = 110)
                r.disc(CgiVec(sunX, sunY, -3.2f), 0.24f, 0xFFFFD94A.toInt())
            }
            CgiTimeOfDay.SUNSET -> {
                r.disc(CgiVec(sunX, sunY - 0.55f, -3.2f), 0.46f, 0xFFFF8A3A.toInt(), alpha = 110)
                r.disc(CgiVec(sunX, sunY - 0.55f, -3.2f), 0.34f, 0xFFFFA64A.toInt())
            }
            CgiTimeOfDay.NIGHT -> {
                for (i in 0 until 42) {
                    val sx = -2.6f + (i * 37 % 100) / 100f * 5.2f
                    val sy = 2.0f + (i * 53 % 100) / 100f * 1.9f
                    val tw = 0.6f + 0.4f * sin(r.t * 2.4f + i * 1.3f)
                    r.disc(CgiVec(sx, sy, -3.3f), 0.022f, 0xFFF2F4FF.toInt(),
                        alpha = (150 + 90 * tw).toInt())
                }
                r.disc(CgiVec(sunX, sunY, -3.2f), 0.22f, 0xFFF4F0DC.toInt())
                r.disc(CgiVec(sunX + 0.10f, sunY + 0.05f, -3.15f), 0.19f,
                    0xFF16223E.toInt())
            }
        }
    }

    private fun cloud(r: SceneRaster, x: Float, y: Float, z: Float, s: Float) {
        val drift = ((x + r.t * 0.07f + 3.4f) % 6.8f) - 3.4f
        val color = when (r.plan.timeOfDay) {
            CgiTimeOfDay.DAY -> 0xFFFFFFFF.toInt()
            CgiTimeOfDay.SUNSET -> 0xFFF2C4B0.toInt()
            CgiTimeOfDay.NIGHT -> 0xFF3A4664.toInt()
        }
        val cloudShade = cgiShade(color, 0.82f)
        r.disc(CgiVec(drift, y - 0.09f * s, z - 0.02f), 0.36f * s,
            cloudShade, alpha = 205, ry = 0.50f)
        r.disc(CgiVec(drift, y, z), 0.34f * s, color, alpha = 225, ry = 0.55f)
        r.disc(CgiVec(drift + 0.30f * s, y - 0.05f * s, z), 0.26f * s, color,
            alpha = 225, ry = 0.55f)
        r.disc(CgiVec(drift - 0.30f * s, y - 0.06f * s, z), 0.24f * s, color,
            alpha = 225, ry = 0.55f)
        // lit top puffs (v2.1 volume)
        val puff = cgiMix(color, 0xFFFFFFFF.toInt(), 0.35f)
        for (i in 0 until r.n(4)) {
            val px = drift + (CgiQualityModel.hash01(i * 31 +
                (x * 10).toInt()) - 0.5f) * 0.62f * s
            r.disc(CgiVec(px, y + 0.10f * s, z + 0.03f),
                (0.13f + 0.07f * CgiQualityModel.hash01(i * 17)) * s,
                puff, alpha = 150, ry = 0.62f)
        }
    }

    private fun ground(r: SceneRaster, color: Int, horizonZ: Float = -3.0f) {
        r.poly(listOf(
            CgiVec(-4.2f, 0f, 3.4f), CgiVec(4.2f, 0f, 3.4f),
            CgiVec(4.2f, 0f, horizonZ), CgiVec(-4.2f, 0f, horizonZ)
        ), cgiShade(color, r.ambient))
        // foreground filler below the ground's front edge so no sky
        // band shows at the bottom in early (wide) frames
        r.poly(listOf(
            CgiVec(-4.2f, -0.9f, 3.4f), CgiVec(4.2f, -0.9f, 3.4f),
            CgiVec(4.2f, 0f, 3.4f), CgiVec(-4.2f, 0f, 3.4f)
        ), cgiShade(color, r.ambient * 0.92f))
        // v2.1 ground texture: deterministic speckles + tonal
        // patches so large ground planes stop reading flat
        for (i in 0 until r.n(46)) {
            val gx = -3.6f + CgiQualityModel.hash01(i * 41 + 3) * 7.2f
            val gz = horizonZ + 0.3f +
                CgiQualityModel.hash01(i * 59 + 11) * (3.1f - horizonZ)
            val dark = i % 3 != 0
            r.disc(CgiVec(gx, 0.012f, gz),
                0.05f + 0.11f * CgiQualityModel.hash01(i * 23),
                cgiShade(color, r.ambient * if (dark) 0.84f else 1.14f),
                alpha = 96, ry = 0.38f)
        }
        // aerial perspective: pale haze strip at the horizon
        r.poly(listOf(
            CgiVec(-4.2f, 0.02f, horizonZ + 0.85f),
            CgiVec(4.2f, 0.02f, horizonZ + 0.85f),
            CgiVec(4.2f, 0.02f, horizonZ), CgiVec(-4.2f, 0.02f, horizonZ)
        ), 0xFFD8DEEB.toInt(), alpha = 44)
    }

    private fun pine(r: SceneRaster, x: Float, z: Float, s: Float, swayPhase: Float) {
        val sway = 0.03f * s * sin(r.t * 1.1f + swayPhase)
        val trunk = cgiShade(0xFF5E3F22.toInt(), r.ambient)
        val green = cgiShade(0xFF2E6B3E.toInt(), r.ambient)
        val green2 = cgiShade(0xFF3A7D4A.toInt(), r.ambient)
        r.capsule(CgiVec(x, 0f, z), CgiVec(x + sway * 0.4f, 0.55f * s, z),
            0.055f * s, trunk)
        // trunk grain
        r.capsule(CgiVec(x - 0.02f * s, 0.04f, z + 0.04f),
            CgiVec(x + sway * 0.4f - 0.015f * s, 0.5f * s, z + 0.04f),
            0.012f * s, cgiShade(trunk, 0.72f), alpha = 160)
        for (i in 0..2) {
            val baseY = (0.42f + i * 0.42f) * s
            val half = (0.46f - i * 0.11f) * s
            val tipX = x + sway * (0.6f + i * 0.3f)
            r.poly(listOf(
                CgiVec(x - half, baseY, z), CgiVec(x + half, baseY, z),
                CgiVec(tipX, baseY + 0.62f * s, z)
            ), if (i % 2 == 0) green else green2)
            // shaded underside + needle clusters (v2.1)
            r.poly(listOf(
                CgiVec(x - half, baseY, z + 0.02f),
                CgiVec(x + half, baseY, z + 0.02f),
                CgiVec(x + half * 0.55f, baseY + 0.13f * s, z + 0.02f),
                CgiVec(x - half * 0.55f, baseY + 0.13f * s, z + 0.02f)
            ), cgiShade(green, 0.66f), alpha = 150)
            for (k in 0 until r.n(7)) {
                val fx = (CgiQualityModel.hash01(k * 29 + i * 101 +
                    (x * 20).toInt()) - 0.5f) * 1.5f
                val fy = CgiQualityModel.hash01(k * 43 + i * 7)
                r.disc(CgiVec(x + fx * half + sway, baseY +
                    (0.08f + fy * 0.42f) * s, z + 0.05f),
                    0.055f * s, cgiShade(
                        if (k % 3 == 0) 0xFF55A85E.toInt() else green2,
                        r.ambient), alpha = 165, ry = 0.7f)
            }
        }
    }

    private fun roundTree(r: SceneRaster, x: Float, z: Float, s: Float, phase: Float) {
        val sway = 0.04f * s * sin(r.t * 1.0f + phase)
        r.capsule(CgiVec(x, 0f, z), CgiVec(x + sway * 0.5f, 0.85f * s, z),
            0.07f * s, cgiShade(0xFF6B4A2C.toInt(), r.ambient))
        r.capsule(CgiVec(x + sway * 0.5f, 0.7f * s, z),
            CgiVec(x - 0.3f * s + sway, 1.15f * s, z), 0.04f * s,
            cgiShade(0xFF6B4A2C.toInt(), r.ambient))
        r.capsule(CgiVec(x + sway * 0.5f, 0.75f * s, z),
            CgiVec(x + 0.32f * s + sway, 1.2f * s, z), 0.04f * s,
            cgiShade(0xFF6B4A2C.toInt(), r.ambient))
        val leaf = cgiShade(0xFF3E8A4A.toInt(), r.ambient)
        val leaf2 = cgiShade(0xFF55A85E.toInt(), r.ambient)
        r.disc(CgiVec(x + sway, 1.45f * s, z), 0.52f * s, leaf, ry = 0.88f)
        r.disc(CgiVec(x - 0.38f * s + sway, 1.2f * s, z + 0.05f), 0.36f * s, leaf2, ry = 0.88f)
        r.disc(CgiVec(x + 0.40f * s + sway, 1.25f * s, z + 0.05f), 0.38f * s, leaf2, ry = 0.88f)
        r.disc(CgiVec(x + 0.1f * s + sway, 1.62f * s, z + 0.08f), 0.34f * s,
            cgiShade(0xFF6FC273.toInt(), r.ambient), ry = 0.88f)
        // v2.1 leaf clusters: dark core, mid leaves, lit tips
        for (k in 0 until r.n(16)) {
            val ang = CgiQualityModel.hash01(k * 37 + (x * 20).toInt()) *
                6.283f
            val rad = 0.18f + 0.42f * CgiQualityModel.hash01(k * 53 + 5)
            val lx = x + sway + cos(ang) * rad * s
            val ly = (1.38f + sin(ang) * rad * 0.72f) * s
            val lit = sin(ang) > 0.25f
            r.disc(CgiVec(lx, ly, z + 0.10f + 0.03f * (k % 3)),
                (0.075f + 0.05f * CgiQualityModel.hash01(k * 19)) * s,
                cgiShade(when {
                    lit -> 0xFF7CC97E.toInt()
                    k % 3 == 0 -> 0xFF2E6B3E.toInt()
                    else -> 0xFF4E9A56.toInt()
                }, r.ambient), alpha = 175, ry = 0.8f)
        }
        // trunk grain + root flare shadow handled by caller shadows
        r.capsule(CgiVec(x - 0.025f * s, 0.03f, z + 0.05f),
            CgiVec(x + sway * 0.5f - 0.02f * s, 0.8f * s, z + 0.05f),
            0.013f * s, cgiShade(0xFF4A3420.toInt(), r.ambient), alpha = 170)
    }

    private fun bird(r: SceneRaster, x: Float, y: Float, z: Float, s: Float, phase: Float) {
        val flap = sin(r.t * 7f + phase) * 0.10f * s
        val color = cgiShade(0xFF2E3444.toInt(), max(0.55f, r.ambient))
        r.capsule(CgiVec(x - 0.22f * s, y + flap, z), CgiVec(x, y, z),
            0.018f * s, color)
        r.capsule(CgiVec(x, y, z), CgiVec(x + 0.22f * s, y + flap, z),
            0.018f * s, color)
    }

    /**
     * Fixed-identity walking person, profile facing right: swinging
     * legs/arms on [phase], planted feet with lift, head with hair
     * or cap. [baseY] is the ground under the feet.
     */
    private fun person(
        r: SceneRaster, x: Float, baseY: Float, z: Float, s: Float,
        phase: Float, shirt: Int, pants: Int, skin: Int,
        hat: Int? = null, backpack: Int? = null, armReach: Float = 0f
    ) {
        val swing = sin(phase)
        val bob = abs(cos(phase)) * 0.035f * s
        val hip = CgiVec(x, baseY + 0.82f * s + bob, z)
        val chest = CgiVec(x + 0.04f * s, baseY + 1.28f * s + bob, z)
        val head = CgiVec(x + 0.07f * s, baseY + 1.52f * s + bob, z)
        val shirtC = cgiShade(shirt, r.ambient)
        val pantsC = cgiShade(pants, r.ambient)
        val skinC = cgiShade(skin, r.ambient)
        // legs: near leg swings forward, far leg back, knees bend
        for ((side, sign, shadeF) in listOf(
            Triple(0.07f, 1f, 1f), Triple(-0.07f, -1f, 0.82f)
        )) {
            val footX = x + swing * sign * 0.30f * s
            val lift = max(0f, cos(phase) * sign) * 0.10f * s
            val foot = CgiVec(footX, baseY + 0.03f * s + lift, z + side * s)
            val knee = CgiVec(
                (hip.x + footX) / 2f + 0.07f * s,
                baseY + 0.44f * s + lift * 0.5f, z + side * s
            )
            r.capsule(hip + CgiVec(0f, 0f, side * s), knee, 0.075f * s,
                cgiShade(pantsC, shadeF))
            r.capsule(knee, foot, 0.058f * s, cgiShade(pantsC, shadeF))
            r.box(foot + CgiVec(0.06f * s, -0.01f * s, 0f),
                0.20f * s, 0.06f * s, 0.09f * s,
                cgiShade(0xFF2E2118.toInt(), r.ambient))
        }
        if (backpack != null) {
            r.box(CgiVec(x - 0.16f * s, baseY + 1.10f * s + bob, z),
                0.17f * s, 0.40f * s, 0.27f * s, backpack)
        }
        r.capsule(hip, chest, 0.155f * s, shirtC)
        // arms swing opposite to the same-side leg
        for ((side, sign, shadeF) in listOf(
            Triple(0.10f, -1f, 1f), Triple(-0.10f, 1f, 0.85f)
        )) {
            val shoulder = chest + CgiVec(0f, -0.03f * s, side * s)
            val hand = if (armReach != 0f && side > 0f)
                CgiVec(x + armReach * s, baseY + 1.02f * s + bob, z + side * s)
            else CgiVec(
                x + swing * sign * 0.24f * s,
                baseY + 0.86f * s + bob, z + side * s
            )
            val elbow = CgiVec(
                (shoulder.x + hand.x) / 2f - 0.05f * s,
                (shoulder.y + hand.y) / 2f, z + side * s
            )
            r.capsule(shoulder, elbow, 0.060f * s, cgiShade(shirtC, shadeF))
            r.capsule(elbow, hand, 0.047f * s, cgiShade(skinC, shadeF))
            r.disc(hand, 0.052f * s, cgiShade(skinC, shadeF))
            if (side > 0f) {
                // fingers on the near hand (v2.1)
                for (f in 0..2) {
                    r.capsule(hand + CgiVec(0.03f * s,
                        (0.02f - f * 0.028f) * s, 0.045f * s),
                        hand + CgiVec(0.085f * s,
                            (0.005f - f * 0.028f) * s, 0.045f * s),
                        0.013f * s, cgiShade(skinC, shadeF * 0.94f))
                }
            }
        }
        // clothing folds + waist seam + collar (v2.1)
        for (f in 0..2) {
            val fx = x + (-0.07f + f * 0.07f) * s
            r.capsule(CgiVec(fx, baseY + 1.24f * s + bob, z + 0.13f * s),
                CgiVec(fx + 0.02f * s, baseY + 0.88f * s + bob, z + 0.14f * s),
                0.012f * s, cgiShade(shirtC, 0.74f), alpha = 150)
        }
        r.capsule(CgiVec(x - 0.13f * s, baseY + 0.86f * s + bob, z + 0.12f * s),
            CgiVec(x + 0.15f * s, baseY + 0.86f * s + bob, z + 0.12f * s),
            0.018f * s, cgiShade(pantsC, 0.8f))
        r.capsule(chest + CgiVec(-0.08f * s, 0.10f * s, 0.10f * s),
            chest + CgiVec(0.10f * s, 0.13f * s, 0.10f * s),
            0.020f * s, cgiShade(shirtC, 0.82f))
        r.disc(head, 0.145f * s, skinC)
        // hair cap / hat, nose, eye
        r.disc(head + CgiVec(-0.02f * s, 0.055f * s, 0.03f * s), 0.135f * s,
            cgiShade(hat ?: 0xFF3A2A1E.toInt(), r.ambient), ry = 0.72f)
        if (hat != null) {
            r.capsule(head + CgiVec(0.02f * s, 0.09f * s, 0.05f * s),
                head + CgiVec(0.24f * s, 0.07f * s, 0.05f * s), 0.028f * s,
                cgiShade(hat, r.ambient))
        }
        r.disc(head + CgiVec(0.13f * s, -0.01f * s, 0.06f * s), 0.030f * s, skinC)
        r.disc(head + CgiVec(0.085f * s, 0.03f * s, 0.10f * s), 0.016f * s,
            0xFF1A1410.toInt())
        // v2.1 face: cheek shade, ear, brow, eye glint, hair strands
        r.disc(head + CgiVec(0.055f * s, -0.045f * s, 0.105f * s),
            0.045f * s, cgiShade(skinC, 0.90f), alpha = 120, ry = 0.8f)
        r.disc(head + CgiVec(-0.015f * s, 0.0f, 0.125f * s), 0.032f * s,
            cgiShade(skinC, 0.94f), ry = 1.15f)
        r.capsule(head + CgiVec(0.045f * s, 0.075f * s, 0.11f * s),
            head + CgiVec(0.115f * s, 0.068f * s, 0.11f * s),
            0.011f * s, cgiShade(0xFF3A2A1E.toInt(), r.ambient))
        r.disc(head + CgiVec(0.090f * s, 0.036f * s, 0.115f * s),
            0.006f * s, 0xFFFFFFFF.toInt())
        if (hat == null) {
            for (k in 0..3) {
                r.capsule(head + CgiVec((-0.11f + k * 0.055f) * s,
                    0.115f * s, 0.09f * s),
                    head + CgiVec((-0.13f + k * 0.06f) * s,
                        0.02f * s, 0.09f * s),
                    0.012f * s, cgiShade(0xFF2E2118.toInt(), r.ambient),
                    alpha = 170)
            }
        }
    }

    // ---------- v2.1 procedural texture helpers ----------

    /** Stone courses with per-block tint, cracks and stains. */
    private fun stoneTexture(
        r: SceneRaster, x0: Float, x1: Float, y0: Float, y1: Float,
        z: Float, base: Int, rows: Int
    ) {
        val rowH = (y1 - y0) / rows
        for (row in 0 until rows) {
            val y = y0 + row * rowH
            r.capsule(CgiVec(x0, y, z), CgiVec(x1, y, z), 0.011f,
                cgiShade(base, r.ambient * 0.66f), alpha = 170)
            val cols = r.n(5)
            for (c in 0..cols) {
                val bx = x0 + (x1 - x0) * c / cols +
                    if (row % 2 == 0) 0f else (x1 - x0) / cols / 2f
                if (bx > x1) continue
                r.capsule(CgiVec(bx, y, z), CgiVec(bx, y + rowH, z),
                    0.009f, cgiShade(base, r.ambient * 0.72f), alpha = 150)
                val tint = 0.92f + 0.16f *
                    CgiQualityModel.hash01(row * 71 + c * 37)
                r.poly(listOf(
                    CgiVec(bx + 0.015f, y + 0.015f, z - 0.002f),
                    CgiVec(min(x1, bx + (x1 - x0) / cols) - 0.015f,
                        y + 0.015f, z - 0.002f),
                    CgiVec(min(x1, bx + (x1 - x0) / cols) - 0.015f,
                        y + rowH - 0.015f, z - 0.002f),
                    CgiVec(bx + 0.015f, y + rowH - 0.015f, z - 0.002f)
                ), cgiShade(base, r.ambient * tint), alpha = 88)
            }
        }
        // cracks + damp stains, deterministic
        for (i in 0 until r.n(4)) {
            var cx = x0 + CgiQualityModel.hash01(i * 43 + 9) * (x1 - x0)
            var cy = y1 - CgiQualityModel.hash01(i * 29) * (y1 - y0) * 0.4f
            for (k in 0..3) {
                val nx = cx + (CgiQualityModel.hash01(i * 17 + k * 7) - 0.5f) * 0.14f
                val ny = cy - rowH * 0.55f
                r.capsule(CgiVec(cx, cy, z + 0.004f), CgiVec(nx, ny, z + 0.004f),
                    0.007f, cgiShade(base, r.ambient * 0.5f), alpha = 180)
                cx = nx; cy = ny
            }
            r.disc(CgiVec(x0 + CgiQualityModel.hash01(i * 61) * (x1 - x0),
                y0 + 0.18f, z + 0.003f), 0.16f,
                cgiShade(base, r.ambient * 0.62f), alpha = 66, ry = 1.5f)
        }
    }

    /** Wood planks: grain lines, knots, plank seams. */
    private fun woodTexture(
        r: SceneRaster, x0: Float, x1: Float, y0: Float, y1: Float,
        z: Float, base: Int
    ) {
        val lines = r.n(5)
        for (i in 0..lines) {
            val y = y0 + (y1 - y0) * i / lines
            val wob = (CgiQualityModel.hash01(i * 31 + 4) - 0.5f) * 0.03f
            r.capsule(CgiVec(x0, y, z), CgiVec(x1, y + wob, z), 0.008f,
                cgiShade(base, r.ambient * 0.68f), alpha = 150)
        }
        for (i in 0 until r.n(3)) {
            val kx = x0 + CgiQualityModel.hash01(i * 47 + 2) * (x1 - x0)
            val ky = y0 + CgiQualityModel.hash01(i * 53 + 8) * (y1 - y0)
            r.disc(CgiVec(kx, ky, z + 0.003f), 0.028f,
                cgiShade(base, r.ambient * 0.55f), alpha = 190, ry = 0.75f)
            r.disc(CgiVec(kx, ky, z + 0.004f), 0.014f,
                cgiShade(base, r.ambient * 0.4f), alpha = 200, ry = 0.75f)
        }
    }

    /** Short fur/feather strokes over a body span. */
    private fun furStrokes(
        r: SceneRaster, x: Float, y: Float, z: Float, s: Float,
        color: Int, count: Int = 12
    ) {
        for (i in 0 until r.n(count)) {
            val fx = x + (CgiQualityModel.hash01(i * 39 + 1) - 0.5f) * 0.78f * s
            val fy = y + (CgiQualityModel.hash01(i * 57 + 6) - 0.5f) * 0.30f * s
            r.capsule(CgiVec(fx, fy, z), CgiVec(fx + 0.07f * s,
                fy - 0.025f * s, z), 0.009f * s,
                cgiShade(color, r.ambient * 0.78f), alpha = 130)
        }
    }

    // ---------- sea ----------

    private fun drawSea(r: SceneRaster) {
        val (top, bottom) = skyColors(r)
        r.sky(top, bottom)
        sunMoonStars(r, 1.55f, 3.05f)
        cloud(r, -1.6f, 3.15f, -3.0f, 1f)
        cloud(r, 0.7f, 3.45f, -3.1f, 0.8f)
        // distant island hills
        r.poly(listOf(
            CgiVec(-4.2f, 0.62f, -2.9f), CgiVec(-2.2f, 1.35f, -2.9f),
            CgiVec(-0.9f, 0.62f, -2.9f)
        ), cgiShade(0xFF4A6B5E.toInt(), r.ambient))
        r.poly(listOf(
            CgiVec(1.6f, 0.62f, -2.9f), CgiVec(3.1f, 1.15f, -2.9f),
            CgiVec(4.2f, 0.62f, -2.9f)
        ), cgiShade(0xFF55755F.toInt(), r.ambient))
        // sea surface
        val seaColor = when (r.plan.timeOfDay) {
            CgiTimeOfDay.DAY -> 0xFF1E7FA8.toInt()
            CgiTimeOfDay.SUNSET -> 0xFF2E5E8A.toInt()
            CgiTimeOfDay.NIGHT -> 0xFF16324E.toInt()
        }
        // two sea bands so depth sort puts the hull between them:
        // back band behind the boat, front band over its waterline
        r.poly(listOf(
            CgiVec(-4.2f, 0.62f, 0.8f), CgiVec(4.2f, 0.62f, 0.8f),
            CgiVec(4.2f, 0.62f, -2.9f), CgiVec(-4.2f, 0.62f, -2.9f)
        ), cgiShade(seaColor, r.ambient))
        r.poly(listOf(
            CgiVec(-4.2f, 0.62f, 6.0f), CgiVec(4.2f, 0.62f, 6.0f),
            CgiVec(4.2f, 0.62f, 0.8f), CgiVec(-4.2f, 0.62f, 0.8f)
        ), cgiShade(seaColor, r.ambient * 0.96f))
        // sun glitter path
        if (r.plan.timeOfDay != CgiTimeOfDay.NIGHT) {
            for (i in 0 until r.np(16)) {
                val gz = -2.2f + i * (4.4f / r.np(16))
                val gx = 1.35f + 0.14f * sin(r.t * 2.2f + i * 1.9f)
                val gw = 0.16f + i * 0.045f
                r.capsule(CgiVec(gx - gw, 0.64f, gz), CgiVec(gx + gw, 0.64f, gz),
                    0.020f, 0xFFFFC46B.toInt(), alpha = 150)
            }
        }
        // moving wave crests (rows drift toward the camera)
        for (row in 0..5) {
            val wz = -2.1f + row * 0.78f
            for (i in 0..6) {
                val wx = -2.7f + i * 0.9f +
                    ((r.t * 0.35f + row * 0.37f) % 0.9f)
                val lift = 0.03f * sin(r.t * 2.4f + i * 1.7f + row)
                r.capsule(
                    CgiVec(wx - 0.20f, 0.65f + lift, wz),
                    CgiVec(wx + 0.20f, 0.65f + lift, wz),
                    0.022f, cgiShade(0xFFDFF4FA.toInt(), r.ambient), alpha = 190
                )
            }
        }
        // moon glitter at night + scattered foam flecks (v2.1)
        if (r.plan.timeOfDay == CgiTimeOfDay.NIGHT) {
            for (i in 0 until r.np(12)) {
                val gz = -2.0f + i * 0.36f
                val gx = 1.45f + 0.16f * sin(r.t * 2f + i * 2.3f)
                r.capsule(CgiVec(gx - 0.14f, 0.64f, gz),
                    CgiVec(gx + 0.14f, 0.64f, gz), 0.016f,
                    0xFFDCE8F8.toInt(), alpha = 130)
            }
        }
        for (i in 0 until r.np(22)) {
            val fx = -3.2f + CgiQualityModel.hash01(i * 41) * 6.4f +
                0.2f * sin(r.t * 1.4f + i)
            val fz = -2.2f + CgiQualityModel.hash01(i * 67) * 4.6f
            r.capsule(CgiVec(fx - 0.09f, 0.645f, fz),
                CgiVec(fx + 0.09f, 0.645f, fz), 0.013f,
                cgiShade(0xFFEAF6FC.toInt(), r.ambient), alpha = 120)
        }
        val hx = heroX(r.plan, r.t)
        // hull reflection: broken dark streaks under the boat
        for (i in 0 until r.n(7)) {
            val rz = 0.55f + i * 0.22f
            val rw = 0.75f - i * 0.07f
            val sway = 0.08f * sin(r.t * 2.6f + i * 1.8f)
            r.capsule(CgiVec(hx - rw + sway, 0.635f, rz),
                CgiVec(hx + rw + sway, 0.635f, rz), 0.028f,
                cgiShade(0xFF3A2415.toInt(), r.ambient), alpha = 84 - i * 8)
        }
        // bob on the same 1.6s period as the wave sound swell
        val bob = 0.055f * sin(2f * PI.toFloat() * r.t / 1.6f)
        val roll = 0.05f * sin(2f * PI.toFloat() * r.t / 1.6f + 0.8f)
        r.shadow(CgiVec(hx, 0f, 0.1f), 0.95f, 0.5f, 70, groundY = 0.63f)
        if (r.plan.variant == "boat") {
            drawBoat(r, hx, bob, roll)
        } else {
            drawShip(r, hx, bob, roll)
        }
        // foreground wave humps
        for (i in 0..3) {
            val fx = -2.4f + i * 1.6f + 0.25f * sin(r.t * 1.3f + i * 2f)
            r.disc(CgiVec(fx, 0.26f, 2.3f), 0.85f,
                cgiShade(seaColor, r.ambient * 1.22f), alpha = 205, ry = 0.36f)
            r.capsule(CgiVec(fx - 0.5f, 0.62f, 2.3f), CgiVec(fx + 0.5f, 0.62f, 2.3f),
                0.03f, cgiShade(0xFFDFF4FA.toInt(), r.ambient), alpha = 200)
        }
        bird(r, -1.3f + 0.25f * sin(r.t * 0.5f), 2.85f, -1.6f, 1f, 0f)
        bird(r, 1.15f + 0.2f * cos(r.t * 0.4f), 3.15f, -1.9f, 0.8f, 2.1f)
        bird(r, -0.4f, 3.3f, -2.2f, 0.65f, 4f)
    }

    private fun drawShip(r: SceneRaster, hx: Float, bob: Float, roll: Float) {
        val hullY = 0.86f + bob
        val wood = 0xFF7A4A28.toInt()
        val woodDark = 0xFF5E3820.toInt()
        // hull with raised bow/stern, roll lifts one end
        r.poly(listOf(
            CgiVec(hx - 0.95f, hullY + 0.30f - roll, 0.28f),
            CgiVec(hx + 0.95f, hullY + 0.38f + roll, 0.28f),
            CgiVec(hx + 0.68f, hullY - 0.22f + roll, 0.28f),
            CgiVec(hx - 0.62f, hullY - 0.22f - roll, 0.28f)
        ), cgiShade(wood, r.ambient))
        r.poly(listOf(
            CgiVec(hx - 0.95f, hullY + 0.30f - roll, 0.28f),
            CgiVec(hx + 0.95f, hullY + 0.38f + roll, 0.28f),
            CgiVec(hx + 0.90f, hullY + 0.20f + roll, 0.28f),
            CgiVec(hx - 0.88f, hullY + 0.13f - roll, 0.28f)
        ), cgiShade(0xFFB03A2A.toInt(), r.ambient))
        woodTexture(r, hx - 0.88f, hx + 0.88f, hullY - 0.18f,
            hullY + 0.24f, 0.295f, wood)
        // metal hull band + rivets catching light
        r.capsule(CgiVec(hx - 0.80f, hullY - 0.05f, 0.30f),
            CgiVec(hx + 0.80f, hullY + 0.03f, 0.30f), 0.016f,
            cgiShade(0xFF9AA2AE.toInt(), r.ambient), alpha = 170)
        for (i in 0 until r.n(8)) {
            r.disc(CgiVec(hx - 0.72f + i * 0.2f,
                hullY - 0.04f + i * 0.01f, 0.31f), 0.014f,
                0xFFD8DEE8.toInt(), alpha = 190)
        }
        r.box(CgiVec(hx - 0.55f, hullY + 0.42f, 0f), 0.42f, 0.30f, 0.5f, woodDark)
        // mast + fluttering sail
        val mastTop = CgiVec(hx + 0.08f, hullY + 1.95f, 0f)
        r.capsule(CgiVec(hx + 0.08f, hullY + 0.25f, 0f), mastTop, 0.035f,
            cgiShade(woodDark, r.ambient))
        val flutter = 0.10f * sin(r.t * 3.2f)
        r.poly(listOf(
            CgiVec(hx + 0.12f, hullY + 1.88f, 0.02f),
            CgiVec(hx + 0.12f, hullY + 0.55f, 0.02f),
            CgiVec(hx + 0.78f + flutter, hullY + 0.62f, 0.02f)
        ), cgiShade(0xFFF6EFE0.toInt(), r.ambient))
        r.poly(listOf(
            CgiVec(hx + 0.04f, hullY + 1.70f, -0.02f),
            CgiVec(hx - 0.55f - flutter, hullY + 0.70f, -0.02f),
            CgiVec(hx + 0.04f, hullY + 0.60f, -0.02f)
        ), cgiShade(0xFFEADFC8.toInt(), r.ambient))
        // sail seams + cloth shading folds (v2.1)
        for (i in 1..r.n(4)) {
            val f = i / (r.n(4) + 1f)
            r.capsule(CgiVec(hx + 0.13f, hullY + 0.55f + f * 1.25f, 0.045f),
                CgiVec(hx + 0.13f + f * 0.58f + flutter * f,
                    hullY + 0.58f + f * 0.55f, 0.045f),
                0.009f, cgiShade(0xFFCBBFA4.toInt(), r.ambient), alpha = 165)
        }
        r.poly(listOf(
            CgiVec(hx + 0.12f, hullY + 1.88f, 0.04f),
            CgiVec(hx + 0.30f, hullY + 1.20f, 0.04f),
            CgiVec(hx + 0.12f, hullY + 0.55f, 0.04f)
        ), cgiShade(0xFFD8CCB2.toInt(), r.ambient), alpha = 110)
        // rigging lines
        r.capsule(mastTop, CgiVec(hx + 0.92f, hullY + 0.34f, 0.1f), 0.010f,
            cgiShade(0xFF6B543A.toInt(), r.ambient), alpha = 180)
        r.capsule(mastTop, CgiVec(hx - 0.92f, hullY + 0.28f, 0.1f), 0.010f,
            cgiShade(0xFF6B543A.toInt(), r.ambient), alpha = 180)
        // flag
        val flagWave = 0.05f * sin(r.t * 6f)
        r.poly(listOf(
            mastTop, mastTop + CgiVec(0.34f, 0.05f + flagWave, 0f),
            mastTop + CgiVec(0f, -0.16f, 0f)
        ), cgiShade(0xFFB03A2A.toInt(), r.ambient))
        // fixed sailor holding the rope, feet on deck
        person(r, hx - 0.28f, hullY + 0.28f, 0.30f, 0.62f,
            phase = 0.6f + 0.25f * sin(r.t * 1.6f),
            shirt = 0xFFF0E6D2.toInt(), pants = 0xFF2E4A6B.toInt(),
            skin = 0xFFE8B088.toInt(), hat = 0xFFB03A2A.toInt(),
            armReach = 0.55f)
        r.capsule(CgiVec(hx + 0.06f, hullY + 0.92f, 0.30f),
            CgiVec(hx + 0.08f, hullY + 1.85f, 0.05f), 0.014f,
            cgiShade(0xFF8A6A44.toInt(), r.ambient))
        // bow wake foam
        for (i in 0..3) {
            val wx = hx + 0.85f + i * 0.22f
            r.capsule(CgiVec(wx - 0.14f, 0.65f, 0.35f + i * 0.05f),
                CgiVec(wx + 0.14f, 0.65f, 0.35f + i * 0.05f), 0.025f,
                cgiShade(0xFFFFFFFF.toInt(), r.ambient), alpha = 210 - i * 40)
        }
    }

    private fun drawBoat(r: SceneRaster, hx: Float, bob: Float, roll: Float) {
        val hullY = 0.78f + bob
        r.poly(listOf(
            CgiVec(hx - 0.78f, hullY + 0.26f - roll, 0.25f),
            CgiVec(hx + 0.82f, hullY + 0.34f + roll, 0.25f),
            CgiVec(hx + 0.55f, hullY - 0.18f + roll, 0.25f),
            CgiVec(hx - 0.50f, hullY - 0.18f - roll, 0.25f)
        ), cgiShade(0xFF8A5A33.toInt(), r.ambient))
        r.poly(listOf(
            CgiVec(hx - 0.78f, hullY + 0.26f - roll, 0.25f),
            CgiVec(hx + 0.82f, hullY + 0.34f + roll, 0.25f),
            CgiVec(hx + 0.76f, hullY + 0.16f + roll, 0.25f),
            CgiVec(hx - 0.72f, hullY + 0.09f - roll, 0.25f)
        ), cgiShade(0xFFF0E6D2.toInt(), r.ambient))
        woodTexture(r, hx - 0.70f, hx + 0.74f, hullY - 0.14f,
            hullY + 0.20f, 0.265f, 0xFF8A5A33.toInt())
        // fisherman rowing: torso rocks, oar dips on the bob period
        val rock = 0.10f * sin(2f * PI.toFloat() * r.t / 1.6f + 0.5f)
        val seatY = hullY + 0.30f
        val hip = CgiVec(hx - 0.05f, seatY + 0.28f, 0.28f)
        val chest = CgiVec(hx + 0.02f + rock, seatY + 0.72f, 0.28f)
        val head = CgiVec(hx + 0.05f + rock, seatY + 0.96f, 0.28f)
        r.capsule(hip, CgiVec(hx + 0.22f, seatY + 0.22f, 0.34f), 0.065f,
            cgiShade(0xFF33404F.toInt(), r.ambient))
        r.capsule(CgiVec(hx + 0.22f, seatY + 0.22f, 0.34f),
            CgiVec(hx + 0.40f, seatY + 0.02f, 0.34f), 0.052f,
            cgiShade(0xFF33404F.toInt(), r.ambient))
        r.capsule(hip, chest, 0.14f, cgiShade(0xFFD98A2B.toInt(), r.ambient))
        val hand = CgiVec(hx + 0.34f + rock * 1.6f, seatY + 0.48f, 0.42f)
        r.capsule(chest, hand, 0.055f, cgiShade(0xFFE8B088.toInt(), r.ambient))
        r.disc(head, 0.135f, cgiShade(0xFFE8B088.toInt(), r.ambient))
        r.disc(head + CgiVec(0f, 0.07f, 0.02f), 0.15f,
            cgiShade(0xFFE8C86B.toInt(), r.ambient), ry = 0.45f)
        // oar into the water + splash ring at the dip
        val blade = CgiVec(hx + 0.72f + rock * 2.2f, 0.60f, 0.55f)
        r.capsule(hand, blade, 0.028f, cgiShade(0xFF8A5A33.toInt(), r.ambient))
        r.disc(blade + CgiVec(0f, 0.03f, 0f), 0.16f,
            cgiShade(0xFFFFFFFF.toInt(), r.ambient), alpha = 150, ry = 0.35f)
        // fish basket + lantern at the bow
        r.box(CgiVec(hx - 0.48f, hullY + 0.32f, 0.2f), 0.34f, 0.24f, 0.34f,
            0xFF9A6A3A.toInt())
        r.capsule(CgiVec(hx + 0.72f, hullY + 0.30f, 0.2f),
            CgiVec(hx + 0.72f, hullY + 0.72f, 0.2f), 0.022f,
            cgiShade(0xFF5E3820.toInt(), r.ambient))
        r.disc(CgiVec(hx + 0.72f, hullY + 0.80f, 0.2f), 0.075f,
            if (r.plan.timeOfDay == CgiTimeOfDay.DAY)
                cgiShade(0xFFFFE9A0.toInt(), r.ambient)
            else 0xFFFFB84A.toInt())
    }

    // ---------- mountain valley ----------

    private fun drawMountain(r: SceneRaster) {
        val (top, bottom) = skyColors(r)
        r.sky(top, bottom)
        sunMoonStars(r, -1.6f, 3.2f)
        cloud(r, 1.2f, 3.3f, -3.0f, 0.9f)
        cloud(r, -0.6f, 3.55f, -3.1f, 0.7f)
        // peaks with snow caps
        val peaks = listOf(
            Triple(-2.5f, 2.9f, 0xFF5E7086.toInt()),
            Triple(-0.7f, 3.5f, 0xFF6B7F96.toInt()),
            Triple(1.1f, 3.1f, 0xFF5E7086.toInt()),
            Triple(2.7f, 2.6f, 0xFF52667C.toInt())
        )
        for ((px, ph, pc) in peaks) {
            r.poly(listOf(
                CgiVec(px - 1.35f, 0.55f, -2.9f), CgiVec(px + 1.35f, 0.55f, -2.9f),
                CgiVec(px, ph, -2.9f)
            ), cgiShade(pc, r.ambient))
            r.poly(listOf(
                CgiVec(px - 0.34f, ph - 0.62f, -2.88f),
                CgiVec(px + 0.34f, ph - 0.62f, -2.88f),
                CgiVec(px, ph, -2.88f)
            ), cgiShade(0xFFF4F8FC.toInt(), r.ambient))
            r.poly(listOf(
                CgiVec(px, ph, -2.87f), CgiVec(px + 1.35f, 0.55f, -2.87f),
                CgiVec(px + 0.15f, 0.55f, -2.87f)
            ), cgiShade(pc, r.ambient * 0.78f))
            // rock strata + gullies + snow sparkle (v2.1)
            for (k in 1..r.n(5)) {
                val f = k / (r.n(5) + 1f)
                val sy = 0.55f + (ph - 0.55f) * f
                val half = 1.35f * (1f - f)
                r.capsule(CgiVec(px - half * 0.92f, sy, -2.86f),
                    CgiVec(px + half * 0.55f, sy - 0.07f, -2.86f),
                    0.013f, cgiShade(pc, r.ambient * 0.66f), alpha = 145)
            }
            for (k in 0 until r.n(6)) {
                val gx = px + (CgiQualityModel.hash01(k * 37 +
                    (px * 10).toInt()) - 0.5f) * 0.5f
                val gy = ph - 0.12f -
                    CgiQualityModel.hash01(k * 53) * 0.42f
                r.disc(CgiVec(gx, gy, -2.85f), 0.020f, 0xFFFFFFFF.toInt(),
                    alpha = 200)
            }
            // mist collar at the peak base
            r.disc(CgiVec(px, 0.78f, -2.84f), 0.85f, 0xFFE8EEF6.toInt(),
                alpha = 52, ry = 0.30f)
        }
        // distant valley backdrop so no sky band shows under peaks
        r.poly(listOf(
            CgiVec(-4.2f, 0f, -2.95f), CgiVec(4.2f, 0f, -2.95f),
            CgiVec(4.2f, 0.72f, -2.95f), CgiVec(-4.2f, 0.72f, -2.95f)
        ), cgiShade(0xFF5E8A52.toInt(), r.ambient))
        ground(r, 0xFF4E7D46.toInt())
        // valley side slopes
        r.poly(listOf(
            CgiVec(-4.2f, 0f, 2.2f), CgiVec(-1.7f, 0f, -2.6f),
            CgiVec(-4.2f, 0f, -2.6f)
        ), cgiShade(0xFF416B3C.toInt(), r.ambient))
        r.poly(listOf(
            CgiVec(4.2f, 0f, 2.2f), CgiVec(4.2f, 0f, -2.6f),
            CgiVec(1.9f, 0f, -2.6f)
        ), cgiShade(0xFF416B3C.toInt(), r.ambient))
        if (r.plan.variant == "waterfall") drawWaterfall(r)
        // winding river from the valley mouth to the foreground
        val riverColor = when (r.plan.timeOfDay) {
            CgiTimeOfDay.DAY -> 0xFF3E9BC4.toInt()
            CgiTimeOfDay.SUNSET -> 0xFF4A7FA8.toInt()
            CgiTimeOfDay.NIGHT -> 0xFF24486B.toInt()
        }
        val left = mutableListOf<CgiVec>()
        val right = mutableListOf<CgiVec>()
        for (i in 0..8) {
            val f = i / 8f
            val z = -2.6f + f * 5.6f
            val cxr = 0.55f * sin(f * 4.2f) - 0.15f
            val half = 0.16f + f * 0.55f
            left.add(CgiVec(cxr - half, 0.02f, z))
            right.add(CgiVec(cxr + half, 0.02f, z))
        }
        r.poly(left + right.reversed(), cgiShade(riverColor, r.ambient))
        // flow streaks racing toward the camera
        for (i in 0..9) {
            val f = ((i / 10f) + r.t * 0.14f) % 1f
            val z = -2.4f + f * 5.2f
            val cxr = 0.55f * sin((z + 2.6f) / 5.6f * 4.2f) - 0.15f +
                0.18f * sin(i * 2.7f)
            r.capsule(CgiVec(cxr, 0.04f, z), CgiVec(cxr, 0.04f, z + 0.35f),
                0.022f, cgiShade(0xFFEAF6FC.toInt(), r.ambient), alpha = 200)
        }
        // river sky-reflection streaks + foam edges (v2.1)
        for (i in 0 until r.np(14)) {
            val f = CgiQualityModel.hash01(i * 43 + 2)
            val z = -2.2f + f * 5.0f
            val cxr = 0.55f * sin((z + 2.6f) / 5.6f * 4.2f) - 0.15f
            val sway = 0.10f * sin(r.t * 3f + i * 2.1f)
            r.capsule(CgiVec(cxr - 0.16f + sway, 0.045f, z),
                CgiVec(cxr + 0.16f + sway, 0.045f, z), 0.016f,
                if (r.plan.timeOfDay == CgiTimeOfDay.SUNSET)
                    0xFFFFC46B.toInt() else 0xFFDFF2FA.toInt(),
                alpha = 135)
        }
        // bank stones
        for (i in 0..7) {
            val f = i / 7f
            val z = -2.0f + f * 4.4f
            val cxr = 0.55f * sin((z + 2.6f) / 5.6f * 4.2f) - 0.15f
            val half = 0.28f + f * 0.55f
            r.disc(CgiVec(cxr - half - 0.12f, 0.05f, z), 0.11f + f * 0.08f,
                cgiShade(0xFF8A8F96.toInt(), r.ambient), ry = 0.6f)
            r.disc(CgiVec(cxr + half + 0.14f, 0.05f, z + 0.3f), 0.09f + f * 0.07f,
                cgiShade(0xFF7A7F86.toInt(), r.ambient), ry = 0.6f)
        }
        // pines on both slopes
        pine(r, -2.0f, -1.6f, 1.15f, 0f)
        pine(r, -1.55f, -0.6f, 0.95f, 1.4f)
        pine(r, -2.3f, 0.6f, 1.3f, 2.6f)
        pine(r, 2.05f, -1.4f, 1.05f, 0.8f)
        pine(r, 1.7f, -0.2f, 0.85f, 2.0f)
        pine(r, 2.35f, 0.9f, 1.25f, 3.4f)
        // dirt path on the right bank + fixed hiker walking it
        r.poly(listOf(
            CgiVec(0.75f, 0.015f, 3.2f), CgiVec(1.55f, 0.015f, 3.2f),
            CgiVec(1.15f, 0.015f, -2.4f), CgiVec(0.55f, 0.015f, -2.4f)
        ), cgiShade(0xFF9A7B52.toInt(), r.ambient))
        // hiker walks the right-bank path toward the camera, so he
        // never crosses the river; perspective grows him naturally
        val hx = heroX(r.plan, r.t)
        val hz = -1.1f + 2.3f * r.progress
        r.shadow(CgiVec(hx, 0f, hz), 0.42f, 0.3f, 80)
        person(r, hx, 0f, hz, 0.92f, phase = r.t * 6.4f,
            shirt = 0xFF2E7D8A.toInt(), pants = 0xFF4A3A2A.toInt(),
            skin = 0xFFE8B088.toInt(), hat = 0xFFD98A2B.toInt(),
            backpack = 0xFFB03A2A.toInt())
        bird(r, 0.9f + 0.3f * sin(r.t * 0.45f), 3.0f, -2.0f, 0.8f, 1f)
        bird(r, -1.1f, 3.35f, -2.3f, 0.6f, 3f)
    }

    private fun drawWaterfall(r: SceneRaster) {
        // cliff + falling water + mist, left of the valley mouth
        r.box(CgiVec(-1.30f, 1.05f, -2.35f), 0.95f, 2.1f, 0.7f, 0xFF6B7280.toInt())
        r.box(CgiVec(-1.30f, 2.2f, -2.35f), 1.1f, 0.25f, 0.8f, 0xFF4E7D46.toInt())
        for (i in 0..4) {
            val fx = -1.48f + i * 0.09f
            val shimmer = 0.5f + 0.5f * sin(r.t * 9f + i * 1.8f)
            r.capsule(CgiVec(fx, 2.05f, -1.95f), CgiVec(fx, 0.12f, -1.80f),
                0.045f, cgiMix(0xFF7FC4E8.toInt(), 0xFFFFFFFF.toInt(), shimmer),
                alpha = 215)
        }
        for (i in 0..3) {
            val mx = -1.45f + i * 0.12f + 0.05f * sin(r.t * 2f + i)
            r.disc(CgiVec(mx, 0.16f + 0.05f * sin(r.t * 3f + i * 2f), -1.7f),
                0.17f, 0xFFFFFFFF.toInt(), alpha = 110, ry = 0.55f)
        }
    }

    // ---------- city ----------

    private fun drawCity(r: SceneRaster) {
        val (top, bottom) = skyColors(r)
        r.sky(top, bottom)
        sunMoonStars(r, 1.7f, 3.35f)
        cloud(r, -1.4f, 3.5f, -3.0f, 0.8f)
        // building row with lit windows
        val buildings = listOf(
            Triple(-2.45f, 2.5f, 0xFF6B5A6E.toInt()),
            Triple(-1.55f, 3.3f, 0xFF54627E.toInt()),
            Triple(-0.55f, 2.7f, 0xFF7A5C4A.toInt()),
            Triple(0.45f, 3.6f, 0xFF4E5E78.toInt()),
            Triple(1.45f, 2.9f, 0xFF6E5A4E.toInt()),
            Triple(2.4f, 3.4f, 0xFF5A4E6E.toInt())
        )
        for ((index, b) in buildings.withIndex()) {
            val (bx, bh, bc) = b
            r.box(CgiVec(bx, bh / 2f, -1.9f), 0.92f, bh, 0.8f, bc)
            r.box(CgiVec(bx, bh + 0.06f, -1.9f), 1.0f, 0.12f, 0.88f,
                cgiShade(bc, 0.75f))
            val rows = (bh / 0.42f).toInt()
            for (rowI in 0 until rows) {
                for (colI in 0..2) {
                    val wx = bx - 0.28f + colI * 0.28f
                    val wy = 0.45f + rowI * 0.42f
                    val lit = (index * 7 + rowI * 3 + colI * 5) % 3 != 0
                    val winColor = when {
                        r.plan.timeOfDay == CgiTimeOfDay.DAY ->
                            cgiShade(0xFFBFE0F2.toInt(), r.ambient)
                        lit -> 0xFFFFC46B.toInt()
                        else -> cgiShade(0xFF2E3A4E.toInt(), r.ambient)
                    }
                    r.poly(listOf(
                        CgiVec(wx - 0.085f, wy - 0.11f, -1.48f),
                        CgiVec(wx + 0.085f, wy - 0.11f, -1.48f),
                        CgiVec(wx + 0.085f, wy + 0.11f, -1.48f),
                        CgiVec(wx - 0.085f, wy + 0.11f, -1.48f)
                    ), winColor)
                    // frame + diagonal glass reflection (v2.1)
                    r.capsule(CgiVec(wx, wy - 0.11f, -1.47f),
                        CgiVec(wx, wy + 0.11f, -1.47f), 0.008f,
                        cgiShade(bc, 0.55f), alpha = 180)
                    r.capsule(CgiVec(wx - 0.06f, wy - 0.09f, -1.465f),
                        CgiVec(wx + 0.02f, wy + 0.10f, -1.465f), 0.012f,
                        0xFFFFFFFF.toInt(), alpha = 74)
                }
            }
        }
        // facade brick courses + grime at street level (v2.1)
        for ((bx, bh, bc) in buildings) {
            stoneTexture(r, bx - 0.44f, bx + 0.44f, 0.05f,
                min(bh, 1.15f), -1.475f, bc, rows = 3)
        }
        // wet-road light reflections at dusk/night
        if (r.plan.timeOfDay != CgiTimeOfDay.DAY) {
            for (i in 0 until r.np(16)) {
                val rx = -3.0f + CgiQualityModel.hash01(i * 41) * 6.0f
                val rz = -0.7f + CgiQualityModel.hash01(i * 59) * 2.6f
                r.capsule(CgiVec(rx, 0.04f, rz),
                    CgiVec(rx + 0.05f * sin(r.t * 2f + i), 0.04f, rz + 0.42f),
                    0.020f, if (i % 3 == 0) 0xFFFFC46B.toInt()
                    else 0xFFBFD8F2.toInt(), alpha = 50)
            }
        }
        // sidewalk + road with moving dashes
        ground(r, 0xFF3E434C.toInt())
        r.poly(listOf(
            CgiVec(-4.2f, 0.03f, 3.4f), CgiVec(4.2f, 0.03f, 3.4f),
            CgiVec(4.2f, 0.03f, 1.15f), CgiVec(-4.2f, 0.03f, 1.15f)
        ), cgiShade(0xFF8A8F96.toInt(), r.ambient))
        r.poly(listOf(
            CgiVec(-4.2f, 0.025f, -0.85f), CgiVec(4.2f, 0.025f, -0.85f),
            CgiVec(4.2f, 0.025f, -1.45f), CgiVec(-4.2f, 0.025f, -1.45f)
        ), cgiShade(0xFF7A7F86.toInt(), r.ambient))
        for (i in 0..7) {
            val dx = -3.2f + i * 0.95f - ((r.t * 1.4f) % 0.95f)
            r.poly(listOf(
                CgiVec(dx, 0.02f, 0.18f), CgiVec(dx + 0.45f, 0.02f, 0.18f),
                CgiVec(dx + 0.45f, 0.02f, 0.02f), CgiVec(dx, 0.02f, 0.02f)
            ), cgiShade(0xFFF2D24A.toInt(), r.ambient))
        }
        // crosswalk stripes on the foreground road edge
        for (i in 0..4) {
            val cxw = -1.5f + i * 0.75f
            r.poly(listOf(
                CgiVec(cxw, 0.035f, 3.3f), CgiVec(cxw + 0.42f, 0.035f, 3.3f),
                CgiVec(cxw + 0.42f, 0.035f, 2.1f), CgiVec(cxw, 0.035f, 2.1f)
            ), cgiShade(0xFFE8ECF2.toInt(), r.ambient), alpha = 200)
        }
        // street lamps
        for (lx in listOf(-1.9f, 0f, 1.9f)) {
            r.capsule(CgiVec(lx, 0f, 1.05f), CgiVec(lx, 1.85f, 1.05f), 0.035f,
                cgiShade(0xFF2E3444.toInt(), r.ambient))
            r.capsule(CgiVec(lx, 1.85f, 1.05f), CgiVec(lx + 0.3f, 1.92f, 0.95f),
                0.028f, cgiShade(0xFF2E3444.toInt(), r.ambient))
            val glow = r.plan.timeOfDay != CgiTimeOfDay.DAY
            if (glow) r.disc(CgiVec(lx + 0.32f, 1.88f, 0.95f), 0.20f,
                0xFFFFC46B.toInt(), alpha = 70)
            r.disc(CgiVec(lx + 0.32f, 1.88f, 0.95f), 0.075f,
                if (glow) 0xFFFFD98A.toInt()
                else cgiShade(0xFFD8DEE8.toInt(), r.ambient))
        }
        // traffic light cycling
        r.capsule(CgiVec(1.62f, 0f, 1.25f), CgiVec(1.62f, 1.7f, 1.25f), 0.04f,
            cgiShade(0xFF2E3444.toInt(), r.ambient))
        r.box(CgiVec(1.62f, 1.95f, 1.25f), 0.22f, 0.62f, 0.22f, 0xFF22262E.toInt())
        val cycle = (r.t % 4.5f)
        val lights = listOf(
            0xFFE83A2A.toInt() to (cycle < 1.8f),
            0xFFF2B02A.toInt() to (cycle in 1.8f..2.4f),
            0xFF3AC45E.toInt() to (cycle >= 2.4f)
        )
        lights.forEachIndexed { i, (lc, on) ->
            r.disc(CgiVec(1.62f, 2.14f - i * 0.19f, 1.38f), 0.062f,
                if (on) lc else cgiShade(lc, 0.32f))
        }
        val hx = heroX(r.plan, r.t)
        if (r.plan.variant == "walker") {
            // small car in the far lane, hero walker in front
            val carX = 1.7f - 3.4f * r.progress
            drawCar(r, carX, -0.45f, 0.72f, 0xFF3E6B8A.toInt(), flip = true)
            r.shadow(CgiVec(hx, 0f, 1.55f), 0.45f, 0.32f, 85, groundY = 0.04f)
            person(r, hx, 0.03f, 1.55f, 1.0f, phase = r.t * 6.8f,
                shirt = 0xFFB03A2A.toInt(), pants = 0xFF2E3A4E.toInt(),
                skin = 0xFFC98A5E.toInt(), hat = 0xFF2E3A4E.toInt())
        } else {
            // pedestrian on the far sidewalk, hero car on the road
            val pedX = 1.5f - 3.0f * r.progress
            person(r, pedX, 0.03f, -1.15f, 0.72f, phase = -r.t * 6.2f,
                shirt = 0xFF3E8A6B.toInt(), pants = 0xFF33404F.toInt(),
                skin = 0xFFE8B088.toInt())
            drawCar(r, hx, 0.45f, 1.0f, 0xFFC43A2E.toInt(), flip = false)
        }
    }

    private fun drawCar(
        r: SceneRaster, x: Float, z: Float, s: Float, color: Int, flip: Boolean
    ) {
        val dir = if (flip) -1f else 1f
        val bounce = 0.012f * sin(r.t * 14f) * s
        val bodyY = 0.42f * s + bounce
        r.shadow(CgiVec(x, 0f, z), 0.85f * s, 0.4f * s, 90, groundY = 0.02f)
        r.box(CgiVec(x, bodyY, z), 1.55f * s, 0.42f * s, 0.62f * s, color)
        r.box(CgiVec(x - dir * 0.08f * s, bodyY + 0.36f * s, z),
            0.82f * s, 0.36f * s, 0.56f * s, color)
        // windows
        r.poly(listOf(
            CgiVec(x - dir * 0.42f * s, bodyY + 0.24f * s, z + 0.29f * s),
            CgiVec(x + dir * 0.26f * s, bodyY + 0.24f * s, z + 0.29f * s),
            CgiVec(x + dir * 0.18f * s, bodyY + 0.50f * s, z + 0.29f * s),
            CgiVec(x - dir * 0.36f * s, bodyY + 0.50f * s, z + 0.29f * s)
        ), cgiShade(0xFFBFE0F2.toInt(), max(0.7f, r.ambient)))
        // paint highlight, door seams, handle, trim (v2.1)
        r.capsule(CgiVec(x - dir * 0.72f * s, bodyY + 0.16f * s, z + 0.32f * s),
            CgiVec(x + dir * 0.72f * s, bodyY + 0.16f * s, z + 0.32f * s),
            0.028f * s, cgiMix(color, 0xFFFFFFFF.toInt(), 0.42f), alpha = 150)
        r.capsule(CgiVec(x - dir * 0.30f * s, bodyY - 0.18f * s, z + 0.32f * s),
            CgiVec(x - dir * 0.30f * s, bodyY + 0.20f * s, z + 0.32f * s),
            0.011f * s, cgiShade(color, 0.62f), alpha = 190)
        r.capsule(CgiVec(x + dir * 0.34f * s, bodyY - 0.18f * s, z + 0.32f * s),
            CgiVec(x + dir * 0.34f * s, bodyY + 0.20f * s, z + 0.32f * s),
            0.011f * s, cgiShade(color, 0.62f), alpha = 190)
        r.capsule(CgiVec(x + dir * 0.12f * s, bodyY + 0.10f * s, z + 0.33f * s),
            CgiVec(x + dir * 0.28f * s, bodyY + 0.10f * s, z + 0.33f * s),
            0.014f * s, cgiShade(0xFFD8DEE8.toInt(), r.ambient))
        // driver head silhouette
        r.disc(CgiVec(x - dir * 0.05f * s, bodyY + 0.38f * s, z + 0.30f * s),
            0.10f * s, cgiShade(0xFF8A5A3A.toInt(), r.ambient))
        // headlight + glow at dusk/night
        val hx2 = x + dir * 0.79f * s
        if (r.plan.timeOfDay != CgiTimeOfDay.DAY) {
            r.poly(listOf(
                CgiVec(hx2, bodyY + 0.05f * s, z + 0.2f * s),
                CgiVec(hx2 + dir * 1.1f * s, bodyY - 0.22f * s, z + 0.2f * s),
                CgiVec(hx2 + dir * 1.1f * s, bodyY + 0.28f * s, z + 0.2f * s)
            ), 0xFFFFE9A0.toInt(), alpha = 60)
        }
        r.disc(CgiVec(hx2, bodyY + 0.05f * s, z + 0.22f * s), 0.07f * s,
            0xFFFFE9A0.toInt())
        r.disc(CgiVec(x - dir * 0.79f * s, bodyY + 0.05f * s, z + 0.22f * s),
            0.055f * s, 0xFFE83A2A.toInt())
        // wheels with rotating spokes
        for (wx in listOf(x - 0.52f * s, x + 0.52f * s)) {
            val wy = 0.21f * s
            r.disc(CgiVec(wx, wy, z + 0.32f * s), 0.21f * s,
                cgiShade(0xFF1E222A.toInt(), r.ambient))
            r.disc(CgiVec(wx, wy, z + 0.33f * s), 0.10f * s,
                cgiShade(0xFFB8BEC8.toInt(), r.ambient))
            // tire tread ticks + arch shade
            for (k in 0 until r.n(8)) {
                val ta = k * 6.283f / r.n(8) + dir * r.t * 7f
                r.capsule(
                    CgiVec(wx + 0.185f * s * cos(ta), wy + 0.185f * s * sin(ta),
                        z + 0.335f * s),
                    CgiVec(wx + 0.215f * s * cos(ta), wy + 0.215f * s * sin(ta),
                        z + 0.335f * s),
                    0.013f * s, cgiShade(0xFF3A4048.toInt(), r.ambient))
            }
            val ang = dir * r.t * 7f
            for (k in 0..2) {
                val a = ang + k * PI.toFloat() / 3f
                r.capsule(
                    CgiVec(wx - 0.17f * s * cos(a), wy - 0.17f * s * sin(a), z + 0.34f * s),
                    CgiVec(wx + 0.17f * s * cos(a), wy + 0.17f * s * sin(a), z + 0.34f * s),
                    0.022f * s, cgiShade(0xFF8A8F96.toInt(), r.ambient)
                )
            }
        }
    }

    // ---------- forest ----------

    private fun drawForest(r: SceneRaster) {
        val (top, bottom) = skyColors(r)
        r.sky(top, bottom)
        sunMoonStars(r, 1.5f, 3.25f)
        cloud(r, -1.2f, 3.4f, -3.0f, 0.8f)
        // back tree line
        for (i in 0..6) {
            val tx = -2.7f + i * 0.9f
            if (i % 2 == 0) pine(r, tx, -2.5f, 1.5f, i * 1.3f)
            else roundTree(r, tx, -2.55f, 1.25f, i * 1.7f)
        }
        ground(r, 0xFF3E7040.toInt())
        // clearing path
        r.poly(listOf(
            CgiVec(-4.2f, 0.02f, 1.35f), CgiVec(4.2f, 0.02f, 1.35f),
            CgiVec(4.2f, 0.02f, 0.15f), CgiVec(-4.2f, 0.02f, 0.15f)
        ), cgiShade(0xFF7A9A52.toInt(), r.ambient))
        // mid trees + bushes
        pine(r, -2.15f, -1.1f, 1.35f, 0.5f)
        roundTree(r, 2.2f, -1.2f, 1.15f, 2.2f)
        pine(r, 1.55f, -1.7f, 1.0f, 3.1f)
        roundTree(r, -1.5f, -1.8f, 0.95f, 1.1f)
        for ((bx, bz, bs) in listOf(
            Triple(-1.8f, 0.1f, 0.42f), Triple(1.9f, 0.2f, 0.5f),
            Triple(-0.9f, -0.7f, 0.36f), Triple(1.0f, -0.8f, 0.4f)
        )) {
            r.disc(CgiVec(bx, bs * 0.62f, bz), bs,
                cgiShade(0xFF2E6B3E.toInt(), r.ambient), ry = 0.72f)
            r.disc(CgiVec(bx + bs * 0.5f, bs * 0.5f, bz + 0.08f), bs * 0.7f,
                cgiShade(0xFF3A7D4A.toInt(), r.ambient), ry = 0.72f)
        }
        // sun rays by day, fireflies by night
        if (r.plan.timeOfDay == CgiTimeOfDay.DAY) {
            for (i in 0..2) {
                val rx = -1.2f + i * 1.1f + 0.15f * sin(r.t * 0.5f + i)
                r.poly(listOf(
                    CgiVec(rx, 3.4f, -1.2f), CgiVec(rx + 0.35f, 3.4f, -1.2f),
                    CgiVec(rx + 0.85f, 0f, -0.4f), CgiVec(rx + 0.35f, 0f, -0.4f)
                ), 0xFFFFF2B0.toInt(), alpha = 42)
            }
        }
        if (r.plan.timeOfDay == CgiTimeOfDay.NIGHT) {
            for (i in 0 until 22) {
                val fx = -2.2f + (i * 43 % 100) / 100f * 4.4f +
                    0.12f * sin(r.t * 1.3f + i * 2.1f)
                val fy = 0.35f + (i * 29 % 100) / 100f * 1.5f +
                    0.08f * cos(r.t * 1.7f + i)
                val blink = 0.5f + 0.5f * sin(r.t * 3f + i * 2.7f)
                r.disc(CgiVec(fx, fy, 0.4f), 0.028f, 0xFFFFE98A.toInt(),
                    alpha = (60 + 180 * blink).toInt())
            }
        }
        // grass tufts + flowers swaying
        for (i in 0 until r.np(40)) {
            val gx = -2.6f + (i * 37 % 100) / 100f * 5.2f
            val gz = -0.9f + (i * 53 % 100) / 100f * 2.4f
            val sway = 0.04f * sin(r.t * 2f + i * 1.9f)
            r.capsule(CgiVec(gx, 0f, gz), CgiVec(gx + sway, 0.20f, gz), 0.016f,
                cgiShade(0xFF55A85E.toInt(), r.ambient))
            if (i % 4 == 0) {
                r.disc(CgiVec(gx + sway, 0.23f, gz), 0.038f,
                    cgiShade(
                        listOf(0xFFF2E14A.toInt(), 0xFFF28AB2.toInt(),
                            0xFFFFFFFF.toInt())[i % 3], r.ambient))
            }
        }
        val hx = heroX(r.plan, r.t)
        r.shadow(CgiVec(hx, 0f, 0.72f), 0.62f, 0.36f, 85)
        drawAnimal(r, hx, 0.72f, r.plan.variant)
        // foreground framing trees
        pine(r, -2.55f, 1.5f, 1.9f, 4f)
        roundTree(r, 2.6f, 1.6f, 1.5f, 5f)
        bird(r, -0.8f + 0.3f * sin(r.t * 0.4f), 3.05f, -1.8f, 0.75f, 0.5f)
        bird(r, 0.7f, 3.35f, -2.1f, 0.6f, 2.8f)
    }

    private fun drawAnimal(r: SceneRaster, x: Float, z: Float, variant: String) {
        val (body, belly, s) = when (variant) {
            "fox" -> Triple(0xFFD9702B.toInt(), 0xFFF6EFE0.toInt(), 0.78f)
            "horse" -> Triple(0xFF7A4A28.toInt(), 0xFF5E3820.toInt(), 1.12f)
            "wolf" -> Triple(0xFF6B7280.toInt(), 0xFFB8BEC8.toInt(), 0.92f)
            "rabbit" -> Triple(0xFFB8B0A4.toInt(), 0xFFF6EFE0.toInt(), 0.55f)
            else -> Triple(0xFFB07A44.toInt(), 0xFFEADFC8.toInt(), 0.95f)
        }
        val hop = if (variant == "rabbit")
            abs(sin(r.t * 7f)) * 0.16f else 0f
        val phase = r.t * 7.2f
        val bodyY = 0.78f * s + hop + 0.02f * sin(phase * 2f)
        val bodyC = cgiShade(body, r.ambient)
        // legs trot: diagonal pairs
        for ((lx, sign, side, shadeF) in listOf(
            floatArrayOf(0.34f, 1f, 0.09f, 1f),
            floatArrayOf(0.34f, -1f, -0.09f, 0.8f),
            floatArrayOf(-0.34f, -1f, 0.09f, 1f),
            floatArrayOf(-0.34f, 1f, -0.09f, 0.8f)
        )) {
            val swing = sin(phase) * sign
            val footX = x + (lx + swing * 0.20f) * s
            val lift = max(0f, cos(phase) * sign) * 0.13f * s + hop
            val hipP = CgiVec(x + lx * s, bodyY - 0.08f * s, z + side * s)
            val knee = CgiVec(
                (hipP.x + footX) / 2f + (if (lx > 0) 0.05f else -0.05f) * s,
                bodyY * 0.52f + lift * 0.5f, z + side * s
            )
            val foot = CgiVec(footX, 0.03f + lift, z + side * s)
            r.capsule(hipP, knee, 0.062f * s, cgiShade(bodyC, shadeF))
            r.capsule(knee, foot, 0.045f * s, cgiShade(bodyC, shadeF))
        }
        // body + belly
        r.capsule(CgiVec(x - 0.42f * s, bodyY, z), CgiVec(x + 0.42f * s, bodyY, z),
            0.21f * s, bodyC)
        r.capsule(CgiVec(x - 0.30f * s, bodyY - 0.13f * s, z + 0.10f * s),
            CgiVec(x + 0.30f * s, bodyY - 0.13f * s, z + 0.10f * s),
            0.11f * s, cgiShade(belly, r.ambient))
        if (variant == "deer") {
            for (i in 0..4) {
                r.disc(CgiVec(x - 0.3f * s + i * 0.16f * s,
                    bodyY + 0.10f * s - (i % 2) * 0.09f * s, z + 0.19f * s),
                    0.035f * s, cgiShade(0xFFF6EFE0.toInt(), r.ambient))
            }
        }
        furStrokes(r, x, bodyY + 0.05f * s, z + 0.20f * s, s, body)
        // muscle shading on the shoulder + haunch
        r.disc(CgiVec(x + 0.30f * s, bodyY - 0.02f * s, z + 0.17f * s),
            0.13f * s, cgiShade(body, r.ambient * 0.88f), alpha = 110, ry = 1.2f)
        r.disc(CgiVec(x - 0.32f * s, bodyY - 0.02f * s, z + 0.17f * s),
            0.14f * s, cgiShade(body, r.ambient * 0.88f), alpha = 110, ry = 1.2f)
        // neck + head with ears / antlers / mane
        val headBob = 0.04f * s * sin(phase * 2f + 0.6f)
        val neckBase = CgiVec(x + 0.40f * s, bodyY + 0.08f * s, z)
        val head = CgiVec(x + 0.66f * s, bodyY + 0.38f * s + headBob, z)
        r.capsule(neckBase, head, 0.115f * s, bodyC)
        if (variant == "horse") {
            r.capsule(neckBase + CgiVec(-0.08f * s, 0.10f * s, 0f),
                head + CgiVec(-0.10f * s, 0.12f * s, 0f), 0.07f * s,
                cgiShade(0xFF3A2A1E.toInt(), r.ambient))
        }
        r.disc(head, 0.155f * s, bodyC)
        r.capsule(head, head + CgiVec(0.24f * s, -0.06f * s, 0.03f * s),
            0.075f * s, cgiShade(belly, r.ambient))
        r.disc(head + CgiVec(0.26f * s, -0.05f * s, 0.05f * s), 0.038f * s,
            0xFF1A1410.toInt())
        r.disc(head + CgiVec(0.07f * s, 0.05f * s, 0.12f * s), 0.024f * s,
            0xFF1A1410.toInt())
        r.disc(head + CgiVec(0.078f * s, 0.058f * s, 0.14f * s), 0.008f * s,
            0xFFFFFFFF.toInt())
        // nostril + mouth line
        r.disc(head + CgiVec(0.245f * s, -0.035f * s, 0.09f * s), 0.012f * s,
            0xFF1A1410.toInt())
        r.capsule(head + CgiVec(0.16f * s, -0.11f * s, 0.08f * s),
            head + CgiVec(0.26f * s, -0.10f * s, 0.08f * s), 0.009f * s,
            cgiShade(body, r.ambient * 0.6f), alpha = 180)
        when (variant) {
            "deer" -> {
                for (side in listOf(0.07f, -0.05f)) {
                    val base = head + CgiVec(-0.04f * s, 0.13f * s, side * s)
                    r.capsule(base, base + CgiVec(-0.10f * s, 0.34f * s, 0f),
                        0.022f * s, cgiShade(0xFF8A6A44.toInt(), r.ambient))
                    r.capsule(base + CgiVec(-0.05f * s, 0.17f * s, 0f),
                        base + CgiVec(0.08f * s, 0.30f * s, 0f), 0.018f * s,
                        cgiShade(0xFF8A6A44.toInt(), r.ambient))
                    r.capsule(base + CgiVec(-0.09f * s, 0.28f * s, 0f),
                        base + CgiVec(-0.22f * s, 0.40f * s, 0f), 0.016f * s,
                        cgiShade(0xFF8A6A44.toInt(), r.ambient))
                }
                r.disc(head + CgiVec(-0.10f * s, 0.12f * s, 0.08f * s), 0.07f * s,
                    bodyC, ry = 0.6f)
            }
            "rabbit" -> {
                for (side in listOf(0.06f, -0.04f)) {
                    val flop = 0.10f * s * sin(r.t * 7f + side * 10f)
                    r.capsule(head + CgiVec(-0.03f * s, 0.12f * s, side * s),
                        head + CgiVec(-0.16f * s + flop, 0.48f * s, side * s),
                        0.045f * s, bodyC)
                }
            }
            else -> {
                for (side in listOf(0.07f, -0.05f)) {
                    r.poly(listOf(
                        head + CgiVec(-0.09f * s, 0.10f * s, side * s),
                        head + CgiVec(0.03f * s, 0.10f * s, side * s),
                        head + CgiVec(-0.03f * s, 0.30f * s, side * s)
                    ), bodyC)
                }
            }
        }
        // tail wagging
        val wag = 0.08f * s * sin(r.t * 5f)
        val tailLen = if (variant == "fox" || variant == "wolf") 0.42f else 0.26f
        r.capsule(CgiVec(x - 0.48f * s, bodyY + 0.08f * s, z),
            CgiVec(x - (0.48f + tailLen) * s, bodyY - 0.10f * s + wag, z),
            (if (variant == "fox") 0.10f else 0.055f) * s, bodyC)
        if (variant == "fox" || variant == "deer" || variant == "rabbit") {
            r.disc(CgiVec(x - (0.48f + tailLen) * s, bodyY - 0.10f * s + wag, z),
                0.075f * s, cgiShade(0xFFF6EFE0.toInt(), r.ambient))
        }
    }

    // ---------- desert ----------

    private fun drawDesert(r: SceneRaster) {
        val (top, bottom) = skyColors(r)
        r.sky(top, bottom)
        sunMoonStars(r, -1.55f, 3.1f)
        cloud(r, 1.3f, 3.4f, -3.0f, 0.75f)
        // layered dunes
        val duneFar = when (r.plan.timeOfDay) {
            CgiTimeOfDay.DAY -> 0xFFE8C078.toInt()
            CgiTimeOfDay.SUNSET -> 0xFFD98A52.toInt()
            CgiTimeOfDay.NIGHT -> 0xFF6B5A48.toInt()
        }
        fun dune(z: Float, baseY: Float, amp: Float, color: Int, phase: Float) {
            val pts = mutableListOf<CgiVec>()
            for (i in 0..10) {
                val x = -4.2f + i * 0.84f
                val y = baseY + amp * (0.5f + 0.5f * sin(i * 1.15f + phase))
                pts.add(CgiVec(x, y, z))
            }
            pts.add(CgiVec(4.2f, -0.1f, z))
            pts.add(CgiVec(-4.2f, -0.1f, z))
            r.poly(pts, cgiShade(color, r.ambient))
        }
        dune(-2.8f, 0.55f, 0.75f, duneFar, 0.4f)
        dune(-1.7f, 0.28f, 0.55f, cgiShade(duneFar, 1.08f), 2.2f)
        ground(r, cgiShade(duneFar, 1.16f))
        // v2.1 sand ripples: wind rows following the ground plane
        for (row in 0 until r.n(9)) {
            val rz = -1.5f + row * (3.6f / r.n(9))
            for (i in 0 until r.n(7)) {
                val rx = -3.4f + i * (6.8f / r.n(7)) +
                    0.18f * sin(row * 1.7f + i)
                r.capsule(CgiVec(rx, 0.025f, rz),
                    CgiVec(rx + 0.42f, 0.025f, rz + 0.05f), 0.014f,
                    cgiShade(duneFar, r.ambient * 0.86f), alpha = 130)
                r.capsule(CgiVec(rx, 0.028f, rz + 0.045f),
                    CgiVec(rx + 0.42f, 0.028f, rz + 0.095f), 0.010f,
                    cgiShade(duneFar, r.ambient * 1.24f), alpha = 120)
            }
        }
        // wind-blown sand streaks near the ground
        for (i in 0 until 14) {
            val sx = -2.6f + ((i * 37 % 100) / 100f * 5.2f + r.t * 0.7f) % 5.2f
            val sz = -0.8f + (i * 53 % 100) / 100f * 2.2f
            r.capsule(CgiVec(sx, 0.10f + 0.05f * sin(r.t * 3f + i), sz),
                CgiVec(sx + 0.34f, 0.13f, sz), 0.014f,
                cgiShade(0xFFF6E0B0.toInt(), r.ambient), alpha = 130)
        }
        // oasis: pond + palms on the right
        r.disc(CgiVec(1.55f, 0.03f, -0.55f), 0.58f,
            cgiShade(0xFF3E9BC4.toInt(), r.ambient), ry = 0.30f)
        r.disc(CgiVec(1.55f, 0.045f, -0.55f), 0.42f,
            cgiShade(0xFF7FC4E8.toInt(), r.ambient), ry = 0.30f)
        palm(r, 2.0f, -0.85f, 1.0f, 0f)
        palm(r, 1.1f, -1.05f, 0.82f, 1.8f)
        // dry bush + stones
        for ((bx, bz) in listOf(-2.1f to 0.5f, -1.4f to -0.7f, 0.9f to 1.3f)) {
            for (k in 0..4) {
                val ang = -0.7f + k * 0.35f
                r.capsule(CgiVec(bx, 0f, bz),
                    CgiVec(bx + 0.22f * sin(ang), 0.24f, bz), 0.014f,
                    cgiShade(0xFF8A6A44.toInt(), r.ambient))
            }
        }
        val hx = heroX(r.plan, r.t)
        if (r.plan.variant == "caravan") {
            drawCamel(r, hx - 1.55f, -0.35f, 0.78f, 0xFF2E7D8A.toInt(), 2.2f)
            drawCamel(r, hx - 0.80f, 0.05f, 0.88f, 0xFFB03A2A.toInt(), 1.1f)
            drawCamel(r, hx, 0.45f, 0.98f, 0xFFD98A2B.toInt(), 0f)
            // guide leading with a rope
            val guideX = hx + 0.85f
            r.shadow(CgiVec(guideX, 0f, 0.55f), 0.4f, 0.3f, 80)
            person(r, guideX, 0f, 0.55f, 0.88f, phase = r.t * 6.0f,
                shirt = 0xFFF0E6D2.toInt(), pants = 0xFF6B4A2C.toInt(),
                skin = 0xFFC98A5E.toInt(), hat = 0xFFFFFFFF.toInt(),
                armReach = -0.5f)
            r.capsule(CgiVec(guideX - 0.42f, 0.92f, 0.62f),
                CgiVec(hx + 0.62f, 1.28f, 0.50f), 0.014f,
                cgiShade(0xFF8A6A44.toInt(), r.ambient))
        } else {
            drawCamel(r, hx, 0.45f, 1.0f, 0xFFB03A2A.toInt(), 0f)
            val guideX = hx + 0.85f
            r.shadow(CgiVec(guideX, 0f, 0.55f), 0.4f, 0.3f, 80)
            person(r, guideX, 0f, 0.55f, 0.88f, phase = r.t * 6.0f,
                shirt = 0xFFF0E6D2.toInt(), pants = 0xFF6B4A2C.toInt(),
                skin = 0xFFC98A5E.toInt(), hat = 0xFFFFFFFF.toInt(),
                armReach = -0.5f)
            r.capsule(CgiVec(guideX - 0.42f, 0.92f, 0.62f),
                CgiVec(hx + 0.64f, 1.30f, 0.50f), 0.014f,
                cgiShade(0xFF8A6A44.toInt(), r.ambient))
        }
        // footprints trailing behind
        for (i in 0..5) {
            val fx = hx - 0.7f - i * 0.34f
            r.disc(CgiVec(fx, 0.02f, 0.55f + (i % 2) * 0.16f), 0.07f,
                cgiShade(duneFar, r.ambient * 0.82f), ry = 0.45f)
        }
        bird(r, 0.6f + 0.3f * sin(r.t * 0.35f), 3.2f, -2.2f, 0.7f, 1.5f)
    }

    private fun palm(r: SceneRaster, x: Float, z: Float, s: Float, phase: Float) {
        val lean = 0.16f * s
        val top = CgiVec(x + lean, 1.55f * s, z)
        r.capsule(CgiVec(x, 0f, z), CgiVec(x + lean * 0.5f, 0.8f * s, z),
            0.065f * s, cgiShade(0xFF8A6238.toInt(), r.ambient))
        r.capsule(CgiVec(x + lean * 0.5f, 0.8f * s, z), top, 0.055f * s,
            cgiShade(0xFF8A6238.toInt(), r.ambient))
        for (k in 0..6) {
            val ang = -1.25f + k * 0.42f
            val sway = 0.05f * sin(r.t * 1.6f + phase + k)
            val mid = top + CgiVec(sin(ang) * 0.55f * s,
                (0.30f - abs(ang) * 0.10f) * s + sway, 0f)
            val end = top + CgiVec(sin(ang) * 0.95f * s,
                (-0.05f - abs(ang) * 0.16f) * s + sway, 0f)
            r.capsule(top, mid, 0.030f * s, cgiShade(0xFF3A8A4A.toInt(), r.ambient))
            r.capsule(mid, end, 0.022f * s, cgiShade(0xFF2E7D42.toInt(), r.ambient))
            // frond leaflets (v2.1)
            for (lf in 0 until r.n(5)) {
                val f = 0.25f + lf * 0.16f
                val px = mid.x + (end.x - mid.x) * f
                val py = mid.y + (end.y - mid.y) * f
                r.capsule(CgiVec(px, py, z),
                    CgiVec(px + 0.10f * s, py - 0.13f * s, z), 0.010f * s,
                    cgiShade(0xFF3A8A4A.toInt(), r.ambient), alpha = 170)
                r.capsule(CgiVec(px, py, z),
                    CgiVec(px - 0.10f * s, py - 0.13f * s, z), 0.010f * s,
                    cgiShade(0xFF2E7D42.toInt(), r.ambient), alpha = 170)
            }
        }
        r.disc(top + CgiVec(0.06f * s, -0.10f * s, 0.05f), 0.07f * s,
            cgiShade(0xFFD98A2B.toInt(), r.ambient))
        r.disc(top + CgiVec(-0.07f * s, -0.12f * s, 0.05f), 0.06f * s,
            cgiShade(0xFFC47A24.toInt(), r.ambient))
    }

    private fun drawCamel(
        r: SceneRaster, x: Float, z: Float, s: Float, blanket: Int, phaseOff: Float
    ) {
        val phase = r.t * 5.6f + phaseOff
        val bodyY = 1.02f * s + 0.025f * sin(phase * 2f)
        val fur = cgiShade(0xFFC49A62.toInt(), r.ambient)
        val furDark = cgiShade(0xFFA87F4E.toInt(), r.ambient)
        r.shadow(CgiVec(x, 0f, z), 0.72f * s, 0.4f * s, 85)
        // pacing legs: same-side pairs together (camel gait)
        for ((lx, sign, side, shadeF) in listOf(
            floatArrayOf(0.36f, 1f, 0.10f, 1f),
            floatArrayOf(0.36f, -1f, -0.10f, 0.8f),
            floatArrayOf(-0.36f, 1f, 0.10f, 1f),
            floatArrayOf(-0.36f, -1f, -0.10f, 0.8f)
        )) {
            val swing = sin(phase) * sign
            val footX = x + (lx + swing * 0.22f) * s
            val lift = max(0f, cos(phase) * sign) * 0.14f * s
            val hipP = CgiVec(x + lx * s, bodyY - 0.10f * s, z + side * s)
            val knee = CgiVec(
                (hipP.x + footX) / 2f + 0.06f * s,
                bodyY * 0.55f + lift * 0.5f, z + side * s
            )
            val foot = CgiVec(footX, 0.03f + lift, z + side * s)
            r.capsule(hipP, knee, 0.068f * s, cgiShade(fur, shadeF))
            r.capsule(knee, foot, 0.048f * s, cgiShade(fur, shadeF))
            r.disc(foot, 0.055f * s, cgiShade(furDark, shadeF), ry = 0.55f)
        }
        // body + hump + saddle blanket with tassels
        r.capsule(CgiVec(x - 0.46f * s, bodyY, z), CgiVec(x + 0.44f * s, bodyY, z),
            0.235f * s, fur)
        r.disc(CgiVec(x - 0.02f * s, bodyY + 0.24f * s, z), 0.24f * s, fur, ry = 0.82f)
        r.box(CgiVec(x - 0.02f * s, bodyY + 0.30f * s, z),
            0.52f * s, 0.30f * s, 0.46f * s, blanket)
        r.box(CgiVec(x - 0.02f * s, bodyY + 0.48f * s, z),
            0.40f * s, 0.10f * s, 0.38f * s, cgiShade(blanket, 1.25f))
        // blanket woven stripes + stitching (v2.1)
        for (i in 0..2) {
            val by = bodyY + (0.20f + i * 0.09f) * s
            r.capsule(CgiVec(x - 0.26f * s, by, z + 0.24f * s),
                CgiVec(x + 0.22f * s, by, z + 0.24f * s), 0.014f * s,
                cgiShade(0xFFF6EFE0.toInt(), r.ambient), alpha = 170)
        }
        furStrokes(r, x, bodyY, z + 0.22f * s, s, 0xFFC49A62.toInt(), 10)
        for (i in 0..4) {
            val tx = x - 0.22f * s + i * 0.11f * s
            r.capsule(CgiVec(tx, bodyY + 0.16f * s, z + 0.24f * s),
                CgiVec(tx + 0.02f * sin(r.t * 5f + i), bodyY - 0.02f * s, z + 0.24f * s),
                0.016f * s, cgiShade(0xFFF2D24A.toInt(), r.ambient))
        }
        // neck curve + head bobbing with the pace
        val headBob = 0.05f * s * sin(phase * 2f + 0.4f)
        val neckBase = CgiVec(x + 0.42f * s, bodyY + 0.05f * s, z)
        val neckMid = CgiVec(x + 0.62f * s, bodyY + 0.38f * s + headBob * 0.5f, z)
        val head = CgiVec(x + 0.74f * s, bodyY + 0.62f * s + headBob, z)
        r.capsule(neckBase, neckMid, 0.105f * s, fur)
        r.capsule(neckMid, head, 0.085f * s, fur)
        r.disc(head, 0.125f * s, fur)
        r.capsule(head, head + CgiVec(0.22f * s, -0.05f * s, 0.02f * s),
            0.062f * s, furDark)
        r.disc(head + CgiVec(0.05f * s, 0.05f * s, 0.10f * s), 0.022f * s,
            0xFF1A1410.toInt())
        r.disc(head + CgiVec(-0.06f * s, 0.12f * s, 0.05f * s), 0.045f * s, furDark,
            ry = 0.7f)
        // bell on the neck, swinging with the steps (sound sync)
        val bellSwing = 0.06f * s * sin(phase)
        r.capsule(neckMid, neckMid + CgiVec(bellSwing, -0.20f * s, 0.10f * s),
            0.014f * s, cgiShade(0xFF8A6A44.toInt(), r.ambient))
        r.disc(neckMid + CgiVec(bellSwing, -0.26f * s, 0.10f * s), 0.05f * s,
            cgiShade(0xFFF2C44A.toInt(), r.ambient))
        // tail
        r.capsule(CgiVec(x - 0.52f * s, bodyY + 0.10f * s, z),
            CgiVec(x - 0.62f * s + 0.04f * sin(r.t * 4f + phaseOff),
                bodyY - 0.34f * s, z), 0.030f * s, furDark)
        r.disc(CgiVec(x - 0.62f * s, bodyY - 0.38f * s, z), 0.05f * s, furDark)
    }

    // ---------- sky ----------

    private fun drawSky(r: SceneRaster) {
        val (top, bottom) = skyColors(r)
        r.sky(top, bottom)
        sunMoonStars(r, 1.6f, 3.5f)
        // cloud layers at several depths
        cloud(r, -1.8f, 3.3f, -2.6f, 1.1f)
        cloud(r, 0.9f, 3.7f, -2.9f, 0.9f)
        cloud(r, -0.9f, 2.45f, -1.7f, 0.85f)
        cloud(r, 1.9f, 2.7f, -1.9f, 0.95f)
        cloud(r, -2.2f, 1.55f, -1.1f, 1.0f)
        cloud(r, 2.3f, 1.35f, -0.9f, 1.1f)
        // distant mountain silhouette along the bottom
        r.poly(listOf(
            CgiVec(-4.2f, -0.2f, -2.8f), CgiVec(-2.6f, 0.75f, -2.8f),
            CgiVec(-1.4f, 0.25f, -2.8f), CgiVec(-0.2f, 0.95f, -2.8f),
            CgiVec(1.1f, 0.3f, -2.8f), CgiVec(2.4f, 0.8f, -2.8f),
            CgiVec(4.2f, 0.1f, -2.8f), CgiVec(4.2f, -0.2f, -2.8f)
        ), cgiShade(0xFF4A5E78.toInt(), r.ambient))
        val hx = heroX(r.plan, r.t)
        val hy = 2.05f + 0.16f * sin(r.t * 1.8f)
        if (r.plan.variant == "plane") drawPlane(r, hx, hy)
        else drawDove(r, hx, hy)
        // small flock behind
        bird(r, hx - 0.85f, hy + 0.42f, -1.3f, 0.85f, 0f)
        bird(r, hx - 1.25f, hy + 0.15f, -1.5f, 0.7f, 1.6f)
        bird(r, hx - 0.95f, hy - 0.30f, -1.4f, 0.75f, 3.2f)
        // foreground cloud wisps passing low
        cloud(r, -1.5f, 0.75f, 1.3f, 1.25f)
        cloud(r, 1.8f, 0.55f, 1.5f, 1.35f)
    }

    private fun drawDove(r: SceneRaster, x: Float, y: Float) {
        val z = 0.3f
        val flap = sin(r.t * 9f)
        val white = cgiShade(0xFFF8F6F0.toInt(), r.ambient)
        val shadeW = cgiShade(0xFFD8DCE4.toInt(), r.ambient)
        // far wing
        r.poly(listOf(
            CgiVec(x - 0.05f, y + 0.06f, z - 0.10f),
            CgiVec(x - 0.55f, y + 0.42f + flap * 0.30f, z - 0.12f),
            CgiVec(x - 0.28f, y - 0.02f, z - 0.10f)
        ), shadeW)
        // tail fan
        r.poly(listOf(
            CgiVec(x - 0.34f, y, z), CgiVec(x - 0.72f, y + 0.14f, z),
            CgiVec(x - 0.78f, y - 0.10f, z), CgiVec(x - 0.40f, y - 0.12f, z)
        ), shadeW)
        // body + head + beak + eye
        r.capsule(CgiVec(x - 0.36f, y, z), CgiVec(x + 0.30f, y + 0.05f, z),
            0.155f, white)
        r.disc(CgiVec(x + 0.38f, y + 0.14f, z), 0.115f, white)
        r.poly(listOf(
            CgiVec(x + 0.47f, y + 0.16f, z + 0.03f),
            CgiVec(x + 0.62f, y + 0.11f, z + 0.03f),
            CgiVec(x + 0.47f, y + 0.07f, z + 0.03f)
        ), cgiShade(0xFFD98A2B.toInt(), r.ambient))
        r.disc(CgiVec(x + 0.42f, y + 0.18f, z + 0.09f), 0.020f, 0xFF1A1410.toInt())
        // near wing flapping over the body
        r.poly(listOf(
            CgiVec(x + 0.08f, y + 0.08f, z + 0.12f),
            CgiVec(x - 0.38f, y + 0.58f + flap * 0.38f, z + 0.12f),
            CgiVec(x - 0.62f, y + 0.30f + flap * 0.30f, z + 0.12f),
            CgiVec(x - 0.22f, y - 0.04f, z + 0.12f)
        ), white)
        // feather arcs on wing + tail + breast shading (v2.1)
        for (i in 0 until r.n(6)) {
            val f = i / 6f
            r.capsule(CgiVec(x - 0.02f - f * 0.34f,
                y + 0.10f + f * (0.34f + flap * 0.30f), z + 0.16f),
                CgiVec(x - 0.16f - f * 0.34f,
                    y + 0.02f + f * (0.26f + flap * 0.26f), z + 0.16f),
                0.011f, cgiShade(0xFFB9C0CC.toInt(), r.ambient), alpha = 180)
        }
        for (i in 0..2) {
            r.capsule(CgiVec(x - 0.38f, y + 0.02f - i * 0.04f, z + 0.04f),
                CgiVec(x - 0.72f, y + 0.08f - i * 0.07f, z + 0.04f),
                0.010f, cgiShade(0xFFB9C0CC.toInt(), r.ambient), alpha = 170)
        }
        r.disc(CgiVec(x + 0.16f, y - 0.04f, z + 0.13f), 0.11f,
            cgiShade(0xFFE4E8EE.toInt(), r.ambient), alpha = 130, ry = 0.85f)
        // little feet tucked
        r.capsule(CgiVec(x - 0.05f, y - 0.14f, z + 0.05f),
            CgiVec(x - 0.16f, y - 0.20f, z + 0.05f), 0.018f,
            cgiShade(0xFFD98A2B.toInt(), r.ambient))
    }

    private fun drawPlane(r: SceneRaster, x: Float, y: Float) {
        val z = 0.3f
        val body = cgiShade(0xFFE84A3A.toInt(), r.ambient)
        val cream = cgiShade(0xFFF6EFE0.toInt(), r.ambient)
        // exhaust puffs trailing
        for (i in 0..4) {
            val px = x - 0.85f - i * 0.30f
            val py = y - 0.05f + 0.06f * sin(r.t * 6f - i * 1.4f)
            r.disc(CgiVec(px, py, z - 0.1f), 0.09f + i * 0.035f,
                0xFFFFFFFF.toInt(), alpha = 120 - i * 20, ry = 0.75f)
        }
        // tail fin + rear wing
        r.poly(listOf(
            CgiVec(x - 0.72f, y + 0.05f, z), CgiVec(x - 0.95f, y + 0.48f, z),
            CgiVec(x - 0.62f, y + 0.42f, z), CgiVec(x - 0.50f, y + 0.08f, z)
        ), body)
        r.poly(listOf(
            CgiVec(x - 0.78f, y - 0.02f, z), CgiVec(x - 1.02f, y - 0.22f, z),
            CgiVec(x - 0.62f, y - 0.16f, z)
        ), cgiShade(body, 0.85f))
        // fuselage
        r.capsule(CgiVec(x - 0.78f, y, z), CgiVec(x + 0.72f, y + 0.04f, z),
            0.19f, cream)
        r.capsule(CgiVec(x - 0.78f, y - 0.08f, z + 0.08f),
            CgiVec(x + 0.66f, y - 0.04f, z + 0.08f), 0.09f, body)
        // main wing
        r.poly(listOf(
            CgiVec(x + 0.02f, y - 0.05f, z + 0.10f),
            CgiVec(x - 0.30f, y - 0.40f, z + 0.10f),
            CgiVec(x - 0.02f, y - 0.42f, z + 0.10f),
            CgiVec(x + 0.30f, y - 0.08f, z + 0.10f)
        ), body)
        // cockpit + windows + pilot
        r.disc(CgiVec(x + 0.28f, y + 0.16f, z + 0.10f), 0.13f,
            cgiShade(0xFFBFE0F2.toInt(), max(0.75f, r.ambient)), ry = 0.8f)
        r.disc(CgiVec(x + 0.28f, y + 0.15f, z + 0.14f), 0.075f,
            cgiShade(0xFF8A5A3A.toInt(), r.ambient))
        for (i in 0..2) {
            r.disc(CgiVec(x - 0.12f - i * 0.24f, y + 0.09f, z + 0.16f), 0.052f,
                cgiShade(0xFF3E6B8A.toInt(), r.ambient))
        }
        // fuselage panel lines + rivets + metal sheen (v2.1)
        for (i in 0 until r.n(6)) {
            val px = x - 0.62f + i * 0.22f
            r.capsule(CgiVec(px, y - 0.15f, z + 0.17f),
                CgiVec(px, y + 0.17f, z + 0.17f), 0.009f,
                cgiShade(0xFFB9AE98.toInt(), r.ambient), alpha = 170)
            r.disc(CgiVec(px + 0.05f, y + 0.13f, z + 0.18f), 0.010f,
                0xFF8A8F96.toInt(), alpha = 200)
        }
        r.capsule(CgiVec(x - 0.70f, y + 0.12f, z + 0.16f),
            CgiVec(x + 0.62f, y + 0.16f, z + 0.16f), 0.026f,
            0xFFFFFFFF.toInt(), alpha = 92)
        // spinning propeller (blur disc + blades)
        val propX = x + 0.88f
        r.disc(CgiVec(propX, y + 0.04f, z + 0.05f), 0.42f,
            0xFF3A3A42.toInt(), alpha = 34, ry = 1f)
        val ang = r.t * 28f
        r.capsule(
            CgiVec(propX, y + 0.04f - 0.40f * cos(ang), z + 0.06f),
            CgiVec(propX, y + 0.04f + 0.40f * cos(ang), z + 0.06f),
            0.035f, cgiShade(0xFF5E3820.toInt(), r.ambient)
        )
        r.disc(CgiVec(propX, y + 0.04f, z + 0.08f), 0.07f, body)
    }

    // ---------- castle ----------

    private fun drawCastle(r: SceneRaster) {
        val (top, bottom) = skyColors(r)
        r.sky(top, bottom)
        sunMoonStars(r, -1.7f, 3.3f)
        cloud(r, 1.4f, 3.5f, -3.0f, 0.85f)
        // distant hills
        r.poly(listOf(
            CgiVec(-4.2f, 0.3f, -2.9f), CgiVec(-2.4f, 1.3f, -2.9f),
            CgiVec(-0.8f, 0.3f, -2.9f)
        ), cgiShade(0xFF4E6B52.toInt(), r.ambient))
        r.poly(listOf(
            CgiVec(1.2f, 0.3f, -2.9f), CgiVec(2.9f, 1.15f, -2.9f),
            CgiVec(4.2f, 0.3f, -2.9f)
        ), cgiShade(0xFF55755A.toInt(), r.ambient))
        ground(r, 0xFF5E7D46.toInt())
        val stone = 0xFF9A8F7E.toInt()
        val stoneDark = 0xFF7E7462.toInt()
        // main wall + crenellations
        r.box(CgiVec(0f, 1.05f, -1.7f), 2.9f, 2.1f, 0.7f, stone)
        for (i in 0..8) {
            r.box(CgiVec(-1.36f + i * 0.34f, 2.22f, -1.55f),
                0.20f, 0.26f, 0.3f, stoneDark)
        }
        // stone courses + v2.1 block tint/cracks/stains
        stoneTexture(r, -1.44f, 1.44f, 0.06f, 2.05f, -1.335f, stone, rows = 6)
        stoneTexture(r, -1.86f, -1.04f, 0.06f, 2.85f, -1.215f, stone, rows = 8)
        stoneTexture(r, 1.04f, 1.86f, 0.06f, 2.85f, -1.215f, stone, rows = 8)
        // towers with cone roofs + flags
        for (tx in listOf(-1.45f, 1.45f)) {
            r.box(CgiVec(tx, 1.45f, -1.65f), 0.85f, 2.9f, 0.85f, stone)
            for (i in 0..2) {
                r.box(CgiVec(tx - 0.28f + i * 0.28f, 3.0f, -1.5f),
                    0.17f, 0.22f, 0.26f, stoneDark)
            }
            r.poly(listOf(
                CgiVec(tx - 0.55f, 3.08f, -1.6f), CgiVec(tx + 0.55f, 3.08f, -1.6f),
                CgiVec(tx, 3.85f, -1.6f)
            ), cgiShade(0xFF8A3A34.toInt(), r.ambient))
            r.capsule(CgiVec(tx, 3.8f, -1.6f), CgiVec(tx, 4.15f, -1.6f), 0.02f,
                cgiShade(0xFF5E4630.toInt(), r.ambient))
            val wave = 0.05f * sin(r.t * 5f + tx)
            r.poly(listOf(
                CgiVec(tx, 4.15f, -1.6f),
                CgiVec(tx + 0.42f, 4.06f + wave, -1.6f),
                CgiVec(tx, 3.92f, -1.6f)
            ), cgiShade(0xFFB03A2A.toInt(), r.ambient))
            // tower window, lit at dusk/night
            val winLit = r.plan.timeOfDay != CgiTimeOfDay.DAY
            r.poly(listOf(
                CgiVec(tx - 0.09f, 2.15f, -1.21f), CgiVec(tx + 0.09f, 2.15f, -1.21f),
                CgiVec(tx + 0.09f, 2.48f, -1.21f), CgiVec(tx, 2.60f, -1.21f),
                CgiVec(tx - 0.09f, 2.48f, -1.21f)
            ), if (winLit) 0xFFFFC46B.toInt()
            else cgiShade(0xFF3E4A5E.toInt(), r.ambient))
        }
        // central keep behind the wall
        r.box(CgiVec(0f, 2.55f, -2.15f), 1.15f, 1.5f, 0.7f, stoneDark)
        r.poly(listOf(
            CgiVec(-0.68f, 3.28f, -2.1f), CgiVec(0.68f, 3.28f, -2.1f),
            CgiVec(0f, 3.95f, -2.1f)
        ), cgiShade(0xFF8A3A34.toInt(), r.ambient))
        // gate arch: dark opening, doors swing open with progress,
        // portcullis rises — bell/creak sound shares this timing
        val openP = ((r.progress - 0.12f) / 0.55f).coerceIn(0f, 1f)
        val open = openP * openP * (3f - 2f * openP)
        r.poly(listOf(
            CgiVec(-0.52f, 0f, -1.32f), CgiVec(0.52f, 0f, -1.32f),
            CgiVec(0.52f, 1.25f, -1.32f), CgiVec(0f, 1.62f, -1.32f),
            CgiVec(-0.52f, 1.25f, -1.32f)
        ), 0xFF1E1710.toInt())
        if (open > 0.05f) {
            // warm light spilling from inside as the gate opens
            r.poly(listOf(
                CgiVec(-0.52f * open, 0f, -1.31f), CgiVec(0.52f * open, 0f, -1.31f),
                CgiVec(0.52f * open, 1.25f, -1.31f), CgiVec(0f, 1.62f, -1.31f),
                CgiVec(-0.52f * open, 1.25f, -1.31f)
            ), 0xFFFFB84A.toInt(), alpha = (70 + 90 * open).toInt())
        }
        val doorW = 0.50f * (1f - open * 0.88f)
        for (side in listOf(-1f, 1f)) {
            val hingeX = side * 0.52f
            val edgeX = hingeX - side * doorW
            r.poly(listOf(
                CgiVec(hingeX, 0f, -1.30f), CgiVec(edgeX, 0f, -1.30f),
                CgiVec(edgeX, 1.22f, -1.30f),
                CgiVec(hingeX, 1.30f, -1.30f)
            ), cgiShade(0xFF6B4A2C.toInt(), r.ambient))
            // door wood grain + iron studs (v2.1)
            woodTexture(r, min(hingeX, edgeX), max(hingeX, edgeX),
                0.05f, 1.18f, -1.285f, 0xFF6B4A2C.toInt())
            for (band in 0..2) {
                val by = 0.25f + band * 0.42f
                r.capsule(CgiVec(hingeX, by, -1.28f), CgiVec(edgeX, by, -1.28f),
                    0.025f, cgiShade(0xFF3A3A42.toInt(), r.ambient))
                for (st in 0 until r.n(4)) {
                    val sx = hingeX + (edgeX - hingeX) * (st + 0.5f) / r.n(4)
                    r.disc(CgiVec(sx, by, -1.265f), 0.016f,
                        0xFFB8BEC8.toInt(), alpha = 210)
                }
            }
        }
        // portcullis bars rise with the doors
        val portY = 0.55f + open * 0.85f
        for (i in 0..6) {
            val bx = -0.45f + i * 0.15f
            r.capsule(CgiVec(bx, portY, -1.27f), CgiVec(bx, portY + 0.55f, -1.27f),
                0.018f, cgiShade(0xFF2E323C.toInt(), r.ambient))
        }
        r.capsule(CgiVec(-0.5f, portY + 0.1f, -1.27f),
            CgiVec(0.5f, portY + 0.1f, -1.27f), 0.022f,
            cgiShade(0xFF2E323C.toInt(), r.ambient))
        // banners beside the gate, waving
        for (bx in listOf(-0.95f, 0.95f)) {
            val sway = 0.06f * sin(r.t * 3.4f + bx * 3f)
            r.poly(listOf(
                CgiVec(bx - 0.16f, 2.05f, -1.30f), CgiVec(bx + 0.16f, 2.05f, -1.30f),
                CgiVec(bx + 0.16f + sway, 1.15f, -1.30f),
                CgiVec(bx + sway, 0.92f, -1.30f),
                CgiVec(bx - 0.16f + sway, 1.15f, -1.30f)
            ), cgiShade(0xFF2E5E8A.toInt(), r.ambient))
            // cloth folds + stitched border (v2.1)
            for (f in 0..2) {
                val fx = bx - 0.09f + f * 0.09f
                r.capsule(CgiVec(fx, 2.02f, -1.285f),
                    CgiVec(fx + sway, 1.02f, -1.285f), 0.013f,
                    cgiShade(0xFF1E425E.toInt(), r.ambient), alpha = 165)
            }
            r.disc(CgiVec(bx + sway * 0.5f, 1.62f, -1.28f), 0.09f,
                cgiShade(0xFFF2C44A.toInt(), r.ambient))
        }
        // torches flanking the gate
        for (tx in listOf(-0.72f, 0.72f)) {
            r.capsule(CgiVec(tx, 0.85f, -1.15f), CgiVec(tx, 1.25f, -1.15f), 0.03f,
                cgiShade(0xFF5E3820.toInt(), r.ambient))
            val flick = 0.85f + 0.15f * sin(r.t * 11f + tx * 7f)
            // pulsing torch glow washing the stone (v2.1)
            r.disc(CgiVec(tx, 1.42f, -1.20f), 0.42f * flick,
                0xFFFF9A2A.toInt(), alpha = 52, ry = 1.25f)
            r.disc(CgiVec(tx, 1.38f, -1.15f), 0.11f * flick, 0xFFFF9A2A.toInt(),
                alpha = 200, ry = 1.35f)
            r.disc(CgiVec(tx, 1.40f, -1.14f), 0.055f * flick, 0xFFFFE08A.toInt(),
                ry = 1.35f)
        }
        // stone path to the gate
        r.poly(listOf(
            CgiVec(-0.55f, 0.02f, 3.2f), CgiVec(0.55f, 0.02f, 3.2f),
            CgiVec(0.52f, 0.02f, -1.3f), CgiVec(-0.52f, 0.02f, -1.3f)
        ), cgiShade(0xFFA89A82.toInt(), r.ambient))
        for (i in 0..5) {
            val pz = 2.6f - i * 0.68f
            r.capsule(CgiVec(-0.52f, 0.03f, pz), CgiVec(0.52f, 0.03f, pz),
                0.016f, cgiShade(0xFF7E7462.toInt(), r.ambient))
        }
        // side trees + rocks
        roundTree(r, -2.35f, -0.5f, 1.0f, 0.7f)
        pine(r, 2.4f, -0.6f, 1.25f, 2.4f)
        r.disc(CgiVec(-1.7f, 0.10f, 0.9f), 0.22f,
            cgiShade(0xFF8A8F96.toInt(), r.ambient), ry = 0.65f)
        r.disc(CgiVec(1.85f, 0.08f, 1.1f), 0.18f,
            cgiShade(0xFF7A7F86.toInt(), r.ambient), ry = 0.65f)
        // fixed guard / knight walking the path
        val hx = heroX(r.plan, r.t)
        r.shadow(CgiVec(hx, 0f, 0.85f), 0.44f, 0.32f, 85, groundY = 0.03f)
        val knight = r.plan.variant == "knight"
        person(r, hx, 0.02f, 0.85f, 0.94f, phase = r.t * 6.2f,
            shirt = if (knight) 0xFF8A8F96.toInt() else 0xFF2E5E8A.toInt(),
            pants = 0xFF4A4038.toInt(), skin = 0xFFE8B088.toInt(),
            hat = if (knight) 0xFFB8BEC8.toInt() else 0xFF8A3A34.toInt(),
            armReach = 0.42f)
        // spear in the reaching hand
        val handX = hx + 0.42f * 0.94f
        r.capsule(CgiVec(handX, 0.35f, 0.97f), CgiVec(handX + 0.06f, 2.05f, 0.97f),
            0.022f, cgiShade(0xFF8A5A33.toInt(), r.ambient))
        r.poly(listOf(
            CgiVec(handX + 0.01f, 2.02f, 0.97f), CgiVec(handX + 0.12f, 2.02f, 0.97f),
            CgiVec(handX + 0.065f, 2.28f, 0.97f)
        ), cgiShade(0xFFD8DEE8.toInt(), r.ambient))
        if (knight) {
            // shield on the far arm
            r.poly(listOf(
                CgiVec(hx - 0.28f, 1.28f, 1.02f), CgiVec(hx + 0.02f, 1.28f, 1.02f),
                CgiVec(hx + 0.02f, 0.82f, 1.02f), CgiVec(hx - 0.13f, 0.62f, 1.02f),
                CgiVec(hx - 0.28f, 0.82f, 1.02f)
            ), cgiShade(0xFFB03A2A.toInt(), r.ambient))
            // shield rim light + scratches (v2.1)
            r.capsule(CgiVec(hx - 0.27f, 1.26f, 1.05f),
                CgiVec(hx + 0.01f, 1.26f, 1.05f), 0.014f,
                0xFFF2D98A.toInt(), alpha = 190)
            r.capsule(CgiVec(hx - 0.22f, 0.95f, 1.05f),
                CgiVec(hx - 0.08f, 1.12f, 1.05f), 0.008f,
                0xFFD8DEE8.toInt(), alpha = 150)
            r.disc(CgiVec(hx - 0.13f, 1.05f, 1.04f), 0.07f,
                cgiShade(0xFFF2C44A.toInt(), r.ambient))
        }
        bird(r, 1.1f + 0.25f * sin(r.t * 0.5f), 3.45f, -2.0f, 0.7f, 0.9f)
    }
}
