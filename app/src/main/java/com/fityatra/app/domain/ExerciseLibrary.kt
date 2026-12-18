package com.fityatra.app.domain

import org.json.JSONArray

/** One exercise from the bundled library (assets/exercise_library.json, built from free-exercise-db, public domain). */
data class LibraryExercise(
    val name: String,
    /** strength, stretching, plyometrics, powerlifting, olympic weightlifting, cardio, strongman */
    val type: String,
    val level: String,
    val equipment: String,
    val primaryMuscles: List<String>,
    val secondaryMuscles: List<String>,
    val force: String,
    val mechanic: String,
    val steps: List<String>
)

object ExerciseLibrary {
    const val ASSET = "exercise_library.json"

    /** Bump when the bundled file changes so existing installs pick up the new entries. */
    const val VERSION = 1

    fun parse(json: String): List<LibraryExercise> {
        val arr = JSONArray(json)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            fun list(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it).trim() }.filter { it.isNotEmpty() } } ?: emptyList()
            LibraryExercise(
                name = o.getString("name").trim(),
                type = o.optString("category"),
                level = o.optString("level"),
                equipment = o.optString("equipment"),
                primaryMuscles = list("primary"),
                secondaryMuscles = list("secondary"),
                force = o.optString("force"),
                mechanic = o.optString("mechanic"),
                steps = list("steps")
            )
        }.filter { it.name.isNotEmpty() }
    }

    /** Categories that library exercises can land in; the first eight are the app's original ones. */
    val CATEGORY_NAMES = listOf("Chest", "Back", "Shoulders", "Biceps", "Triceps", "Legs", "Core", "Cardio", "Forearms", "Stretching")

    /** Picks the app category for a library exercise from its type and first primary muscle. */
    fun categoryFor(e: LibraryExercise): String {
        if (e.type.equals("stretching", true)) return "Stretching"
        if (e.type.equals("cardio", true)) return "Cardio"
        return when (e.primaryMuscles.firstOrNull()?.lowercase()) {
            "chest" -> "Chest"
            "lats", "middle back", "lower back", "traps", "neck" -> "Back"
            "shoulders" -> "Shoulders"
            "biceps" -> "Biceps"
            "triceps" -> "Triceps"
            "forearms" -> "Forearms"
            "abdominals" -> "Core"
            "quadriceps", "hamstrings", "glutes", "calves", "adductors", "abductors" -> "Legs"
            else -> "Core"
        }
    }

    /**
     * The app's own built-in exercises (used by generated programs) that match a library entry under another name.
     * The built-in keeps its name and id and gets the library's muscles and steps; the library copy is not added twice.
     */
    val ALIASES: Map<String, String> = mapOf(
        "Bench Press" to "Barbell Bench Press - Medium Grip",
        "Incline Bench Press" to "Barbell Incline Bench Press - Medium Grip",
        "Dumbbell Press" to "Dumbbell Bench Press",
        "Push-ups" to "Pushups",
        "Dips" to "Dips - Chest Version",
        "Chest Fly" to "Dumbbell Flyes",
        "Pull-ups" to "Pullups",
        "Chin-ups" to "Chin-Up",
        "Lat Pulldown" to "Wide-Grip Lat Pulldown",
        "Barbell Row" to "Bent Over Barbell Row",
        "Dumbbell Row" to "One-Arm Dumbbell Row",
        "T-Bar Row" to "T-Bar Row with Handle",
        "Deadlift" to "Barbell Deadlift",
        "Overhead Press" to "Standing Military Press",
        "Lateral Raises" to "Side Lateral Raise",
        "Front Raises" to "Front Dumbbell Raise",
        "Rear Delt Fly" to "Seated Bent-Over Rear Delt Raise",
        "Upright Row" to "Upright Barbell Row",
        "Arnold Press" to "Arnold Dumbbell Press",
        "Dumbbell Curl" to "Dumbbell Alternate Bicep Curl",
        "Hammer Curl" to "Hammer Curls",
        "Cable Curl" to "Standing Biceps Cable Curl",
        "Concentration Curl" to "Concentration Curls",
        "Close-Grip Bench Press" to "Close-Grip Barbell Bench Press",
        "Tricep Dips" to "Dips - Triceps Version",
        "Overhead Tricep Extension" to "Standing Dumbbell Triceps Extension",
        "Tricep Pushdown" to "Triceps Pushdown",
        "Diamond Push-ups" to "Push-Ups - Close Triceps Position",
        "Skull Crushers" to "EZ-Bar Skullcrusher",
        "Squat" to "Barbell Squat",
        "Front Squat" to "Front Barbell Squat",
        "Lunges" to "Bodyweight Walking Lunge",
        "Bulgarian Split Squat" to "Split Squats",
        "Leg Curl" to "Lying Leg Curls",
        "Leg Extension" to "Leg Extensions",
        "Calf Raises" to "Standing Calf Raises",
        "Hip Thrust" to "Barbell Hip Thrust",
        "Russian Twists" to "Russian Twist",
        "Leg Raises" to "Flat Bench Lying Leg Raise",
        "Bicycle Crunches" to "Air Bike",
        "Running" to "Running, Treadmill",
        "Cycling" to "Bicycling, Stationary",
        "Rowing" to "Rowing, Stationary",
        "Jump Rope" to "Rope Jumping",
        "Jump Squats" to "Freehand Jump Squat",
        "Glute Bridge" to "Butt Lift (Bridge)",
        "Step-ups" to "Dumbbell Step Ups",
        "Decline Bench Press" to "Decline Barbell Bench Press",
        "Decline Push-ups" to "Decline Push-Up",
        "Incline Push-ups" to "Incline Push-Up",
        "Band Pull-Apart" to "Band Pull Apart"
    )

    /** Library name (lowercase) -> built-in name it enriches. */
    val reverseAliases: Map<String, String> by lazy { ALIASES.entries.associate { it.value.lowercase() to it.key } }

    fun joinMuscles(list: List<String>) = list.joinToString(", ")
    fun splitMuscles(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    fun joinSteps(steps: List<String>) = steps.joinToString("\n")
    fun splitSteps(s: String) = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
}
