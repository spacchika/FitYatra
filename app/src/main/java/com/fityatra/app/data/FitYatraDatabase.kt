package com.fityatra.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fityatra.app.data.dao.*
import com.fityatra.app.data.entities.*

@Database(
    entities = [
        Category::class,
        Exercise::class,
        WorkoutPlan::class,
        WorkoutPlanExercise::class,
        WorkoutSession::class,
        WorkoutSet::class,
        UserSettings::class,
        FormAnalysis::class,
        RecoveryLog::class,
        CoachInsight::class,
        BodyMetric::class,
        DailyReadiness::class,
        FoodEntry::class,
        WaterEntry::class
    ],
    version = 6,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class FitYatraDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun exerciseDao(): ExerciseDao
    abstract fun workoutPlanDao(): WorkoutPlanDao
    abstract fun workoutPlanExerciseDao(): WorkoutPlanExerciseDao
    abstract fun workoutSessionDao(): WorkoutSessionDao
    abstract fun workoutSetDao(): WorkoutSetDao
    abstract fun userSettingsDao(): UserSettingsDao
    abstract fun formAnalysisDao(): FormAnalysisDao
    abstract fun recoveryLogDao(): RecoveryLogDao
    abstract fun coachInsightDao(): CoachInsightDao
    abstract fun bodyMetricDao(): BodyMetricDao
    abstract fun dailyReadinessDao(): DailyReadinessDao
    abstract fun foodEntryDao(): FoodEntryDao
    abstract fun waterEntryDao(): WaterEntryDao

    companion object {
        @Volatile
        private var INSTANCE: FitYatraDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workout_plan_exercises ADD COLUMN exerciseType TEXT NOT NULL DEFAULT 'main'")
                db.execSQL("ALTER TABLE workout_plan_exercises ADD COLUMN sets INTEGER NOT NULL DEFAULT 3")
                db.execSQL("ALTER TABLE workout_plan_exercises ADD COLUMN reps INTEGER NOT NULL DEFAULT 10")
                db.execSQL("ALTER TABLE workout_plan_exercises ADD COLUMN weight REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE workout_plan_exercises ADD COLUMN restSeconds INTEGER NOT NULL DEFAULT 60")
                db.execSQL("ALTER TABLE workout_plan_exercises ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_2_3_SQL.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_3_4_SQL.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_4_5_SQL.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_5_6_SQL.forEach { db.execSQL(it) }
            }
        }

        fun getDatabase(context: Context): FitYatraDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    FitYatraDatabase::class.java,
                    "fityatra_database"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

/** Kept in sync with schemas/com.fityatra.app.data.FitYatraDatabase/3.json. */
val MIGRATION_2_3_SQL = listOf<String>(
    "ALTER TABLE `workout_plans` ADD COLUMN `goal` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `workout_plans` ADD COLUMN `startDate` INTEGER",
    "ALTER TABLE `workout_sessions` ADD COLUMN `planDay` INTEGER NOT NULL DEFAULT 1",
    "ALTER TABLE `workout_sessions` ADD COLUMN `isCompleted` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `workout_sessions` ADD COLUMN `completedAt` INTEGER",
    "ALTER TABLE `workout_sessions` ADD COLUMN `durationMinutes` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `workout_sessions` ADD COLUMN `perceivedEffort` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `workout_sessions` ADD COLUMN `notes` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `workout_sets` ADD COLUMN `rpe` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `user_settings` ADD COLUMN `onboardingComplete` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `user_settings` ADD COLUMN `displayName` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `user_settings` ADD COLUMN `goal` TEXT NOT NULL DEFAULT 'BUILD_MUSCLE'",
    "ALTER TABLE `user_settings` ADD COLUMN `experience` TEXT NOT NULL DEFAULT 'BEGINNER'",
    "ALTER TABLE `user_settings` ADD COLUMN `trainingDaysPerWeek` INTEGER NOT NULL DEFAULT 3",
    "ALTER TABLE `user_settings` ADD COLUMN `sessionMinutes` INTEGER NOT NULL DEFAULT 60",
    "ALTER TABLE `user_settings` ADD COLUMN `equipment` TEXT NOT NULL DEFAULT 'FULL_GYM'",
    "ALTER TABLE `user_settings` ADD COLUMN `limitations` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `user_settings` ADD COLUMN `unitSystem` TEXT NOT NULL DEFAULT 'kg'",
    "ALTER TABLE `user_settings` ADD COLUMN `bodyWeight` REAL NOT NULL DEFAULT 0.0",
    "ALTER TABLE `user_settings` ADD COLUMN `age` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `user_settings` ADD COLUMN `aiProvider` TEXT NOT NULL DEFAULT 'anthropic'",
    "ALTER TABLE `user_settings` ADD COLUMN `aiModel` TEXT NOT NULL DEFAULT 'claude-opus-5-5'",
    "ALTER TABLE `user_settings` ADD COLUMN `aiEnabled` INTEGER NOT NULL DEFAULT 1",
    "ALTER TABLE `user_settings` ADD COLUMN `saveFormRecordings` INTEGER NOT NULL DEFAULT 0",
    "UPDATE `workout_sessions` SET `isCompleted` = 1, `completedAt` = `date` WHERE `id` IN (SELECT DISTINCT `sessionId` FROM `workout_sets`)",
    "DELETE FROM `workout_sessions` WHERE `id` NOT IN (SELECT DISTINCT `sessionId` FROM `workout_sets`)",
    "UPDATE `user_settings` SET `onboardingComplete` = 1 WHERE EXISTS (SELECT 1 FROM `workout_plans`)",
    "DELETE FROM `workout_plan_exercises` WHERE `exerciseId` NOT IN (SELECT `id` FROM `exercises`)",
    "CREATE TABLE IF NOT EXISTS `form_analyses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `movement` TEXT NOT NULL, `exerciseId` INTEGER, `recordedAt` INTEGER NOT NULL, `repCount` INTEGER NOT NULL, `formScore` INTEGER NOT NULL, `postureScore` INTEGER NOT NULL, `metricsJson` TEXT NOT NULL, `issues` TEXT NOT NULL, `aiFeedback` TEXT NOT NULL, `videoPath` TEXT)",
    "CREATE TABLE IF NOT EXISTS `recovery_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` INTEGER NOT NULL, `sleepHours` REAL NOT NULL, `sleepQuality` INTEGER NOT NULL, `soreness` INTEGER NOT NULL, `energy` INTEGER NOT NULL, `stress` INTEGER NOT NULL, `soreAreas` TEXT NOT NULL, `notes` TEXT NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `coach_insights` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `createdAt` INTEGER NOT NULL, `type` TEXT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `source` TEXT NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `body_metrics` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` INTEGER NOT NULL, `bodyWeight` REAL NOT NULL, `bodyFatPercent` REAL, `waistCm` REAL)",
    "CREATE INDEX IF NOT EXISTS `index_exercises_categoryId` ON `exercises` (`categoryId`)",
    "CREATE INDEX IF NOT EXISTS `index_workout_plan_exercises_planId` ON `workout_plan_exercises` (`planId`)",
    "CREATE INDEX IF NOT EXISTS `index_workout_plan_exercises_exerciseId` ON `workout_plan_exercises` (`exerciseId`)",
    "CREATE INDEX IF NOT EXISTS `index_workout_sessions_planId` ON `workout_sessions` (`planId`)",
    "CREATE INDEX IF NOT EXISTS `index_workout_sets_sessionId` ON `workout_sets` (`sessionId`)",
    "CREATE INDEX IF NOT EXISTS `index_workout_sets_exerciseId` ON `workout_sets` (`exerciseId`)"
)

/** Kept in sync with schemas/com.fityatra.app.data.FitYatraDatabase/4.json. */
val MIGRATION_3_4_SQL = listOf(
    "CREATE TABLE IF NOT EXISTS `daily_readiness` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `epochDay` INTEGER NOT NULL, `computedAt` INTEGER NOT NULL, `score` INTEGER, `label` TEXT NOT NULL, `advice` TEXT NOT NULL, `detailsJson` TEXT NOT NULL, `adjustmentStatus` TEXT NOT NULL, `adjustmentJson` TEXT NOT NULL, `adjustmentSource` TEXT NOT NULL, `adjustmentError` TEXT NOT NULL)",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_readiness_epochDay` ON `daily_readiness` (`epochDay`)"
)

/** Kept in sync with schemas/com.fityatra.app.data.FitYatraDatabase/5.json. */
val MIGRATION_4_5_SQL = listOf(
    "ALTER TABLE `user_settings` ADD COLUMN `calorieGoal` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `user_settings` ADD COLUMN `waterGoalMl` INTEGER NOT NULL DEFAULT 0",
    "CREATE TABLE IF NOT EXISTS `food_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `epochDay` INTEGER NOT NULL, `loggedAt` INTEGER NOT NULL, `name` TEXT NOT NULL, `calories` INTEGER NOT NULL, `proteinG` REAL, `meal` TEXT NOT NULL)",
    "CREATE INDEX IF NOT EXISTS `index_food_entries_epochDay` ON `food_entries` (`epochDay`)",
    "CREATE TABLE IF NOT EXISTS `water_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `epochDay` INTEGER NOT NULL, `loggedAt` INTEGER NOT NULL, `ml` INTEGER NOT NULL)",
    "CREATE INDEX IF NOT EXISTS `index_water_entries_epochDay` ON `water_entries` (`epochDay`)"
)

/** Exercise library metadata. Kept in sync with schemas/com.fityatra.app.data.FitYatraDatabase/6.json. */
val MIGRATION_5_6_SQL = listOf("exerciseType", "level", "equipment", "primaryMuscles", "secondaryMuscles", "force", "mechanic", "instructions")
    .map { "ALTER TABLE `exercises` ADD COLUMN `$it` TEXT NOT NULL DEFAULT ''" }
