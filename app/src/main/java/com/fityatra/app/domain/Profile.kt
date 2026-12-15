package com.fityatra.app.domain

enum class FitnessGoal(val displayName: String, val blurb: String) {
    BUILD_MUSCLE("Build muscle", "Hypertrophy: moderate weights, 8-12 reps"),
    STRENGTH("Get stronger", "Heavier compound lifts, 3-6 reps"),
    LOSE_FAT("Lose fat", "Higher reps, short rests, conditioning finishers"),
    GENERAL_FITNESS("General fitness", "Balanced strength and conditioning"),
    MAINTAIN("Maintain", "Keep current strength with less volume");

    companion object {
        fun from(name: String?): FitnessGoal = entries.firstOrNull { it.name == name } ?: when (name) {
            // Names used by plans created before v2
            "BULK" -> BUILD_MUSCLE
            "CUT" -> LOSE_FAT
            else -> BUILD_MUSCLE
        }
    }
}

enum class Experience(val displayName: String, val blurb: String) {
    BEGINNER("Beginner", "Less than 6 months of regular lifting"),
    INTERMEDIATE("Intermediate", "6 months to 2 years"),
    ADVANCED("Advanced", "More than 2 years of structured training");

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name } ?: BEGINNER
    }
}

enum class Equipment(val displayName: String) {
    FULL_GYM("Full gym"),
    DUMBBELLS("Dumbbells at home"),
    BODYWEIGHT("Bodyweight only");

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name } ?: FULL_GYM
    }
}

/** What the program generator and coach need to know about the trainee. */
data class TraineeProfile(
    val goal: FitnessGoal,
    val experience: Experience,
    val daysPerWeek: Int,
    val sessionMinutes: Int = 60,
    val equipment: Equipment = Equipment.FULL_GYM,
    val limitations: String = ""
)
