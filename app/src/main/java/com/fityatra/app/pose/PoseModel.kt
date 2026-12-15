package com.fityatra.app.pose

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** Body landmarks we use, numbered as in ML Kit's PoseLandmark. */
enum class Joint(val mlKitType: Int) {
    NOSE(0), LEFT_EAR(7), RIGHT_EAR(8),
    LEFT_SHOULDER(11), RIGHT_SHOULDER(12), LEFT_ELBOW(13), RIGHT_ELBOW(14),
    LEFT_WRIST(15), RIGHT_WRIST(16), LEFT_HIP(23), RIGHT_HIP(24),
    LEFT_KNEE(25), RIGHT_KNEE(26), LEFT_ANKLE(27), RIGHT_ANKLE(28),
    LEFT_HEEL(29), RIGHT_HEEL(30), LEFT_FOOT(31), RIGHT_FOOT(32)
}

/** Image coordinates (y grows downward) and how likely the point is visible (0..1). */
data class P(val x: Float, val y: Float, val visibility: Float = 1f)

data class PoseFrame(val timestampMs: Long, val points: Map<Joint, P>) {
    fun visible(j: Joint, min: Float = 0.5f): P? = points[j]?.takeIf { it.visibility >= min }
}

enum class Side { LEFT, RIGHT }

object PoseMath {
    /** Angle ABC in degrees (0..180). */
    fun angle(a: P, b: P, c: P): Double {
        val v1x = a.x - b.x; val v1y = a.y - b.y
        val v2x = c.x - b.x; val v2y = c.y - b.y
        val n = sqrt((v1x * v1x + v1y * v1y).toDouble()) * sqrt((v2x * v2x + v2y * v2y).toDouble())
        if (n == 0.0) return 180.0
        val cos = ((v1x * v2x + v1y * v2y) / n).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cos))
    }

    /** Degrees a segment (from lower to upper point) leans away from vertical. */
    fun leanFromVertical(lower: P, upper: P): Double {
        val dx = (upper.x - lower.x).toDouble()
        val dy = (lower.y - upper.y).toDouble() // up is positive
        return Math.toDegrees(abs(atan2(dx, dy)))
    }

    /** Degrees a left-right segment tilts from horizontal (0 = level). */
    fun tiltFromHorizontal(a: P, b: P): Double {
        val deg = Math.toDegrees(abs(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())))
        return if (deg > 90) 180 - deg else deg
    }

    fun distance(a: P, b: P): Double = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())

    fun mid(a: P, b: P) = P((a.x + b.x) / 2, (a.y + b.y) / 2, minOf(a.visibility, b.visibility))
}

/** Joint helpers that pick one side of the body. */
fun PoseFrame.side(side: Side, left: Joint, right: Joint): P? =
    if (side == Side.LEFT) visible(left) else visible(right)

/** The side whose hip-knee-ankle chain is more visible (the side facing a side-on camera). */
fun PoseFrame.bestSide(): Side {
    fun score(vararg js: Joint) = js.sumOf { (points[it]?.visibility ?: 0f).toDouble() }
    val l = score(Joint.LEFT_SHOULDER, Joint.LEFT_ELBOW, Joint.LEFT_HIP, Joint.LEFT_KNEE, Joint.LEFT_ANKLE)
    val r = score(Joint.RIGHT_SHOULDER, Joint.RIGHT_ELBOW, Joint.RIGHT_HIP, Joint.RIGHT_KNEE, Joint.RIGHT_ANKLE)
    return if (l >= r) Side.LEFT else Side.RIGHT
}
