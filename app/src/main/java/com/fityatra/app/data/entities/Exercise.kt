package com.fityatra.app.data.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "exercises",
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("categoryId")]
)
data class Exercise(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val categoryId: Long,
    val description: String = "",
    val isBuiltin: Boolean = false,
    /** strength, stretching, plyometrics, cardio... (from the bundled library; blank for custom exercises) */
    @ColumnInfo(defaultValue = "") val exerciseType: String = "",
    @ColumnInfo(defaultValue = "") val level: String = "",
    @ColumnInfo(defaultValue = "") val equipment: String = "",
    /** Comma-separated, e.g. "chest, triceps". */
    @ColumnInfo(defaultValue = "") val primaryMuscles: String = "",
    @ColumnInfo(defaultValue = "") val secondaryMuscles: String = "",
    @ColumnInfo(defaultValue = "") val force: String = "",
    @ColumnInfo(defaultValue = "") val mechanic: String = "",
    /** How to perform it: one step per line. */
    @ColumnInfo(defaultValue = "") val instructions: String = ""
)
