package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "swing_analyses")
data class SwingAnalysisEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val strokeType: String,
    val handedness: String,
    val overallScore: Int,
    val scoreTier: String,
    val summary: String,
    val stanceScore: Int,
    val stanceNote: String,
    val unitTurnScore: Int,
    val unitTurnNote: String,
    val swingPathScore: Int,
    val swingPathNote: String,
    val contactScore: Int,
    val contactNote: String,
    val followThroughScore: Int,
    val followThroughNote: String,
    val strengthsJson: String,
    val improvementsJson: String,
    val videoPath: String?,
    val videoDurationMs: Long,
    val phaseTimestampsMsJson: String = "[]",
    val isBaselineAnchor: Boolean = false,
    val checkpointsJson: String = "[]",
    val anchorComparisonNote: String = ""
) {
    fun toDomain(): SwingAnalysis = SwingAnalysis(
        id = id,
        createdAtMillis = createdAtMillis,
        strokeType = strokeType,
        handedness = handedness,
        overallScore = overallScore,
        scoreTier = scoreTier,
        summary = summary,
        stanceScore = stanceScore,
        stanceNote = stanceNote,
        unitTurnScore = unitTurnScore,
        unitTurnNote = unitTurnNote,
        swingPathScore = swingPathScore,
        swingPathNote = swingPathNote,
        contactScore = contactScore,
        contactNote = contactNote,
        followThroughScore = followThroughScore,
        followThroughNote = followThroughNote,
        strengths = SwingJsonCodec.decodeStringList(strengthsJson),
        improvements = SwingJsonCodec.decodeImprovements(improvementsJson),
        videoPath = videoPath,
        videoDurationMs = videoDurationMs,
        phaseTimestampsMs = SwingJsonCodec.decodeLongList(phaseTimestampsMsJson),
        isBaselineAnchor = isBaselineAnchor,
        checkpoints = SwingJsonCodec.decodeCheckpoints(checkpointsJson),
        anchorComparisonNote = anchorComparisonNote
    )
}

@Entity(tableName = "training_drills")
data class TrainingDrillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val analysisId: Long,
    val title: String,
    val focusArea: String,
    val durationMinutes: Int,
    val repsOrSets: String,
    val difficulty: String,
    val equipment: String,
    val stepsJson: String,
    val successCriteria: String,
    val completedSessions: Int = 0,
    val targetSessions: Int = 5,
    val isMastered: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    fun toDomain(): TrainingDrill = TrainingDrill(
        id = id,
        analysisId = analysisId,
        title = title,
        focusArea = focusArea,
        durationMinutes = durationMinutes,
        repsOrSets = repsOrSets,
        difficulty = difficulty,
        equipment = equipment,
        steps = SwingJsonCodec.decodeStringList(stepsJson),
        successCriteria = successCriteria,
        completedSessions = completedSessions,
        targetSessions = targetSessions,
        isMastered = isMastered,
        createdAtMillis = createdAtMillis
    )
}
