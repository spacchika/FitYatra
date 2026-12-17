package com.fityatra.app.physique

import com.fityatra.app.pose.Joint
import com.fityatra.app.pose.P
import com.fityatra.app.pose.PoseFrame
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The three standard physique angles. */
enum class PhysiqueView(val label: String, val tip: String) {
    FRONT("Front", "Face the camera, stand tall, arms held a little away from your sides."),
    SIDE("Side", "Turn 90° so your side faces the camera, arms relaxed, stand tall."),
    BACK("Back", "Turn your back to the camera, arms held a little away from your sides.");

    companion object { fun from(s: String?) = entries.firstOrNull { it.name == s } }
}

/** Muscle areas the aesthetic check reasons about. */
enum class Zone(val displayName: String, val group: String) {
    UPPER_CHEST("Upper chest", "Chest"),
    MID_CHEST("Middle chest", "Chest"),
    LOWER_CHEST("Lower chest", "Chest"),
    FRONT_DELTS("Front shoulders", "Shoulders"),
    SIDE_DELTS("Side shoulders (width)", "Shoulders"),
    REAR_DELTS("Rear shoulders", "Shoulders"),
    LATS("Lats (back width)", "Back"),
    UPPER_BACK("Upper back (thickness)", "Back"),
    BICEPS("Biceps", "Arms"),
    TRICEPS("Triceps", "Arms"),
    ABS("Abs", "Core"),
    OBLIQUES("Obliques", "Core"),
    QUADS("Quads", "Legs"),
    HAMSTRINGS("Hamstrings", "Legs"),
    GLUTES("Glutes", "Legs"),
    CALVES("Calves", "Legs");

    companion object { fun from(s: String?) = entries.firstOrNull { it.name == s } }
}

/** A person/background mask: true where the person is. Row-major, [width] × [height]. */
class Mask(val width: Int, val height: Int, val data: BooleanArray) {
    init { require(data.size == width * height) }
    operator fun get(x: Int, y: Int) = x in 0 until width && y in 0 until height && data[y * width + x]

    /**
     * The horizontal run of person pixels on row [y] that contains [nearX], or the closest run
     * within [slack] pixels of it. Null if the row is empty there.
     */
    fun runAt(y: Int, nearX: Int, slack: Int = width / 20): IntRange? {
        if (y !in 0 until height) return null
        var x = nearX.coerceIn(0, width - 1)
        if (!this[x, y]) {
            x = (1..slack).asSequence().flatMap { sequenceOf(nearX - it, nearX + it) }.firstOrNull { this[it, y] } ?: return null
        }
        var l = x; var r = x
        while (this[l - 1, y]) l--
        while (this[r + 1, y]) r++
        return l..r
    }
}

val IntRange.span get() = last - first + 1

/** The landmarks the physique check needs, in the cropped photo's pixel coordinates. */
data class BodyGeometry(
    val shoulderY: Float,
    val hipY: Float,
    val midX: Float,
    val shoulderX: Float,
    val hipX: Float,
    /** Torso length (shoulder line to hip line) in pixels. */
    val torso: Float,
    val leftElbow: P?, val rightElbow: P?,
    /** +1 if the person faces image-right, -1 if image-left, 0 if unknown (side view only). */
    val facing: Int
) {
    fun yAt(fraction: Float) = shoulderY + fraction * torso

    companion object {
        /** Builds the geometry from a pose, shifted up by [cropTop] pixels. Null if shoulders or hips can't be seen. */
        fun from(frame: PoseFrame, cropTop: Float, facePoints: List<P> = emptyList()): BodyGeometry? {
            val shoulders = listOfNotNull(frame.visible(Joint.LEFT_SHOULDER, 0.3f), frame.visible(Joint.RIGHT_SHOULDER, 0.3f))
            val hips = listOfNotNull(frame.visible(Joint.LEFT_HIP, 0.3f), frame.visible(Joint.RIGHT_HIP, 0.3f))
            if (shoulders.isEmpty() || hips.isEmpty()) return null
            val sY = shoulders.map { it.y }.average().toFloat() - cropTop
            val hY = hips.map { it.y }.average().toFloat() - cropTop
            val t = hY - sY
            if (t <= 0f) return null
            val sX = shoulders.map { it.x }.average().toFloat()
            val hX = hips.map { it.x }.average().toFloat()
            fun shift(p: P?) = p?.copy(y = p.y - cropTop)
            return BodyGeometry(
                sY, hY, (sX + hX) / 2, sX, hX, t,
                shift(frame.visible(Joint.LEFT_ELBOW, 0.4f)), shift(frame.visible(Joint.RIGHT_ELBOW, 0.4f)),
                facingOf(frame, facePoints)
            )
        }

        /** Which way a side-on person faces: the nose sits ahead of the ears, toes ahead of heels. */
        fun facingOf(frame: PoseFrame, facePoints: List<P> = emptyList()): Int {
            val nose = frame.visible(Joint.NOSE, 0.4f)
            val ears = listOfNotNull(frame.visible(Joint.LEFT_EAR, 0.3f), frame.visible(Joint.RIGHT_EAR, 0.3f))
            if (nose != null && ears.isNotEmpty()) {
                val d = nose.x - ears.map { it.x }.average().toFloat()
                if (abs(d) > 2f) return if (d > 0) 1 else -1
            }
            val toes = listOfNotNull(frame.visible(Joint.LEFT_FOOT, 0.3f), frame.visible(Joint.RIGHT_FOOT, 0.3f))
            val heels = listOfNotNull(frame.visible(Joint.LEFT_HEEL, 0.3f), frame.visible(Joint.RIGHT_HEEL, 0.3f))
            if (toes.isNotEmpty() && heels.isNotEmpty()) {
                val d = toes.map { it.x }.average() - heels.map { it.x }.average()
                if (abs(d) > 2) return if (d > 0) 1 else -1
            }
            return 0
        }
    }
}

object PhysiqueMath {
    /**
     * Row above which everything is cut away so no face is kept: a little above the shoulder line,
     * and always well below the mouth/chin if any face point was seen. Null when the shoulders and
     * hips aren't visible (the photo is then rejected).
     */
    fun headCropY(frame: PoseFrame, facePoints: List<P>): Float? {
        val g = BodyGeometry.from(frame, 0f) ?: return null
        val shoulderTop = listOfNotNull(frame.visible(Joint.LEFT_SHOULDER, 0.3f), frame.visible(Joint.RIGHT_SHOULDER, 0.3f)).minOf { it.y }
        var y = shoulderTop - SHOULDER_MARGIN * g.torso
        val lowestFace = facePoints.filter { it.visibility >= 0.3f }.maxOfOrNull { it.y }
        if (lowestFace != null) y = max(y, lowestFace + CHIN_MARGIN * g.torso)
        return max(0f, y)
    }

    /** Space left above the shoulder line, as a fraction of torso length. */
    const val SHOULDER_MARGIN = 0.08f
    /** Distance kept below the lowest face point seen (mouth → under the chin). */
    const val CHIN_MARGIN = 0.14f

    private fun rows(g: BodyGeometry, from: Float, to: Float, h: Int): IntRange {
        val a = g.yAt(from).toInt().coerceIn(0, h - 1)
        val b = g.yAt(to).toInt().coerceIn(0, h - 1)
        return min(a, b)..max(a, b)
    }

    private fun widths(mask: Mask, g: BodyGeometry, from: Float, to: Float, x: Int = g.midX.toInt()) =
        rows(g, from, to, mask.height).mapNotNull { y -> mask.runAt(y, x)?.span }

    /** True when an elbow is merged into the torso's outline, which makes widths unreliable. */
    fun armsTouching(mask: Mask, g: BodyGeometry): Boolean = listOfNotNull(g.leftElbow, g.rightElbow).any { e ->
        val run = mask.runAt(e.y.toInt(), g.midX.toInt()) ?: return@any false
        e.x.toInt() in run
    }

    /** Front or back photo: shoulder (deltoid) width, widest upper-back/chest width, and narrowest waist. */
    fun frontBack(mask: Mask, g: BodyGeometry): Map<String, Double> {
        val out = mutableMapOf<String, Double>()
        val shoulder = widths(mask, g, -0.05f, 0.15f).maxOrNull()
        val upper = widths(mask, g, 0.22f, 0.42f).maxOrNull()
        val waist = widths(mask, g, 0.55f, 0.9f).minOrNull()
        val touching = armsTouching(mask, g)
        out["armsTouching"] = if (touching) 1.0 else 0.0
        if (shoulder != null) out["shoulderWidth"] = shoulder / g.torso.toDouble()
        if (waist != null) out["waistWidth"] = waist / g.torso.toDouble()
        if (shoulder != null && waist != null && waist > 0 && !touching) out["shoulderToWaist"] = shoulder.toDouble() / waist
        if (upper != null && waist != null && waist > 0 && !touching) out["upperToWaist"] = upper.toDouble() / waist
        return out
    }

    /**
     * Side photo: how far the chest, belly and glutes stick out, measured on the silhouette's front and
     * back edges relative to the shoulder/hip landmarks, all as fractions of torso length.
     */
    fun side(mask: Mask, g: BodyGeometry): Map<String, Double> {
        if (g.facing == 0) return emptyMap()
        val f = g.facing
        val mid = g.midX.toInt()
        fun front(y: Int) = mask.runAt(y, mid)?.let { if (f > 0) it.last else it.first }
        fun back(y: Int) = mask.runAt(y, mid)?.let { if (f > 0) it.first else it.last }
        fun ahead(y: Int) = front(y)?.let { (it - g.shoulderX) * f / g.torso.toDouble() }
        fun behind(y: Int) = back(y)?.let { (g.hipX - it) * f / g.torso.toDouble() }
        val h = mask.height
        val out = mutableMapOf<String, Double>()
        val upper = rows(g, 0.08f, 0.16f, h).mapNotNull(::ahead).maxOrNull()
        val chest = rows(g, 0.2f, 0.42f, h).mapNotNull(::ahead).maxOrNull()
        val belly = rows(g, 0.6f, 0.95f, h).mapNotNull(::ahead).maxOrNull()
        val lowerBack = rows(g, 0.6f, 0.85f, h).mapNotNull(::behind).minOrNull()
        val glutes = rows(g, 0.95f, 1.25f, h).mapNotNull(::behind).maxOrNull()
        val depth = rows(g, 0.2f, 0.42f, h).mapNotNull { mask.runAt(it, mid)?.span }.maxOrNull()
        if (chest != null) out["chestProjection"] = chest
        if (depth != null) out["chestDepth"] = depth / g.torso.toDouble()
        if (upper != null && chest != null && chest > 0.02) out["upperChestFill"] = upper / chest
        if (belly != null && chest != null && chest > 0.02) out["bellyToChest"] = belly / chest
        if (glutes != null && lowerBack != null) out["gluteShelf"] = glutes - lowerBack
        return out
    }

    fun measure(view: PhysiqueView, mask: Mask, g: BodyGeometry) = when (view) {
        PhysiqueView.FRONT, PhysiqueView.BACK -> frontBack(mask, g)
        PhysiqueView.SIDE -> side(mask, g)
    }
}
