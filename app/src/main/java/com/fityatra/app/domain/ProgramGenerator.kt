package com.fityatra.app.domain

/** One exercise slot in a generated program. [name] always matches a library exercise. */
data class PlannedExercise(
    val name: String,
    val day: Int,
    val order: Int,
    val type: String,
    val sets: Int,
    val reps: Int,
    val restSeconds: Int,
    val notes: String = ""
)

data class GeneratedProgram(
    val name: String,
    val description: String,
    val daysPerWeek: Int,
    val dayNames: List<String>,
    val exercises: List<PlannedExercise>
)

/**
 * Builds a training split from the trainee profile using movement patterns, so every
 * day is balanced and every exercise exists in the built-in library.
 */
object ProgramGenerator {

    private enum class Pattern(val compound: Boolean) {
        SQUAT(true), HINGE(true), H_PUSH(true), V_PUSH(true), H_PULL(true), V_PULL(true),
        LUNGE(false), BICEPS(false), TRICEPS(false), SHOULDERS(false), CORE(false), CALVES(false), CONDITIONING(false)
    }

    private val options: Map<Pattern, Map<Equipment, List<String>>> = mapOf(
        Pattern.SQUAT to mapOf(
            Equipment.FULL_GYM to listOf("Squat", "Front Squat", "Leg Press"),
            Equipment.DUMBBELLS to listOf("Goblet Squat", "Bulgarian Split Squat"),
            Equipment.BODYWEIGHT to listOf("Bulgarian Split Squat", "Jump Squats")
        ),
        Pattern.HINGE to mapOf(
            Equipment.FULL_GYM to listOf("Deadlift", "Romanian Deadlift", "Hip Thrust"),
            Equipment.DUMBBELLS to listOf("Romanian Deadlift", "Hip Thrust"),
            Equipment.BODYWEIGHT to listOf("Glute Bridge")
        ),
        Pattern.H_PUSH to mapOf(
            Equipment.FULL_GYM to listOf("Bench Press", "Incline Dumbbell Press", "Dumbbell Press"),
            Equipment.DUMBBELLS to listOf("Dumbbell Press", "Incline Dumbbell Press", "Push-ups"),
            Equipment.BODYWEIGHT to listOf("Push-ups", "Diamond Push-ups")
        ),
        Pattern.V_PUSH to mapOf(
            Equipment.FULL_GYM to listOf("Overhead Press", "Dumbbell Shoulder Press", "Arnold Press"),
            Equipment.DUMBBELLS to listOf("Dumbbell Shoulder Press", "Arnold Press"),
            Equipment.BODYWEIGHT to listOf("Pike Push-up")
        ),
        Pattern.H_PULL to mapOf(
            Equipment.FULL_GYM to listOf("Barbell Row", "Dumbbell Row", "T-Bar Row"),
            Equipment.DUMBBELLS to listOf("Dumbbell Row"),
            Equipment.BODYWEIGHT to listOf("Inverted Row")
        ),
        Pattern.V_PULL to mapOf(
            Equipment.FULL_GYM to listOf("Lat Pulldown", "Pull-ups", "Chin-ups"),
            Equipment.DUMBBELLS to listOf("Pull-ups", "Dumbbell Row"),
            Equipment.BODYWEIGHT to listOf("Pull-ups", "Chin-ups")
        ),
        Pattern.LUNGE to mapOf(
            Equipment.FULL_GYM to listOf("Lunges", "Bulgarian Split Squat", "Step-ups"),
            Equipment.DUMBBELLS to listOf("Lunges", "Step-ups"),
            Equipment.BODYWEIGHT to listOf("Lunges", "Step-ups")
        ),
        Pattern.BICEPS to mapOf(
            Equipment.FULL_GYM to listOf("Barbell Curl", "Hammer Curl", "Cable Curl"),
            Equipment.DUMBBELLS to listOf("Dumbbell Curl", "Hammer Curl"),
            Equipment.BODYWEIGHT to listOf("Chin-ups")
        ),
        Pattern.TRICEPS to mapOf(
            Equipment.FULL_GYM to listOf("Tricep Pushdown", "Skull Crushers", "Overhead Tricep Extension"),
            Equipment.DUMBBELLS to listOf("Overhead Tricep Extension"),
            Equipment.BODYWEIGHT to listOf("Diamond Push-ups", "Tricep Dips")
        ),
        Pattern.SHOULDERS to mapOf(
            Equipment.FULL_GYM to listOf("Lateral Raises", "Face Pull", "Rear Delt Fly"),
            Equipment.DUMBBELLS to listOf("Lateral Raises", "Rear Delt Fly"),
            Equipment.BODYWEIGHT to listOf("Pike Push-up")
        ),
        Pattern.CORE to Equipment.entries.associateWith {
            listOf("Plank", "Dead Bug", "Leg Raises", "Side Plank", "Russian Twists")
        },
        Pattern.CALVES to Equipment.entries.associateWith { listOf("Calf Raises") },
        Pattern.CONDITIONING to Equipment.entries.associateWith {
            listOf("Burpees", "Mountain Climbers", "High Knees", "Jump Rope")
        }
    )

    /** Exercises measured in seconds rather than reps. */
    val timedExercises = setOf(
        "Plank", "Side Plank", "Burpees", "Mountain Climbers", "High Knees", "Jump Rope",
        "Jumping Jacks", "Running", "Cycling", "Rowing"
    )

    private data class DayTemplate(val name: String, val patterns: List<Pattern>)

    private fun templates(days: Int): List<DayTemplate> {
        val fullA = DayTemplate("Full body A", listOf(Pattern.SQUAT, Pattern.H_PUSH, Pattern.H_PULL, Pattern.V_PUSH, Pattern.LUNGE, Pattern.CORE, Pattern.BICEPS))
        val fullB = DayTemplate("Full body B", listOf(Pattern.HINGE, Pattern.V_PULL, Pattern.H_PUSH, Pattern.LUNGE, Pattern.SHOULDERS, Pattern.CORE, Pattern.TRICEPS))
        val fullC = DayTemplate("Full body C", listOf(Pattern.SQUAT, Pattern.V_PUSH, Pattern.H_PULL, Pattern.HINGE, Pattern.CALVES, Pattern.CORE, Pattern.SHOULDERS))
        val upperA = DayTemplate("Upper A", listOf(Pattern.H_PUSH, Pattern.H_PULL, Pattern.V_PUSH, Pattern.V_PULL, Pattern.BICEPS, Pattern.TRICEPS, Pattern.SHOULDERS))
        val lowerA = DayTemplate("Lower A", listOf(Pattern.SQUAT, Pattern.HINGE, Pattern.LUNGE, Pattern.CALVES, Pattern.CORE, Pattern.CORE))
        val upperB = DayTemplate("Upper B", listOf(Pattern.V_PUSH, Pattern.V_PULL, Pattern.H_PUSH, Pattern.H_PULL, Pattern.SHOULDERS, Pattern.TRICEPS, Pattern.BICEPS))
        val lowerB = DayTemplate("Lower B", listOf(Pattern.HINGE, Pattern.SQUAT, Pattern.LUNGE, Pattern.CORE, Pattern.CALVES, Pattern.CORE))
        val push = DayTemplate("Push", listOf(Pattern.H_PUSH, Pattern.V_PUSH, Pattern.H_PUSH, Pattern.SHOULDERS, Pattern.TRICEPS, Pattern.TRICEPS))
        val pull = DayTemplate("Pull", listOf(Pattern.V_PULL, Pattern.H_PULL, Pattern.H_PULL, Pattern.SHOULDERS, Pattern.BICEPS, Pattern.BICEPS))
        val legs = DayTemplate("Legs", listOf(Pattern.SQUAT, Pattern.HINGE, Pattern.LUNGE, Pattern.CALVES, Pattern.CORE, Pattern.CORE))
        return when (days.coerceIn(1, 6)) {
            1 -> listOf(fullA)
            2 -> listOf(fullA, fullB)
            3 -> listOf(fullA, fullB, fullC)
            4 -> listOf(upperA, lowerA, upperB, lowerB)
            5 -> listOf(upperA, lowerA, push, pull, legs)
            else -> listOf(push, pull, legs, push.copy(name = "Push B"), pull.copy(name = "Pull B"), legs.copy(name = "Legs B"))
        }
    }

    private data class Dose(val sets: Int, val reps: Int, val rest: Int)

    private fun dose(goal: FitnessGoal, compound: Boolean): Dose = when (goal) {
        FitnessGoal.STRENGTH -> if (compound) Dose(5, 5, 180) else Dose(3, 8, 90)
        FitnessGoal.BUILD_MUSCLE -> if (compound) Dose(4, 8, 120) else Dose(3, 12, 60)
        FitnessGoal.LOSE_FAT -> if (compound) Dose(3, 10, 75) else Dose(3, 15, 45)
        FitnessGoal.GENERAL_FITNESS -> if (compound) Dose(3, 10, 90) else Dose(2, 12, 60)
        FitnessGoal.MAINTAIN -> if (compound) Dose(3, 8, 120) else Dose(2, 10, 60)
    }

    fun generate(profile: TraineeProfile): GeneratedProgram {
        val days = templates(profile.daysPerWeek)
        val maxPerDay = when (profile.experience) {
            Experience.BEGINNER -> 5
            Experience.INTERMEDIATE -> 6
            Experience.ADVANCED -> 7
        }.coerceAtMost((profile.sessionMinutes / 9).coerceAtLeast(3))
        val addConditioning = profile.goal == FitnessGoal.LOSE_FAT || profile.goal == FitnessGoal.GENERAL_FITNESS
        val usage = mutableMapOf<Pattern, Int>()
        val exercises = mutableListOf<PlannedExercise>()

        days.forEachIndexed { dayIndex, template ->
            val day = dayIndex + 1
            var order = 1
            val usedToday = mutableSetOf<String>()
            exercises += PlannedExercise("Jumping Jacks", day, order++, "warmup", 2, 30, 30, "Warm-up: seconds of easy work")
            val slots = template.patterns.take(maxPerDay - if (addConditioning) 1 else 0)
            for (pattern in slots) {
                val choices = options.getValue(pattern).getValue(profile.equipment)
                var n = usage.getOrDefault(pattern, 0)
                var name = choices[n % choices.size]
                // Avoid repeating the same exercise on one day when alternatives exist.
                var guard = 0
                while (name in usedToday && guard < choices.size) {
                    n++; guard++; name = choices[n % choices.size]
                }
                if (name in usedToday) continue
                usage[pattern] = n + 1
                usedToday += name
                var d = dose(profile.goal, pattern.compound)
                if (profile.experience == Experience.BEGINNER && pattern.compound) d = d.copy(sets = (d.sets - 1).coerceAtLeast(2))
                val timed = name in timedExercises
                val reps = if (timed) (if (pattern == Pattern.CORE) 40 else 30) else d.reps
                val notes = if (timed) "Seconds per set" else ""
                exercises += PlannedExercise(name, day, order++, "main", d.sets, reps, d.rest, notes)
            }
            if (addConditioning) {
                val choices = options.getValue(Pattern.CONDITIONING).getValue(profile.equipment)
                val name = choices[dayIndex % choices.size]
                exercises += PlannedExercise(name, day, order, "cooldown", 3, 30, 30, "Finisher: seconds of hard work")
            }
        }

        val name = "${profile.goal.displayName} · ${days.size}-day ${splitName(days.size)}"
        val description = buildString {
            append(profile.goal.blurb).append(". ")
            append("${profile.experience.displayName}, ${profile.equipment.displayName.lowercase()}, about ${profile.sessionMinutes} min per session.")
            if (profile.limitations.isNotBlank()) append(" Watch out for: ${profile.limitations.trim()}.")
        }
        return GeneratedProgram(name, description, days.size, days.map { it.name }, exercises)
    }

    fun dayNames(daysPerWeek: Int): List<String> = templates(daysPerWeek).map { it.name }

    private fun splitName(days: Int) = when (days) {
        1, 2, 3 -> "full body"
        4 -> "upper/lower"
        5 -> "upper/lower + PPL"
        else -> "push/pull/legs"
    }
}
