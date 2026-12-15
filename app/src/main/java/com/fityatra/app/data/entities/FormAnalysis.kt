package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Date

/** Result of one form-camera set or posture check. */
@Entity(tableName = "form_analyses")
data class FormAnalysis(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** [com.fityatra.app.pose.FormExercise] name. */
    val movement: String,
    /** Library exercise this set was for, if any. */
    val exerciseId: Long? = null,
    val recordedAt: Date,
    val repCount: Int = 0,
    /** 0-100. */
    val formScore: Int = 0,
    /** 0-100 posture alignment score (shoulder/hip level, head position). */
    val postureScore: Int = 0,
    /** JSON object of averaged metrics, e.g. {"minKneeAngle":82.0,...}. */
    val metricsJson: String = "{}",
    /** Newline separated "issue|fix" pairs found by the on-device rules. */
    val issues: String = "",
    /** Optional AI form review text. */
    val aiFeedback: String = "",
    /** Absolute path of the saved video, or null when not recorded. */
    val videoPath: String? = null
)
