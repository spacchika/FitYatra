package com.fityatra.app

import com.fityatra.app.data.MIGRATION_4_5_SQL
import com.fityatra.app.data.entities.UserSettings
import com.fityatra.app.domain.FitnessGoal
import com.fityatra.app.domain.Meal
import com.fityatra.app.domain.Nutrition
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NutritionTest {
    @Test fun caloriesFollowGoal() {
        val maintain = Nutrition.suggestedCalories(FitnessGoal.MAINTAIN, 80.0, 3)
        assertEquals(2550, maintain) // 80 * 32 = 2560, rounded to 50
        assertTrue(Nutrition.suggestedCalories(FitnessGoal.LOSE_FAT, 80.0, 3) < maintain)
        assertTrue(Nutrition.suggestedCalories(FitnessGoal.BUILD_MUSCLE, 80.0, 3) > maintain)
    }

    @Test fun caloriesWithoutBodyWeightUseDefault() {
        assertEquals(Nutrition.DEFAULT_CALORIES, Nutrition.suggestedCalories(FitnessGoal.MAINTAIN, null, 3))
    }

    @Test fun waterScalesWithWeightAndTraining() {
        assertEquals(2750, Nutrition.suggestedWaterMl(80.0, 3)) // 2800 -> 2750
        assertEquals(3250, Nutrition.suggestedWaterMl(80.0, 5))
        assertEquals(Nutrition.DEFAULT_WATER_ML, Nutrition.suggestedWaterMl(null, 5))
        assertEquals(1500, Nutrition.suggestedWaterMl(30.0, 3))
    }

    @Test fun poundsAreConvertedForTargets() {
        val lb = UserSettings(unitSystem = "lb", bodyWeight = 176.37, goal = "MAINTAIN", trainingDaysPerWeek = 3)
        val kg = UserSettings(unitSystem = "kg", bodyWeight = 80.0, goal = "MAINTAIN", trainingDaysPerWeek = 3)
        assertEquals(Nutrition.calorieGoal(kg), Nutrition.calorieGoal(lb))
        assertEquals(Nutrition.waterGoalMl(kg), Nutrition.waterGoalMl(lb))
    }

    @Test fun customGoalsWin() {
        val s = UserSettings(bodyWeight = 80.0, calorieGoal = 1900, waterGoalMl = 3000)
        assertEquals(1900, Nutrition.calorieGoal(s))
        assertEquals(3000, Nutrition.waterGoalMl(s))
    }

    @Test fun protein() {
        assertEquals(128, Nutrition.suggestedProteinG(FitnessGoal.BUILD_MUSCLE, 80.0))
        assertEquals(160, Nutrition.suggestedProteinG(FitnessGoal.LOSE_FAT, 80.0))
        assertNull(Nutrition.suggestedProteinG(FitnessGoal.LOSE_FAT, null))
    }

    @Test fun waterUnits() {
        assertEquals("250 ml", Nutrition.formatWater(250, "kg"))
        assertEquals("1.5 L", Nutrition.formatWater(1500, "kg"))
        assertEquals("2 L", Nutrition.formatWater(2000, "kg"))
        assertEquals("8 fl oz", Nutrition.formatWater(237, "lb"))
        assertEquals(237, Nutrition.toMl(8.0, "lb"))
        assertEquals(listOf(237, 473), Nutrition.quickAddsMl("lb"))
        assertEquals(listOf(250, 500), Nutrition.quickAddsMl("kg"))
    }

    @Test fun mealForHour() {
        assertEquals(Meal.BREAKFAST, Meal.forHour(7))
        assertEquals(Meal.LUNCH, Meal.forHour(13))
        assertEquals(Meal.DINNER, Meal.forHour(19))
        assertEquals(Meal.SNACK, Meal.forHour(16))
        assertEquals(Meal.SNACK, Meal.from("nonsense"))
    }

    @Test fun migrationMatchesExportedSchema() {
        val schema = JSONObject(File("schemas/com.fityatra.app.data.FitYatraDatabase/5.json").readText())
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        fun sqlFor(name: String): List<String> {
            val t = (0 until entities.length()).map { entities.getJSONObject(it) }.first { it.getString("tableName") == name }
            val idx = t.getJSONArray("indices")
            return (listOf(t.getString("createSql")) + (0 until idx.length()).map { idx.getJSONObject(it).getString("createSql") })
                .map { it.replace("\${TABLE_NAME}", name) }
        }
        assertEquals(sqlFor("food_entries") + sqlFor("water_entries"), MIGRATION_4_5_SQL.drop(2))
        val settings = (0 until entities.length()).map { entities.getJSONObject(it) }.first { it.getString("tableName") == "user_settings" }
        val fields = settings.getJSONArray("fields").let { f -> (0 until f.length()).map { f.getJSONObject(it).getString("columnName") } }
        assertTrue(fields.containsAll(listOf("calorieGoal", "waterGoalMl")))
    }
}
