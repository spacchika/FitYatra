package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/**
 * The readiness result for one morning (one row per day) and the plan adjustment suggested for it.
 * The adjustment only changes that day's workout; the saved plan is never edited.
 */
@Entity(tableName = "daily_readiness", indices = [Index(value = ["epochDay"], unique = true)])
data class DailyReadiness(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** LocalDate.toEpochDay() of the morning this score is for. */
    val epochDay: Long,
    val computedAt: Date,
    /** 1..10, or null when Health Connect had no usable data. */
    val score: Int?,
    val label: String,
    val advice: String,
    /** Components, flags and missing metrics (see ReadinessScoreResult.toJson). */
    val detailsJson: String = "{}",
    /** NONE, NOT_NEEDED, NO_PLAN, PENDING, SUGGESTED, ACCEPTED, DISMISSED (see AdjustmentStatus). */
    val adjustmentStatus: String = AdjustmentStatus.NONE,
    /** PlanAdjustment.toJson(), empty until a suggestion exists. */
    val adjustmentJson: String = "",
    /** Model id that wrote the suggestion, or "rules" for the offline fallback. */
    val adjustmentSource: String = "",
    val adjustmentError: String = ""
)

object AdjustmentStatus {
    const val NONE = "NONE"             // no score (no data)
    const val NOT_NEEDED = "NOT_NEEDED" // score high enough to train as planned
    const val NO_PLAN = "NO_PLAN"       // no active plan to adjust
    const val PENDING = "PENDING"       // waiting for a suggestion
    const val SUGGESTED = "SUGGESTED"
    const val ACCEPTED = "ACCEPTED"
    const val DISMISSED = "DISMISSED"
}
