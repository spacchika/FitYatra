package com.fityatra.app.domain

import com.fityatra.app.data.entities.UserSettings
import kotlin.math.roundToInt

enum class Meal(val displayName: String) {
    BREAKFAST("Breakfast"), LUNCH("Lunch"), DINNER("Dinner"), SNACK("Snacks");

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name } ?: SNACK

        /** A sensible default for the time of day (hour 0-23). */
        fun forHour(hour: Int) = when (hour) {
            in 4..10 -> BREAKFAST
            in 11..15 -> LUNCH
            in 17..21 -> DINNER
            else -> SNACK
        }
    }
}

/**
 * Daily calorie, protein and water targets. These are rough starting points from body weight,
 * goal and training days (the profile has no height or sex, so no BMR formula); the user can
 * set their own goals in the Nutrition screen.
 */
object Nutrition {
    const val DEFAULT_CALORIES = 2200
    const val DEFAULT_WATER_ML = 2500
    const val ML_PER_FL_OZ = 29.5735

    fun bodyWeightKg(s: UserSettings): Double? =
        s.bodyWeight.takeIf { it > 0 }?.let { if (s.unitSystem == WeightUnits.LB) it * WeightUnits.KG_PER_LB else it }

    /** Maintenance of about 29 kcal/kg plus 1 per weekly training day, then adjusted for the goal. */
    fun suggestedCalories(goal: FitnessGoal, weightKg: Double?, trainingDays: Int): Int {
        val maintenance = weightKg?.let { it * (29 + trainingDays.coerceIn(0, 7)) } ?: DEFAULT_CALORIES.toDouble()
        val factor = when (goal) {
            FitnessGoal.LOSE_FAT -> 0.8
            FitnessGoal.BUILD_MUSCLE -> 1.1
            FitnessGoal.STRENGTH -> 1.05
            FitnessGoal.GENERAL_FITNESS, FitnessGoal.MAINTAIN -> 1.0
        }
        return roundTo(maintenance * factor, 50).coerceIn(1200, 5000)
    }

    /** About 35 ml per kg, plus 500 ml when training 4+ days a week, rounded to 250 ml. */
    fun suggestedWaterMl(weightKg: Double?, trainingDays: Int): Int {
        val base = weightKg?.let { it * 35 } ?: DEFAULT_WATER_ML.toDouble()
        val extra = if (weightKg != null && trainingDays >= 4) 500 else 0
        return roundTo(base + extra, 250).coerceIn(1500, 5000)
    }

    /** Grams of protein a day: 1.6 g/kg, 2.0 g/kg when cutting. Null without a body weight. */
    fun suggestedProteinG(goal: FitnessGoal, weightKg: Double?): Int? =
        weightKg?.let { (it * if (goal == FitnessGoal.LOSE_FAT) 2.0 else 1.6).roundToInt() }

    fun calorieGoal(s: UserSettings): Int =
        s.calorieGoal.takeIf { it > 0 } ?: suggestedCalories(FitnessGoal.from(s.goal), bodyWeightKg(s), s.trainingDaysPerWeek)

    fun waterGoalMl(s: UserSettings): Int =
        s.waterGoalMl.takeIf { it > 0 } ?: suggestedWaterMl(bodyWeightKg(s), s.trainingDaysPerWeek)

    fun proteinGoalG(s: UserSettings): Int? = suggestedProteinG(FitnessGoal.from(s.goal), bodyWeightKg(s))

    // ---------- Water units: ml for kg users, US fl oz for lb users ----------

    fun waterUnit(unitSystem: String) = if (unitSystem == WeightUnits.LB) "fl oz" else "ml"

    /** Amount in the user's unit, rounded for display. */
    fun formatWater(ml: Int, unitSystem: String): String =
        if (unitSystem == WeightUnits.LB) "${(ml / ML_PER_FL_OZ).roundToInt()} fl oz"
        else if (ml >= 1000 && ml % 100 == 0) "${"%.1f".format(ml / 1000.0).removeSuffix(".0")} L" else "$ml ml"

    /** Converts a number typed in the user's water unit to millilitres. */
    fun toMl(amount: Double, unitSystem: String): Int =
        (if (unitSystem == WeightUnits.LB) amount * ML_PER_FL_OZ else amount).roundToInt()

    fun fromMl(ml: Int, unitSystem: String): Int =
        if (unitSystem == WeightUnits.LB) (ml / ML_PER_FL_OZ).roundToInt() else ml

    /** Quick-add buttons in millilitres: a glass and a bottle. */
    fun quickAddsMl(unitSystem: String): List<Int> =
        if (unitSystem == WeightUnits.LB) listOf(toMl(8.0, unitSystem), toMl(16.0, unitSystem)) else listOf(250, 500)

    private fun roundTo(v: Double, step: Int) = (v / step).roundToInt() * step
}
