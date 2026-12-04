package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.ai.PreparedSwingVideo
import com.example.ai.ReferenceAnchorContext
import com.example.ai.TennisAiCoachService
import com.example.ai.VideoProcessor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

class SwingRepository(
    private val dao: SwingDao,
    private val videoProcessor: VideoProcessor,
    private val aiCoachService: TennisAiCoachService
) {
    constructor(context: Context) : this(
        dao = AceFormDatabase.getInstance(context).swingDao(),
        videoProcessor = VideoProcessor(context.applicationContext),
        aiCoachService = TennisAiCoachService()
    )

    fun observeAllAnalyses(): Flow<List<SwingAnalysis>> =
        dao.observeAllAnalyses().map { list -> list.map { it.toDomain() } }

    fun observeAnalysisById(analysisId: Long): Flow<SwingAnalysis?> =
        dao.observeAnalysisById(analysisId).map { it?.toDomain() }

    fun observeAllDrills(): Flow<List<TrainingDrill>> =
        dao.observeAllDrills().map { list -> list.map { it.toDomain() } }

    fun observeDrillsForAnalysis(analysisId: Long): Flow<List<TrainingDrill>> =
        dao.observeDrillsForAnalysis(analysisId).map { list -> list.map { it.toDomain() } }

    suspend fun getDrillById(drillId: Long): TrainingDrill? =
        if (drillId <= 0L) null else dao.getDrillById(drillId)?.toDomain()

    suspend fun getDrillHandedness(drillId: Long): String? {
        val drill = getDrillById(drillId) ?: return null
        return dao.getAnalysisHandedness(drill.analysisId)
    }

    suspend fun prepareVideo(
        uri: Uri,
        requestedStroke: String = "Auto-Detect",
        handedness: String = "Right-handed"
    ): PreparedSwingVideo =
        videoProcessor.copyAndInspectVideo(
            sourceUri = uri,
            requestedStroke = requestedStroke,
            isRightHanded = !handedness.contains("left", ignoreCase = true)
        )

    suspend fun inspectPersistedVideo(
        videoPath: String,
        requestedStroke: String = "Auto-Detect",
        handedness: String = "Right-handed"
    ): PreparedSwingVideo =
        videoProcessor.inspectPersistedVideo(
            videoPath = videoPath,
            requestedStroke = requestedStroke,
            isRightHanded = !handedness.contains("left", ignoreCase = true)
        )

    suspend fun extractPhaseFrames(
        videoPath: String?,
        phaseTimestampsMs: List<Long> = emptyList()
    ): List<Bitmap> =
        videoProcessor.extractPhaseFrames(videoPath, phaseTimestampsMs)

    /**
     * Pins or unpins a saved session as the Baseline Anchor for its stroke family (e.g., Serve, Forehand).
     * At most one Baseline Anchor is active per stroke family so all comparisons share one fixed visual ruler.
     */
    suspend fun toggleBaselineAnchor(analysis: SwingAnalysis): Boolean {
        val nextAnchored = !analysis.isBaselineAnchor
        val targetFamily = analysis.strokeFamily
        if (nextAnchored) {
            val existingAnchors = dao.getBaselineAnchors()
            existingAnchors
                .filter { it.id != analysis.id && normalizeStrokeFamily(it.strokeType) == targetFamily }
                .forEach { dao.setBaselineAnchorFlag(it.id, false) }
        }
        dao.setBaselineAnchorFlag(analysis.id, nextAnchored)
        return nextAnchored
    }

    /**
     * Finds the active Baseline Anchor matching [strokeHint] (excluding [excludeAnalysisId] so a session
     * is never compared against itself) and renders 4 crisp side-by-side comparison pairs (Baseline vs New Swing).
     */
    private suspend fun resolveReferenceAnchorContext(
        preparedVideo: PreparedSwingVideo,
        strokeHint: String,
        excludeAnalysisId: Long? = null
    ): ReferenceAnchorContext? {
        val detectedServeLike = preparedVideo.detectedPhases.detectedServeLike
        val targetFamily = when {
            strokeHint.equals("Auto-Detect", ignoreCase = true) && detectedServeLike -> "Serve"
            else -> normalizeStrokeFamily(strokeHint)
        }
        val anchors = dao.getBaselineAnchors().map { it.toDomain() }
        val matchingAnchor = anchors.firstOrNull { anchor ->
            anchor.id != excludeAnalysisId &&
                !anchor.videoPath.isNullOrBlank() &&
                File(anchor.videoPath).exists() &&
                (targetFamily == "General" || anchor.strokeFamily == targetFamily)
        } ?: return null

        val comparisonPairs = videoProcessor.buildPhaseComparisonPairs(
            anchorVideoPath = matchingAnchor.videoPath,
            anchorPhaseTimestampsMs = matchingAnchor.phaseTimestampsMs,
            newPhaseFrames = preparedVideo.phasePreviewFrames,
            newPhaseTimestampsMs = preparedVideo.phaseTimestampsMs
        )
        if (comparisonPairs.isEmpty()) return null

        return ReferenceAnchorContext(
            strokeType = matchingAnchor.strokeType,
            overallScore = matchingAnchor.overallScore,
            stanceScore = matchingAnchor.stanceScore,
            unitTurnScore = matchingAnchor.unitTurnScore,
            swingPathScore = matchingAnchor.swingPathScore,
            contactScore = matchingAnchor.contactScore,
            followThroughScore = matchingAnchor.followThroughScore,
            checkpoints = matchingAnchor.checkpoints,
            comparisonPairs = comparisonPairs
        )
    }

    suspend fun analyzeAndSaveSwing(
        preparedVideo: PreparedSwingVideo,
        requestedStroke: String,
        handedness: String,
        focusNote: String
    ): Long {
        val existingDrills = dao.getAllDrillsSnapshot().map { it.toDomain() }
        val activeDrillTitles = existingDrills
            .filter { !it.isMastered }
            .take(12)
            .map { it.title }
        val referenceAnchor = resolveReferenceAnchorContext(
            preparedVideo = preparedVideo,
            strokeHint = requestedStroke,
            excludeAnalysisId = null
        )
        val report = aiCoachService.analyzeSwing(
            preparedVideo = preparedVideo,
            requestedStroke = requestedStroke,
            handedness = handedness,
            focusNote = focusNote,
            existingActiveDrillTitles = activeDrillTitles,
            referenceAnchor = referenceAnchor
        )

        val finalPhaseTimestampsMs = com.example.ai.SwingPhaseDetector.mergeWithAiPhaseTimestamps(
            aiTimestampsSeconds = report.phaseTimestampsSeconds,
            fallback = preparedVideo.detectedPhases,
            durationMs = preparedVideo.durationMs
        )

        val now = System.currentTimeMillis()
        val analysisEntity = SwingAnalysisEntity(
            createdAtMillis = now,
            strokeType = report.detectedStroke.ifBlank { requestedStroke },
            handedness = handedness,
            overallScore = report.overallScore,
            scoreTier = report.scoreTier,
            summary = report.summary,
            stanceScore = report.stanceAndBalance.score,
            stanceNote = report.stanceAndBalance.observation,
            unitTurnScore = report.unitTurnAndCoil.score,
            unitTurnNote = report.unitTurnAndCoil.observation,
            swingPathScore = report.swingPathAndLag.score,
            swingPathNote = report.swingPathAndLag.observation,
            contactScore = report.contactPoint.score,
            contactNote = report.contactPoint.observation,
            followThroughScore = report.followThroughAndRecovery.score,
            followThroughNote = report.followThroughAndRecovery.observation,
            strengthsJson = SwingJsonCodec.encodeStringList(report.strengths),
            improvementsJson = SwingJsonCodec.encodeImprovements(report.improvements),
            videoPath = preparedVideo.persistedFilePath,
            videoDurationMs = preparedVideo.durationMs,
            phaseTimestampsMsJson = SwingJsonCodec.encodeLongList(finalPhaseTimestampsMs),
            isBaselineAnchor = false,
            checkpointsJson = SwingJsonCodec.encodeCheckpoints(report.checkpoints),
            anchorComparisonNote = report.anchorComparisonNote
        )

        val analysisId = dao.insertAnalysis(analysisEntity)
        reconcileAndPersistDrills(
            analysisId = analysisId,
            candidates = report.personalizedDrills,
            existingDrills = existingDrills,
            now = now
        )
        return analysisId
    }

    /**
     * Re-scans a saved swing video using pose-based active-window detection + 12-frame portrait storyboard,
     * re-scores all 5 biomechanics pillars, updates phase timestamps & score in place, and reconciles drills.
     */
    suspend fun reanalyzeSavedSwing(
        analysis: SwingAnalysis,
        focusAnchorMs: Long? = null
    ): SwingAnalysis {
        val videoPath = analysis.videoPath
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("No saved video clip found to re-analyze.")

        val preparedVideo = videoProcessor.inspectPersistedVideo(
            videoPath = videoPath,
            requestedStroke = analysis.strokeType,
            isRightHanded = !analysis.handedness.contains("left", ignoreCase = true),
            focusAnchorMs = focusAnchorMs
        )

        val existingDrills = dao.getAllDrillsSnapshot().map { it.toDomain() }
        val activeDrillTitles = existingDrills
            .filter { !it.isMastered }
            .take(12)
            .map { it.title }

        val referenceAnchor = resolveReferenceAnchorContext(
            preparedVideo = preparedVideo,
            strokeHint = analysis.strokeType,
            excludeAnalysisId = analysis.id
        )

        val report = aiCoachService.analyzeSwing(
            preparedVideo = preparedVideo,
            requestedStroke = analysis.strokeType,
            handedness = analysis.handedness,
            focusNote = "",
            existingActiveDrillTitles = activeDrillTitles,
            referenceAnchor = referenceAnchor
        )

        val finalPhaseTimestampsMs = com.example.ai.SwingPhaseDetector.mergeWithAiPhaseTimestamps(
            aiTimestampsSeconds = report.phaseTimestampsSeconds,
            fallback = preparedVideo.detectedPhases,
            durationMs = preparedVideo.durationMs
        )

        val updatedEntity = SwingAnalysisEntity(
            id = analysis.id,
            createdAtMillis = analysis.createdAtMillis,
            strokeType = report.detectedStroke.ifBlank { analysis.strokeType },
            handedness = analysis.handedness,
            overallScore = report.overallScore,
            scoreTier = report.scoreTier,
            summary = report.summary,
            stanceScore = report.stanceAndBalance.score,
            stanceNote = report.stanceAndBalance.observation,
            unitTurnScore = report.unitTurnAndCoil.score,
            unitTurnNote = report.unitTurnAndCoil.observation,
            swingPathScore = report.swingPathAndLag.score,
            swingPathNote = report.swingPathAndLag.observation,
            contactScore = report.contactPoint.score,
            contactNote = report.contactPoint.observation,
            followThroughScore = report.followThroughAndRecovery.score,
            followThroughNote = report.followThroughAndRecovery.observation,
            strengthsJson = SwingJsonCodec.encodeStringList(report.strengths),
            improvementsJson = SwingJsonCodec.encodeImprovements(report.improvements),
            videoPath = videoPath,
            videoDurationMs = preparedVideo.durationMs,
            phaseTimestampsMsJson = SwingJsonCodec.encodeLongList(finalPhaseTimestampsMs),
            isBaselineAnchor = analysis.isBaselineAnchor,
            checkpointsJson = SwingJsonCodec.encodeCheckpoints(report.checkpoints),
            anchorComparisonNote = report.anchorComparisonNote
        )

        dao.updateAnalysis(updatedEntity)
        reconcileAndPersistDrills(
            analysisId = analysis.id,
            candidates = report.personalizedDrills,
            existingDrills = existingDrills,
            now = System.currentTimeMillis()
        )
        return updatedEntity.toDomain()
    }

    private suspend fun reconcileAndPersistDrills(
        analysisId: Long,
        candidates: List<GeneratedDrill>,
        existingDrills: List<TrainingDrill>,
        now: Long
    ) {
        val reconciliation = com.example.ai.DrillDeduplicator.reconcileWithExistingDrills(
            candidates = candidates,
            existingDrills = existingDrills
        )

        // Reactivate & reset any mastered drill that the latest evaluation says still needs work
        reconciliation.masteredDrillsToReactivate.forEach { (masteredDrill, _) ->
            val targetSets = masteredDrill.effectiveTargetSets()
            dao.updateDrill(
                TrainingDrillEntity(
                    id = masteredDrill.id,
                    analysisId = analysisId,
                    title = masteredDrill.title,
                    focusArea = masteredDrill.focusArea,
                    durationMinutes = masteredDrill.durationMinutes,
                    repsOrSets = masteredDrill.repsOrSets,
                    difficulty = masteredDrill.difficulty,
                    equipment = masteredDrill.equipment,
                    stepsJson = SwingJsonCodec.encodeStringList(masteredDrill.steps),
                    successCriteria = masteredDrill.successCriteria,
                    completedSessions = 0,
                    targetSessions = targetSets,
                    isMastered = false,
                    createdAtMillis = now
                )
            )
        }

        val drillEntities = reconciliation.newDrillsToInsert.map { drill ->
            TrainingDrillEntity(
                analysisId = analysisId,
                title = drill.title,
                focusArea = drill.focusArea,
                durationMinutes = drill.durationMinutes,
                repsOrSets = drill.repsOrSets,
                difficulty = drill.difficulty,
                equipment = drill.equipment,
                stepsJson = SwingJsonCodec.encodeStringList(drill.steps),
                successCriteria = drill.successCriteria,
                completedSessions = 0,
                targetSessions = com.example.ai.DrillSetTargetParser.parsePrescribedSets(drill.repsOrSets),
                isMastered = false,
                createdAtMillis = now
            )
        }
        if (drillEntities.isNotEmpty()) {
            dao.insertDrills(drillEntities)
        }
    }

    suspend fun incrementDrillSessionById(drillId: Long, count: Int = 1) {
        if (drillId <= 0L) return
        val entity = dao.getDrillById(drillId) ?: return
        incrementDrillSession(entity.toDomain(), count = count)
    }

    suspend fun incrementDrillSession(drill: TrainingDrill, count: Int = 1) {
        val target = drill.effectiveTargetSets()
        val delta = count.coerceAtLeast(1)
        val nextCount = (drill.completedSessions + delta).coerceAtMost(target)
        val mastered = nextCount >= target || drill.isMastered
        dao.updateDrill(
            TrainingDrillEntity(
                id = drill.id,
                analysisId = drill.analysisId,
                title = drill.title,
                focusArea = drill.focusArea,
                durationMinutes = drill.durationMinutes,
                repsOrSets = drill.repsOrSets,
                difficulty = drill.difficulty,
                equipment = drill.equipment,
                stepsJson = SwingJsonCodec.encodeStringList(drill.steps),
                successCriteria = drill.successCriteria,
                completedSessions = nextCount,
                targetSessions = target,
                isMastered = mastered,
                createdAtMillis = drill.createdAtMillis
            )
        )
    }

    suspend fun toggleDrillMastered(drill: TrainingDrill) {
        val target = drill.effectiveTargetSets()
        val newMastered = !drill.isMastered
        dao.updateDrill(
            TrainingDrillEntity(
                id = drill.id,
                analysisId = drill.analysisId,
                title = drill.title,
                focusArea = drill.focusArea,
                durationMinutes = drill.durationMinutes,
                repsOrSets = drill.repsOrSets,
                difficulty = drill.difficulty,
                equipment = drill.equipment,
                stepsJson = SwingJsonCodec.encodeStringList(drill.steps),
                successCriteria = drill.successCriteria,
                completedSessions = if (newMastered) target else drill.completedSessions.coerceAtMost((target - 1).coerceAtLeast(0)),
                targetSessions = target,
                isMastered = newMastered,
                createdAtMillis = drill.createdAtMillis
            )
        )
    }

    suspend fun deleteDrill(drillId: Long) {
        dao.deleteDrillById(drillId)
    }

    suspend fun deleteAnalysis(analysis: SwingAnalysis) {
        videoProcessor.deleteLocalVideo(analysis.videoPath)
        dao.deleteDrillsForAnalysis(analysis.id)
        dao.deleteAnalysisById(analysis.id)
    }
}
