package com.fityatra.app.pose

/** Movements the form camera knows how to judge. */
enum class FormExercise(
    val displayName: String,
    val cameraTip: String,
    val isHold: Boolean = false
) {
    SQUAT("Squat", "Side-on or front-on, whole body in frame, phone at hip height."),
    LUNGE("Lunge", "Side-on, whole body in frame."),
    HINGE("Deadlift / hinge", "Side-on, whole body and the bar in frame."),
    PUSH_UP("Push-up", "Side-on at floor level, head to feet in frame."),
    OVERHEAD_PRESS("Overhead press", "Side-on, arms fully visible at the top."),
    BICEP_CURL("Bicep curl", "Side-on, shoulder to hand in frame."),
    BENCH_PRESS("Bench / chest press", "Side-on at bench height, shoulder to hips and the bar in frame."),
    ROW("Row", "Side-on, whole torso and arms in frame."),
    VERTICAL_PULL("Pull-up / pulldown", "Front-on or side-on, head to hips and both arms in frame at the top."),
    RAISE("Lateral / front raise", "Front-on for lateral raises, side-on for front raises. Hips to hands in frame."),
    TRICEP_EXTENSION("Triceps extension", "Side-on, shoulder to hands in frame."),
    PLANK("Plank", "Side-on at floor level, head to feet in frame.", isHold = true),
    POSTURE("Posture check", "Stand relaxed facing the camera (or side-on) for 10 seconds, whole body in frame.", isHold = true),
    /** Any other exercise: tracks whichever joint moves the most and checks range, tempo and balance. */
    GENERAL("Any exercise", "Side-on with the moving limbs and your torso in frame. Reps are tracked on the joint that moves most.");

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name }

        /** Best form-camera movement for a library exercise name. Every exercise can be filmed: unknown ones use [GENERAL]. */
        fun forExerciseName(name: String): FormExercise {
            val n = name.lowercase()
            return when {
                n.contains("leg curl") || n.contains("leg extension") || n.contains("upright row") || n.contains("rowing") || n.contains("straight-arm") -> GENERAL
                n.contains("split squat") || n.contains("lunge") || n.contains("step-up") -> LUNGE
                n.contains("squat") || n.contains("leg press") -> SQUAT
                n.contains("deadlift") || n.contains("hip thrust") || n.contains("glute bridge") -> HINGE
                n.contains("push-up") || n.contains("pushup") -> PUSH_UP
                n.contains("overhead press") || n.contains("shoulder press") || n.contains("military press") || n.contains("arnold") || n.contains("pike") -> OVERHEAD_PRESS
                n.contains("bench") || n.contains("chest press") || n.contains("dumbbell press") || n.contains("floor press") -> BENCH_PRESS
                n.contains("pull-up") || n.contains("pullup") || n.contains("chin-up") || n.contains("chinup") || n.contains("pulldown") -> VERTICAL_PULL
                n.contains("row") -> ROW
                n.contains("lateral raise") || n.contains("front raise") || n.contains("side raise") -> RAISE
                n.contains("tricep") && !n.contains("dip") || n.contains("skull crusher") -> TRICEP_EXTENSION
                n.contains("curl") -> BICEP_CURL
                n.contains("side plank") -> GENERAL
                n.contains("plank") -> PLANK
                else -> GENERAL
            }
        }
    }
}

data class FormIssue(val code: String, val title: String, val fix: String, val occurrences: Int = 1)

/** Which moment of a rep a deviation was measured at. BOTTOM is the most bent point of the main joint, TOP the most open. */
enum class KeyFrame { BOTTOM, TOP }

/** A reference drawn over a snapshot to show where a body part should be. */
sealed interface Ghost {
    /** Rotate the b→c limb about [b] until angle a-b-c equals [target] degrees. */
    data class Angle(val a: Joint, val b: Joint, val c: Joint, val target: Double) : Ghost
    /** Rotate [upper] about [lower] until the segment leans [target] degrees from vertical. */
    data class Lean(val lower: Joint, val upper: Joint, val target: Double) : Ghost
}

/** One measured form deviation on one rep, with what to draw on its snapshot. */
data class Deviation(
    val issue: FormIssue,
    val rep: Int,
    val keyFrame: KeyFrame,
    val metric: String,
    val measured: Double,
    val unit: String,
    val targetText: String,
    /** How far off target, in [unit] (always positive). */
    val off: Double,
    val joints: List<Joint>,
    val ghost: Ghost? = null
) {
    fun measuredText() = fmtValue(measured, unit)
    fun offText() = fmtValue(off, unit) + " off target"
}

fun fmtValue(v: Double, unit: String) = when (unit) {
    "°" -> "${v.toInt()}°"
    "s" -> String.format("%.1f s", v)
    "%" -> "${v.toInt()}%"
    else -> String.format("%.2f%s", v, if (unit.isBlank()) "" else " $unit")
}

/** A finished, scored rep. */
data class RepResult(val rep: Int, val score: Int, val deviations: List<Deviation>, val seconds: Double?)

enum class MetricStatus { GOOD, WARN, BAD, INFO }

/** One number shown live on the camera screen. [joints] are highlighted when the status is BAD. */
data class LiveMetric(val label: String, val value: String, val status: MetricStatus = MetricStatus.INFO, val joints: List<Joint> = emptyList())

/** Live feedback while filming. */
data class LiveFeedback(
    val reps: Int,
    val phase: String,
    val angle: Double?,
    val cue: String?,
    val bodyInFrame: Boolean,
    val holdSeconds: Int = 0,
    val metrics: List<LiveMetric> = emptyList(),
    val lastRepScore: Int? = null,
    val scoreSoFar: Int? = null,
    val elapsedSeconds: Int = 0,
    /** Set when this frame is the new worst/best point of the rep, so the camera should keep a snapshot of it. */
    val keyFrame: KeyFrame? = null
) {
    val alertJoints: Set<Joint> get() = metrics.filter { it.status == MetricStatus.BAD }.flatMap { it.joints }.toSet()
}

data class FormSummary(
    val exercise: FormExercise,
    val reps: Int,
    val durationSeconds: Int,
    val formScore: Int,
    val postureScore: Int,
    val metrics: Map<String, Double>,
    val issues: List<FormIssue>
) {
    fun issuesEncoded(): String = issues.joinToString("\n") { "${it.title}|${it.fix}|${it.occurrences}" }

    companion object {
        fun decodeIssues(s: String): List<FormIssue> = s.lines().filter { it.isNotBlank() }.map {
            val parts = it.split("|")
            FormIssue(parts[0], parts[0], parts.getOrElse(1) { "" }, parts.getOrElse(2) { "1" }.toIntOrNull() ?: 1)
        }
    }
}
