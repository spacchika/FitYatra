package com.fityatra.app.pose

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.io.Closeable

/** Size of the upright camera image the landmarks refer to. */
data class FrameSize(val width: Int, val height: Int)

/**
 * CameraX analyzer that runs ML Kit pose detection (on-device, bundled model) and reports
 * frames in upright image coordinates.
 */
class PoseFrameAnalyzer(
    private val onFrame: (PoseFrame, FrameSize, snapshot: () -> Bitmap?) -> Unit
) : ImageAnalysis.Analyzer, Closeable {

    private val detector = PoseDetection.getClient(
        PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build()
    )

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        val media = imageProxy.image ?: run { imageProxy.close(); return }
        val rotation = imageProxy.imageInfo.rotationDegrees
        val size = if (rotation == 90 || rotation == 270) FrameSize(imageProxy.height, imageProxy.width) else FrameSize(imageProxy.width, imageProxy.height)
        val ts = System.currentTimeMillis()
        detector.process(InputImage.fromMediaImage(media, rotation))
            .addOnCompleteListener { task ->
                // One listener so the image is still open while the caller decides whether to keep a snapshot.
                if (task.isSuccessful) onFrame(task.result.toFrame(ts), size) { runCatching { uprightBitmap(imageProxy, rotation) }.getOrNull() }
                imageProxy.close()
            }
    }

    override fun close() = detector.close()

    /** Upright copy of the camera frame, scaled so its long side is at most 640 px. */
    private fun uprightBitmap(imageProxy: ImageProxy, rotation: Int): Bitmap {
        val src = imageProxy.toBitmap()
        val longSide = maxOf(src.width, src.height)
        val k = if (longSide > 640) 640f / longSide else 1f
        val m = Matrix().apply { postRotate(rotation.toFloat()); postScale(k, k) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }
}

fun Pose.toFrame(ts: Long): PoseFrame {
    val map = HashMap<Joint, P>()
    for (j in Joint.entries) {
        val lm = getPoseLandmark(j.mlKitType) ?: continue
        map[j] = P(lm.position.x, lm.position.y, lm.inFrameLikelihood)
    }
    return PoseFrame(ts, map)
}

/** Bones drawn in the skeleton overlay. */
val skeletonBones = listOf(
    Joint.LEFT_SHOULDER to Joint.RIGHT_SHOULDER, Joint.LEFT_HIP to Joint.RIGHT_HIP,
    Joint.LEFT_SHOULDER to Joint.LEFT_HIP, Joint.RIGHT_SHOULDER to Joint.RIGHT_HIP,
    Joint.LEFT_SHOULDER to Joint.LEFT_ELBOW, Joint.LEFT_ELBOW to Joint.LEFT_WRIST,
    Joint.RIGHT_SHOULDER to Joint.RIGHT_ELBOW, Joint.RIGHT_ELBOW to Joint.RIGHT_WRIST,
    Joint.LEFT_HIP to Joint.LEFT_KNEE, Joint.LEFT_KNEE to Joint.LEFT_ANKLE,
    Joint.RIGHT_HIP to Joint.RIGHT_KNEE, Joint.RIGHT_KNEE to Joint.RIGHT_ANKLE,
    Joint.LEFT_ANKLE to Joint.LEFT_HEEL, Joint.RIGHT_ANKLE to Joint.RIGHT_HEEL,
    Joint.LEFT_HEEL to Joint.LEFT_FOOT, Joint.RIGHT_HEEL to Joint.RIGHT_FOOT,
    Joint.LEFT_EAR to Joint.LEFT_SHOULDER, Joint.RIGHT_EAR to Joint.RIGHT_SHOULDER
)
