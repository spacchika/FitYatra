package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Date

@Entity(tableName = "body_metrics")
data class BodyMetric(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val date: Date,
    val bodyWeight: Double,
    val bodyFatPercent: Double? = null,
    val waistCm: Double? = null
)
