package com.fityatra.app.pose

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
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

    /** Where c would be if the b→c limb were rotated about b until angle a-b-c equals [target]. */
    fun targetForAngle(a: P, b: P, c: P, target: Double): P {
        val delta = Math.toRadians(target - angle(a, b, c))
        val vx = (c.x - b.x).toDouble(); val vy = (c.y - b.y).toDouble()
        fun rot(d: Double) = P((b.x + vx * cos(d) - vy * sin(d)).toFloat(), (b.y + vx * sin(d) + vy * cos(d)).toFloat())
        val p1 = rot(delta); val p2 = rot(-delta)
        return if (abs(angle(a, b, p1) - target) <= abs(angle(a, b, p2) - target)) p1 else p2
    }

    /** Where [upper] would be if the segment leaned [target] degrees from vertical, on the side it leans now. */
    fun targetForLean(lower: P, upper: P, target: Double): P {
        val len = distance(lower, upper)
        val dir = sign((upper.x - lower.x).toDouble()).let { if (it == 0.0) 1.0 else it }
        val t = Math.toRadians(target)
        return P((lower.x + dir * len * sin(t)).toFloat(), (lower.y - len * cos(t)).toFloat())
    }

    /** The value a deviation's ghost measures, read from another frame (e.g. the cleanest rep), for side-by-side comparison. */
    fun ghostValue(dev: Deviation, f: PoseFrame): Double? = when (val g = dev.ghost) {
        is Ghost.Angle -> if (dev.unit != "°") null else {
            val a = f.visible(g.a); val b = f.visible(g.b); val c = f.visible(g.c)
            if (a != null && b != null && c != null) angle(a, b, c) else null
        }
        is Ghost.Lean -> {
            val lo = f.visible(g.lower); val up = f.visible(g.upper)
            if (lo != null && up != null) leanFromVertical(lo, up) else null
        }
        null -> null
    }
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
