package com.fityatra.app.data.dao

import androidx.room.*
import com.fityatra.app.data.entities.WorkoutPlanExercise
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutPlanExerciseDao {
    @Query("SELECT * FROM workout_plan_exercises WHERE planId = :planId ORDER BY dayOfWeek, orderInDay")
    fun getExercisesByPlan(planId: Long): Flow<List<WorkoutPlanExercise>>

    @Query("SELECT * FROM workout_plan_exercises WHERE planId = :planId ORDER BY dayOfWeek, orderInDay")
    suspend fun getExercisesByPlanOnce(planId: Long): List<WorkoutPlanExercise>

    @Query("SELECT * FROM workout_plan_exercises")
    suspend fun getAllOnce(): List<WorkoutPlanExercise>

    @Query("SELECT * FROM workout_plan_exercises WHERE planId = :planId AND dayOfWeek = :dayOfWeek ORDER BY orderInDay")
    suspend fun getExercisesForDay(planId: Long, dayOfWeek: Int): List<WorkoutPlanExercise>

    @Insert
    suspend fun insertWorkoutPlanExercise(exercise: WorkoutPlanExercise): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWorkoutPlanExercises(exercises: List<WorkoutPlanExercise>)

    @Update
    suspend fun updateWorkoutPlanExercise(exercise: WorkoutPlanExercise)

    @Update
    suspend fun updateWorkoutPlanExercises(exercises: List<WorkoutPlanExercise>)

    @Delete
    suspend fun deleteWorkoutPlanExercise(exercise: WorkoutPlanExercise)

    @Query("DELETE FROM workout_plan_exercises WHERE planId = :planId")
    suspend fun deleteExercisesByPlan(planId: Long)

    @Query("SELECT MAX(orderInDay) FROM workout_plan_exercises WHERE planId = :planId AND dayOfWeek = :dayOfWeek")
    suspend fun getMaxOrderForDay(planId: Long, dayOfWeek: Int): Int?
}
