package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SwingDao {
    @Query("SELECT * FROM swing_analyses ORDER BY createdAtMillis DESC")
    fun observeAllAnalyses(): Flow<List<SwingAnalysisEntity>>

    @Query("SELECT * FROM swing_analyses ORDER BY createdAtMillis DESC")
    suspend fun getAllAnalysesSnapshot(): List<SwingAnalysisEntity>

    @Query("SELECT * FROM swing_analyses WHERE isBaselineAnchor = 1 ORDER BY createdAtMillis DESC")
    suspend fun getBaselineAnchors(): List<SwingAnalysisEntity>

    @Query("UPDATE swing_analyses SET isBaselineAnchor = :isAnchor WHERE id = :analysisId")
    suspend fun setBaselineAnchorFlag(analysisId: Long, isAnchor: Boolean)

    @Query("SELECT * FROM swing_analyses WHERE id = :analysisId LIMIT 1")
    fun observeAnalysisById(analysisId: Long): Flow<SwingAnalysisEntity?>

    @Query("SELECT handedness FROM swing_analyses WHERE id = :analysisId LIMIT 1")
    suspend fun getAnalysisHandedness(analysisId: Long): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnalysis(analysis: SwingAnalysisEntity): Long

    @Update
    suspend fun updateAnalysis(analysis: SwingAnalysisEntity)

    @Query("DELETE FROM swing_analyses WHERE id = :analysisId")
    suspend fun deleteAnalysisById(analysisId: Long)

    @Query("SELECT * FROM training_drills ORDER BY isMastered ASC, createdAtMillis DESC")
    fun observeAllDrills(): Flow<List<TrainingDrillEntity>>

    @Query("SELECT * FROM training_drills WHERE isMastered = 0 ORDER BY createdAtMillis DESC")
    suspend fun getActiveDrills(): List<TrainingDrillEntity>

    @Query("SELECT * FROM training_drills ORDER BY createdAtMillis DESC")
    suspend fun getAllDrillsSnapshot(): List<TrainingDrillEntity>

    @Query("SELECT * FROM training_drills WHERE analysisId = :analysisId ORDER BY id ASC")
    fun observeDrillsForAnalysis(analysisId: Long): Flow<List<TrainingDrillEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDrills(drills: List<TrainingDrillEntity>)

    @Query("SELECT * FROM training_drills WHERE id = :drillId LIMIT 1")
    suspend fun getDrillById(drillId: Long): TrainingDrillEntity?

    @Update
    suspend fun updateDrill(drill: TrainingDrillEntity)

    @Query("DELETE FROM training_drills WHERE id = :drillId")
    suspend fun deleteDrillById(drillId: Long)

    @Query("DELETE FROM training_drills WHERE analysisId = :analysisId")
    suspend fun deleteDrillsForAnalysis(analysisId: Long)
}
