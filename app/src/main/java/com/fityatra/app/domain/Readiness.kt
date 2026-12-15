package com.fityatra.app.domain

import com.fityatra.app.data.entities.RecoveryLog
import kotlin.math.roundToInt

data class ReadinessResult(val score: Int, val label: String, val advice: String)

object Readiness {
    /**
     * 0-100 readiness from a check-in plus recent training load.
     * [workoutsLast3Days] adds fatigue when training back to back.
     */
    fun score(log: RecoveryLog, workoutsLast3Days: Int = 0): ReadinessResult {
        val sleep = ((log.sleepHours - 4.0) / 4.0).coerceIn(0.0, 1.0)          // 4h -> 0, 8h+ -> 1
        val quality = (log.sleepQuality - 1) / 4.0
        val energy = (log.energy - 1) / 4.0
        val soreness = 1 - (log.soreness - 1) / 4.0
        val stress = 1 - (log.stress - 1) / 4.0
        var s = 100 * (0.30 * sleep + 0.15 * quality + 0.25 * energy + 0.20 * soreness + 0.10 * stress)
        s -= (workoutsLast3Days - 2).coerceAtLeast(0) * 8
        val score = s.roundToInt().coerceIn(0, 100)
        return when {
            score >= 75 -> ReadinessResult(score, "Ready", "Good day to push. Try to beat last session's numbers.")
            score >= 55 -> ReadinessResult(score, "Moderate", "Train as planned but stop sets 1-2 reps short of failure.")
            score >= 35 -> ReadinessResult(score, "Low", "Cut volume by about a third, or swap for light cardio and mobility.")
            else -> ReadinessResult(score, "Recover", "Take a rest day: walk, stretch, sleep early.")
        }
    }
}
