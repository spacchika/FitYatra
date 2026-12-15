package com.fityatra.app.data.dao

import androidx.room.*
import com.fityatra.app.data.entities.WorkoutSession
import kotlinx.coroutines.flow.Flow
import java.util.Date

@Dao
interface WorkoutSessionDao {
    @Query("SELECT * FROM workout_sessions ORDER BY date DESC")
    fun getAllSessions(): Flow<List<WorkoutSession>>

    @Query("SELECT * FROM workout_sessions")
    suspend fun getAllSessionsOnce(): List<WorkoutSession>

    @Query("SELECT * FROM workout_sessions WHERE isCompleted = 1 ORDER BY date DESC")
    fun observeCompletedSessions(): Flow<List<WorkoutSession>>

    @Query("SELECT * FROM workout_sessions WHERE isCompleted = 1 ORDER BY date DESC LIMIT :limit")
    suspend fun getRecentCompleted(limit: Int): List<WorkoutSession>

    @Query("SELECT * FROM workout_sessions WHERE isCompleted = 1 AND planId = :planId ORDER BY date DESC LIMIT 1")
    suspend fun getLastCompletedForPlan(planId: Long): WorkoutSession?

    @Query("SELECT * FROM workout_sessions WHERE isCompleted = 0 ORDER BY date DESC LIMIT 1")
    suspend fun getInProgressSession(): WorkoutSession?

    @Query("SELECT * FROM workout_sessions WHERE id = :id")
    suspend fun getSessionById(id: Long): WorkoutSession?

    @Query("SELECT * FROM workout_sessions WHERE isCompleted = 1 AND date BETWEEN :startDate AND :endDate ORDER BY date")
    fun getCompletedBetween(startDate: Date, endDate: Date): Flow<List<WorkoutSession>>

    @Insert
    suspend fun insertSession(session: WorkoutSession): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<WorkoutSession>)

    @Update
    suspend fun updateSession(session: WorkoutSession)

    @Delete
    suspend fun deleteSession(session: WorkoutSession)
}
