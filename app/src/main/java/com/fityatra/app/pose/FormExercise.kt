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
    PLANK("Plank", "Side-on at floor level, head to feet in frame.", isHold = true),
    POSTURE("Posture check", "Stand relaxed facing the camera (or side-on) for 10 seconds, whole body in frame.", isHold = true);

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name }

        /** Best form-camera movement for a library exercise name, if any. */
        fun forExerciseName(name: String): FormExercise? {
            val n = name.lowercase()
            return when {
                n.contains("split squat") || n.contains("lunge") || n.contains("step-up") -> LUNGE
                n.contains("squat") || n.contains("leg press") -> SQUAT
                n.contains("deadlift") || n.contains("hip thrust") || n.contains("glute bridge") -> HINGE
                n.contains("push-up") || n.contains("pushup") -> PUSH_UP
                n.contains("overhead press") || n.contains("shoulder press") || n.contains("arnold") || n.contains("pike") -> OVERHEAD_PRESS
                n.contains("curl") && !n.contains("leg curl") -> BICEP_CURL
                n.contains("plank") -> PLANK
                else -> null
            }
        }
    }
}

data class FormIssue(val code: String, val title: String, val fix: String, val occurrences: Int = 1)

/** Live feedback while filming. */
data class LiveFeedback(
    val reps: Int,
    val phase: String,
    val angle: Double?,
    val cue: String?,
    val bodyInFrame: Boolean,
    val holdSeconds: Int = 0
)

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
