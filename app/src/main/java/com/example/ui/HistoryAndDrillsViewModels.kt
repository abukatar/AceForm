package com.example.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.SwingAnalysis
import com.example.data.SwingRepository
import com.example.data.TrainingDrill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BulkReanalyzeUiState(
    val isSelectionMode: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val isRunning: Boolean = false,
    val totalCount: Int = 0,
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val currentSessionId: Long? = null,
    val currentSessionLabel: String? = null,
    /** Map of analysisId -> Pair(previousScore, updatedScore) for sessions updated in the latest batch. */
    val scoreDeltas: Map<Long, Pair<Int, Int>> = emptyMap(),
    val completionMessage: String? = null,
    val wasCancelled: Boolean = false
)

class HistoryViewModel(
    private val repository: SwingRepository
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow("All")
    val selectedFilter: StateFlow<String> = _selectedFilter.asStateFlow()

    private val _bulkState = MutableStateFlow(BulkReanalyzeUiState())
    val bulkState: StateFlow<BulkReanalyzeUiState> = _bulkState.asStateFlow()

    private var bulkJob: Job? = null

    val allAnalyses: StateFlow<List<SwingAnalysis>> = repository.observeAllAnalyses()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val filteredAnalyses: StateFlow<List<SwingAnalysis>> = combine(
        allAnalyses,
        _selectedFilter
    ) { list, filter ->
        if (filter == "All") {
            list
        } else {
            list.filter { it.strokeType.contains(filter, ignoreCase = true) }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    fun setFilter(filter: String) {
        _selectedFilter.value = filter
    }

    fun enterBulkSelectionMode() {
        if (_bulkState.value.isRunning) return
        val eligibleIds = filteredAnalyses.value
            .filter { !it.videoPath.isNullOrBlank() }
            .map { it.id }
            .toSet()
        _bulkState.value = _bulkState.value.copy(
            isSelectionMode = true,
            selectedIds = eligibleIds,
            completionMessage = null,
            wasCancelled = false
        )
    }

    fun exitBulkSelectionMode() {
        if (_bulkState.value.isRunning) return
        _bulkState.value = _bulkState.value.copy(
            isSelectionMode = false,
            selectedIds = emptySet()
        )
    }

    fun toggleSessionSelection(analysisId: Long) {
        if (_bulkState.value.isRunning) return
        val current = _bulkState.value.selectedIds
        val updated = if (analysisId in current) current - analysisId else current + analysisId
        _bulkState.value = _bulkState.value.copy(selectedIds = updated)
    }

    fun selectAllVisible() {
        if (_bulkState.value.isRunning) return
        val eligibleIds = filteredAnalyses.value
            .filter { !it.videoPath.isNullOrBlank() }
            .map { it.id }
            .toSet()
        _bulkState.value = _bulkState.value.copy(selectedIds = eligibleIds)
    }

    fun clearSelection() {
        if (_bulkState.value.isRunning) return
        _bulkState.value = _bulkState.value.copy(selectedIds = emptySet())
    }

    fun startBulkReanalyze() {
        if (_bulkState.value.isRunning) return
        val selectedIds = _bulkState.value.selectedIds
        // Always calibrate any pinned Baseline Anchor FIRST so subsequent sessions compare against the updated anchor!
        val targets = allAnalyses.value
            .filter { it.id in selectedIds && !it.videoPath.isNullOrBlank() }
            .sortedByDescending { it.isBaselineAnchor }
        if (targets.isEmpty()) return

        bulkJob?.cancel()
        bulkJob = viewModelScope.launch {
            val deltas = mutableMapOf<Long, Pair<Int, Int>>()
            var succeeded = 0
            var failed = 0

            _bulkState.value = BulkReanalyzeUiState(
                isSelectionMode = false,
                selectedIds = emptySet(),
                isRunning = true,
                totalCount = targets.size,
                completedCount = 0,
                failedCount = 0,
                scoreDeltas = emptyMap()
            )

            try {
                for (session in targets) {
                    val clipSec = (session.videoDurationMs / 1000.0).takeIf { it > 0.0 }
                    val label = if (clipSec != null) {
                        String.format(java.util.Locale.US, "%s (%.1fs)", session.strokeType, clipSec)
                    } else {
                        session.strokeType
                    }
                    _bulkState.value = _bulkState.value.copy(
                        currentSessionId = session.id,
                        currentSessionLabel = label
                    )
                    try {
                        val updated = repository.reanalyzeSavedSwing(session)
                        succeeded += 1
                        deltas[session.id] = session.overallScore to updated.overallScore
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("HistoryViewModel", "Bulk re-analyze failed for session ${session.id}", e)
                        failed += 1
                    }
                    _bulkState.value = _bulkState.value.copy(
                        completedCount = succeeded + failed,
                        failedCount = failed,
                        scoreDeltas = deltas.toMap()
                    )
                }

                val summary = when {
                    failed == 0 -> "Re-evaluated $succeeded of ${targets.size} sessions"
                    succeeded == 0 -> "Could not re-evaluate $failed session${if (failed == 1) "" else "s"}. Check connection and try again."
                    else -> "Re-evaluated $succeeded session${if (succeeded == 1) "" else "s"} • $failed failed"
                }
                _bulkState.value = _bulkState.value.copy(
                    isRunning = false,
                    currentSessionId = null,
                    currentSessionLabel = null,
                    completionMessage = summary,
                    wasCancelled = false
                )
            } catch (e: CancellationException) {
                val summary = if (succeeded > 0) {
                    "Cancelled after updating $succeeded of ${targets.size} sessions"
                } else {
                    "Bulk re-evaluation cancelled"
                }
                _bulkState.value = _bulkState.value.copy(
                    isRunning = false,
                    currentSessionId = null,
                    currentSessionLabel = null,
                    completionMessage = summary,
                    wasCancelled = true
                )
                throw e
            }
        }
    }

    fun cancelBulkReanalyze() {
        bulkJob?.cancel()
    }

    fun dismissBulkBanner() {
        _bulkState.value = _bulkState.value.copy(
            completionMessage = null,
            wasCancelled = false
        )
    }

    fun deleteAnalysis(analysis: SwingAnalysis) {
        viewModelScope.launch {
            repository.deleteAnalysis(analysis)
        }
    }
}

class DrillsViewModel(
    private val repository: SwingRepository
) : ViewModel() {

    private val _statusFilter = MutableStateFlow("Active")
    val statusFilter: StateFlow<String> = _statusFilter.asStateFlow()

    val allDrills: StateFlow<List<TrainingDrill>> = repository.observeAllDrills()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val filteredDrills: StateFlow<List<TrainingDrill>> = combine(
        allDrills,
        _statusFilter
    ) { list, filter ->
        when (filter) {
            "Active" -> list.filter { !it.isMastered }
            "Mastered" -> list.filter { it.isMastered }
            else -> list
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    fun setStatusFilter(filter: String) {
        _statusFilter.value = filter
    }

    fun logDrillSession(drill: TrainingDrill) {
        viewModelScope.launch {
            repository.incrementDrillSession(drill)
        }
    }

    fun toggleMastered(drill: TrainingDrill) {
        viewModelScope.launch {
            repository.toggleDrillMastered(drill)
        }
    }

    fun deleteDrill(drillId: Long) {
        viewModelScope.launch {
            repository.deleteDrill(drillId)
        }
    }
}

data class ReanalyzeUiState(
    val isReanalyzing: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class AnalysisDetailViewModel(
    private val repository: SwingRepository,
    analysisId: Long
) : ViewModel() {

    val analysis: StateFlow<SwingAnalysis?> = repository.observeAnalysisById(analysisId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val drills: StateFlow<List<TrainingDrill>> = repository.observeDrillsForAnalysis(analysisId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private val _phaseFrames = MutableStateFlow<List<Bitmap>>(emptyList())
    val phaseFrames: StateFlow<List<Bitmap>> = _phaseFrames.asStateFlow()

    private val _reanalyzeState = MutableStateFlow(ReanalyzeUiState())
    val reanalyzeState: StateFlow<ReanalyzeUiState> = _reanalyzeState.asStateFlow()

    private var loadedFrameKey: Pair<String, List<Long>>? = null

    fun ensureFramesLoaded(videoPath: String?, phaseTimestampsMs: List<Long>) {
        if (videoPath.isNullOrBlank()) return
        val key = videoPath to phaseTimestampsMs
        if (key == loadedFrameKey) return
        loadedFrameKey = key
        viewModelScope.launch {
            _phaseFrames.value = repository.extractPhaseFrames(videoPath, phaseTimestampsMs)
        }
    }

    fun reanalyzeCurrentSwing(focusAnchorMs: Long? = null) {
        val current = analysis.value ?: return
        if (_reanalyzeState.value.isReanalyzing) return
        viewModelScope.launch {
            _reanalyzeState.value = ReanalyzeUiState(isReanalyzing = true)
            try {
                val updated = repository.reanalyzeSavedSwing(current, focusAnchorMs = focusAnchorMs)
                // Force immediate refresh of phase thumbnails at the newly detected timestamps
                loadedFrameKey = null
                ensureFramesLoaded(updated.videoPath, updated.phaseTimestampsMs)
                _reanalyzeState.value = ReanalyzeUiState(
                    isReanalyzing = false,
                    statusMessage = "Updated phases & score (${updated.overallScore}/100)"
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("AnalysisDetailVM", "Re-analysis failed", e)
                _reanalyzeState.value = ReanalyzeUiState(
                    isReanalyzing = false,
                    errorMessage = e.localizedMessage ?: "Unable to re-analyze this clip. Check connection and try again."
                )
            }
        }
    }

    fun toggleBaselineAnchor() {
        val current = analysis.value ?: return
        if (_reanalyzeState.value.isReanalyzing) return
        viewModelScope.launch {
            val isNowAnchor = repository.toggleBaselineAnchor(current)
            _reanalyzeState.value = ReanalyzeUiState(
                isReanalyzing = false,
                statusMessage = if (isNowAnchor) {
                    "Pinned as ${current.strokeFamily} baseline reference (${current.overallScore}/100)"
                } else {
                    "Removed ${current.strokeFamily} baseline reference"
                }
            )
        }
    }

    fun dismissReanalyzeBanner() {
        _reanalyzeState.value = ReanalyzeUiState()
    }

    fun logDrillSession(drill: TrainingDrill) {
        viewModelScope.launch {
            repository.incrementDrillSession(drill)
        }
    }

    fun deleteAnalysis(analysis: SwingAnalysis, onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteAnalysis(analysis)
            onDeleted()
        }
    }
}
