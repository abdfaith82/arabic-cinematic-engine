package com.abd.cinematicengine

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Baked scene layers (تعميم الطبقات المخبوزة): the castle, sea,
 * sky-dove, desert, mountain, forest and city scenes are baked
 * from original Blender scenes built on نهى's machine for Abd
 * (49 poses each, 540x960 WebP, 12 poses/sec cross-faded) — our
 * own scenes, no external assets. The description still controls
 * the event phase, camera crop, time-of-day grade and weather
 * overlay, and the code-made sound stays synced to the same plan
 * timing. Honest limit, stated in the wing: baked image, not a
 * live Blender render and not photoreal; camera is a crop, not a
 * new angle. Detail variants that were not baked (boat, plane,
 * waterfall, rabbit, fox, single camel) stay procedural and are
 * labelled as such. Missing assets fall back to the procedural
 * painter, never black.
 */
object CgiBakedScenes {
    const val FRAME_COUNT = 49
    const val POSES_PER_SEC = 12f
    const val LOOP_SEC = 4f

    /** Scene -> asset directory. Only scenes baked for real. */
    private val DIRS = mapOf(
        CgiScene.CASTLE to "cgi-castle",
        CgiScene.SEA to "cgi-sea",
        CgiScene.SKY to "cgi-sky",
        CgiScene.DESERT to "cgi-desert",
        CgiScene.MOUNTAIN to "cgi-mountain",
        CgiScene.FOREST to "cgi-forest",
        CgiScene.CITY to "cgi-city"
    )

    /** Details that exist as baked layers; others stay procedural. */
    fun isBaked(plan: CgiPlan): Boolean {
        if (plan.scene !in DIRS) return false
        return when (plan.scene) {
            CgiScene.SEA -> plan.variant != "boat"
            CgiScene.SKY -> plan.variant == "dove"
            CgiScene.MOUNTAIN -> plan.variant != "waterfall"
            CgiScene.FOREST -> plan.variant == "deer"
            CgiScene.DESERT -> plan.variant == "caravan"
            else -> true
        }
    }

    @Volatile private var assets: AssetManager? = null
    private val cache = LinkedHashMap<String, Bitmap>()

    fun init(context: Context) {
        if (assets == null) assets = context.applicationContext.assets
    }

    private fun bitmap(dir: String, index: Int, sample: Int): Bitmap? {
        val am = assets ?: return null
        val idx = index.coerceIn(0, FRAME_COUNT - 1)
        val key = "$dir-$idx-$sample"
        synchronized(cache) { cache[key]?.let { return it } }
        val bmp = try {
            am.open("$dir/baked-%03d.webp".format(idx)).use { input ->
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

    /** Draw the baked scene; false = caller draws procedural. */
    fun draw(
        canvas: Canvas, w: Float, h: Float, plan: CgiPlan,
        timeSec: Float
    ): Boolean {
        val dir = DIRS[plan.scene] ?: return false
        if (assets == null || !isBaked(plan)) return false
        val t = timeSec.coerceIn(0f, plan.durationSec)
        val progress = (t / max(0.1f, plan.durationSec)).coerceIn(0f, 1f)
        val dolly = progress * progress * (3f - 2f * progress)
        val zoom = when (plan.camera) {
            CgiCamera.WIDE -> 1.0f
            CgiCamera.CLOSE -> 1.45f
            CgiCamera.DOLLY -> 1.0f + 0.18f * dolly
        }
        val centerX = when (plan.camera) {
            CgiCamera.CLOSE -> 0.52f
            else -> 0.50f + 0.02f * dolly
        }
        val centerY = if (plan.camera == CgiCamera.CLOSE) 0.47f else 0.50f
        val sample = if (w < 500f) 2 else 1
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        fun blit(bmp: Bitmap, alpha: Int) {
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
            paint.alpha = alpha
            canvas.drawBitmap(bmp, src, RectF(0f, 0f, w, h), paint)
            paint.alpha = 255
        }

        fun drawAt(bakedSec: Float, alpha: Int): Boolean {
            val frameF = (bakedSec * POSES_PER_SEC)
                .coerceIn(0f, (FRAME_COUNT - 1).toFloat())
            val i0 = frameF.toInt().coerceIn(0, FRAME_COUNT - 1)
            val frac = frameF - i0
            val b0 = bitmap(dir, i0, sample) ?: return false
            blit(b0, alpha)
            if (frac > 0.04f && i0 + 1 < FRAME_COUNT) {
                bitmap(dir, i0 + 1, sample)?.let {
                    blit(it, (alpha * frac).toInt().coerceIn(0, 255))
                }
            }
            return true
        }

        // Castle is a one-way event (gate opens, knight exits) mapped
        // onto the whole plan; the rest loop their 4 baked seconds.
        val bakedSec = if (plan.scene == CgiScene.CASTLE) {
            progress * LOOP_SEC
        } else {
            t % LOOP_SEC
        }
        if (!drawAt(bakedSec, 255)) return false
        // soften the loop seam of looping scenes
        if (plan.scene != CgiScene.CASTLE && bakedSec > LOOP_SEC - 0.35f) {
            val a = ((bakedSec - (LOOP_SEC - 0.35f)) / 0.35f)
                .coerceIn(0f, 1f)
            drawAt(0f, (a * 200f).toInt())
        }

        // time-of-day grade over the baked light
        paint.style = Paint.Style.FILL
        when (plan.timeOfDay) {
            CgiTimeOfDay.DAY -> {
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    Color.argb(18, 170, 205, 245), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            CgiTimeOfDay.SUNSET -> {
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    Color.argb(16, 255, 150, 70), Color.argb(22, 40, 24, 60),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            CgiTimeOfDay.NIGHT -> {
                paint.shader = null
                paint.color = Color.argb(80, 10, 18, 44)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
        }
        paint.shader = null

        // weather overlay in front of the baked scene
        when (plan.weather) {
            CgiWeather.RAIN -> {
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = 0xFFBFD9F2.toInt()
                for (i in 0..110) {
                    val fx = (hash01(i * 3) + t * 0.16f) % 1.15f
                    val fy = (hash01(i * 5 + 1) + t * 0.85f) % 1.1f
                    val x = fx * w - w * 0.05f
                    val y = fy * h - h * 0.04f
                    paint.alpha = 90 + (hash01(i) * 90).toInt()
                    paint.strokeWidth = max(1.4f, w * 0.003f)
                    canvas.drawLine(x, y, x - w * 0.012f, y + h * 0.030f, paint)
                }
                paint.alpha = 255
            }
            CgiWeather.SNOW -> {
                paint.style = Paint.Style.FILL
                paint.color = Color.WHITE
                for (i in 0..90) {
                    val fx = (hash01(i * 3) + sin(t * 0.7f + i) * 0.012f + 1f) % 1f
                    val fy = (hash01(i * 5 + 1) + t * 0.07f) % 1.05f
                    paint.alpha = 130 + (hash01(i) * 110).toInt()
                    canvas.drawCircle(
                        fx * w, fy * h,
                        (2.4f + hash01(i * 9) * 3.6f) * (w / 720f), paint
                    )
                }
                paint.alpha = 255
            }
            CgiWeather.WIND -> {
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = Color.WHITE
                for (i in 0..26) {
                    val fx = (hash01(i * 3) + t * 0.55f) % 1.3f
                    val fy = 0.08f + hash01(i * 5 + 1) * 0.8f
                    val x = fx * w - w * 0.15f
                    val y = fy * h + sin(t * 3f + i * 2f) * h * 0.008f
                    paint.alpha = 46 + (hash01(i) * 60).toInt()
                    paint.strokeWidth = max(1.6f, w * 0.004f)
                    canvas.drawLine(
                        x, y,
                        x + w * (0.10f + hash01(i * 7) * 0.14f),
                        y - h * 0.006f, paint
                    )
                }
                paint.alpha = 255
            }
            else -> Unit
        }

        // vignette
        paint.style = Paint.Style.FILL
        paint.shader = android.graphics.RadialGradient(
            w / 2f, h / 2f, max(w, h) * 0.75f,
            Color.TRANSPARENT, Color.argb(52, 0, 0, 0),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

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
        return true
    }
}
