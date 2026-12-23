package com.abd.cinematicengine

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.accurate.AccuratePoseDetectorOptions

/**
 * v1.5 realistic animation helpers (official Google ML Kit, on-device):
 * - Pose Detection Accurate: 33 body landmarks auto-fill the joint
 *   wizard (confidence per joint; low confidence keeps manual point).
 * - Face Detection (unbundled via Play services): head pose, blink and
 *   smile probabilities for gaze/blink/head-motion hints.
 * Images never leave the phone.
 */
object PoseFace {

    data class FaceInfo(
        val headYaw: Float, val headRoll: Float,
        val leftEyeOpen: Float, val rightEyeOpen: Float,
        val smile: Float, val centerX: Float, val centerY: Float
    )

    data class AutoJoints(
        val result: PoseMapping.Result, val face: FaceInfo?,
        val summary: String
    )

    /** Blocking — call off the main thread. Throws Arabic reason on failure. */
    fun autoJoints(context: Context, bmp: Bitmap,
                   previous: Map<Joint, Pt>): AutoJoints {
        val image = InputImage.fromBitmap(bmp, 0)
        val poseOptions = AccuratePoseDetectorOptions.Builder()
            .setDetectorMode(AccuratePoseDetectorOptions.SINGLE_IMAGE_MODE)
            .build()
        val poseClient = PoseDetection.getClient(poseOptions)
        val points = HashMap<Int, Triple<Float, Float, Float>>()
        try {
            val pose = Tasks.await(poseClient.process(image))
            for (type in PoseMapping.TYPE_TO_JOINT.keys + listOf(PoseLandmark.NOSE)) {
                val lm = pose.getPoseLandmark(type) ?: continue
                points[type] = Triple(
                    lm.position.x / bmp.width, lm.position.y / bmp.height,
                    lm.inFrameLikelihood)
            }
        } catch (e: Exception) {
            throw IllegalStateException(
                "تعذّر كشف المفاصل: ${e.message ?: e.javaClass.simpleName}. " +
                    "جرّب صورة جسم أوضح أو عبّي النقاط يدوياً.")
        } finally {
            try { poseClient.close() } catch (e: Exception) {}
        }
        if (points.size < 6) throw IllegalStateException(
            "ما لقينا جسم واضح بالصورة. صورة واقف من الأمام وإضاءة منيحة " +
                "بتعطي أحسن نتيجة، أو عبّي النقاط يدوياً.")
        val mapped = PoseMapping.map(points, previous)

        var face: FaceInfo? = null
        val faceOptions = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .build()
        val faceClient = FaceDetection.getClient(faceOptions)
        try {
            val faces = Tasks.await(faceClient.process(image))
            val f = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            if (f != null) {
                face = FaceInfo(
                    headYaw = f.headEulerAngleY, headRoll = f.headEulerAngleZ,
                    leftEyeOpen = f.leftEyeOpenProbability ?: 1f,
                    rightEyeOpen = f.rightEyeOpenProbability ?: 1f,
                    smile = f.smilingProbability ?: 0f,
                    centerX = f.boundingBox.centerX().toFloat() / bmp.width,
                    centerY = f.boundingBox.centerY().toFloat() / bmp.height)
            }
        } catch (e: Exception) {
            // Face model may still be downloading via Play services; pose
            // result stays valid and the summary says so honestly.
            face = null
        } finally {
            try { faceClient.close() } catch (e: Exception) {}
        }

        val low = mapped.confidence.entries
            .filter { it.value < 0.45f }.map { it.key.label }
        val summary = buildString {
            append("✨ تعبّت المفاصل تلقائياً بثقة وسطية ")
            append("${(mapped.meanConfidence * 100).toInt()}%. ")
            if (mapped.halfBody) append("انكشف نصف جسم، ففعّلنا نصف الجسم. ")
            if (low.isNotEmpty())
                append("نقاط ضعيفة الثقة ضلّت يدوية، راجعها: ${low.joinToString("، ")}. ")
            if (face != null) {
                append("الوجه: ميلان رأس ${(face.headRoll).toInt()}°، ")
                append("ابتسامة ${(face.smile * 100).toInt()}%. ")
            } else {
                append("الوجه ما انكشف هالمرة (يمكن نموذجه عم ينزّل أول مرة). ")
            }
            append("اسحب أي نقطة حمراء للتصحيح اليدوي.")
        }
        return AutoJoints(mapped, face, summary)
    }
}
