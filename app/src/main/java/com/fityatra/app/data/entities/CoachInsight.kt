package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Date

/** A saved coach message: workout analysis, recommendation, recovery advice or form review. */
@Entity(tableName = "coach_insights")
data class CoachInsight(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val createdAt: Date,
    /** ANALYSIS, RECOMMENDATION, RECOVERY or FORM. */
    val type: String,
    val title: String,
    val content: String,
    /** Model id that wrote it, or "rules" for the offline coach. */
    val source: String
)
