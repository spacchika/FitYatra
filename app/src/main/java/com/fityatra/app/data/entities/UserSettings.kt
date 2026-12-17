package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Single-row table (id = 1) holding the trainee profile and app preferences. */
@Entity(tableName = "user_settings")
data class UserSettings(
    @PrimaryKey
    val id: Long = 1,
    val deloadFrequencyWeeks: Int = 8,
    val deloadWeightDropPercent: Int = 50,
    val restTimerDefault: Int = 90, // seconds
    val backupAuto: Boolean = false,
    val backupSchedule: String = "weekly",
    // Profile (filled by onboarding)
    val onboardingComplete: Boolean = false,
    val displayName: String = "",
    val goal: String = "BUILD_MUSCLE",
    val experience: String = "BEGINNER",
    val trainingDaysPerWeek: Int = 3,
    val sessionMinutes: Int = 60,
    val equipment: String = "FULL_GYM",
    val limitations: String = "",
    val unitSystem: String = "kg",
    val bodyWeight: Double = 0.0,
    val age: Int = 0,
    // AI coach
    val aiProvider: String = "anthropic",
    val aiModel: String = "claude-opus-5-5",
    val aiEnabled: Boolean = true,
    // Form camera
    val saveFormRecordings: Boolean = false,
    // Nutrition: 0 means "use the suggested goal from the profile" (see Nutrition)
    val calorieGoal: Int = 0,
    val waterGoalMl: Int = 0
)
