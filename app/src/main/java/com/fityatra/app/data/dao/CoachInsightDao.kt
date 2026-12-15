package com.fityatra.app.data.dao

import androidx.room.*
import com.fityatra.app.data.entities.CoachInsight
import kotlinx.coroutines.flow.Flow

@Dao
interface CoachInsightDao {
    @Query("SELECT * FROM coach_insights ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<CoachInsight>>

    @Query("SELECT * FROM coach_insights ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<CoachInsight>

    @Insert
    suspend fun insert(insight: CoachInsight): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(insights: List<CoachInsight>)

    @Delete
    suspend fun delete(insight: CoachInsight)
}
