package com.abd.cinematicengine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Pure mask maths (JVM-testable, no Android types in signatures). */
object MaskOps {

    fun refine(
        conf: FloatArray, w: Int, h: Int, threshold: Float = 0.5f,
        feather: Int = 2, edgeAdjust: Int = 0, holeFill: Boolean = true,
        largestOnly: Boolean = true
    ): FloatArray {
        require(conf.size == w * h)
        val lo = threshold - 0.08f
        var alpha = FloatArray(conf.size) { i ->
            val t = ((conf[i] - lo) / 0.16f).coerceIn(0f, 1f)
            t * t * (3f - 2f * t)
        }
        var binary = BooleanArray(conf.size) { alpha[it] > 0.5f }
        if (largestOnly) {
            val keep = largestComponent(binary, w, h)
            alpha = FloatArray(conf.size) { if (keep[it]) alpha[it] else 0f }
            binary = BooleanArray(conf.size) { binary[it] && keep[it] }
        }
        if (holeFill) {
            val filled = fillHoles(binary, w, h)
            alpha = FloatArray(conf.size) { if (filled[it]) max(alpha[it], 0.95f) else alpha[it] }
            binary = filled
        }
        if (edgeAdjust > 0) {
            var m = binary
            repeat(edgeAdjust.coerceAtMost(4)) { m = dilate(m, w, h) }
            alpha = FloatArray(conf.size) { if (m[it]) max(alpha[it], 0.9f) else alpha[it] }
        } else if (edgeAdjust < 0) {
            var m = binary
            repeat((-edgeAdjust).coerceAtMost(4)) { m = erode(m, w, h) }
            alpha = FloatArray(conf.size) { if (m[it]) alpha[it] else 0f }
        }
        if (feather > 0) {
            // Blend with the unblurred alpha so thin details (hat brim,
            // hair) keep their strength while edges still soften.
            val blurred = blur(alpha, w, h, feather.coerceAtMost(6))
            alpha = FloatArray(alpha.size) { 0.55f * alpha[it] + 0.45f * blurred[it] }
        }
        return alpha
    }

    fun largestComponent(binary: BooleanArray, w: Int, h: Int): BooleanArray {
        val seen = BooleanArray(binary.size)
        var best = IntArray(0)
        val stack = ArrayDeque<Int>()
        for (start in binary.indices) {
            if (!binary[start] || seen[start]) continue
            val comp = ArrayList<Int>()
            stack.clear(); stack.add(start); seen[start] = true
            while (stack.isNotEmpty()) {
                val i = stack.removeLast(); comp.add(i)
                val x = i % w; val y = i / w
                if (x > 0 && binary[i - 1] && !seen[i - 1]) { seen[i - 1] = true; stack.add(i - 1) }
                if (x < w - 1 && binary[i + 1] && !seen[i + 1]) { seen[i + 1] = true; stack.add(i + 1) }
                if (y > 0 && binary[i - w] && !seen[i - w]) { seen[i - w] = true; stack.add(i - w) }
                if (y < h - 1 && binary[i + w] && !seen[i + w]) { seen[i + w] = true; stack.add(i + w) }
            }
            if (comp.size > best.size) best = comp.toIntArray()
        }
        val out = BooleanArray(binary.size)
        for (i in best) out[i] = true
        return out
    }

    fun fillHoles(binary: BooleanArray, w: Int, h: Int): BooleanArray {
        val outside = BooleanArray(binary.size)
        val stack = ArrayDeque<Int>()
        fun seed(i: Int) { if (!binary[i] && !outside[i]) { outside[i] = true; stack.add(i) } }
        for (x in 0 until w) { seed(x); seed((h - 1) * w + x) }
        for (y in 0 until h) { seed(y * w); seed(y * w + w - 1) }
        while (stack.isNotEmpty()) {
            val i = stack.removeLast(); val x = i % w; val y = i / w
            if (x > 0) seed(i - 1); if (x < w - 1) seed(i + 1)
            if (y > 0) seed(i - w); if (y < h - 1) seed(i + w)
        }
        return BooleanArray(binary.size) { binary[it] || !outside[it] }
    }

    fun dilate(binary: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = binary.copyOf()
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x; if (binary[i]) continue
            if ((x > 0 && binary[i - 1]) || (x < w - 1 && binary[i + 1]) ||
                (y > 0 && binary[i - w]) || (y < h - 1 && binary[i + w])) out[i] = true
        }
        return out
    }

    fun erode(binary: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(binary.size)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x; if (!binary[i]) continue
            out[i] = x > 0 && x < w - 1 && y > 0 && y < h - 1 &&
                binary[i - 1] && binary[i + 1] && binary[i - w] && binary[i + w]
        }
        return out
    }

    fun blur(alpha: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        if (radius <= 0) return alpha.copyOf()
        val tmp = FloatArray(alpha.size); val out = FloatArray(alpha.size)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f; var n = 0
            for (dx in -radius..radius) {
                val xx = x + dx; if (xx in 0 until w) { s += alpha[y * w + xx]; n++ }
            }
            tmp[y * w + x] = s / n
        }
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f; var n = 0
            for (dy in -radius..radius) {
                val yy = y + dy; if (yy in 0 until h) { s += tmp[yy * w + x]; n++ }
            }
            out[y * w + x] = s / n
        }
        return out
    }

    /** Soft circular brush stamp; restore=true paints alpha back, false erases. */
    fun brush(alpha: FloatArray, w: Int, h: Int, cx: Float, cy: Float,
              radiusPx: Float, restore: Boolean): FloatArray {
        val out = alpha.copyOf()
        val r = max(1f, radiusPx)
        val x0 = max(0, (cx - r).toInt()); val x1 = min(w - 1, (cx + r).toInt())
        val y0 = max(0, (cy - r).toInt()); val y1 = min(h - 1, (cy + r).toInt())
        for (y in y0..y1) for (x in x0..x1) {
            val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / r
            if (d >= 1f) continue
            val strength = (1f - d * d).coerceIn(0f, 1f)
            val i = y * w + x
            out[i] = if (restore) max(out[i], strength) else min(out[i], 1f - strength)
        }
        return out
    }

    fun resample(conf: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        if (sw == dw && sh == dh) return conf.copyOf()
        val out = FloatArray(dw * dh)
        for (y in 0 until dh) {
            val sy = if (dh == 1) 0f else y.toFloat() * (sh - 1) / (dh - 1)
            val y0 = sy.toInt().coerceIn(0, sh - 1); val y1 = min(sh - 1, y0 + 1)
            val fy = sy - y0
            for (x in 0 until dw) {
                val sx = if (dw == 1) 0f else x.toFloat() * (sw - 1) / (dw - 1)
                val x0 = sx.toInt().coerceIn(0, sw - 1); val x1 = min(sw - 1, x0 + 1)
                val fx = sx - x0
                val a = conf[y0 * sw + x0]; val b = conf[y0 * sw + x1]
                val c = conf[y1 * sw + x0]; val d = conf[y1 * sw + x1]
                out[y * dw + x] = a * (1 - fx) * (1 - fy) + b * fx * (1 - fy) +
                    c * (1 - fx) * fy + d * fx * fy
            }
        }
        return out
    }
}

data class SmartCutResult(
    val confidence: FloatArray, val width: Int, val height: Int,
    val engineLabel: String, val note: String
)

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}

/**
 * Professional on-device background cut.
 * Primary: ML Kit Subject Segmentation (unbundled, model downloaded once via
 * Google Play services, ~200KB APK impact, API 24+).
 * Immediate offline fallback: ML Kit Selfie Segmentation (bundled, ~4.5MB).
 * The old edge flood-fill stays as a user-chosen last resort in the UI.
 */
object SmartCutout {

    suspend fun segment(
        context: Context, src: Bitmap, onStatus: (String) -> Unit
    ): SmartCutResult {
        try {
            onStatus("عم نجهّز نموذج القص الذكي (ML Kit)...")
            return withTimeoutOrNull(90_000) { subjectSegment(context, src, onStatus) }
                ?: throw IllegalStateException("تأخّر تنزيل النموذج")
        } catch (e: Exception) {
            onStatus("النموذج الأساسي ما جاهز (${e.message ?: "خدمات Google"}). " +
                "عم نستعمل نموذج السيلفي المدمج دون إنترنت...")
            val r = selfieSegment(src)
            return r.copy(note = "انقصّت بنموذج السيلفي المدمج لأن النموذج الأساسي " +
                "ما كان جاهزاً. اضغط «أعد القص الذكي» بعد الاتصال بالإنترنت لتحسين النتيجة.")
        }
    }

    private suspend fun subjectSegment(
        context: Context, src: Bitmap, onStatus: (String) -> Unit
    ): SmartCutResult {
        val subjectOptions = SubjectSegmenterOptions.SubjectResultOptions.Builder()
            .enableConfidenceMask().build()
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundConfidenceMask()
            .enableMultipleSubjects(subjectOptions)
            .build()
        val segmenter = SubjectSegmentation.getClient(options)
        try {
            // Explicit module download so first use is honest, not a silent fail.
            try {
                val client = ModuleInstall.getClient(context)
                val availability = client.areModulesAvailable(segmenter).awaitTask()
                if (!availability.areModulesAvailable()) {
                    onStatus("عم ننزّل نموذج القص الذكي أول مرة عبر خدمات Google " +
                        "(بيحتاج إنترنت مرة واحدة، وبعدها بيشتغل دون إنترنت)...")
                    val request = ModuleInstallRequest.newBuilder()
                        .addApi(segmenter).build()
                    client.installModules(request).awaitTask()
                }
            } catch (e: Exception) {
                onStatus("تعذّر التأكد من تنزيل النموذج، عم نجرّب القص مباشرة...")
            }
            onStatus("عم نقصّ الخلفية بالذكاء الاصطناعي...")
            val result = segmenter.process(InputImage.fromBitmap(src, 0)).awaitTask()
            val w = src.width; val h = src.height
            // Largest subject wins (the person, not boats/sea clutter).
            val subjects = result.subjects
            if (!subjects.isNullOrEmpty()) {
                var bestMask: FloatArray? = null; var bestArea = -1.0
                for (s in subjects) {
                    val buf = s.confidenceMask ?: continue
                    val full = FloatArray(w * h)
                    var area = 0.0
                    for (y in 0 until s.height) for (x in 0 until s.width) {
                        val v = buf.get(y * s.width + x)
                        if (v > 0.5f) area += v
                        val gx = s.startX + x; val gy = s.startY + y
                        if (gx in 0 until w && gy in 0 until h) full[gy * w + gx] = v
                    }
                    if (area > bestArea) { bestArea = area; bestMask = full }
                }
                if (bestMask != null && bestArea > 50) {
                    return SmartCutResult(bestMask, w, h,
                        "قص ذكي — ML Kit Subject Segmentation",
                        "انختار أكبر عنصر بالصورة (الشخص) وانترك الباقي.")
                }
            }
            val fg = result.foregroundConfidenceMask
                ?: throw IllegalStateException("النموذج ما لقى عنصراً واضحاً بالصورة")
            val conf = FloatArray(w * h) { i -> fg.get(i) }
            return SmartCutResult(conf, w, h,
                "قص ذكي — ML Kit Subject Segmentation", "")
        } finally {
            try { segmenter.close() } catch (e: Exception) {}
        }
    }

    private suspend fun selfieSegment(src: Bitmap): SmartCutResult {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        val segmenter = Segmentation.getClient(options)
        try {
            val mask = segmenter.process(InputImage.fromBitmap(src, 0)).awaitTask()
            val buf = mask.buffer.duplicate().order(java.nio.ByteOrder.nativeOrder())
            val raw = FloatArray(mask.width * mask.height) { i -> buf.getFloat(i * 4) }
            val conf = MaskOps.resample(raw, mask.width, mask.height, src.width, src.height)
            return SmartCutResult(conf, src.width, src.height,
                "قص ذكي — ML Kit Selfie Segmentation (مدمج)", "")
        } finally {
            try { segmenter.close() } catch (e: Exception) {}
        }
    }

    /** Apply alpha to the photo with colour-spill decontamination on edges. */
    fun applyMask(src: Bitmap, alpha: FloatArray, spillStrength: Float = 0.6f): Bitmap {
        val w = src.width; val h = src.height
        val pixels = IntArray(w * h); src.getPixels(pixels, 0, w, 0, 0, w, h)
        // Estimate background colour from confidently-background pixels.
        var br = 0.0; var bg = 0.0; var bb = 0.0; var bn = 0
        for (i in pixels.indices) {
            if (alpha[i] < 0.05f && Color.alpha(pixels[i]) > 200) {
                br += Color.red(pixels[i]); bg += Color.green(pixels[i])
                bb += Color.blue(pixels[i]); bn++
            }
        }
        if (bn > 0) { br /= bn; bg /= bn; bb /= bn }
        val out = IntArray(w * h)
        for (i in pixels.indices) {
            val a = alpha[i].coerceIn(0f, 1f)
            if (a <= 0.003f) { out[i] = Color.TRANSPARENT; continue }
            var r = Color.red(pixels[i]).toDouble()
            var g = Color.green(pixels[i]).toDouble()
            var b = Color.blue(pixels[i]).toDouble()
            if (bn > 0 && a < 0.95f && spillStrength > 0f) {
                // Unmix: observed = a*fg + (1-a)*bg  ->  fg estimate, blended.
                val ur = ((r - (1 - a) * br) / a).coerceIn(0.0, 255.0)
                val ug = ((g - (1 - a) * bg) / a).coerceIn(0.0, 255.0)
                val ub = ((b - (1 - a) * bb) / a).coerceIn(0.0, 255.0)
                r += (ur - r) * spillStrength
                g += (ug - g) * spillStrength
                b += (ub - b) * spillStrength
            }
            val srcA = Color.alpha(pixels[i]) / 255f
            out[i] = Color.argb((a * srcA * 255).toInt().coerceIn(0, 255),
                r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255),
                b.toInt().coerceIn(0, 255))
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, w, 0, 0, w, h)
        return bmp
    }
}
