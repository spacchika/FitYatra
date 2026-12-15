package com.fityatra.app.data.dao

import androidx.room.*
import com.fityatra.app.data.entities.BodyMetric
import kotlinx.coroutines.flow.Flow

@Dao
interface BodyMetricDao {
    @Query("SELECT * FROM body_metrics ORDER BY date")
    fun observeAll(): Flow<List<BodyMetric>>

    @Query("SELECT * FROM body_metrics ORDER BY date")
    suspend fun getAllOnce(): List<BodyMetric>

    @Insert
    suspend fun insert(metric: BodyMetric): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(metrics: List<BodyMetric>)

    @Update
    suspend fun updateAll(metrics: List<BodyMetric>)

    @Delete
    suspend fun delete(metric: BodyMetric)
}
