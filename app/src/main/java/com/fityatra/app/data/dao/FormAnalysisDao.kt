package com.fityatra.app.data.dao

import androidx.room.*
import com.fityatra.app.data.entities.FormAnalysis
import kotlinx.coroutines.flow.Flow

@Dao
interface FormAnalysisDao {
    @Query("SELECT * FROM form_analyses ORDER BY recordedAt DESC")
    fun observeAll(): Flow<List<FormAnalysis>>

    @Query("SELECT * FROM form_analyses ORDER BY recordedAt DESC")
    suspend fun getAllOnce(): List<FormAnalysis>

    @Query("SELECT * FROM form_analyses ORDER BY recordedAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<FormAnalysis>

    @Query("SELECT * FROM form_analyses WHERE id = :id")
    suspend fun getById(id: Long): FormAnalysis?

    @Query("SELECT * FROM form_analyses WHERE id = :id")
    fun observeById(id: Long): Flow<FormAnalysis?>

    @Insert
    suspend fun insert(analysis: FormAnalysis): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(analyses: List<FormAnalysis>)

    @Update
    suspend fun update(analysis: FormAnalysis)

    @Delete
    suspend fun delete(analysis: FormAnalysis)
}
