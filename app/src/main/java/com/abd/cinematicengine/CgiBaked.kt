package com.abd.cinematicengine

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * «قفزة الواقعية» baked blacksmith layer: 61 poses (every second
 * frame, 12 poses/sec, cross-faded) baked from Abd's own approved
 * Blender final (vhigher2-final, 120 frames) into WebP assets
 * inside the app — our own scene, no external assets. The wing
 * time-warps the baked strike cycles onto the plan's exact contact
 * times (so strike count, sound and sparks stay in sync), crops it
 * for the camera choice, and grades it for time of day/weather,
 * with live fire-flicker, window light, contact flash and extra
 * sparks drawn over it. Honest limit, stated in the wing: the
 * blacksmith is now the original's own baked image (compressed,
 * 12 poses/sec cross-faded, camera = crop not a new angle), while
 * the other seven scenes stay procedural; nothing here is a live
 * Blender render or photoreal. If the assets cannot be read the
 * painter falls back to the procedural blacksmith, never black.
 */
object CgiBaked {
    const val FRAME_COUNT = 61
    const val POSES_PER_SEC = 12f
    private const val DIR = "cgi-blacksmith"

    @Volatile private var assets: AssetManager? = null
    private val cache = LinkedHashMap<String, Bitmap>()

    fun init(context: Context) {
        if (assets == null) {
            assets = context.applicationContext.assets
        }
    }

    fun ready(): Boolean = assets != null

    private fun bitmap(index: Int, sample: Int): Bitmap? {
        val am = assets ?: return null
        val idx = index.coerceIn(0, FRAME_COUNT - 1)
        val key = "$idx-$sample"
        synchronized(cache) { cache[key]?.let { return it } }
        val bmp = try {
            am.open("$DIR/baked-%03d.webp".format(idx)).use { input ->
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeStream(input, null, opts)
            }
        } catch (_: Exception) {
            null
        } ?: return null
        synchronized(cache) {
            cache[key] = bmp
            while (cache.size > 4) {
                val eldest = cache.keys.first()
                if (eldest == key) break
                cache.remove(eldest)
            }
        }
        return bmp
    }

    private fun hash01(i: Int): Float {
        val v = sin(i * 127.1f) * 43758.5453f
        return v - kotlin.math.floor(v)
    }

    /** Draw the baked blacksmith; false = caller draws procedural. */
    fun draw(
        canvas: Canvas, w: Float, h: Float, plan: CgiPlan,
        timeSec: Float, quality: CgiQuality
    ): Boolean {
        if (assets == null) return false
        val t = timeSec.coerceIn(0f, plan.durationSec)
        val progress = (t / max(0.1f, plan.durationSec)).coerceIn(0f, 1f)
        val dolly = progress * progress * (3f - 2f * progress)
        val zoom = when (plan.camera) {
            CgiCamera.WIDE -> 1.0f
            CgiCamera.CLOSE -> 1.52f
            CgiCamera.DOLLY -> 1.0f + 0.20f * dolly
        }
        val centerX = when (plan.camera) {
            CgiCamera.CLOSE -> 0.54f
            else -> 0.50f + 0.03f * dolly
        }
        val centerY = when (plan.camera) {
            CgiCamera.CLOSE -> 0.46f
            else -> 0.50f
        }
        // impact weight: decaying camera thud after each contact
        val contacts = CgiWing.contactTimes(plan)
        val lastContact = contacts.lastOrNull { it <= t }
        val shake = if (lastContact != null && t - lastContact < 0.22f) {
            val dt = t - lastContact
            sin(dt * 85f) * exp(-dt * 15f) * h * 0.0028f
        } else 0f
        val sample = if (w < 500f) 2 else 1
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        fun drawAt(bakedSec: Float, alpha: Int): Boolean {
            val frameF = (bakedSec * POSES_PER_SEC)
                .coerceIn(0f, (FRAME_COUNT - 1).toFloat())
            val i0 = frameF.toInt().coerceIn(0, FRAME_COUNT - 1)
            val frac = frameF - i0
            val b0 = bitmap(i0, sample) ?: return false
            fun blit(bmp: Bitmap, a: Int) {
                val srcW = bmp.width / zoom
                val srcH = bmp.height / zoom
                val left = (centerX * bmp.width - srcW / 2f)
                    .coerceIn(0f, bmp.width - srcW)
                val top = (centerY * bmp.height - srcH / 2f)
                    .coerceIn(0f, bmp.height - srcH)
                val src = Rect(
                    left.toInt(), top.toInt(),
                    (left + srcW).toInt(), (top + srcH).toInt()
                )
                paint.alpha = a
                canvas.drawBitmap(
                    bmp, src,
                    RectF(shake, shake * 0.6f, w + shake, h + shake * 0.6f),
                    paint
                )
            }
            blit(b0, alpha)
            if (frac > 0.04f && i0 + 1 < FRAME_COUNT) {
                bitmap(i0 + 1, sample)?.let {
                    blit(it, (alpha * frac).toInt().coerceIn(0, 255))
                }
            }
            paint.alpha = 255
            return true
        }

        val bakedSec = CgiWing.bakedTimeSec(plan, t)
        if (!drawAt(bakedSec, 255)) return false
        // Cross-fade the one honest seam: fewer strikes than the
        // baked five jumps to the inspection pose; mask it briefly.
        if (plan.inspect && plan.strikes < 5 && lastContact != null) {
            val age = t - lastContact
            if (age in 0f..0.30f) {
                val pre = CgiWing.BAKED_CONTACTS[
                    (plan.strikes - 1).coerceIn(0, 4)] + 0.05f
                drawAt(pre, ((1f - age / 0.30f) * 255f).toInt())
            }
        }

        // normalized baked-image point -> canvas point (camera crop)
        fun px(nx: Float): Float {
            val srcW = 1f / zoom
            val left = (centerX - srcW / 2f).coerceIn(0f, 1f - srcW)
            return ((nx - left) / srcW) * w + shake
        }
        fun py(ny: Float): Float {
            val srcH = 1f / zoom
            val top = (centerY - srcH / 2f).coerceIn(0f, 1f - srcH)
            return ((ny - top) / srcH) * h + shake * 0.6f
        }

        val flicker = 0.88f + 0.12f * sin(t * 11f) * sin(t * 5.3f + 1.7f)
        paint.style = Paint.Style.FILL
        // time-of-day grade over the baked light
        when (plan.timeOfDay) {
            CgiTimeOfDay.DAY -> {
                paint.shader = RadialGradient(
                    px(0.17f), py(0.31f), w * 0.95f,
                    Color.argb(46, 170, 205, 245), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            CgiTimeOfDay.SUNSET -> {
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    Color.argb(20, 255, 150, 70), Color.argb(26, 40, 24, 60),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            CgiTimeOfDay.NIGHT -> {
                paint.shader = null
                paint.color = Color.argb(74, 10, 18, 44)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
        }
        // live forge glow (multi-source: fire + window rim)
        val forgeAlpha = ((when (plan.timeOfDay) {
            CgiTimeOfDay.DAY -> 26
            CgiTimeOfDay.SUNSET -> 40
            CgiTimeOfDay.NIGHT -> 62
        }) * flicker).toInt()
        paint.shader = RadialGradient(
            px(0.90f), py(0.50f), w * 0.80f,
            Color.argb(forgeAlpha, 255, 138, 36), Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = RadialGradient(
            px(0.17f), py(0.31f), w * 0.62f,
            Color.argb(
                when (plan.timeOfDay) {
                    CgiTimeOfDay.DAY -> 34
                    CgiTimeOfDay.SUNSET -> 18
                    CgiTimeOfDay.NIGHT -> 26
                }, 150, 190, 235
            ),
            Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // contact flash + extra ballistic sparks when strong
        if (lastContact != null) {
            val age = t - lastContact
            if (age < 0.45f) {
                val ax = px(0.635f); val ay = py(0.595f)
                if (age < 0.16f) {
                    paint.shader = RadialGradient(
                        ax, ay, w * 0.20f,
                        Color.argb(
                            ((1f - age / 0.16f) * 150f).toInt(),
                            255, 220, 150
                        ),
                        Color.TRANSPARENT, Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(0f, 0f, w, h, paint)
                    paint.shader = null
                }
                if (plan.sparks == CgiSparks.STRONG) {
                    val idx = contacts.indexOf(lastContact)
                    val n = 42 + quality.ordinal * 22
                    paint.style = Paint.Style.STROKE
                    paint.strokeCap = Paint.Cap.ROUND
                    for (i in 0 until n) {
                        val a = hash01(idx * 977 + i * 13 + 1) * 6.283f
                        val sp = 0.10f + hash01(idx * 331 + i * 7 + 2) * 0.34f
                        val vx = cos(a) * sp * w
                        val vy = -(0.16f + hash01(i * 17 + idx) * 0.42f) * h
                        val sx = ax + vx * age
                        val sy = ay + vy * age + 0.85f * h * age * age
                        val life = (1f - age / 0.45f).coerceIn(0f, 1f)
                        paint.color = Color.rgb(255, 190, 90)
                        paint.alpha = (life * 220f).toInt()
                        paint.strokeWidth = max(1.2f, w / 720f * 2.2f)
                        canvas.drawLine(
                            sx, sy, sx - vx * 0.018f, sy - vy * 0.018f, paint
                        )
                    }
                    paint.alpha = 255
                    paint.style = Paint.Style.FILL
                }
            }
        }

        // weather over the workshop (rain/snow/wind; fog = haze)
        when (plan.weather) {
            CgiWeather.RAIN -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = max(1f, w / 720f * 1.6f)
                paint.color = Color.rgb(180, 205, 235)
                for (i in 0 until 90) {
                    val rx = hash01(i * 31 + 7) * w
                    val ry = ((hash01(i * 47 + 3) + t * 0.85f) % 1f) * h
                    paint.alpha = 60 + (hash01(i * 13) * 80f).toInt()
                    canvas.drawLine(rx, ry, rx - w * 0.012f, ry + h * 0.028f, paint)
                }
                paint.alpha = 255
                paint.style = Paint.Style.FILL
            }
            CgiWeather.SNOW -> {
                paint.color = Color.WHITE
                for (i in 0 until 80) {
                    val rx = (hash01(i * 29 + 5) +
                        sin(t * 0.9f + i) * 0.012f) * w
                    val ry = ((hash01(i * 41 + 9) + t * 0.10f) % 1f) * h
                    paint.alpha = 90 + (hash01(i * 19) * 120f).toInt()
                    canvas.drawCircle(rx, ry, max(1.4f, w / 720f * 3f), paint)
                }
                paint.alpha = 255
            }
            CgiWeather.WIND -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = max(1f, w / 720f * 1.8f)
                paint.color = Color.rgb(225, 215, 195)
                for (i in 0 until 26) {
                    val ry = hash01(i * 37 + 11) * h
                    val rx = ((hash01(i * 23 + 1) + t * 0.55f) % 1.2f - 0.1f) * w
                    paint.alpha = 40 + (hash01(i * 7) * 60f).toInt()
                    canvas.drawLine(rx, ry, rx + w * 0.09f, ry - h * 0.006f, paint)
                }
                paint.alpha = 255
                paint.style = Paint.Style.FILL
            }
            else -> Unit
        }

        // contact AO at the floor + vignette + fine grain
        paint.shader = LinearGradient(
            0f, h * 0.78f, 0f, h,
            Color.TRANSPARENT, Color.argb(64, 0, 0, 0),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, h * 0.78f, w, h, paint)
        paint.shader = RadialGradient(
            w / 2f, h / 2f, h * 0.72f,
            Color.TRANSPARENT, Color.argb(88, 0, 0, 0),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        val frame = (t * 24f).toInt()
        val grain = ((320 + quality.ordinal * 320) * (w / 720f)).toInt()
        val dot = max(1f, w / 720f * 1.3f)
        for (i in 0 until grain) {
            val gx = hash01(frame * 7919 + i * 3 + 1) * w
            val gy = hash01(frame * 104729 + i * 5 + 2) * h
            paint.color = if (hash01(i * 7 + frame) > 0.5f)
                Color.WHITE else Color.BLACK
            paint.alpha = 7 + (hash01(i * 11 + frame * 3) * 13f).toInt()
            canvas.drawRect(gx, gy, gx + dot, gy + dot, paint)
        }
        paint.alpha = 255

        if (plan.title.isNotBlank()) {
            paint.style = Paint.Style.FILL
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
        return true
    }
}
