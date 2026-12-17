package com.fityatra.app.data.dao

import androidx.room.*
import com.fityatra.app.data.entities.FoodEntry
import com.fityatra.app.data.entities.WaterEntry
import kotlinx.coroutines.flow.Flow

/** Total for one day, used for the 7-day history. */
data class DayTotal(val epochDay: Long, val total: Int)

@Dao
interface FoodEntryDao {
    @Query("SELECT * FROM food_entries WHERE epochDay = :epochDay ORDER BY loggedAt")
    fun observeForDay(epochDay: Long): Flow<List<FoodEntry>>

    @Query("SELECT epochDay, SUM(calories) AS total FROM food_entries WHERE epochDay BETWEEN :from AND :to GROUP BY epochDay")
    fun observeDailyTotals(from: Long, to: Long): Flow<List<DayTotal>>

    /** Most recent entries, newest first; the UI turns these into "recent foods" for quick re-logging. */
    @Query("SELECT * FROM food_entries ORDER BY loggedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<FoodEntry>>

    @Query("SELECT * FROM food_entries ORDER BY loggedAt")
    suspend fun getAllOnce(): List<FoodEntry>

    @Insert
    suspend fun insert(entry: FoodEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<FoodEntry>)

    @Update
    suspend fun update(entry: FoodEntry)

    @Delete
    suspend fun delete(entry: FoodEntry)
}

@Dao
interface WaterEntryDao {
    @Query("SELECT * FROM water_entries WHERE epochDay = :epochDay ORDER BY loggedAt")
    fun observeForDay(epochDay: Long): Flow<List<WaterEntry>>

    @Query("SELECT epochDay, SUM(ml) AS total FROM water_entries WHERE epochDay BETWEEN :from AND :to GROUP BY epochDay")
    fun observeDailyTotals(from: Long, to: Long): Flow<List<DayTotal>>

    @Query("SELECT * FROM water_entries ORDER BY loggedAt")
    suspend fun getAllOnce(): List<WaterEntry>

    @Insert
    suspend fun insert(entry: WaterEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<WaterEntry>)

    @Delete
    suspend fun delete(entry: WaterEntry)
}
