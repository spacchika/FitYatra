package com.fityatra.app.domain

import kotlin.math.floor
import kotlin.math.roundToInt

data class SetResult(val reps: Int, val weight: Double, val rpe: Int = 0)

data class NextTarget(val weight: Double, val reps: Int, val reason: String)

object Progression {

    /** Epley estimated one-rep max. */
    fun estimatedOneRepMax(weight: Double, reps: Int): Double =
        if (weight <= 0 || reps <= 0) 0.0 else if (reps == 1) weight else weight * (1 + reps / 30.0)

    fun increment(weight: Double, unit: String, lowerBody: Boolean): Double {
        val kg = unit != "lb"
        return when {
            weight < (if (kg) 20.0 else 45.0) -> if (kg) 1.0 else 2.5
            lowerBody -> if (kg) 5.0 else 10.0
            else -> if (kg) 2.5 else 5.0
        }
    }

    /** Rounds to the nearest plate step (1.25 kg / 2.5 lb). */
    fun roundToPlate(weight: Double, unit: String): Double {
        val step = if (unit == "lb") 2.5 else 1.25
        return (weight / step).roundToInt() * step
    }

    /**
     * Double progression: add weight once every set hits the target reps at a manageable effort,
     * otherwise chase reps, and back off when performance falls well short.
     */
    fun suggestNext(
        targetSets: Int,
        targetReps: Int,
        last: List<SetResult>,
        unit: String = "kg",
        lowerBody: Boolean = false
    ): NextTarget? {
        if (last.isEmpty()) return null
        val working = last.sortedByDescending { it.weight }.take(targetSets.coerceAtLeast(1))
        val topWeight = working.maxOf { it.weight }
        val avgRpe = working.filter { it.rpe > 0 }.map { it.rpe }.average().let { if (it.isNaN()) 0.0 else it }
        val allHit = working.size >= targetSets && working.all { it.reps >= targetReps }
        val worst = working.minOf { it.reps }

        if (topWeight <= 0.0) {
            // Bodyweight movement: progress reps.
            return if (allHit) NextTarget(0.0, targetReps + 2, "Hit every set. Add 2 reps or slow the tempo.")
            else NextTarget(0.0, targetReps, "Aim for $targetReps reps on every set before adding more.")
        }
        return when {
            allHit && (avgRpe == 0.0 || avgRpe <= 8.5) -> {
                val next = roundToPlate(topWeight + increment(topWeight, unit, lowerBody), unit)
                NextTarget(next, targetReps, "All $targetSets×$targetReps done. Add ${fmt(next - topWeight)} $unit.")
            }
            allHit -> NextTarget(topWeight, targetReps, "Target reps hit but effort was high (RPE ${fmt(avgRpe)}). Repeat this weight.")
            worst < floor(targetReps * 0.75) -> {
                val next = roundToPlate(topWeight * 0.95, unit)
                NextTarget(next, targetReps, "Reps dropped to $worst. Reduce to ${fmt(next)} $unit and rebuild.")
            }
            else -> NextTarget(topWeight, targetReps, "Stay at ${fmt(topWeight)} $unit until every set reaches $targetReps reps.")
        }
    }

    fun isDeloadWeek(weeksSinceStart: Int, frequencyWeeks: Int): Boolean =
        frequencyWeeks > 0 && weeksSinceStart > 0 && (weeksSinceStart + 1) % frequencyWeeks == 0

    fun deloadWeight(weight: Double, dropPercent: Int, unit: String = "kg"): Double =
        roundToPlate(weight * (100 - dropPercent) / 100.0, unit)

    private val lowerBodyWords = listOf("squat", "deadlift", "leg press", "lunge", "hip thrust", "step-up", "calf", "glute")
    fun isLowerBody(exerciseName: String) = lowerBodyWords.any { exerciseName.lowercase().contains(it) }

    fun fmt(v: Double): String {
        // Round first so converted weights such as 99.99999999 show as "100".
        val r = Math.round(v * 10) / 10.0
        return if (r == floor(r)) r.toLong().toString() else String.format("%.1f", r)
    }
}
