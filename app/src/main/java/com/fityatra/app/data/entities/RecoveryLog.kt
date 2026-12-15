package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Date

/** Daily recovery check-in. Scales are 1 (bad) to 5 (great) except soreness/stress where 5 = worst. */
@Entity(tableName = "recovery_logs")
data class RecoveryLog(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val date: Date,
    val sleepHours: Double,
    val sleepQuality: Int,
    val soreness: Int,
    val energy: Int,
    val stress: Int,
    /** Comma separated muscle groups that feel sore. */
    val soreAreas: String = "",
    val notes: String = ""
)
