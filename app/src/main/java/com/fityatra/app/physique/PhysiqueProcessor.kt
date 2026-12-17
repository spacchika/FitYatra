package com.fityatra.app.physique

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.fityatra.app.pose.P
import com.fityatra.app.pose.toFrame
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.nio.ByteOrder

/** Pose landmarks 0–10 in ML Kit are the face: nose, eyes, ears and mouth corners. */
fun Pose.facePoints(): List<P> = (0..10).mapNotNull { t -> getPoseLandmark(t)?.let { P(it.position.x, it.position.y, it.inFrameLikelihood) } }

sealed class ProcessResult {
    /** [photo] has the head cut off (and any leftover face blacked out); only this is ever stored. */
    class Ok(val photo: Bitmap, val meta: ViewMeta) : ProcessResult()
    class Rejected(val reason: String) : ProcessResult()
}

/**
 * Turns a camera still into a private physique photo, all on the phone with ML Kit's bundled models:
 * 1. finds the body (pose), 2. cuts away everything above the shoulders so the face is never kept,
 * 3. double-checks with a face detector and blacks out anything it still finds,
 * 4. segments the body outline and measures it.
 * The original frame is only held in memory and is dropped when this returns.
 */
class PhysiqueProcessor : Closeable {
    private val pose = PoseDetection.getClient(PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE).build())
    private val faces = FaceDetection.getClient(
        FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).setMinFaceSize(0.05f).build()
    )
    private val segmenter = Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build())

    suspend fun process(source: Bitmap, view: PhysiqueView): ProcessResult = withContext(Dispatchers.Default) {
        val bmp = scaleDown(source, MAX_SIDE)
        val detected = pose.process(InputImage.fromBitmap(bmp, 0)).await()
        val frame = detected.toFrame(0)
        val face = detected.facePoints()
        val cropTop = PhysiqueMath.headCropY(frame, face)
            ?: return@withContext ProcessResult.Rejected("Couldn't see your shoulders and hips. Step back so you're in frame from shoulders to knees.")
        if (cropTop > bmp.height * 0.6f) return@withContext ProcessResult.Rejected("You're too low in the frame. Step back or raise the phone.")
        val top = cropTop.toInt()
        val photo = Bitmap.createBitmap(bmp, 0, top, bmp.width, bmp.height - top).copy(Bitmap.Config.ARGB_8888, true)
        if (bmp !== source) bmp.recycle()

        // Second safety net: black out any face still visible (head tilted down, a mirror, a poster...).
        val leftover = faces.process(InputImage.fromBitmap(photo, 0)).await()
        val canvas = Canvas(photo)
        val black = Paint().apply { color = 0xFF000000.toInt() }
        leftover.forEach { f ->
            val r = RectF(f.boundingBox)
            r.inset(-r.width() * 0.25f, -r.height() * 0.3f)
            canvas.drawRect(r, black)
        }

        val mask = segmenter.process(InputImage.fromBitmap(photo, 0)).await()
        val buf = mask.buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
        val data = BooleanArray(mask.width * mask.height) { buf.get(it) > 0.5f }
        val outline = Mask(mask.width, mask.height, data)
        val geometry = BodyGeometry.from(frame, cropTop, face)
        val measures = geometry?.let { PhysiqueMath.measure(view, outline, it) } ?: emptyMap()
        ProcessResult.Ok(photo, ViewMeta(measures, faceRedacted = leftover.isNotEmpty()))
    }

    override fun close() { pose.close(); faces.close(); segmenter.close() }

    private fun scaleDown(b: Bitmap, max: Int): Bitmap {
        val long = maxOf(b.width, b.height)
        if (long <= max) return b
        val k = max.toFloat() / long
        return Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true)
    }

    companion object { const val MAX_SIDE = 1600 }
}
