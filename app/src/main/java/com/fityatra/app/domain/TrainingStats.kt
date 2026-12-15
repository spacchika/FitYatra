package com.fityatra.app.domain

import com.fityatra.app.data.dao.SetWithContext
import com.fityatra.app.data.entities.WorkoutSession
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.util.Date

data class ExercisePoint(val date: LocalDate, val bestE1rm: Double, val topWeight: Double, val topReps: Int, val volume: Double)

data class ExerciseProgress(
    val exerciseId: Long,
    val name: String,
    val points: List<ExercisePoint>,
    val bestE1rm: Double,
    val lastTop: SetResult?,
    val previousTop: SetResult?,
    /** Percent change in e1RM between the first and last of the recent sessions. */
    val recentChangePercent: Double
) {
    val trend: Trend get() = when {
        points.size < 2 -> Trend.NEW
        recentChangePercent > 1.0 -> Trend.UP
        recentChangePercent < -1.0 -> Trend.DOWN
        else -> Trend.FLAT
    }
}

enum class Trend { UP, DOWN, FLAT, NEW }

data class TrainingSummary(
    val totalWorkouts: Int,
    val workoutsThisWeek: Int,
    val weekStreak: Int,
    val averageDurationMinutes: Int,
    val volumeLast7Days: Double,
    val volumePrevious7Days: Double,
    val exercises: List<ExerciseProgress>
)

object TrainingStats {
    fun Date.toLocalDate(): LocalDate = toInstant().atZone(ZoneId.systemDefault()).toLocalDate()

    private fun weekKey(d: LocalDate) = d.get(IsoFields.WEEK_BASED_YEAR) * 100 + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)

    fun summarize(
        sessions: List<WorkoutSession>,
        sets: List<SetWithContext>,
        today: LocalDate = LocalDate.now()
    ): TrainingSummary {
        val completed = sessions.filter { it.isCompleted }
        val weeksWithWorkouts = completed.map { weekKey(it.date.toLocalDate()) }.toSet()
        var streak = 0
        var cursor = today
        if (weekKey(cursor) !in weeksWithWorkouts) cursor = cursor.minusWeeks(1)
        while (weekKey(cursor) in weeksWithWorkouts) { streak++; cursor = cursor.minusWeeks(1) }

        val durations = completed.map { it.durationMinutes }.filter { it > 0 }
        fun volumeBetween(fromDaysAgo: Long, toDaysAgo: Long) = sets.filter {
            val d = it.date.toLocalDate()
            !d.isBefore(today.minusDays(fromDaysAgo)) && d.isBefore(today.minusDays(toDaysAgo).plusDays(1))
        }.sumOf { it.reps * it.weight }

        return TrainingSummary(
            totalWorkouts = completed.size,
            workoutsThisWeek = completed.count { weekKey(it.date.toLocalDate()) == weekKey(today) },
            weekStreak = streak,
            averageDurationMinutes = if (durations.isEmpty()) 0 else durations.average().toInt(),
            volumeLast7Days = volumeBetween(6, 0),
            volumePrevious7Days = volumeBetween(13, 7),
            exercises = exerciseProgress(sets)
        )
    }

    fun exerciseProgress(sets: List<SetWithContext>): List<ExerciseProgress> =
        sets.groupBy { it.exerciseId }.map { (id, list) ->
            val bySession = list.groupBy { it.sessionId }.values.sortedBy { it.first().date }
            val points = bySession.map { s ->
                val top = s.maxWith(compareBy<SetWithContext>({ it.weight }, { it.reps }))
                ExercisePoint(
                    date = s.first().date.toLocalDate(),
                    bestE1rm = s.maxOf { Progression.estimatedOneRepMax(it.weight, it.reps) },
                    topWeight = top.weight,
                    topReps = top.reps,
                    volume = s.sumOf { it.weight * it.reps }
                )
            }
            val recent = points.takeLast(4)
            val metric: (ExercisePoint) -> Double = { if (it.bestE1rm > 0) it.bestE1rm else it.topReps.toDouble() }
            val change = if (recent.size >= 2 && metric(recent.first()) > 0)
                (metric(recent.last()) - metric(recent.first())) / metric(recent.first()) * 100 else 0.0
            ExerciseProgress(
                exerciseId = id,
                name = list.first().exerciseName,
                points = points,
                bestE1rm = points.maxOfOrNull { it.bestE1rm } ?: 0.0,
                lastTop = points.lastOrNull()?.let { SetResult(it.topReps, it.topWeight) },
                previousTop = points.dropLast(1).lastOrNull()?.let { SetResult(it.topReps, it.topWeight) },
                recentChangePercent = change
            )
        }.sortedByDescending { it.points.lastOrNull()?.date }
}
