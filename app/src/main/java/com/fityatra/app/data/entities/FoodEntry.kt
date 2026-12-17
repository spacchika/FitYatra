package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/** One food or drink logged for calorie tracking. */
@Entity(tableName = "food_entries", indices = [Index(value = ["epochDay"])])
data class FoodEntry(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** LocalDate.toEpochDay() of the day the food counts towards. */
    val epochDay: Long,
    val loggedAt: Date,
    val name: String,
    val calories: Int,
    /** Grams of protein, when the user entered it. */
    val proteinG: Double? = null,
    /** BREAKFAST, LUNCH, DINNER or SNACK (see Meal). */
    val meal: String = "SNACK"
)
