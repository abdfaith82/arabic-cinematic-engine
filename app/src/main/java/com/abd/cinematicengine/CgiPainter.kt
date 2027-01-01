package com.abd.cinematicengine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Software 3D rasterizer for «🎥 جناح CGI — الحدّاد»: perspective
 * projection of shaded 3D boxes/prisms and capsule limbs, painter
 * depth sort, fire-flicker lighting and soft shadows — all original
 * code on Canvas, so the live preview and the background MP4 export
 * draw the identical frame. Light stylized CGI, not photoreal.
 */
object CgiPainter {

    private data class Pt(val x: Float, val y: Float, val depth: Float, val scale: Float)
    private data class Item(val depth: Float, val draw: () -> Unit)

    private fun shade(color: Int, f: Float): Int {
        val r = (((color shr 16) and 0xFF) * f).toInt().coerceIn(0, 255)
        val g = (((color shr 8) and 0xFF) * f).toInt().coerceIn(0, 255)
        val b = ((color and 0xFF) * f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun mix(c1: Int, c2: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(shift: Int): Int {
            val a = (c1 shr shift) and 0xFF
            val b = (c2 shr shift) and 0xFF
            return (a + (b - a) * k).toInt().coerceIn(0, 255)
        }
        return Color.rgb(ch(16), ch(8), ch(0))
    }

    fun draw(canvas: Canvas, w: Float, h: Float, plan: CgiPlan, timeSec: Float) {
        // v2.0 scene library: the forge below is untouched; every
        // other scene draws through the same rasterizer family.
        if (plan.scene != CgiScene.FORGE) {
            CgiScenesPainter.draw(canvas, w, h, plan, timeSec)
            return
        }
        val pose = CgiWing.poseAt(plan, timeSec)
        val t = timeSec
        val progress = (t / max(0.1f, plan.durationSec)).coerceIn(0f, 1f)
        // Portrait framing measured in pixels: the workshop span
        // needs a long lens distance or the forge/man crop out.
        val dollyEase = progress * progress * (3f - 2f * progress)
        val camZ = when (plan.camera) {
            CgiCamera.WIDE -> 9.4f
            CgiCamera.CLOSE -> 4.9f
            CgiCamera.DOLLY -> 8.8f - 2.7f * dollyEase
        }
        val targetX = when (plan.camera) {
            CgiCamera.WIDE -> 0.30f
            CgiCamera.CLOSE -> 0.0f
            CgiCamera.DOLLY -> 0.28f - 0.16f * dollyEase
        }
        val yaw = -0.10f + 0.05f * sin(t * 0.35f)
        val focal = h * 1.52f
        val cx = w * 0.50f
        val cy = h * 0.62f
        val flicker = 0.88f + 0.12f * sin(t * 11f) * sin(t * 5.3f + 1.7f)
        val ambient = when (plan.timeOfDay) {
            CgiTimeOfDay.DAY -> 1.05f
            CgiTimeOfDay.SUNSET -> 0.92f
            CgiTimeOfDay.NIGHT -> 0.72f
        }

        fun project(p: CgiVec): Pt {
            val dx = p.x - targetX
            val dz = p.z + 0.30f
            val rx = dx * cos(yaw) - dz * sin(yaw)
            val rz = dx * sin(yaw) + dz * cos(yaw)
            val depth = max(0.6f, camZ - rz)
            val scale = focal / depth
            return Pt(
                cx + rx * scale,
                cy - (p.y - 1.02f) * scale,
                depth, scale
            )
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val items = mutableListOf<Item>()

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
                paint.color = color
                paint.alpha = alpha
                canvas.drawPath(path, paint)
                paint.alpha = 255
            })
        }

        fun box(
            center: CgiVec, sx: Float, sy: Float, sz: Float, color: Int,
            light: Float = 1f
        ) {
            val x0 = center.x - sx / 2; val x1 = center.x + sx / 2
            val y0 = center.y - sy / 2; val y1 = center.y + sy / 2
            val z0 = center.z - sz / 2; val z1 = center.z + sz / 2
            // front, top, right side — shaded by fire-facing light
            poly(listOf(
                CgiVec(x0, y0, z1), CgiVec(x1, y0, z1),
                CgiVec(x1, y1, z1), CgiVec(x0, y1, z1)
            ), shade(color, ambient * light * (0.82f + 0.18f * flicker)))
            poly(listOf(
                CgiVec(x0, y1, z1), CgiVec(x1, y1, z1),
                CgiVec(x1, y1, z0), CgiVec(x0, y1, z0)
            ), shade(color, ambient * light * 1.12f))
            poly(listOf(
                CgiVec(x1, y0, z1), CgiVec(x1, y0, z0),
                CgiVec(x1, y1, z0), CgiVec(x1, y1, z1)
            ), shade(color, ambient * light * 0.62f))
            poly(listOf(
                CgiVec(x0, y0, z0), CgiVec(x0, y0, z1),
                CgiVec(x0, y1, z1), CgiVec(x0, y1, z0)
            ), shade(color, ambient * light * 0.72f))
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
                paint.alpha = 255
            })
        }

        fun disc(center: CgiVec, radius: Float, color: Int, alpha: Int = 255) {
            val p = project(center)
            items.add(Item(p.depth) {
                paint.style = Paint.Style.FILL
                paint.color = color
                paint.alpha = alpha
                canvas.drawCircle(p.x, p.y, radius * p.scale, paint)
                paint.alpha = 255
            })
        }

        fun shadow(center: CgiVec, rx: Float, rz: Float, alpha: Int) {
            val p = project(CgiVec(center.x, 0.015f, center.z))
            items.add(Item(p.depth + 0.4f) {
                paint.style = Paint.Style.FILL
                paint.color = Color.BLACK
                paint.alpha = alpha
                canvas.drawOval(RectF(
                    p.x - rx * p.scale, p.y - rz * p.scale * 0.42f,
                    p.x + rx * p.scale, p.y + rz * p.scale * 0.42f
                ), paint)
                paint.alpha = 255
            })
        }

        // ---------- background: sky/wall gradient by time ----------
        val (topColor, botColor) = when (plan.timeOfDay) {
            CgiTimeOfDay.DAY -> 0xFFBFE3F2.toInt() to 0xFF8A6A4F.toInt()
            CgiTimeOfDay.SUNSET -> 0xFF3A2B4A.toInt() to 0xFF6B4030.toInt()
            CgiTimeOfDay.NIGHT -> 0xFF10182E.toInt() to 0xFF2A2118.toInt()
        }
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 0f, 0f, h, topColor, botColor, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // stone back wall with brick courses
        val wallColor = when (plan.timeOfDay) {
            CgiTimeOfDay.DAY -> 0xFF9B8468.toInt()
            CgiTimeOfDay.SUNSET -> 0xFF7A5C44.toInt()
            CgiTimeOfDay.NIGHT -> 0xFF4E4034.toInt()
        }
        poly(listOf(
            CgiVec(-2.6f, 0f, -1.95f), CgiVec(2.8f, 0f, -1.95f),
            CgiVec(2.8f, 4.6f, -1.95f), CgiVec(-2.6f, 4.6f, -1.95f)
        ), shade(wallColor, ambient))
        for (row in 0..10) {
            val y = 0.18f + row * 0.30f
            capsule(CgiVec(-2.6f, y, -1.93f), CgiVec(2.8f, y, -1.93f),
                0.012f, shade(wallColor, ambient * 0.68f))
            for (colI in 0..7) {
                val x = -2.3f + colI * 0.68f + if (row % 2 == 0) 0f else 0.34f
                capsule(CgiVec(x, y, -1.93f), CgiVec(x, y + 0.30f, -1.93f),
                    0.010f, shade(wallColor, ambient * 0.72f))
            }
        }
        // wooden roof beams
        for (bx in listOf(-1.9f, -0.6f, 0.7f, 2.0f)) {
            box(CgiVec(bx, 3.05f, -1.2f), 0.16f, 0.20f, 2.6f, 0xFF5A3D24.toInt())
        }
        box(CgiVec(0.1f, 2.92f, -1.85f), 5.4f, 0.18f, 0.18f, 0xFF4E3420.toInt())

        // window with daylight / sunset / moonlight
        val winGlow = when (plan.timeOfDay) {
            CgiTimeOfDay.DAY -> 0xFFFFF2C8.toInt()
            CgiTimeOfDay.SUNSET -> 0xFFFFB066.toInt()
            CgiTimeOfDay.NIGHT -> 0xFFB9C8E8.toInt()
        }
        poly(listOf(
            CgiVec(-2.05f, 1.55f, -1.90f), CgiVec(-1.25f, 1.55f, -1.90f),
            CgiVec(-1.25f, 2.55f, -1.90f), CgiVec(-2.05f, 2.55f, -1.90f)
        ), winGlow)
        capsule(CgiVec(-1.65f, 1.55f, -1.88f), CgiVec(-1.65f, 2.55f, -1.88f),
            0.025f, 0xFF4E3420.toInt())
        capsule(CgiVec(-2.05f, 2.05f, -1.88f), CgiVec(-1.25f, 2.05f, -1.88f),
            0.025f, 0xFF4E3420.toInt())
        if (plan.timeOfDay == CgiTimeOfDay.NIGHT) {
            disc(CgiVec(-1.45f, 2.32f, -1.87f), 0.09f, 0xFFF4F0DC.toInt())
        }

        // floor: stone tiles
        poly(listOf(
            CgiVec(-2.8f, 0f, 3.4f), CgiVec(3.0f, 0f, 3.4f),
            CgiVec(2.8f, 0f, -1.95f), CgiVec(-2.6f, 0f, -1.95f)
        ), shade(0xFF6E5A44.toInt(), ambient))
        for (i in -3..4) {
            capsule(CgiVec(i * 0.72f, 0.01f, 3.4f), CgiVec(i * 0.72f, 0.01f, -1.95f),
                0.012f, shade(0xFF4A3A2A.toInt(), ambient))
        }
        for (i in 0..5) {
            val z = 1.3f - i * 0.62f
            capsule(CgiVec(-2.8f, 0.01f, z), CgiVec(3.0f, 0.01f, z),
                0.012f, shade(0xFF4A3A2A.toInt(), ambient))
        }

        // ---------- forge with fire ----------
        shadow(CgiVec(1.55f, 0f, -1.05f), 0.85f, 0.6f, 70)
        box(CgiVec(1.55f, 0.55f, -1.15f), 1.25f, 1.10f, 0.95f, 0xFF7D6A58.toInt())
        box(CgiVec(1.55f, 1.55f, -1.30f), 0.85f, 0.95f, 0.70f, 0xFF6E5C4A.toInt())
        box(CgiVec(1.55f, 2.45f, -1.35f), 0.45f, 0.95f, 0.45f, 0xFF5E4E3E.toInt())
        // fire mouth
        poly(listOf(
            CgiVec(1.18f, 0.35f, -0.66f), CgiVec(1.92f, 0.35f, -0.66f),
            CgiVec(1.92f, 0.92f, -0.66f), CgiVec(1.55f, 1.08f, -0.66f),
            CgiVec(1.18f, 0.92f, -0.66f)
        ), 0xFF1A0E06.toInt())
        // coals + flames (flickering billboards)
        for (i in 0..9) {
            val fx = 1.28f + (i % 5) * 0.14f
            val fy = 0.42f + (i / 5) * 0.07f
            val heat = 0.6f + 0.4f * sin(t * 7f + i * 1.9f)
            disc(CgiVec(fx, fy, -0.62f), 0.055f,
                mix(0xFF7A1E05.toInt(), 0xFFFFB03A.toInt(), heat))
        }
        for (i in 0..6) {
            val fx = 1.30f + i * 0.085f
            val fh = (0.34f + 0.13f * sin(t * 9f + i * 2.4f)) * flicker
            val sway = 0.03f * sin(t * 6f + i)
            poly(listOf(
                CgiVec(fx - 0.055f, 0.45f, -0.60f),
                CgiVec(fx + 0.055f, 0.45f, -0.60f),
                CgiVec(fx + sway, 0.45f + fh, -0.60f)
            ), mix(0xFFFF6A1A.toInt(), 0xFFFFD23A.toInt(), (i % 3) / 2f), alpha = 215)
        }
        // bellows beside forge
        box(CgiVec(2.25f, 0.45f, -0.55f), 0.42f, 0.16f, 0.30f, 0xFF8A5A33.toInt())
        capsule(CgiVec(2.05f, 0.55f, -0.55f), CgiVec(1.80f, 0.62f, -0.62f),
            0.025f, 0xFF3A3A42.toInt())

        // ---------- work table + tools, barrel, lantern ----------
        shadow(CgiVec(-1.65f, 0f, -0.85f), 0.75f, 0.45f, 60)
        box(CgiVec(-1.65f, 0.82f, -0.90f), 1.25f, 0.09f, 0.55f, 0xFF7A5230.toInt())
        for (lx in listOf(-2.15f, -1.15f)) {
            box(CgiVec(lx, 0.40f, -0.90f), 0.09f, 0.80f, 0.45f, 0xFF5E3F22.toInt())
        }
        capsule(CgiVec(-1.95f, 0.90f, -0.85f), CgiVec(-1.55f, 0.90f, -0.80f),
            0.022f, 0xFF9A6A3A.toInt())
        box(CgiVec(-1.48f, 0.93f, -0.80f), 0.16f, 0.09f, 0.09f, 0xFF4A4A55.toInt())
        capsule(CgiVec(-1.35f, 0.90f, -0.95f), CgiVec(-1.05f, 0.90f, -0.90f),
            0.016f, 0xFF3A3A42.toInt())
        box(CgiVec(2.15f, 0.38f, 0.55f), 0.52f, 0.76f, 0.52f, 0xFF6E4A2A.toInt())
        box(CgiVec(2.15f, 0.62f, 0.55f), 0.56f, 0.06f, 0.56f, 0xFF3A3A42.toInt())
        // hanging lantern
        capsule(CgiVec(-1.25f, 2.92f, -0.55f), CgiVec(-1.25f, 2.52f, -0.55f),
            0.012f, 0xFF2E2E36.toInt())
        box(CgiVec(-1.25f, 2.38f, -0.55f), 0.20f, 0.28f, 0.20f, 0xFF3A3A42.toInt())
        disc(CgiVec(-1.25f, 2.38f, -0.43f), 0.065f,
            mix(0xFFFF9A2A.toInt(), 0xFFFFE08A.toInt(), flicker))

        // ---------- anvil on stump ----------
        shadow(CgiVec(0.32f, 0f, 0.25f), 0.55f, 0.42f, 85)
        box(CgiVec(0.32f, 0.30f, 0.25f), 0.52f, 0.60f, 0.52f, 0xFF6B4A2C.toInt())
        box(CgiVec(0.32f, 0.62f, 0.25f), 0.56f, 0.06f, 0.56f, 0xFF8A6238.toInt())
        box(CgiVec(0.32f, 0.78f, 0.25f), 0.34f, 0.28f, 0.34f, 0xFF3E424C.toInt(), light = 1.05f)
        box(CgiVec(0.30f, 0.98f, 0.25f), 0.78f, 0.16f, 0.30f, 0xFF565C68.toInt(), light = 1.1f)
        // anvil horn (tapered prism to the right)
        poly(listOf(
            CgiVec(0.68f, 0.92f, 0.40f), CgiVec(1.02f, 1.00f, 0.25f),
            CgiVec(0.68f, 1.05f, 0.40f)
        ), shade(0xFF6A7180.toInt(), ambient * 1.05f))
        poly(listOf(
            CgiVec(0.68f, 0.92f, 0.10f), CgiVec(0.68f, 1.05f, 0.10f),
            CgiVec(1.02f, 1.00f, 0.25f)
        ), shade(0xFF454B57.toInt(), ambient))

        // ---------- glowing iron: flattens, lengthens, cools ----------
        val lift = pose.inspectLift
        val ironLen = 0.55f + 0.38f * pose.ironFlat
        val ironThick = 0.075f - 0.038f * pose.ironFlat
        val ironCenter = CgiVec(
            0.30f - 0.08f * lift,
            1.06f + ironThick / 2f + 0.34f * lift,
            0.25f
        )
        val ironHot = mix(0xFF8A2A08.toInt(), 0xFFFFC23A.toInt(), pose.ironHeat)
        val ironMid = mix(0xFF5E1E06.toInt(), 0xFFFF7A1A.toInt(), pose.ironHeat)
        // segments so the struck middle glows hottest
        val seg = 5
        for (i in 0 until seg) {
            val fx = -0.5f + (i + 0.5f) / seg
            val heatHere = pose.ironHeat *
                (1f - 0.35f * kotlin.math.abs(fx) * 2f) *
                (0.9f + 0.1f * sin(t * 8f + i))
            box(
                CgiVec(ironCenter.x + fx * ironLen, ironCenter.y, ironCenter.z),
                ironLen / seg + 0.004f, ironThick, 0.11f,
                mix(ironMid, ironHot, heatHere.coerceIn(0f, 1f)),
                light = 1.25f
            )
        }
        // tongs from left hand to iron end
        val ironEnd = CgiVec(
            ironCenter.x - ironLen / 2f, ironCenter.y, ironCenter.z
        )
        capsule(pose.gripL, ironEnd + CgiVec(0f, 0.03f, 0.035f),
            0.016f, 0xFF2E323C.toInt())
        capsule(pose.gripL, ironEnd + CgiVec(0f, -0.02f, -0.035f),
            0.016f, 0xFF23262E.toInt())

        // ---------- blacksmith (fixed identity) ----------
        shadow(CgiVec(-0.60f, 0f, 0.08f), 0.55f, 0.45f, 90)
        val pants = shade(0xFF33404F.toInt(), ambient)
        val shirt = shade(0xFF8A4A32.toInt(), ambient * (0.9f + 0.1f * flicker))
        val skin = shade(0xFFE8B088.toInt(), ambient * (0.92f + 0.08f * flicker))
        val apron = shade(0xFF5E4630.toInt(), ambient)
        // legs + boots (feet planted)
        capsule(pose.hip + CgiVec(0f, 0f, 0.10f), pose.kneeR, 0.085f, pants)
        capsule(pose.kneeR, pose.footR + CgiVec(0f, 0.06f, 0f), 0.070f, pants)
        capsule(pose.hip + CgiVec(0f, 0f, -0.10f), pose.kneeL, 0.085f, shade(pants, 0.85f))
        capsule(pose.kneeL, pose.footL + CgiVec(0f, 0.06f, 0f), 0.070f, shade(pants, 0.85f))
        box(pose.footR + CgiVec(0.07f, 0.035f, 0f), 0.26f, 0.07f, 0.11f, 0xFF2E2118.toInt())
        box(pose.footL + CgiVec(0.07f, 0.035f, 0f), 0.26f, 0.07f, 0.11f, 0xFF2E2118.toInt())
        // torso shirt + leather apron
        capsule(pose.hip, pose.chest, 0.175f, shirt)
        poly(listOf(
            pose.chest + CgiVec(0.17f, 0.02f, 0.16f),
            pose.chest + CgiVec(0.17f, 0.02f, -0.16f),
            pose.hip + CgiVec(0.22f, -0.40f, -0.20f),
            pose.hip + CgiVec(0.22f, -0.40f, 0.20f)
        ), apron)
        capsule(pose.chest + CgiVec(0.10f, 0.05f, 0.16f),
            pose.chest + CgiVec(0.10f, 0.05f, -0.16f), 0.022f, shade(apron, 0.8f))
        // arms: sleeve upper, skin forearm, firm grip hand
        capsule(pose.shoulderR, pose.elbowR, 0.075f, shirt)
        capsule(pose.elbowR, pose.gripR, 0.058f, skin)
        disc(pose.gripR, 0.065f, skin)
        capsule(pose.shoulderL, pose.elbowL, 0.075f, shade(shirt, 0.88f))
        capsule(pose.elbowL, pose.gripL, 0.058f, shade(skin, 0.92f))
        disc(pose.gripL, 0.060f, shade(skin, 0.92f))
        // head: face, beard, headband, nose, eye
        disc(pose.head, 0.155f, skin)
        val beardColor = shade(0xFF3A2A1E.toInt(), ambient)
        poly(listOf(
            pose.head + CgiVec(0.02f, -0.03f, 0.13f),
            pose.head + CgiVec(0.15f, -0.06f, 0.05f),
            pose.head + CgiVec(0.10f, -0.30f, 0f),
            pose.head + CgiVec(-0.05f, -0.24f, -0.06f),
            pose.head + CgiVec(-0.06f, -0.02f, -0.10f)
        ), beardColor)
        capsule(pose.head + CgiVec(-0.13f, 0.10f, 0.10f),
            pose.head + CgiVec(0.13f, 0.12f, 0.10f), 0.045f,
            shade(0xFFB03A2A.toInt(), ambient))
        disc(pose.head + CgiVec(0.10f, 0.01f, 0.115f), 0.028f, shade(skin, 0.94f))
        disc(pose.head + CgiVec(0.085f, 0.045f, 0.125f), 0.016f, 0xFF1A1410.toInt())
        // effort brow
        capsule(pose.head + CgiVec(0.045f, 0.085f - 0.02f * pose.effort, 0.125f),
            pose.head + CgiVec(0.125f, 0.075f - 0.03f * pose.effort, 0.125f),
            0.013f, beardColor)

        // ---------- hammer ----------
        capsule(pose.hammerGrip, pose.hammerHead, 0.030f,
            shade(0xFF9A6A3A.toInt(), ambient))
        box(pose.hammerHead, 0.24f, 0.13f, 0.13f, 0xFF4A505C.toInt(), light = 1.12f)
        box(pose.hammerHead + CgiVec(0.10f, 0f, 0f), 0.05f, 0.145f, 0.145f,
            0xFF6A7180.toInt(), light = 1.15f)

        // ---------- sparks ----------
        for (spark in CgiWing.sparksAt(plan, t)) {
            val tail = spark.pos - spark.vel * 0.035f
            capsule(tail, spark.pos, 0.010f,
                mix(0xFFFF6A1A.toInt(), 0xFFFFE89A.toInt(), spark.life),
                alpha = (120 + 135 * spark.life).toInt())
        }
        // contact flash
        if (pose.inContact) {
            disc(pose.contactPoint + CgiVec(0f, 0.03f, 0.06f), 0.13f,
                0xFFFFE89A.toInt(), alpha = 150)
        }

        // draw far -> near
        items.sortByDescending { it.depth }
        for (item in items) item.draw()

        // fire light wash + vignette
        val forgePt = project(CgiVec(1.55f, 0.70f, -0.55f))
        paint.style = Paint.Style.FILL
        paint.shader = android.graphics.RadialGradient(
            forgePt.x, forgePt.y, w * 0.85f,
            Color.argb((52 * flicker).toInt(), 255, 140, 40),
            Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = android.graphics.RadialGradient(
            w / 2f, h / 2f, h * 0.72f,
            Color.TRANSPARENT, Color.argb(105, 0, 0, 0), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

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
    }
}

/** Live animated preview; same painter as the MP4 export. */
class CgiPreviewView(context: Context) : View(context) {
    var plan: CgiPlan = CgiWing.parse(CgiWing.EXAMPLE_AR)
    var timeSec: Float = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * 16 / 9).coerceAtLeast(1))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width > 0 && height > 0) {
            CgiPainter.draw(canvas, width.toFloat(), height.toFloat(), plan, timeSec)
        }
    }
}
