package com.fityatra.app.ai

import com.fityatra.app.data.dao.SetWithContext
import com.fityatra.app.data.entities.*
import com.fityatra.app.domain.*
import com.fityatra.app.domain.TrainingStats.toLocalDate
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Snapshot of everything the coach looks at. */
data class CoachData(
    val settings: UserSettings,
    val activePlan: WorkoutPlan?,
    val planExercises: List<Pair<WorkoutPlanExercise, String>>,
    val sessions: List<WorkoutSession>,
    val recentSets: List<SetWithContext>,
    val recovery: List<RecoveryLog>,
    val formAnalyses: List<FormAnalysis>,
    val bodyMetrics: List<BodyMetric>,
    /** Health Connect readiness, newest first. */
    val readiness: List<DailyReadiness> = emptyList(),
    val today: LocalDate = LocalDate.now()
) {
    val unit get() = settings.unitSystem
    val summary: TrainingSummary by lazy { TrainingStats.summarize(sessions, recentSets, today) }
    val workoutsLast3Days: Int get() = sessions.count { it.isCompleted && !it.date.toLocalDate().isBefore(today.minusDays(2)) }
    val latestReadiness: ReadinessResult? get() = recovery.firstOrNull()?.let { Readiness.score(it, workoutsLast3Days) }
}

/** Renders [CoachData] as compact plain text for the AI model. */
object CoachContext {
    private val fmt = DateTimeFormatter.ISO_LOCAL_DATE

    fun render(d: CoachData): String = buildString {
        val s = d.settings
        val u = d.unit
        appendLine("TODAY: ${fmt.format(d.today)}")
        appendLine("TRAINEE")
        appendLine("- Goal: ${FitnessGoal.from(s.goal).displayName}; experience: ${Experience.from(s.experience).displayName}")
        appendLine("- Trains ${s.trainingDaysPerWeek} days/week, ~${s.sessionMinutes} min; equipment: ${Equipment.from(s.equipment).displayName}")
        if (s.age > 0) appendLine("- Age: ${s.age}")
        if (s.bodyWeight > 0) appendLine("- Body weight: ${Progression.fmt(s.bodyWeight)} $u")
        if (s.limitations.isNotBlank()) appendLine("- Injuries/limitations: ${s.limitations}")
        appendLine("- Units: $u")

        d.activePlan?.let { plan ->
            appendLine()
            appendLine("ACTIVE PLAN: ${plan.name} (${plan.daysPerWeek} days/week)")
            plan.startDate?.let { appendLine("- Started ${fmt.format(it.toLocalDate())}, week ${Schedule.weeksSince(it.toLocalDate(), d.today) + 1}; deload every ${s.deloadFrequencyWeeks} weeks") }
            d.planExercises.groupBy { it.first.dayOfWeek }.toSortedMap().forEach { (day, list) ->
                append("- Day $day: ")
                appendLine(list.joinToString("; ") { (pe, name) ->
                    "$name ${pe.sets}x${pe.reps}" + if (pe.weight > 0) " @${Progression.fmt(pe.weight)}$u" else ""
                })
            }
        }

        appendLine()
        val sum = d.summary
        appendLine("TRAINING SUMMARY")
        appendLine("- Completed workouts: ${sum.totalWorkouts}; this week: ${sum.workoutsThisWeek}; weekly streak: ${sum.weekStreak}")
        if (sum.averageDurationMinutes > 0) appendLine("- Average session: ${sum.averageDurationMinutes} min")
        appendLine("- Volume last 7 days: ${sum.volumeLast7Days.toInt()} $u·reps (previous 7 days: ${sum.volumePrevious7Days.toInt()})")

        val recentSessions = d.sessions.filter { it.isCompleted && !it.date.toLocalDate().isBefore(d.today.minusDays(28)) }
            .sortedBy { it.date }
        if (recentSessions.isNotEmpty()) {
            appendLine()
            appendLine("WORKOUTS, LAST 28 DAYS")
            val setsBySession = d.recentSets.groupBy { it.sessionId }
            recentSessions.forEach { w ->
                append("- ${fmt.format(w.date.toLocalDate())} day ${w.planDay}")
                if (w.durationMinutes > 0) append(", ${w.durationMinutes} min")
                if (w.perceivedEffort > 0) append(", session RPE ${w.perceivedEffort}")
                if (w.isDeload) append(", deload")
                appendLine(":")
                setsBySession[w.id].orEmpty().groupBy { it.exerciseName }.forEach { (name, sets) ->
                    appendLine("    $name: " + sets.joinToString(", ") {
                        (if (it.weight > 0) "${Progression.fmt(it.weight)}x${it.reps}" else "${it.reps} reps") + if (it.rpe > 0) " @RPE${it.rpe}" else ""
                    })
                }
                if (w.notes.isNotBlank()) appendLine("    Notes: ${w.notes}")
            }
        }

        if (sum.exercises.isNotEmpty()) {
            appendLine()
            appendLine("EXERCISE TRENDS (estimated 1RM over the last 4 sessions)")
            sum.exercises.take(12).forEach { e ->
                val pts = e.points.takeLast(4)
                appendLine("- ${e.name}: " + pts.joinToString(" → ") { if (it.bestE1rm > 0) Progression.fmt(Math.round(it.bestE1rm * 10) / 10.0) else "${it.topReps} reps" } +
                        " (${String.format("%+.1f", e.recentChangePercent)}%)")
            }
        }

        if (d.recovery.isNotEmpty()) {
            appendLine()
            appendLine("RECOVERY CHECK-INS (newest first; 1-5 scales, soreness/stress 5 = worst)")
            d.recovery.take(7).forEach { r ->
                val ready = Readiness.score(r)
                appendLine("- ${fmt.format(r.date.toLocalDate())}: sleep ${Progression.fmt(r.sleepHours)}h (quality ${r.sleepQuality}), energy ${r.energy}, soreness ${r.soreness}, stress ${r.stress}" +
                        (if (r.soreAreas.isNotBlank()) ", sore: ${r.soreAreas}" else "") + ", readiness ${ready.score}/100" +
                        (if (r.notes.isNotBlank()) ", note: ${r.notes}" else ""))
            }
        }

        if (d.readiness.isNotEmpty()) {
            appendLine()
            appendLine("HEALTH CONNECT READINESS (1-10, calculated on the phone; newest first)")
            d.readiness.take(7).forEach { r ->
                val day = LocalDate.ofEpochDay(r.epochDay)
                if (r.score == null) appendLine("- ${fmt.format(day)}: no data")
                else appendLine("- ${fmt.format(day)}: ${r.score}/10 ${r.label}; " +
                        ReadinessScore.parseComponents(r.detailsJson).joinToString("; ") { "${it.label} ${it.value}" } +
                        (if (r.adjustmentStatus == AdjustmentStatus.ACCEPTED) "; workout adjusted" else ""))
            }
        }

        if (d.formAnalyses.isNotEmpty()) {
            appendLine()
            appendLine("FORM CAMERA RESULTS (newest first)")
            d.formAnalyses.take(8).forEach { f ->
                val issues = com.fityatra.app.pose.FormSummary.decodeIssues(f.issues).joinToString("; ") { "${it.title} (${it.occurrences})" }
                appendLine("- ${fmt.format(f.recordedAt.toLocalDate())} ${f.movement}: ${f.repCount} reps/sec, form ${f.formScore}/100, posture ${f.postureScore}/100" +
                        (if (issues.isNotEmpty()) ", issues: $issues" else ", no issues"))
            }
        }

        if (d.bodyMetrics.isNotEmpty()) {
            appendLine()
            appendLine("BODY WEIGHT: " + d.bodyMetrics.takeLast(6).joinToString(", ") { "${fmt.format(it.date.toLocalDate())} ${Progression.fmt(it.bodyWeight)}$u" })
        }
    }
}
