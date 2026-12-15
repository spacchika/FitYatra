package com.fityatra.app.data.dao

import androidx.room.*
import com.fityatra.app.data.entities.RecoveryLog
import kotlinx.coroutines.flow.Flow

@Dao
interface RecoveryLogDao {
    @Query("SELECT * FROM recovery_logs ORDER BY date DESC")
    fun observeAll(): Flow<List<RecoveryLog>>

    @Query("SELECT * FROM recovery_logs ORDER BY date DESC")
    suspend fun getAllOnce(): List<RecoveryLog>

    @Query("SELECT * FROM recovery_logs ORDER BY date DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<RecoveryLog>

    @Insert
    suspend fun insert(log: RecoveryLog): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<RecoveryLog>)

    @Delete
    suspend fun delete(log: RecoveryLog)
}
