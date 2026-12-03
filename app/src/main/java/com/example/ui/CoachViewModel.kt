package com.example.ui

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.PreparedSwingVideo
import com.example.data.SwingAnalysis
import com.example.data.SwingRepository
import com.example.data.TrainingDrill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "CoachViewModel"

sealed interface AnalysisUiState {
    data object Idle : AnalysisUiState
    data object PreparingVideo : AnalysisUiState
    data object Analyzing : AnalysisUiState
    data class Success(val analysisId: Long) : AnalysisUiState
    data class Error(val message: String) : AnalysisUiState
}

data class CoachScreenState(
    val selectedStroke: String = "Auto-Detect",
    val handedness: String = "Right-handed",
    val focusNote: String = "",
    val preparedVideo: PreparedSwingVideo? = null,
    val selectedUri: Uri? = null,
    val analysisState: AnalysisUiState = AnalysisUiState.Idle
)

class CoachViewModel(
    private val repository: SwingRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CoachScreenState())
    val uiState: StateFlow<CoachScreenState> = _uiState.asStateFlow()

    val recentAnalyses: StateFlow<List<SwingAnalysis>> = repository.observeAllAnalyses()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val allDrills: StateFlow<List<TrainingDrill>> = repository.observeAllDrills()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    fun selectStroke(stroke: String) {
        _uiState.update { it.copy(selectedStroke = stroke) }
    }

    fun selectHandedness(handedness: String) {
        _uiState.update { it.copy(handedness = handedness) }
    }

    fun updateFocusNote(note: String) {
        _uiState.update { it.copy(focusNote = note.take(140)) }
    }

    private var preparedForStroke: String = "Auto-Detect"
    private var preparedForHandedness: String = "Right-handed"

    fun onVideoSelected(uri: Uri) {
        val current = _uiState.value
        val stroke = current.selectedStroke
        val handedness = current.handedness
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedUri = uri,
                    preparedVideo = null,
                    analysisState = AnalysisUiState.PreparingVideo
                )
            }
            try {
                val prepared = repository.prepareVideo(
                    uri = uri,
                    requestedStroke = stroke,
                    handedness = handedness
                )
                preparedForStroke = stroke
                preparedForHandedness = handedness
                _uiState.update {
                    it.copy(
                        preparedVideo = prepared,
                        analysisState = AnalysisUiState.Idle
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed preparing selected video", e)
                _uiState.update {
                    it.copy(
                        analysisState = AnalysisUiState.Error(
                            e.localizedMessage ?: "Unable to read the selected video file."
                        )
                    )
                }
            }
        }
    }

    fun analyzeSwing() {
        val current = _uiState.value
        val initialPrepared = current.preparedVideo ?: return
        if (current.analysisState is AnalysisUiState.Analyzing) return

        viewModelScope.launch {
            _uiState.update { it.copy(analysisState = AnalysisUiState.Analyzing) }
            try {
                // If user changed stroke type or handedness after picking the clip, refresh the pose-detected swing window
                val prepared = if (
                    !initialPrepared.persistedFilePath.isNullOrBlank() &&
                    (current.selectedStroke != preparedForStroke || current.handedness != preparedForHandedness)
                ) {
                    repository.inspectPersistedVideo(
                        videoPath = initialPrepared.persistedFilePath,
                        requestedStroke = current.selectedStroke,
                        handedness = current.handedness
                    ).also {
                        preparedForStroke = current.selectedStroke
                        preparedForHandedness = current.handedness
                    }
                } else {
                    initialPrepared
                }

                val analysisId = repository.analyzeAndSaveSwing(
                    preparedVideo = prepared,
                    requestedStroke = current.selectedStroke,
                    handedness = current.handedness,
                    focusNote = current.focusNote.trim()
                )
                _uiState.update {
                    it.copy(
                        analysisState = AnalysisUiState.Success(analysisId)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI swing analysis failed", e)
                _uiState.update {
                    it.copy(
                        analysisState = AnalysisUiState.Error(
                            e.localizedMessage ?: "Swing analysis failed. Check connection and try again."
                        )
                    )
                }
            }
        }
    }

    fun consumeSuccessAndReset() {
        _uiState.update {
            it.copy(
                preparedVideo = null,
                selectedUri = null,
                focusNote = "",
                analysisState = AnalysisUiState.Idle
            )
        }
    }

    fun clearSelection() {
        _uiState.update {
            it.copy(
                preparedVideo = null,
                selectedUri = null,
                analysisState = AnalysisUiState.Idle
            )
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(analysisState = AnalysisUiState.Idle) }
    }
}
