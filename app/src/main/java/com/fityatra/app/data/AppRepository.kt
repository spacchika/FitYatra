package com.fityatra.app.data

import androidx.room.withTransaction
import com.fityatra.app.ai.CoachData
import com.fityatra.app.data.entities.*
import com.fityatra.app.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/** Exercise in today's workout with its plan targets and suggested next numbers. */
data class WorkoutItem(
    val planExercise: WorkoutPlanExercise?,
    val exercise: Exercise,
    val targetSets: Int,
    val targetReps: Int,
    val suggestedWeight: Double,
    val suggestion: String?,
    val lastTime: List<WorkoutSet>,
    /** Set when today's readiness adjustment changed this exercise. */
    val readinessNote: String? = null
)

/** Single entry point for all app data. */
class AppRepository(private val db: FitYatraDatabase, private val library: ExerciseLibrarySource? = null) {
    private val categoryDao = db.categoryDao()
    private val exerciseDao = db.exerciseDao()
    private val planDao = db.workoutPlanDao()
    private val planExerciseDao = db.workoutPlanExerciseDao()
    private val sessionDao = db.workoutSessionDao()
    private val setDao = db.workoutSetDao()
    private val settingsDao = db.userSettingsDao()
    private val formDao = db.formAnalysisDao()
    private val recoveryDao = db.recoveryLogDao()
    private val insightDao = db.coachInsightDao()
    private val bodyDao = db.bodyMetricDao()
    private val readinessDao = db.dailyReadinessDao()
    private val foodDao = db.foodEntryDao()
    private val waterDao = db.waterEntryDao()

    val database get() = db

    // ---------- Setup ----------

    /** @param forceLibrary write the bundled exercise library again (after a backup restore, for example). */
    suspend fun ensureSeedData(forceLibrary: Boolean = false) {
        val haveCategories = categoryDao.getAllCategoriesOnce().map { it.name.lowercase() }.toSet()
        for (c in PrefilledData.categories) {
            if (c.name.lowercase() in haveCategories) continue
            // Keep the built-in id when it is free (a custom category may already use it).
            if (categoryDao.insertCategory(c) == -1L) categoryDao.insertCategory(c.copy(id = 0))
        }
        for (e in PrefilledData.exercises) {
            if (exerciseDao.findByName(e.name) != null) continue
            // Keep the built-in id when it is free; otherwise let SQLite pick one.
            if (exerciseDao.insertExercise(e) == -1L) exerciseDao.insertExercise(e.copy(id = 0))
        }
        seedExerciseLibrary(forceLibrary)
        if (settingsDao.get() == null) {
            // Existing users (who already have plans) skip onboarding.
            val hasPlans = planDao.getAllWorkoutPlansOnce().isNotEmpty()
            settingsDao.save(UserSettings(onboardingComplete = hasPlans))
        }
    }

    /** Adds the bundled exercise library (muscles, equipment and how-to steps) once per library version. */
    private suspend fun seedExerciseLibrary(force: Boolean) {
        val source = library ?: return
        if (!force && source.seededVersion() >= ExerciseLibrary.VERSION) return
        try {
            val entries = withContext(Dispatchers.IO) { source.load() }
            val categoryIds = categoryDao.getAllCategoriesOnce().associate { it.name to it.id }
            val plan = LibrarySeeder.plan(entries, exerciseDao.getAllExercisesOnce(), categoryIds)
            db.withTransaction {
                if (plan.updates.isNotEmpty()) exerciseDao.updateExercises(plan.updates)
                if (plan.inserts.isNotEmpty()) exerciseDao.insertExercises(plan.inserts)
            }
            source.markSeeded(ExerciseLibrary.VERSION)
        } catch (e: Exception) {
            // Never block app start on the library; it is retried on the next launch.
            android.util.Log.w("FitYatra", "Exercise library seed failed", e)
        }
    }

    // ---------- Settings ----------

    val settings: Flow<UserSettings> = settingsDao.observe().map { it ?: UserSettings() }
    suspend fun getSettings(): UserSettings = settingsDao.get() ?: UserSettings()
    suspend fun saveSettings(s: UserSettings) = settingsDao.save(s.copy(id = 1))

    /**
     * Switches between kg and lb and converts every stored weight (logged sets, plan targets,
     * readiness plan adjustments, body weight log and profile body weight) so the numbers stay
     * correct, not just the label.
     */
    suspend fun changeWeightUnit(to: String): Boolean = db.withTransaction {
        val s = getSettings()
        val from = s.unitSystem
        if (from == to) return@withTransaction false
        setDao.updateSets(setDao.getAllOnce().filter { it.weight > 0 }.map { it.copy(weight = WeightUnits.convert(it.weight, from, to)) })
        planExerciseDao.updateWorkoutPlanExercises(planExerciseDao.getAllOnce().filter { it.weight > 0 }.map { it.copy(weight = WeightUnits.convertTarget(it.weight, from, to)) })
        bodyDao.updateAll(bodyDao.getAllOnce().map { it.copy(bodyWeight = WeightUnits.convert(it.bodyWeight, from, to)) })
        readinessDao.getAllOnce().filter { it.adjustmentJson.isNotBlank() }.forEach { r ->
            PlanAdjustment.fromJson(r.adjustmentJson)?.let { readinessDao.update(r.copy(adjustmentJson = it.convertWeights(from, to).toJson())) }
        }
        settingsDao.save(s.copy(id = 1, unitSystem = to, bodyWeight = WeightUnits.convert(s.bodyWeight, from, to)))
        true
    }

    // ---------- Exercises ----------

    val categories: Flow<List<Category>> = categoryDao.getAllCategories()
    val exercises: Flow<List<Exercise>> = exerciseDao.getAllExercises()
    suspend fun exerciseById(id: Long) = exerciseDao.getExerciseById(id)
    suspend fun exerciseByName(name: String) = exerciseDao.findByName(name)
    suspend fun addExercise(name: String, categoryId: Long, description: String) =
        exerciseDao.insertExercise(Exercise(name = name.trim(), categoryId = categoryId, description = description.trim(), isBuiltin = false))
    suspend fun addCategory(name: String) = categoryDao.insertCategory(Category(name = name.trim()))
    suspend fun deleteExercise(e: Exercise) { if (!e.isBuiltin) exerciseDao.deleteExercise(e) }

    // ---------- Plans ----------

    val plans: Flow<List<WorkoutPlan>> = planDao.getAllWorkoutPlans()
    val activePlan: Flow<WorkoutPlan?> = planDao.observeActivePlan()
    fun observePlan(id: Long) = planDao.observePlan(id)
    fun planExercises(planId: Long) = planExerciseDao.getExercisesByPlan(planId)
    suspend fun getActivePlan() = planDao.getActivePlan()

    /** Saves a generated program, resolving every exercise name to a real library id. */
    suspend fun createPlan(program: GeneratedProgram, goal: FitnessGoal, activate: Boolean, startDate: LocalDate = LocalDate.now()): Long {
        val planId = planDao.insertWorkoutPlan(
            WorkoutPlan(
                name = program.name,
                description = program.description,
                daysPerWeek = program.daysPerWeek,
                goal = goal.name,
                startDate = startDate.toDate()
            )
        )
        val rows = program.exercises.mapNotNull { pe ->
            val ex = exerciseDao.findByName(pe.name) ?: return@mapNotNull null
            WorkoutPlanExercise(
                planId = planId, exerciseId = ex.id, dayOfWeek = pe.day, orderInDay = pe.order,
                exerciseType = pe.type, sets = pe.sets, reps = pe.reps, restSeconds = pe.restSeconds, notes = pe.notes
            )
        }
        planExerciseDao.insertWorkoutPlanExercises(rows)
        if (activate) setActivePlan(planId)
        return planId
    }

    suspend fun createEmptyPlan(name: String, description: String, daysPerWeek: Int, activate: Boolean): Long {
        val id = planDao.insertWorkoutPlan(WorkoutPlan(name = name, description = description, daysPerWeek = daysPerWeek, startDate = LocalDate.now().toDate()))
        if (activate) setActivePlan(id)
        return id
    }

    suspend fun setActivePlan(planId: Long) {
        planDao.deactivateAllPlans()
        planDao.setActivePlan(planId)
        planDao.getWorkoutPlanById(planId)?.let { if (it.startDate == null) planDao.updateWorkoutPlan(it.copy(isActive = true, startDate = Date())) }
    }

    suspend fun updatePlan(plan: WorkoutPlan) = planDao.updateWorkoutPlan(plan)
    suspend fun deletePlan(plan: WorkoutPlan) = planDao.deleteWorkoutPlan(plan)

    suspend fun addExerciseToPlan(planId: Long, day: Int, exerciseId: Long, sets: Int, reps: Int, weight: Double, rest: Int) {
        val order = (planExerciseDao.getMaxOrderForDay(planId, day) ?: 0) + 1
        planExerciseDao.insertWorkoutPlanExercise(
            WorkoutPlanExercise(planId = planId, exerciseId = exerciseId, dayOfWeek = day, orderInDay = order, sets = sets, reps = reps, weight = weight, restSeconds = rest)
        )
    }

    suspend fun updatePlanExercise(e: WorkoutPlanExercise) = planExerciseDao.updateWorkoutPlanExercise(e)
    suspend fun deletePlanExercise(e: WorkoutPlanExercise) = planExerciseDao.deleteWorkoutPlanExercise(e)

    suspend fun movePlanExercise(e: WorkoutPlanExercise, up: Boolean) {
        val day = planExerciseDao.getExercisesForDay(e.planId, e.dayOfWeek).toMutableList()
        val i = day.indexOfFirst { it.id == e.id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in day.indices) return
        day.add(j, day.removeAt(i))
        planExerciseDao.updateWorkoutPlanExercises(day.mapIndexed { idx, x -> x.copy(orderInDay = idx + 1) })
    }

    // ---------- Workouts ----------

    val completedSessions: Flow<List<WorkoutSession>> = sessionDao.observeCompletedSessions()
    val completedSets = setDao.observeCompletedSetsWithContext()
    fun completedBetween(start: Date, end: Date) = sessionDao.getCompletedBetween(start, end)
    fun setsForSession(id: Long) = setDao.observeSetsBySession(id)
    suspend fun completedSetsSince(since: Date) = setDao.getCompletedSetsSince(since)
    suspend fun sessionById(id: Long) = sessionDao.getSessionById(id)
    suspend fun inProgressSession() = sessionDao.getInProgressSession()

    suspend fun nextPlanDay(plan: WorkoutPlan): Int =
        Schedule.nextPlanDay(sessionDao.getLastCompletedForPlan(plan.id)?.planDay, plan.daysPerWeek)

    suspend fun isDeloadNow(plan: WorkoutPlan, settings: UserSettings): Boolean {
        val start = plan.startDate?.toLocalDate() ?: return false
        return Progression.isDeloadWeek(Schedule.weeksSince(start, LocalDate.now()), settings.deloadFrequencyWeeks)
    }

    /** Resumes an unfinished workout, or starts the given plan day. */
    suspend fun startWorkout(plan: WorkoutPlan, planDay: Int): Long {
        inProgressSession()?.let { return it.id }
        val deload = isDeloadNow(plan, getSettings())
        return sessionDao.insertSession(WorkoutSession(planId = plan.id, date = Date(), planDay = planDay, isDeload = deload))
    }

    /**
     * Today's targets with the accepted readiness adjustment applied. The adjustment only exists on
     * the day's readiness row, so the saved plan (and every other day) keeps its original targets.
     */
    suspend fun workoutItems(session: WorkoutSession, extraExerciseIds: List<Long>, applyReadiness: Boolean = true): List<WorkoutItem> {
        val items = baseWorkoutItems(session, extraExerciseIds)
        if (!applyReadiness) return items
        val adj = acceptedAdjustmentFor(session) ?: return items
        val logged = setDao.observeSetsBySessionOnce(session.id).map { it.exerciseId }.toSet()
        val unit = getSettings().unitSystem
        return items.mapNotNull { item ->
            val a = adj.exercises.firstOrNull { it.planExerciseId == item.planExercise?.id } ?: return@mapNotNull item
            if (!a.changed) return@mapNotNull item
            if (a.skipped) return@mapNotNull if (item.exercise.id in logged) item.copy(readinessNote = "Skipped today for recovery") else null
            val planned = "${a.originalSets}×${a.originalReps}" + if (a.originalWeight > 0) " @ ${Progression.fmt(a.originalWeight)} $unit" else ""
            item.copy(
                targetSets = a.sets,
                targetReps = a.reps,
                suggestedWeight = if (a.originalWeight > 0) a.weight else item.suggestedWeight,
                readinessNote = "Adjusted for readiness (planned $planned)" + if (a.note.isNotBlank()) ". ${a.note}" else ""
            )
        }
    }

    /** The accepted adjustment for the session's day, if it was made for this plan day. */
    suspend fun acceptedAdjustmentFor(session: WorkoutSession): PlanAdjustment? {
        val r = readinessDao.getForDay(session.date.toLocalDate().toEpochDay()) ?: return null
        if (r.adjustmentStatus != AdjustmentStatus.ACCEPTED) return null
        return PlanAdjustment.fromJson(r.adjustmentJson)?.takeIf { it.planId == session.planId && it.planDay == session.planDay }
    }

    /**
     * What the workout screen would show for [planDay] if it were started now (progression, deload and
     * today's accepted readiness adjustment included), without creating a session. If a workout for
     * that day is already in progress, its items are returned instead.
     */
    suspend fun previewWorkout(plan: WorkoutPlan, planDay: Int): List<WorkoutItem> {
        val session = inProgressSession()?.takeIf { it.planId == plan.id && it.planDay == planDay }
            ?: WorkoutSession(id = -1, planId = plan.id, date = Date(), planDay = planDay, isDeload = isDeloadNow(plan, getSettings()))
        return workoutItems(session, emptyList())
    }

    /** Targets for a plan day as the workout screen would show them today, before any readiness change. */
    suspend fun todayExercises(plan: WorkoutPlan, planDay: Int): List<TodayExercise> {
        val preview = WorkoutSession(id = -1, planId = plan.id, date = Date(), planDay = planDay, isDeload = isDeloadNow(plan, getSettings()))
        return baseWorkoutItems(preview, emptyList())
            .filter { it.planExercise != null && it.planExercise.exerciseType == "main" }
            .map { TodayExercise(it.planExercise!!.id, it.exercise.id, it.exercise.name, it.targetSets, it.targetReps, it.suggestedWeight) }
    }

    private suspend fun baseWorkoutItems(session: WorkoutSession, extraExerciseIds: List<Long>): List<WorkoutItem> {
        val settings = getSettings()
        val planned = planExerciseDao.getExercisesForDay(session.planId, session.planDay)
        val items = planned.mapNotNull { pe ->
            val ex = exerciseDao.getExerciseById(pe.exerciseId) ?: return@mapNotNull null
            buildItem(pe, ex, session, settings)
        }.toMutableList()
        val loggedIds = setDao.observeSetsBySessionOnce(session.id).map { it.exerciseId }
        (extraExerciseIds + loggedIds).distinct().filter { id -> items.none { it.exercise.id == id } }.forEach { id ->
            exerciseDao.getExerciseById(id)?.let { items += buildItem(null, it, session, settings) }
        }
        return items
    }

    private suspend fun buildItem(pe: WorkoutPlanExercise?, ex: Exercise, session: WorkoutSession, s: UserSettings): WorkoutItem {
        val last = setDao.getLastPerformance(ex.id, session.id)
        val sets = pe?.sets ?: 3
        val reps = pe?.reps ?: 10
        val next = Progression.suggestNext(sets, reps, last.map { SetResult(it.reps, it.weight, it.rpe) }, s.unitSystem, Progression.isLowerBody(ex.name))
        var weight = next?.weight ?: pe?.weight ?: 0.0
        var reason = next?.reason
        if (session.isDeload && weight > 0) {
            weight = Progression.deloadWeight(weight, s.deloadWeightDropPercent, s.unitSystem)
            reason = "Deload week: ${100 - s.deloadWeightDropPercent}% of normal weight."
        }
        return WorkoutItem(pe, ex, sets, next?.reps ?: reps, weight, reason, last)
    }

    suspend fun logSet(sessionId: Long, exerciseId: Long, reps: Int, weight: Double, rpe: Int, restSeconds: Int): Long {
        val count = setDao.observeSetsBySessionOnce(sessionId).count { it.exerciseId == exerciseId }
        return setDao.insertSet(WorkoutSet(sessionId = sessionId, exerciseId = exerciseId, setNumber = count + 1, reps = reps, weight = weight, rpe = rpe, restSeconds = restSeconds))
    }

    suspend fun updateSet(set: WorkoutSet) = setDao.updateSet(set)
    suspend fun deleteSet(set: WorkoutSet) = setDao.deleteSet(set)

    suspend fun finishWorkout(sessionId: Long, effort: Int, notes: String) {
        val s = sessionDao.getSessionById(sessionId) ?: return
        val now = Date()
        val minutes = ((now.time - s.date.time) / 60000).toInt().coerceIn(1, 600)
        sessionDao.updateSession(s.copy(isCompleted = true, completedAt = now, durationMinutes = minutes, perceivedEffort = effort, notes = notes))
    }

    suspend fun discardWorkout(sessionId: Long) {
        sessionDao.getSessionById(sessionId)?.let { sessionDao.deleteSession(it) }
    }

    // ---------- Form analyses ----------

    val formAnalyses: Flow<List<FormAnalysis>> = formDao.observeAll()
    fun observeFormAnalysis(id: Long) = formDao.observeById(id)
    suspend fun formAnalysis(id: Long) = formDao.getById(id)
    suspend fun saveFormAnalysis(a: FormAnalysis) = formDao.insert(a)
    suspend fun updateFormAnalysis(a: FormAnalysis) = formDao.update(a)
    suspend fun deleteFormAnalysis(a: FormAnalysis) {
        a.videoPath?.let { File(it).delete() }
        formDao.delete(a)
    }
    suspend fun deleteRecording(a: FormAnalysis) {
        a.videoPath?.let { File(it).delete() }
        formDao.update(a.copy(videoPath = null))
    }

    // ---------- Readiness ----------

    fun observeReadiness(day: LocalDate): Flow<DailyReadiness?> = readinessDao.observeForDay(day.toEpochDay())
    suspend fun readinessFor(day: LocalDate) = readinessDao.getForDay(day.toEpochDay())
    suspend fun saveReadiness(r: DailyReadiness): Long = readinessDao.upsert(r)
    suspend fun workoutsInLast3Days(today: LocalDate): Int =
        sessionDao.getRecentCompleted(20).count { !it.date.toLocalDate().isBefore(today.minusDays(2)) }
    suspend fun checkInFor(day: LocalDate): RecoveryLog? = recoveryDao.getRecent(5).firstOrNull { it.date.toLocalDate() == day }

    // ---------- Recovery, coach, body ----------

    val recoveryLogs: Flow<List<RecoveryLog>> = recoveryDao.observeAll()
    suspend fun saveRecovery(log: RecoveryLog) = recoveryDao.insert(log)
    suspend fun deleteRecovery(log: RecoveryLog) = recoveryDao.delete(log)

    val insights: Flow<List<CoachInsight>> = insightDao.observeAll()
    suspend fun saveInsight(i: CoachInsight) = insightDao.insert(i)
    suspend fun deleteInsight(i: CoachInsight) = insightDao.delete(i)

    val bodyMetrics: Flow<List<BodyMetric>> = bodyDao.observeAll()
    suspend fun saveBodyMetric(m: BodyMetric) = bodyDao.insert(m)
    suspend fun deleteBodyMetric(m: BodyMetric) = bodyDao.delete(m)

    // ---------- Nutrition (calories and water) ----------

    fun foodFor(day: LocalDate): Flow<List<FoodEntry>> = foodDao.observeForDay(day.toEpochDay())
    fun waterFor(day: LocalDate): Flow<List<WaterEntry>> = waterDao.observeForDay(day.toEpochDay())
    /** Calories per day for the 7 days ending on [end], oldest first, with 0 for days without entries. */
    fun weeklyCalories(end: LocalDate): Flow<List<Pair<LocalDate, Int>>> =
        foodDao.observeDailyTotals(end.minusDays(6).toEpochDay(), end.toEpochDay()).map { week(end, it) }
    fun weeklyWater(end: LocalDate): Flow<List<Pair<LocalDate, Int>>> =
        waterDao.observeDailyTotals(end.minusDays(6).toEpochDay(), end.toEpochDay()).map { week(end, it) }
    private fun week(end: LocalDate, totals: List<com.fityatra.app.data.dao.DayTotal>): List<Pair<LocalDate, Int>> {
        val byDay = totals.associate { it.epochDay to it.total }
        return (6 downTo 0).map { end.minusDays(it.toLong()) }.map { it to (byDay[it.toEpochDay()] ?: 0) }
    }
    /** Distinct foods logged recently (newest first), for one-tap re-logging. */
    val recentFoods: Flow<List<FoodEntry>> = foodDao.observeRecent(200).map { list ->
        list.distinctBy { it.name.trim().lowercase() to it.calories }.take(12)
    }
    suspend fun addFood(day: LocalDate, name: String, calories: Int, proteinG: Double?, meal: String): Long =
        foodDao.insert(FoodEntry(epochDay = day.toEpochDay(), loggedAt = Date(), name = name.trim(), calories = calories, proteinG = proteinG, meal = meal))
    suspend fun updateFood(e: FoodEntry) = foodDao.update(e)
    suspend fun deleteFood(e: FoodEntry) = foodDao.delete(e)
    suspend fun addWater(day: LocalDate, ml: Int): Long = waterDao.insert(WaterEntry(epochDay = day.toEpochDay(), loggedAt = Date(), ml = ml))
    suspend fun deleteWater(e: WaterEntry) = waterDao.delete(e)

    suspend fun coachData(): CoachData {
        val settings = getSettings()
        val plan = planDao.getActivePlan()
        val planEx = plan?.let { p ->
            planExerciseDao.getExercisesByPlanOnce(p.id).mapNotNull { pe -> exerciseDao.getExerciseById(pe.exerciseId)?.let { pe to it.name } }
        }.orEmpty()
        val since = LocalDate.now().minusDays(90).toDate()
        return CoachData(
            settings = settings,
            activePlan = plan,
            planExercises = planEx,
            sessions = sessionDao.getAllSessionsOnce(),
            recentSets = setDao.getCompletedSetsSince(since),
            recovery = recoveryDao.getRecent(14),
            formAnalyses = formDao.getRecent(20),
            bodyMetrics = bodyDao.getAllOnce(),
            readiness = readinessDao.getRecent(7)
        )
    }
}

fun LocalDate.toDate(): Date = Date.from(atStartOfDay(ZoneId.systemDefault()).toInstant())
fun Date.toLocalDate(): LocalDate = toInstant().atZone(ZoneId.systemDefault()).toLocalDate()
