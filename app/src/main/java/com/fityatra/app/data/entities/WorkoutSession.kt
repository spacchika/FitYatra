package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

@Entity(
    tableName = "workout_sessions",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutPlan::class,
            parentColumns = ["id"],
            childColumns = ["planId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("planId")]
)
data class WorkoutSession(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val planId: Long,
    /** Start time of the workout. */
    val date: Date,
    val isDeload: Boolean = false,
    /** Which day of the plan (1..daysPerWeek) this workout followed. */
    val planDay: Int = 1,
    val isCompleted: Boolean = false,
    val completedAt: Date? = null,
    val durationMinutes: Int = 0,
    /** Session RPE 1-10, 0 when not recorded. */
    val perceivedEffort: Int = 0,
    val notes: String = ""
)
