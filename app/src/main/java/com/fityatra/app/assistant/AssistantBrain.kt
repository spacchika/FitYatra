package com.fityatra.app.assistant

import com.fityatra.app.domain.Readiness
import com.fityatra.app.domain.ReadinessResult

/**
 * Yatri, FitYatra's voice coach. This file is the conversation itself: what Yatri says, which
 * replies it offers, and what the answers mean. It is pure Kotlin (no Android), so it is unit
 * tested, and the iPhone app's `Assistant.swift` follows the same script.
 *
 * The flow on app open: greet → "how are you feeling?" → "how did you sleep?" → save a check-in →
 * readiness summary, today's workout and a recommendation → "shall we start?" → free questions.
 */

/** One planned exercise for today. */
data class PlannedExercise(val name: String, val sets: Int, val reps: Int)

/** Today's workout as the assistant describes it; null in [AssistantFacts] when there is no active plan. */
data class TodayWorkout(
    val planName: String,
    val day: Int,
    val dayName: String,
    val scheduledToday: Boolean,
    val inProgress: Boolean,
    val deload: Boolean,
    val minutes: Int,
    val exercises: List<PlannedExercise>
)

/** Everything Yatri knows when the conversation starts. */
data class AssistantFacts(
    val name: String,
    val hour: Int,
    val workout: TodayWorkout?,
    val workoutsLast3Days: Int = 0,
    val workoutsThisWeek: Int = 0,
    val daysPerWeek: Int = 3,
    /** Today's check-in values if the user already checked in today. */
    val existingCheckIn: CheckInValues? = null,
    /** True when an AI key is set, so open questions go to the AI coach. */
    val aiAvailable: Boolean = false
)

/** Check-in values on the app's 1-5 scales (soreness and stress: 5 = worst). */
data class CheckInValues(
    val sleepHours: Double,
    val sleepQuality: Int,
    val energy: Int,
    val soreness: Int,
    val stress: Int,
    val soreAreas: List<String> = emptyList(),
    val notes: String = ""
)

enum class Feeling { GREAT, GOOD, OKAY, LOW, TIRED, SORE, STRESSED, UNWELL }

/** A visual card shown with a turn. */
sealed interface AssistantCard {
    data class ReadinessCard(val score: Int, val label: String) : AssistantCard
    data class WorkoutCard(val title: String, val subtitle: String, val exercises: List<PlannedExercise>) : AssistantCard
}

/** Something the app should do after Yatri speaks. */
sealed interface AssistantAction {
    data object StartWorkout : AssistantAction
    data object Close : AssistantAction
    data class AskCoach(val question: String) : AssistantAction
    data class SaveCheckIn(val values: CheckInValues) : AssistantAction
}

/** One assistant reply: what to say, quick replies, and an optional card and action. */
data class Turn(
    val say: String,
    val chips: List<String> = emptyList(),
    val card: AssistantCard? = null,
    val action: AssistantAction? = null,
    /** True when Yatri asked something and should listen for the answer. */
    val listen: Boolean = chips.isNotEmpty()
)

class AssistantBrain(private val facts: AssistantFacts) {

    enum class Step { FEELING, SLEEP, NEXT, DONE }

    var step = Step.FEELING
        private set
    private var feelings: Set<Feeling> = emptySet()
    private var feelingText = ""
    var checkIn: CheckInValues? = facts.existingCheckIn
        private set

    /** The opening lines. */
    fun start(): List<Turn> {
        val hello = "${greeting(facts.hour)}${if (facts.name.isNotBlank()) ", ${facts.name}" else ""}."
        val existing = facts.existingCheckIn
        if (existing != null) {
            step = Step.NEXT
            return listOf(Turn("$hello Welcome back. Here's where things stand.", listen = false)) + briefing(existing)
        }
        step = Step.FEELING
        return listOf(Turn("$hello I'm Yatri, your coach. How are you feeling today?", FEELING_CHIPS))
    }

    /** Handles the user's answer, typed, tapped or spoken. */
    fun reply(input: String): List<Turn> {
        val text = input.trim()
        if (text.isEmpty()) return listOf(Turn("Sorry, I didn't catch that.", chipsFor(step)))
        if (isGoodbye(text) && step != Step.SLEEP) return listOf(close())
        return when (step) {
            Step.FEELING -> onFeeling(text)
            Step.SLEEP -> onSleep(text)
            Step.NEXT, Step.DONE -> onNext(text)
        }
    }

    private fun onFeeling(text: String): List<Turn> {
        if (isStart(text)) {
            // Straight to training: skip the check-in.
            step = Step.NEXT
            return onNext(text)
        }
        feelings = parseFeelings(text)
        feelingText = text
        if (feelings.isEmpty()) feelings = setOf(Feeling.OKAY)
        step = Step.SLEEP
        val ack = when {
            Feeling.UNWELL in feelings -> "Sorry to hear that."
            Feeling.GREAT in feelings -> "Love that energy."
            Feeling.SORE in feelings && Feeling.TIRED in feelings -> "Tired and sore, got it."
            Feeling.SORE in feelings -> "Noted, a bit sore."
            Feeling.TIRED in feelings || Feeling.LOW in feelings -> "Got it, running a bit low."
            Feeling.STRESSED in feelings -> "Thanks for telling me."
            else -> "Good to know."
        }
        return listOf(Turn("$ack How did you sleep last night?", SLEEP_CHIPS))
    }

    private fun onSleep(text: String): List<Turn> {
        val (hours, quality) = parseSleep(text)
        val values = checkInFrom(feelings, hours, quality, parseSoreAreas(feelingText + " " + text), feelingText)
        checkIn = values
        step = Step.NEXT
        val turns = briefing(values).toMutableList()
        turns[0] = turns[0].copy(action = AssistantAction.SaveCheckIn(values))
        return turns
    }

    /** Readiness, today's workout and a recommendation, then the next question. */
    private fun briefing(values: CheckInValues): List<Turn> {
        val r = readiness(values)
        val w = facts.workout
        val turns = mutableListOf<Turn>()
        turns += Turn(
            "Your readiness is ${r.score} out of 100, that's ${r.label.lowercase()}.",
            card = AssistantCard.ReadinessCard(r.score, r.label),
            listen = false
        )
        turns += Turn(scheduleLine(w), card = w?.let { workoutCard(it) }, listen = false)
        turns += Turn(recommendation(r, values, w) + " " + nextQuestion(w), chipsFor(Step.NEXT))
        return turns
    }

    private fun onNext(text: String): List<Turn> {
        val w = facts.workout
        val lower = text.lowercase()
        return when {
            isStart(text) -> when {
                w == null -> listOf(Turn("You don't have an active plan yet. Open Plans and I'll build one with you.", listOf("Done")))
                Feeling.UNWELL in feelings && !lower.contains("anyway") ->
                    listOf(Turn("You said you're not feeling well. Are you sure? Say \"start anyway\" to go ahead.", listOf("Start anyway", "Not today")))
                else -> listOf(Turn(if (w.inProgress) "Picking up where you left off." else "Let's go. Warm up first, I'll see you on the other side.", action = AssistantAction.StartWorkout, listen = false))
            }
            has(lower, "exercise", "workout today", "what's today", "whats today", "show", "list", "what am i doing", "plan for today") ->
                listOf(if (w == null) Turn("There's no active plan yet.", chipsFor(Step.NEXT))
                       else Turn(exerciseLine(w), chipsFor(Step.NEXT), card = workoutCard(w)))
            has(lower, "readiness", "score", "recovered", "recovery") -> {
                val v = checkIn
                if (v == null) listOf(Turn("I don't have a check-in for today yet. How are you feeling?", FEELING_CHIPS).also { step = Step.FEELING })
                else { val r = readiness(v); listOf(Turn("Your readiness is ${r.score}, ${r.label.lowercase()}. ${r.advice}", chipsFor(Step.NEXT), card = AssistantCard.ReadinessCard(r.score, r.label))) }
            }
            has(lower, "this week", "how many workouts", "streak") ->
                listOf(Turn("You've done ${facts.workoutsThisWeek} of ${facts.daysPerWeek} workouts this week.", chipsFor(Step.NEXT)))
            lower == "ask a question" || lower == "ask something" ->
                listOf(Turn("Sure, what would you like to know?", listen = true))
            isNo(text) -> listOf(close())
            else -> {
                step = Step.DONE
                listOf(Turn(if (facts.aiAvailable) "Let me think about that." else "Here's what I can tell you offline.", action = AssistantAction.AskCoach(text), listen = false))
            }
        }
    }

    private fun close() = Turn(
        "Okay. Tap the orb on the Today screen whenever you need me.",
        action = AssistantAction.Close, listen = false
    ).also { step = Step.DONE }

    fun readiness(values: CheckInValues): ReadinessResult = Readiness.score(
        com.fityatra.app.data.entities.RecoveryLog(
            date = java.util.Date(), sleepHours = values.sleepHours, sleepQuality = values.sleepQuality,
            soreness = values.soreness, energy = values.energy, stress = values.stress
        ),
        facts.workoutsLast3Days
    )

    private fun scheduleLine(w: TodayWorkout?): String = when {
        w == null -> "You don't have an active plan yet."
        w.inProgress -> "You have a workout in progress: day ${w.day}, ${w.dayName}."
        w.scheduledToday -> "On the schedule today: day ${w.day}, ${w.dayName}. ${exerciseSummary(w)}, about ${w.minutes} minutes."
        else -> "Today is a rest day on your schedule. Next up is day ${w.day}, ${w.dayName}."
    }

    private fun exerciseSummary(w: TodayWorkout): String {
        val names = w.exercises.map { it.name }
        return when {
            names.isEmpty() -> "No exercises yet"
            names.size <= 3 -> joinNames(names)
            else -> "${names.take(2).joinToString(", ")} and ${names.size - 2} more"
        }
    }

    private fun exerciseLine(w: TodayWorkout): String =
        if (w.exercises.isEmpty()) "Day ${w.day} has no exercises yet. Add some in Plans."
        else "Day ${w.day}, ${w.dayName}: " + w.exercises.joinToString("; ") { "${it.name}, ${it.sets} sets of ${it.reps}" } + "."

    private fun workoutCard(w: TodayWorkout) = AssistantCard.WorkoutCard(
        title = "Day ${w.day} · ${w.dayName}",
        subtitle = buildString {
            append(if (w.inProgress) "In progress" else if (w.scheduledToday) "Scheduled today" else "Next workout")
            append(" · ~${w.minutes} min")
            if (w.deload) append(" · Deload week")
        },
        exercises = w.exercises
    )

    private fun recommendation(r: ReadinessResult, v: CheckInValues, w: TodayWorkout?): String {
        if (Feeling.UNWELL in feelings) return "Since you're not feeling well, I'd skip training today. Rest and hydrate, and if something hurts, get it checked before you train it."
        val trains = w != null && (w.scheduledToday || w.inProgress)
        val main = when {
            !trains && r.score >= 55 -> "It's a rest day, so a walk or some mobility work is plenty."
            !trains -> "It's a rest day, and your body could use it. Easy walk, stretch, early night."
            r.score >= 75 -> "You're good to push today. Try to beat last session's numbers" + (w?.exercises?.firstOrNull()?.let { " on ${it.name.lowercase()}" } ?: "") + "."
            r.score >= 55 -> "Train as planned, but stop each set one or two reps short of failure."
            r.score >= 35 -> "Keep it light: drop about a third of your sets, or swap for 30 minutes of easy cardio and mobility."
            else -> "I'd make today a recovery day: a walk, some stretching and an early night."
        }
        val extras = buildList {
            if (v.soreAreas.isNotEmpty() && trains) add("Give your ${joinNames(v.soreAreas)} a longer warm-up.")
            else if (v.soreness >= 4 && trains) add("Take extra time warming up the sore spots.")
            if (v.stress >= 4) add("Keep rest periods relaxed; a session can be a good stress release.")
            if (w?.deload == true && trains) add("It's a deload week, so lighter weights are the point.")
            if (v.sleepHours < 6) add("Try to get to bed a bit earlier tonight.")
        }
        return (listOf(main) + extras.take(2)).joinToString(" ")
    }

    private fun nextQuestion(w: TodayWorkout?): String = when {
        w == null -> "Anything you'd like to ask me?"
        w.inProgress -> "Want to pick it back up?"
        Feeling.UNWELL in feelings -> "Anything you'd like to ask me?"
        w.scheduledToday -> "Shall we start?"
        else -> "Want to train anyway, or ask me something?"
    }

    private fun chipsFor(s: Step): List<String> = when (s) {
        Step.FEELING -> FEELING_CHIPS
        Step.SLEEP -> SLEEP_CHIPS
        else -> {
            val w = facts.workout
            when {
                w == null -> listOf("Ask a question", "Done")
                w.inProgress -> listOf("Resume workout", "Show exercises", "Not now")
                Feeling.UNWELL in feelings -> listOf("Ask a question", "Done")
                else -> listOf("Start workout", "Show exercises", "Not now")
            }
        }
    }

    companion object {
        val FEELING_CHIPS = listOf("Great", "Good", "Tired", "Sore", "Stressed")
        val SLEEP_CHIPS = listOf("Slept well", "Okay", "Badly")

        fun greeting(hour: Int) = when (hour) {
            in 4..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }

        private fun has(text: String, vararg words: String) = words.any { text.contains(it) }

        private fun words(text: String) = text.lowercase().replace(Regex("[^a-z0-9.' ]"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() }

        fun isStart(text: String): Boolean {
            val t = text.lowercase()
            return has(t, "start", "let's go", "lets go", "begin", "resume", "let's do it", "lets do it", "train anyway", "ready to train", "pick it up", "pick it back") ||
                words(t).let { it == listOf("yes") || it == listOf("yeah") || it == listOf("yep") || it == listOf("sure") || it == listOf("ok") || it == listOf("okay") || it == listOf("go") }
        }

        fun isNo(text: String): Boolean {
            val t = text.lowercase()
            return has(t, "not now", "later", "no thanks", "not today", "maybe later", "nope", "skip") ||
                words(t).let { it.isNotEmpty() && it.all { w -> w in setOf("no", "nah", "done", "thanks", "thank", "you", "bye", "close", "stop") } }
        }

        fun isGoodbye(text: String): Boolean = words(text).let { w ->
            w.isNotEmpty() && w.all { it in setOf("bye", "goodbye", "close", "stop", "exit", "quit", "dismiss", "shut", "up", "quiet") }
        }

        /** Reads one or more feelings from free text. */
        fun parseFeelings(text: String): Set<Feeling> {
            val t = " " + text.lowercase().replace("’", "'") + " "
            val out = mutableSetOf<Feeling>()
            val negated = Regex("\\b(not|n't|never)\\s+(so\\s+|that\\s+|very\\s+|feeling\\s+)?(great|good|well|amazing|awesome|fine)").containsMatchIn(t)
            if (has(t, "sick", " ill ", "unwell", "fever", " flu", "a cold", "injur", "hurt", "pain", "headache", "nause", "migraine")) out += Feeling.UNWELL
            if (has(t, "tired", "exhaust", "sleepy", "drained", "fatigue", "low energy", "no energy", "lazy", "weak", "knackered", "wiped", "sluggish")) out += Feeling.TIRED
            if (has(t, "sore", "aching", " ache", "achy", "stiff", "doms", "tight")) out += Feeling.SORE
            if (has(t, "stress", "anxious", "overwhelm", "worried", "busy", "tense", "frazzled")) out += Feeling.STRESSED
            if (negated || has(t, " bad", "terrible", "awful", "rough", "horrible", "lousy", "crap", "meh ", "down")) out += Feeling.LOW
            else {
                if (has(t, "great", "awesome", "amazing", "fantastic", "excellent", "energ", "strong", "pumped", "fired up", "on fire", "brilliant", "really good", "very good", "super", "ready")) out += Feeling.GREAT
                else if (has(t, "good", " well", " fine", "fresh", "rested", "happy", "decent", "solid")) out += Feeling.GOOD
                else if (has(t, " ok", "okay", "alright", "all right", "so so", "so-so", "average", "not bad", "normal")) out += Feeling.OKAY
            }
            return out
        }

        private val NUMBER_WORDS = mapOf(
            "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0,
            "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "eleven" to 11.0, "twelve" to 12.0
        )

        /** Hours and 1-5 quality from an answer like "badly, maybe 5 hours" or "slept well". */
        fun parseSleep(text: String): Pair<Double, Int> {
            val t = text.lowercase()
            var hours: Double? = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:h\\b|hr|hour|hours)?").find(t)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in 1.0..14.0 }
            if (hours == null) hours = NUMBER_WORDS.entries.firstOrNull { Regex("\\b${it.key}\\b").containsMatchIn(t) }?.value
            if (hours != null && (t.contains("and a half") || t.contains("half"))) hours += 0.5
            val quality = when {
                has(t, "terrible", "awful", "barely", "didn't sleep", "didnt sleep", "no sleep", "insomnia", "horrible") -> 1
                has(t, "bad", "poor", "not well", "not great", "not good", "restless", "woke up a lot", "kept waking", "rough", "little") -> 2
                has(t, "great", "amazing", "deep", "like a baby", "like a log", "excellent", "perfect", "really well") -> 5
                has(t, "well", "good", "solid", "rested") -> 4
                has(t, "ok", "okay", "fine", "alright", "average", "so so", "not bad") -> 3
                hours != null -> when { hours >= 7.5 -> 4; hours >= 6 -> 3; hours >= 5 -> 2; else -> 1 }
                else -> 3
            }
            val h = hours ?: when (quality) { 5 -> 8.0; 4 -> 7.5; 3 -> 6.5; 2 -> 5.5; else -> 4.5 }
            return h to quality
        }

        private val AREAS = listOf(
            "legs" to listOf("leg", "quad", "hamstring", "calf", "calves", "thigh", "knee"),
            "glutes" to listOf("glute", "butt", "hip"),
            "back" to listOf("back", "lats", "spine"),
            "chest" to listOf("chest", "pec"),
            "shoulders" to listOf("shoulder", "delt"),
            "arms" to listOf("arm", "bicep", "tricep", "forearm", "elbow", "wrist"),
            "core" to listOf("core", "abs", "stomach"),
            "neck" to listOf("neck")
        )

        fun parseSoreAreas(text: String): List<String> {
            val t = text.lowercase()
            return AREAS.filter { (_, keys) -> keys.any { t.contains(it) } }.map { it.first }
        }

        /** Turns the conversational answers into check-in values. */
        fun checkInFrom(feelings: Set<Feeling>, sleepHours: Double, sleepQuality: Int, soreAreas: List<String>, notes: String): CheckInValues {
            var energy = 3; var soreness = 2; var stress = 2
            if (Feeling.GREAT in feelings) { energy = 5; soreness = 1; stress = 1 }
            if (Feeling.GOOD in feelings) energy = 4
            if (Feeling.OKAY in feelings) energy = 3
            if (Feeling.LOW in feelings) { energy = minOf(energy, 2); stress = maxOf(stress, 3) }
            if (Feeling.TIRED in feelings) energy = minOf(energy, 2)
            if (Feeling.SORE in feelings || soreAreas.isNotEmpty()) soreness = maxOf(soreness, 4)
            if (Feeling.STRESSED in feelings) stress = maxOf(stress, 4)
            if (Feeling.UNWELL in feelings) { energy = 1; soreness = maxOf(soreness, 3); stress = maxOf(stress, 3) }
            return CheckInValues(sleepHours, sleepQuality, energy, soreness, stress, soreAreas, notes.take(200))
        }

        fun joinNames(names: List<String>): String = when (names.size) {
            0 -> ""
            1 -> names[0]
            else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
        }

        /** Shortens a coach reply for speaking: plain sentences, no bullets, at most [maxChars]. */
        fun speakable(text: String, maxChars: Int = 420): String {
            val clean = text.lines().map { it.trim().trimStart('-', '*', '#', '•', ' ').replace("**", "") }
                .filter { it.isNotBlank() }
                .joinToString(" ") { if (it.endsWith(".") || it.endsWith("?") || it.endsWith("!") || it.endsWith(":")) it else "$it." }
            if (clean.length <= maxChars) return clean
            val cut = clean.substring(0, maxChars)
            val end = cut.lastIndexOfAny(charArrayOf('.', '?', '!'))
            return if (end > 80) cut.substring(0, end + 1) else "$cut…"
        }
    }
}
