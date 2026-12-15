package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Date

@Entity(tableName = "workout_plans")
data class WorkoutPlan(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val description: String = "",
    val daysPerWeek: Int,
    val isActive: Boolean = false,
    /** One of [com.fityatra.app.domain.FitnessGoal] names, or empty for hand-built plans. */
    val goal: String = "",
    /** Day the plan started; used for the calendar and deload weeks. */
    val startDate: Date? = null
)
