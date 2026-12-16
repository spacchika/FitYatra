package com.fityatra.app.data.dao

import androidx.room.*
import com.fityatra.app.data.entities.DailyReadiness
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyReadinessDao {
    @Query("SELECT * FROM daily_readiness WHERE epochDay = :epochDay LIMIT 1")
    suspend fun getForDay(epochDay: Long): DailyReadiness?

    @Query("SELECT * FROM daily_readiness WHERE epochDay = :epochDay LIMIT 1")
    fun observeForDay(epochDay: Long): Flow<DailyReadiness?>

    @Query("SELECT * FROM daily_readiness ORDER BY epochDay DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<DailyReadiness>

    @Query("SELECT * FROM daily_readiness ORDER BY epochDay DESC")
    fun observeAll(): Flow<List<DailyReadiness>>

    @Query("SELECT * FROM daily_readiness ORDER BY epochDay")
    suspend fun getAllOnce(): List<DailyReadiness>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(r: DailyReadiness): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(list: List<DailyReadiness>)

    @Update
    suspend fun update(r: DailyReadiness)
}
