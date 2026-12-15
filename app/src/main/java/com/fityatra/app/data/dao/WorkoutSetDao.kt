package com.fityatra.app.data.dao

import androidx.room.*
import com.fityatra.app.data.entities.WorkoutSet
import kotlinx.coroutines.flow.Flow
import java.util.Date

/** A logged set joined with its workout date and exercise name. */
data class SetWithContext(
    val id: Long,
    val sessionId: Long,
    val exerciseId: Long,
    val exerciseName: String,
    val setNumber: Int,
    val reps: Int,
    val weight: Double,
    val rpe: Int,
    val date: Date
)

@Dao
interface WorkoutSetDao {
    @Query("SELECT * FROM workout_sets WHERE sessionId = :sessionId ORDER BY id")
    fun observeSetsBySession(sessionId: Long): Flow<List<WorkoutSet>>

    @Query("SELECT * FROM workout_sets WHERE sessionId = :sessionId ORDER BY id")
    suspend fun observeSetsBySessionOnce(sessionId: Long): List<WorkoutSet>

    @Query("SELECT * FROM workout_sets")
    suspend fun getAllOnce(): List<WorkoutSet>

    @Query(
        """SELECT s.id, s.sessionId, s.exerciseId, e.name AS exerciseName, s.setNumber, s.reps, s.weight, s.rpe, w.date
           FROM workout_sets s
           JOIN workout_sessions w ON w.id = s.sessionId
           JOIN exercises e ON e.id = s.exerciseId
           WHERE w.isCompleted = 1
           ORDER BY w.date, s.id"""
    )
    fun observeCompletedSetsWithContext(): Flow<List<SetWithContext>>

    @Query(
        """SELECT s.id, s.sessionId, s.exerciseId, e.name AS exerciseName, s.setNumber, s.reps, s.weight, s.rpe, w.date
           FROM workout_sets s
           JOIN workout_sessions w ON w.id = s.sessionId
           JOIN exercises e ON e.id = s.exerciseId
           WHERE w.isCompleted = 1 AND w.date >= :since
           ORDER BY w.date, s.id"""
    )
    suspend fun getCompletedSetsSince(since: Date): List<SetWithContext>

    @Query(
        """SELECT s.* FROM workout_sets s
           JOIN workout_sessions w ON w.id = s.sessionId
           WHERE s.exerciseId = :exerciseId AND w.isCompleted = 1
             AND w.id = (SELECT w2.id FROM workout_sessions w2 JOIN workout_sets s2 ON s2.sessionId = w2.id
                         WHERE s2.exerciseId = :exerciseId AND w2.isCompleted = 1 AND w2.id != :excludeSessionId
                         ORDER BY w2.date DESC LIMIT 1)
           ORDER BY s.setNumber"""
    )
    suspend fun getLastPerformance(exerciseId: Long, excludeSessionId: Long): List<WorkoutSet>

    @Insert
    suspend fun insertSet(set: WorkoutSet): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSets(sets: List<WorkoutSet>)

    @Update
    suspend fun updateSet(set: WorkoutSet)

    @Update
    suspend fun updateSets(sets: List<WorkoutSet>)

    @Delete
    suspend fun deleteSet(set: WorkoutSet)
}
