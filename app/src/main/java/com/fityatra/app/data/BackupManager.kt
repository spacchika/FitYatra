package com.fityatra.app.data

import androidx.room.withTransaction
import com.fityatra.app.data.entities.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

/**
 * Exports and imports all app data as one JSON document. The user picks where to save it
 * (local storage, Google Drive, OneDrive...) through the system file picker.
 * Videos are not included; their paths are dropped on import.
 */
class BackupManager(private val db: FitYatraDatabase) {

    suspend fun export(): String {
        val root = JSONObject()
        root.put("app", "FitYatra")
        root.put("version", 5)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("categories", arr(db.categoryDao().getAllCategoriesOnce()) { JSONObject().put("id", it.id).put("name", it.name) })
        root.put("exercises", arr(db.exerciseDao().getAllExercisesOnce()) {
            JSONObject().put("id", it.id).put("name", it.name).put("categoryId", it.categoryId).put("description", it.description).put("isBuiltin", it.isBuiltin)
                .put("exerciseType", it.exerciseType).put("level", it.level).put("equipment", it.equipment)
                .put("primaryMuscles", it.primaryMuscles).put("secondaryMuscles", it.secondaryMuscles)
                .put("force", it.force).put("mechanic", it.mechanic).put("instructions", it.instructions)
        })
        root.put("plans", arr(db.workoutPlanDao().getAllWorkoutPlansOnce()) {
            JSONObject().put("id", it.id).put("name", it.name).put("description", it.description).put("daysPerWeek", it.daysPerWeek)
                .put("isActive", it.isActive).put("goal", it.goal).putOpt("startDate", it.startDate?.time)
        })
        root.put("planExercises", arr(db.workoutPlanExerciseDao().getAllOnce()) {
            JSONObject().put("id", it.id).put("planId", it.planId).put("exerciseId", it.exerciseId).put("dayOfWeek", it.dayOfWeek)
                .put("orderInDay", it.orderInDay).put("exerciseType", it.exerciseType).put("sets", it.sets).put("reps", it.reps)
                .put("weight", it.weight).put("restSeconds", it.restSeconds).put("notes", it.notes)
        })
        root.put("sessions", arr(db.workoutSessionDao().getAllSessionsOnce()) {
            JSONObject().put("id", it.id).put("planId", it.planId).put("date", it.date.time).put("isDeload", it.isDeload)
                .put("planDay", it.planDay).put("isCompleted", it.isCompleted).putOpt("completedAt", it.completedAt?.time)
                .put("durationMinutes", it.durationMinutes).put("perceivedEffort", it.perceivedEffort).put("notes", it.notes)
        })
        root.put("sets", arr(db.workoutSetDao().getAllOnce()) {
            JSONObject().put("id", it.id).put("sessionId", it.sessionId).put("exerciseId", it.exerciseId).put("setNumber", it.setNumber)
                .put("reps", it.reps).put("weight", it.weight).put("durationSeconds", it.durationSeconds).put("restSeconds", it.restSeconds).put("rpe", it.rpe)
        })
        db.userSettingsDao().get()?.let { s ->
            root.put("settings", JSONObject().put("deloadFrequencyWeeks", s.deloadFrequencyWeeks).put("deloadWeightDropPercent", s.deloadWeightDropPercent)
                .put("restTimerDefault", s.restTimerDefault).put("onboardingComplete", s.onboardingComplete).put("displayName", s.displayName)
                .put("goal", s.goal).put("experience", s.experience).put("trainingDaysPerWeek", s.trainingDaysPerWeek).put("sessionMinutes", s.sessionMinutes)
                .put("equipment", s.equipment).put("limitations", s.limitations).put("unitSystem", s.unitSystem).put("bodyWeight", s.bodyWeight)
                .put("age", s.age).put("aiProvider", s.aiProvider).put("aiModel", s.aiModel).put("aiEnabled", s.aiEnabled)
                .put("saveFormRecordings", s.saveFormRecordings).put("calorieGoal", s.calorieGoal).put("waterGoalMl", s.waterGoalMl))
        }
        root.put("formAnalyses", arr(db.formAnalysisDao().getAllOnce()) {
            JSONObject().put("id", it.id).put("movement", it.movement).putOpt("exerciseId", it.exerciseId).put("recordedAt", it.recordedAt.time)
                .put("repCount", it.repCount).put("formScore", it.formScore).put("postureScore", it.postureScore).put("metricsJson", it.metricsJson)
                .put("issues", it.issues).put("aiFeedback", it.aiFeedback)
        })
        root.put("recoveryLogs", arr(db.recoveryLogDao().getAllOnce()) {
            JSONObject().put("id", it.id).put("date", it.date.time).put("sleepHours", it.sleepHours).put("sleepQuality", it.sleepQuality)
                .put("soreness", it.soreness).put("energy", it.energy).put("stress", it.stress).put("soreAreas", it.soreAreas).put("notes", it.notes)
        })
        root.put("insights", arr(db.coachInsightDao().getAllOnce()) {
            JSONObject().put("id", it.id).put("createdAt", it.createdAt.time).put("type", it.type).put("title", it.title).put("content", it.content).put("source", it.source)
        })
        root.put("bodyMetrics", arr(db.bodyMetricDao().getAllOnce()) {
            JSONObject().put("id", it.id).put("date", it.date.time).put("bodyWeight", it.bodyWeight).putOpt("bodyFatPercent", it.bodyFatPercent).putOpt("waistCm", it.waistCm)
        })
        root.put("dailyReadiness", arr(db.dailyReadinessDao().getAllOnce()) {
            JSONObject().put("id", it.id).put("epochDay", it.epochDay).put("computedAt", it.computedAt.time).putOpt("score", it.score)
                .put("label", it.label).put("advice", it.advice).put("detailsJson", it.detailsJson).put("adjustmentStatus", it.adjustmentStatus)
                .put("adjustmentJson", it.adjustmentJson).put("adjustmentSource", it.adjustmentSource).put("adjustmentError", it.adjustmentError)
        })
        root.put("foodEntries", arr(db.foodEntryDao().getAllOnce()) {
            JSONObject().put("id", it.id).put("epochDay", it.epochDay).put("loggedAt", it.loggedAt.time).put("name", it.name)
                .put("calories", it.calories).putOpt("proteinG", it.proteinG).put("meal", it.meal)
        })
        root.put("waterEntries", arr(db.waterEntryDao().getAllOnce()) {
            JSONObject().put("id", it.id).put("epochDay", it.epochDay).put("loggedAt", it.loggedAt.time).put("ml", it.ml)
        })
        return root.toString(2)
    }

    /** Replaces all data with the backup. Throws [IllegalArgumentException] for files that are not FitYatra backups. */
    suspend fun import(json: String) {
        val root = try { JSONObject(json) } catch (e: Exception) { throw IllegalArgumentException("Not a valid backup file") }
        require(root.optString("app") == "FitYatra") { "This file is not a FitYatra backup" }
        db.clearAllTables()
        db.withTransaction {
            db.categoryDao().insertCategories(list(root, "categories") { Category(it.getLong("id"), it.getString("name")) })
            db.exerciseDao().insertExercises(list(root, "exercises") {
                Exercise(
                    it.getLong("id"), it.getString("name"), it.getLong("categoryId"), it.optString("description"), it.optBoolean("isBuiltin"),
                    exerciseType = it.optString("exerciseType"), level = it.optString("level"), equipment = it.optString("equipment"),
                    primaryMuscles = it.optString("primaryMuscles"), secondaryMuscles = it.optString("secondaryMuscles"),
                    force = it.optString("force"), mechanic = it.optString("mechanic"), instructions = it.optString("instructions")
                )
            })
            db.workoutPlanDao().insertAll(list(root, "plans") {
                WorkoutPlan(it.getLong("id"), it.getString("name"), it.optString("description"), it.getInt("daysPerWeek"),
                    it.optBoolean("isActive"), it.optString("goal"), optDate(it, "startDate"))
            })
            db.workoutPlanExerciseDao().insertWorkoutPlanExercises(list(root, "planExercises") {
                WorkoutPlanExercise(it.getLong("id"), it.getLong("planId"), it.getLong("exerciseId"), it.getInt("dayOfWeek"), it.getInt("orderInDay"),
                    it.optString("exerciseType", "main"), it.optInt("sets", 3), it.optInt("reps", 10), it.optDouble("weight", 0.0),
                    it.optInt("restSeconds", 60), it.optString("notes"))
            })
            db.workoutSessionDao().insertAll(list(root, "sessions") {
                WorkoutSession(it.getLong("id"), it.getLong("planId"), Date(it.getLong("date")), it.optBoolean("isDeload"), it.optInt("planDay", 1),
                    it.optBoolean("isCompleted", true), optDate(it, "completedAt"), it.optInt("durationMinutes"), it.optInt("perceivedEffort"), it.optString("notes"))
            })
            db.workoutSetDao().insertSets(list(root, "sets") {
                WorkoutSet(it.getLong("id"), it.getLong("sessionId"), it.getLong("exerciseId"), it.getInt("setNumber"), it.getInt("reps"),
                    it.getDouble("weight"), it.optInt("durationSeconds"), it.optInt("restSeconds"), it.optInt("rpe"))
            })
            root.optJSONObject("settings")?.let { s ->
                val d = UserSettings()
                db.userSettingsDao().save(UserSettings(
                    deloadFrequencyWeeks = s.optInt("deloadFrequencyWeeks", d.deloadFrequencyWeeks),
                    deloadWeightDropPercent = s.optInt("deloadWeightDropPercent", d.deloadWeightDropPercent),
                    restTimerDefault = s.optInt("restTimerDefault", d.restTimerDefault),
                    onboardingComplete = s.optBoolean("onboardingComplete", true),
                    displayName = s.optString("displayName"), goal = s.optString("goal", d.goal), experience = s.optString("experience", d.experience),
                    trainingDaysPerWeek = s.optInt("trainingDaysPerWeek", d.trainingDaysPerWeek), sessionMinutes = s.optInt("sessionMinutes", d.sessionMinutes),
                    equipment = s.optString("equipment", d.equipment), limitations = s.optString("limitations"), unitSystem = s.optString("unitSystem", "kg"),
                    bodyWeight = s.optDouble("bodyWeight", 0.0), age = s.optInt("age"), aiProvider = s.optString("aiProvider", d.aiProvider),
                    aiModel = s.optString("aiModel", d.aiModel), aiEnabled = s.optBoolean("aiEnabled", true),
                    saveFormRecordings = s.optBoolean("saveFormRecordings", false),
                    calorieGoal = s.optInt("calorieGoal", 0), waterGoalMl = s.optInt("waterGoalMl", 0)
                ))
            } ?: db.userSettingsDao().save(UserSettings(onboardingComplete = true))
            db.formAnalysisDao().insertAll(list(root, "formAnalyses") {
                FormAnalysis(it.getLong("id"), it.getString("movement"), if (it.has("exerciseId")) it.getLong("exerciseId") else null, Date(it.getLong("recordedAt")),
                    it.optInt("repCount"), it.optInt("formScore"), it.optInt("postureScore"), it.optString("metricsJson", "{}"), it.optString("issues"), it.optString("aiFeedback"), null)
            })
            db.recoveryLogDao().insertAll(list(root, "recoveryLogs") {
                RecoveryLog(it.getLong("id"), Date(it.getLong("date")), it.getDouble("sleepHours"), it.getInt("sleepQuality"), it.getInt("soreness"),
                    it.getInt("energy"), it.getInt("stress"), it.optString("soreAreas"), it.optString("notes"))
            })
            db.coachInsightDao().insertAll(list(root, "insights") {
                CoachInsight(it.getLong("id"), Date(it.getLong("createdAt")), it.getString("type"), it.getString("title"), it.getString("content"), it.optString("source"))
            })
            db.bodyMetricDao().insertAll(list(root, "bodyMetrics") {
                BodyMetric(it.getLong("id"), Date(it.getLong("date")), it.getDouble("bodyWeight"),
                    if (it.has("bodyFatPercent")) it.getDouble("bodyFatPercent") else null, if (it.has("waistCm")) it.getDouble("waistCm") else null)
            })
            db.dailyReadinessDao().insertAll(list(root, "dailyReadiness") {
                DailyReadiness(it.getLong("id"), it.getLong("epochDay"), Date(it.getLong("computedAt")),
                    if (it.has("score") && !it.isNull("score")) it.getInt("score") else null, it.optString("label"), it.optString("advice"),
                    it.optString("detailsJson", "{}"), it.optString("adjustmentStatus", AdjustmentStatus.NONE), it.optString("adjustmentJson"),
                    it.optString("adjustmentSource"), it.optString("adjustmentError"))
            })
            db.foodEntryDao().insertAll(list(root, "foodEntries") {
                FoodEntry(it.getLong("id"), it.getLong("epochDay"), Date(it.getLong("loggedAt")), it.getString("name"), it.getInt("calories"),
                    if (it.has("proteinG") && !it.isNull("proteinG")) it.getDouble("proteinG") else null, it.optString("meal", "SNACK"))
            })
            db.waterEntryDao().insertAll(list(root, "waterEntries") {
                WaterEntry(it.getLong("id"), it.getLong("epochDay"), Date(it.getLong("loggedAt")), it.getInt("ml"))
            })
        }
    }

    private fun <T> arr(items: List<T>, f: (T) -> JSONObject) = JSONArray().apply { items.forEach { put(f(it)) } }
    private fun <T> list(root: JSONObject, key: String, f: (JSONObject) -> T): List<T> {
        val a = root.optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).map { f(a.getJSONObject(it)) }
    }
    private fun optDate(o: JSONObject, key: String): Date? = if (o.has(key) && !o.isNull(key)) Date(o.getLong(key)) else null
}
