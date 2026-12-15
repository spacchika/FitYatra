package com.fityatra.app.ai

import com.fityatra.app.data.entities.FormAnalysis
import com.fityatra.app.domain.*
import com.fityatra.app.domain.TrainingStats.toLocalDate
import com.fityatra.app.pose.FormSummary
import kotlin.math.roundToInt

/** Offline coach used when no AI key is set or the AI call fails. */
object RuleBasedCoach {

    fun analysis(d: CoachData): String = buildString {
        val s = d.summary
        val target = d.activePlan?.daysPerWeek ?: d.settings.trainingDaysPerWeek
        appendLine("Consistency")
        if (s.totalWorkouts == 0) {
            appendLine("- No completed workouts yet. Start your first session from the Today tab.")
            return@buildString
        }
        appendLine("- ${s.workoutsThisWeek} of $target planned workouts done this week; ${s.weekStreak}-week streak.")
        if (s.averageDurationMinutes > 0) appendLine("- Sessions average ${s.averageDurationMinutes} minutes.")
        if (s.volumePrevious7Days > 0) {
            val change = ((s.volumeLast7Days - s.volumePrevious7Days) / s.volumePrevious7Days * 100).roundToInt()
            appendLine("- Weekly volume is ${if (change >= 0) "up" else "down"} ${kotlin.math.abs(change)}% on the week before.")
        }
        val up = s.exercises.filter { it.trend == Trend.UP }
        val flat = s.exercises.filter { it.trend == Trend.FLAT && it.points.size >= 3 }
        val down = s.exercises.filter { it.trend == Trend.DOWN }
        appendLine()
        appendLine("Progress")
        if (up.isNotEmpty()) appendLine("- Improving: " + up.take(5).joinToString { "${it.name} (${String.format("%+.0f", it.recentChangePercent)}%)" })
        if (flat.isNotEmpty()) appendLine("- Stalled: " + flat.take(5).joinToString { it.name } + ". Try adding one rep per set before adding weight, or swap the variation for 4 weeks.")
        if (down.isNotEmpty()) appendLine("- Going backwards: " + down.take(5).joinToString { it.name } + ". Check sleep and recovery before pushing these.")
        if (up.isEmpty() && flat.isEmpty() && down.isEmpty()) appendLine("- Log a few more sessions to see trends.")

        d.latestReadiness?.let {
            appendLine()
            appendLine("Recovery")
            appendLine("- Latest readiness ${it.score}/100 (${it.label}). ${it.advice}")
        }
        formHighlights(d.formAnalyses)?.let { appendLine(); appendLine("Form"); append(it) }

        appendLine()
        appendLine("Focus next")
        val focus = mutableListOf<String>()
        if (s.workoutsThisWeek < target) focus += "Get the remaining ${target - s.workoutsThisWeek} workout(s) in this week."
        if (flat.isNotEmpty()) focus += "Break the plateau on ${flat.first().name}."
        if ((d.latestReadiness?.score ?: 100) < 55) focus += "Prioritise sleep and an easier session until readiness is above 55."
        if (d.formAnalyses.any { it.formScore in 1..69 }) focus += "Film your next ${d.formAnalyses.first { it.formScore in 1..69 }.movement.lowercase().replace('_', ' ')} set and fix the top issue before adding load."
        if (focus.isEmpty()) focus += "Keep progressing: beat last session by one rep or one small plate."
        focus.take(3).forEachIndexed { i, f -> appendLine("${i + 1}. $f") }
    }.trim()

    fun recommendation(d: CoachData): String = buildString {
        val plan = d.activePlan
        if (plan == null) {
            append("Create or activate a plan to get workout targets.")
            return@buildString
        }
        val lastDay = d.sessions.filter { it.isCompleted && it.planId == plan.id }.maxByOrNull { it.date }?.planDay
        val nextDay = Schedule.nextPlanDay(lastDay, plan.daysPerWeek)
        val week = plan.startDate?.let { Schedule.weeksSince(it.toLocalDate(), d.today) } ?: 0
        val deload = Progression.isDeloadWeek(week, d.settings.deloadFrequencyWeeks)
        val readiness = d.latestReadiness
        appendLine("Next workout: day $nextDay of ${plan.name}")
        if (deload) appendLine("- This is a deload week: use about ${100 - d.settings.deloadWeightDropPercent}% of your normal weights and stop well short of failure.")
        else if (readiness != null && readiness.score < 55) appendLine("- Readiness is ${readiness.score}/100: drop one set per exercise today.")
        appendLine()
        val bySetsExercise = d.recentSets.groupBy { it.exerciseId }
        d.planExercises.filter { it.first.dayOfWeek == nextDay }.forEach { (pe, name) ->
            val history = bySetsExercise[pe.exerciseId].orEmpty()
            val lastSession = history.maxByOrNull { it.date }?.sessionId
            val last = history.filter { it.sessionId == lastSession }.map { SetResult(it.reps, it.weight, it.rpe) }
            val next = Progression.suggestNext(pe.sets, pe.reps, last, d.unit, Progression.isLowerBody(name))
            var weight = next?.weight ?: pe.weight
            if (deload && weight > 0) weight = Progression.deloadWeight(weight, d.settings.deloadWeightDropPercent, d.unit)
            val w = if (weight > 0) " @ ${Progression.fmt(weight)} ${d.unit}" else ""
            appendLine("- $name: ${pe.sets} x ${next?.reps ?: pe.reps}$w")
            next?.let { appendLine("    ${it.reason}") } ?: appendLine("    No history yet: pick a weight you could lift for 2-3 more reps.")
        }
        val stalled = d.summary.exercises.filter { it.trend == Trend.FLAT && it.points.size >= 4 }
        if (stalled.size >= 3 && !deload) {
            appendLine()
            appendLine("Several lifts have stalled (${stalled.take(3).joinToString { it.name }}). Consider a deload week now.")
        }
        val frequentIssue = d.formAnalyses.flatMap { FormSummary.decodeIssues(it.issues) }.groupBy { it.title }.maxByOrNull { it.value.size }
        if (frequentIssue != null) {
            appendLine()
            appendLine("Form priority: ${frequentIssue.key}. ${frequentIssue.value.first().fix}")
        }
    }.trim()

    private val mobility = mapOf(
        "legs" to "Foam roll quads, hamstrings and calves (60 s each), then 2 x 30 s couch stretch per side.",
        "glutes" to "Pigeon stretch 2 x 45 s per side and 15 glute bridges.",
        "back" to "10 cat-cows, child's pose 60 s, and 2 x 30 s supine twist per side.",
        "chest" to "Doorway pec stretch 2 x 30 s per side and 15 band pull-aparts.",
        "shoulders" to "20 band pull-aparts, 10 wall slides, and sleeper stretch 30 s per side.",
        "arms" to "Light 2-minute band curls and pushdowns for blood flow, then wrist flexor stretch 30 s.",
        "core" to "Easy walk and 5 minutes of diaphragmatic breathing; skip direct core work today."
    )

    fun recovery(d: CoachData): String = buildString {
        val log = d.recovery.firstOrNull()
        if (log == null) {
            appendLine("Log a recovery check-in (sleep, energy, soreness) for personalised advice. General guidance:")
            appendLine("- Sleep 7-9 hours; keep a consistent bedtime.")
            appendLine("- Eat about 1.6-2.2 g of protein per kg of body weight daily and drink to pale urine.")
            appendLine("- Take at least one full rest day a week; walk 20-30 minutes on rest days.")
            return@buildString
        }
        val r = Readiness.score(log, d.workoutsLast3Days)
        appendLine("Readiness ${r.score}/100: ${r.label}")
        appendLine("- ${r.advice}")
        appendLine()
        appendLine("Today")
        if (log.sleepHours < 7) appendLine("- Sleep: you got ${Progression.fmt(log.sleepHours)} h. Aim for 7.5+ tonight: screens off 45 minutes before bed, cool dark room, no caffeine after 2 pm.")
        if (log.soreness >= 3) {
            val areas = log.soreAreas.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (areas.isEmpty()) appendLine("- Soreness: 15-20 minutes of easy cycling or walking raises blood flow without adding fatigue.")
            areas.forEach { a -> mobility[a]?.let { appendLine("- ${a.replaceFirstChar { c -> c.uppercase() }}: $it") } }
        }
        if (log.stress >= 4) appendLine("- Stress: 5 minutes of box breathing (4 s in, 4 s hold, 4 s out, 4 s hold) before training or bed.")
        if (log.energy <= 2) appendLine("- Energy is low: eat a carb + protein meal 2 hours before training and keep today's session short.")
        if (d.workoutsLast3Days >= 3) appendLine("- You trained ${d.workoutsLast3Days} times in 3 days. Make the next day an active recovery day.")
        appendLine("- Nutrition: protein at each meal (about ${if (d.settings.bodyWeight > 0) "${(d.settings.bodyWeight * if (d.unit == "lb") 0.8 else 1.8).roundToInt()} g" else "1.6-2.2 g/kg"} a day) and 2-3 litres of water.")
        appendLine("- See a physiotherapist if any pain is sharp, joint-specific, or lasts more than a week.")
    }.trim()

    fun formReview(a: FormAnalysis, previous: List<FormAnalysis>): String = buildString {
        val issues = FormSummary.decodeIssues(a.issues)
        appendLine("Form ${a.formScore}/100, posture ${a.postureScore}/100, ${a.repCount} reps.")
        val prev = previous.firstOrNull { it.id != a.id && it.movement == a.movement }
        if (prev != null) {
            val diff = a.formScore - prev.formScore
            appendLine(if (diff >= 0) "Up $diff points from your last ${a.movement.lowercase().replace('_', ' ')} check." else "Down ${-diff} points from last time; fatigue or load may be the cause.")
        }
        if (issues.isEmpty()) {
            appendLine("No form problems detected. Keep the load and film again when you increase it.")
            return@buildString
        }
        appendLine()
        issues.forEach { appendLine("- ${it.title} (${it.occurrences}x): ${it.fix}") }
        if (a.formScore < 60) {
            appendLine()
            appendLine("Reduce the load by about 10% until the score is above 75.")
        }
    }.trim()

    private fun formHighlights(list: List<FormAnalysis>): String? {
        if (list.isEmpty()) return null
        return buildString {
            list.groupBy { it.movement }.forEach { (m, items) ->
                val latest = items.first()
                val trend = if (items.size >= 2) latest.formScore - items[1].formScore else 0
                append("- ${m.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }}: latest ${latest.formScore}/100")
                if (items.size >= 2) append(" (${if (trend >= 0) "+" else ""}$trend)")
                FormSummary.decodeIssues(latest.issues).firstOrNull()?.let { append("; main issue: ${it.title}") }
                appendLine()
            }
        }
    }
}
