package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.SwingAnalysis
import com.example.ui.BulkReanalyzeUiState
import com.example.ui.HistoryViewModel
import com.example.ui.components.GradeProgressionDialog
import com.example.ui.components.GradeTierBadge
import com.example.ui.components.ScoreGaugeRing
import com.example.ui.components.ScoreTrendChart
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val HISTORY_FILTERS = listOf("All", "Forehand", "Backhand", "Serve", "Volley")

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onOpenAnalysisDetail: (Long) -> Unit,
    onGoToCoach: () -> Unit,
    modifier: Modifier = Modifier
) {
    val allAnalyses by viewModel.allAnalyses.collectAsStateWithLifecycle()
    val filteredAnalyses by viewModel.filteredAnalyses.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val bulkState by viewModel.bulkState.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<SwingAnalysis?>(null) }
    var legendHighlight by remember { mutableStateOf<Pair<Int?, String>?>(null) }

    BackHandler(enabled = bulkState.isSelectionMode && !bulkState.isRunning) {
        viewModel.exitBulkSelectionMode()
    }

    legendHighlight?.let { (score, label) ->
        GradeProgressionDialog(
            onDismiss = { legendHighlight = null },
            highlightScore = score,
            highlightLabel = label
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete Swing Session?") },
            text = { Text("This removes the ${target.strokeType} analysis and its linked drills.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteAnalysis(target)
                        pendingDelete = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        if (allAnalyses.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 520.dp)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_empty_swing),
                    contentDescription = stringResource(R.string.cd_empty_swing),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(22.dp))
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = stringResource(R.string.history_empty_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.history_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onGoToCoach,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(50.dp)
                        .testTag("empty_history_coach_button")
                ) {
                    Icon(imageVector = Icons.Filled.SportsTennis, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Analyze Your First Swing")
                }
            }
        } else {
            val hasReanalyzableSessions = remember(allAnalyses) {
                allAnalyses.any { !it.videoPath.isNullOrBlank() }
            }
            val eligibleVisibleCount = remember(filteredAnalyses) {
                filteredAnalyses.count { !it.videoPath.isNullOrBlank() }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    val bestScore = allAnalyses.maxOf { it.overallScore }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Swing Sessions",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (bulkState.isSelectionMode) {
                                TextButton(
                                    onClick = { viewModel.exitBulkSelectionMode() },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("history_bulk_cancel_select_button")
                                ) {
                                    Text("Cancel")
                                }
                            } else {
                                if (hasReanalyzableSessions && !bulkState.isRunning) {
                                    Surface(
                                        onClick = { viewModel.enterBulkSelectionMode() },
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("history_bulk_reevaluate_button")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Refresh,
                                                contentDescription = stringResource(R.string.cd_bulk_reevaluate),
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.action_bulk_reevaluate),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    onClick = { legendHighlight = bestScore to "Best" },
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("history_grade_legend_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Info,
                                            contentDescription = stringResource(R.string.cd_open_grade_legend),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.action_grade_legend),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Live Bulk Progress Card
                if (bulkState.isRunning) {
                    item(key = "bulk_progress_banner") {
                        BulkProgressCard(
                            state = bulkState,
                            onCancel = { viewModel.cancelBulkReanalyze() }
                        )
                    }
                } else if (!bulkState.completionMessage.isNullOrBlank()) {
                    item(key = "bulk_completion_banner") {
                        BulkCompletionBanner(
                            message = bulkState.completionMessage!!,
                            hasErrors = bulkState.failedCount > 0 && !bulkState.wasCancelled,
                            onDismiss = { viewModel.dismissBulkBanner() }
                        )
                    }
                }

                // Bulk Selection Controls Card
                if (bulkState.isSelectionMode) {
                    val allVisibleSelected = eligibleVisibleCount > 0 && filteredAnalyses
                        .filter { !it.videoPath.isNullOrBlank() }
                        .all { it.id in bulkState.selectedIds }
                    val pinnedAnchors = allAnalyses.filter { it.isBaselineAnchor }
                    val anchorHint = if (pinnedAnchors.isNotEmpty()) {
                        val anchorSummary = pinnedAnchors.joinToString(", ") { "${it.strokeFamily} (${it.overallScore})" }
                        "Calibrating visually against pinned baseline: $anchorSummary"
                    } else {
                        "Tip: Open any session and tap 'Set as Baseline' first for relative scoring"
                    }
                    item(key = "bulk_selection_controls") {
                        BulkSelectionControlsCard(
                            selectedCount = bulkState.selectedIds.size,
                            allVisibleSelected = allVisibleSelected,
                            subtitleText = anchorHint,
                            onSelectAll = { viewModel.selectAllVisible() },
                            onClear = { viewModel.clearSelection() },
                            onStart = { viewModel.startBulkReanalyze() }
                        )
                    }
                }

                // Summary Stats Row
                item {
                    val bestScore = allAnalyses.maxOf { it.overallScore }
                    val avgScore = allAnalyses.map { it.overallScore }.average().toInt()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatMetricCard("Sessions", "${allAnalyses.size}", Modifier.weight(1f))
                        StatMetricCard("Best Score", "$bestScore", Modifier.weight(1f))
                        StatMetricCard("Average", "$avgScore", Modifier.weight(1f))
                    }
                }

                // Progression Trend Chart (if 2+ analyses)
                if (allAnalyses.size >= 2) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Form Score Progression",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                ScoreTrendChart(analyses = allAnalyses)
                            }
                        }
                    }
                }

                // Stroke Filter Chips
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HISTORY_FILTERS.forEach { filter ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { viewModel.setFilter(filter) },
                                label = { Text(filter) },
                                modifier = Modifier.testTag("history_filter_${filter.lowercase()}")
                            )
                        }
                    }
                }

                if (filteredAnalyses.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No $selectedFilter sessions recorded yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else {
                    items(filteredAnalyses, key = { it.id }) { item ->
                        val hasSavedVideo = !item.videoPath.isNullOrBlank()
                        val isSelected = item.id in bulkState.selectedIds
                        val isBeingReanalyzed = bulkState.isRunning && bulkState.currentSessionId == item.id
                        val scoreDelta = bulkState.scoreDeltas[item.id]

                        SessionHistoryCard(
                            analysis = item,
                            isSelectionMode = bulkState.isSelectionMode,
                            isSelected = isSelected,
                            canReanalyze = hasSavedVideo,
                            isBeingReanalyzed = isBeingReanalyzed,
                            isBulkRunning = bulkState.isRunning,
                            scoreDelta = scoreDelta,
                            onClick = {
                                if (bulkState.isSelectionMode) {
                                    if (hasSavedVideo) {
                                        viewModel.toggleSessionSelection(item.id)
                                    }
                                } else {
                                    onOpenAnalysisDetail(item.id)
                                }
                            },
                            onToggleSelect = {
                                if (hasSavedVideo) {
                                    viewModel.toggleSessionSelection(item.id)
                                }
                            },
                            onDelete = { pendingDelete = item }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BulkSelectionControlsCard(
    selectedCount: Int,
    allVisibleSelected: Boolean,
    subtitleText: String,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onStart: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bulk_selection_controls_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$selectedCount session${if (selectedCount == 1) "" else "s"} selected",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!allVisibleSelected) {
                        TextButton(
                            onClick = onSelectAll,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("history_bulk_select_all_button")
                        ) {
                            Text(stringResource(R.string.action_select_all))
                        }
                    }
                    if (selectedCount > 0) {
                        TextButton(
                            onClick = onClear,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("history_bulk_clear_button")
                        ) {
                            Text(stringResource(R.string.action_clear_selection))
                        }
                    }
                }
            }

            Button(
                onClick = onStart,
                enabled = selectedCount > 0,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("history_bulk_start_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (selectedCount > 0) {
                        "Re-evaluate $selectedCount Session${if (selectedCount == 1) "" else "s"}"
                    } else {
                        "Select sessions to re-evaluate"
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun BulkProgressCard(
    state: BulkReanalyzeUiState,
    onCancel: () -> Unit
) {
    val activeStep = (state.completedCount + 1).coerceAtMost(state.totalCount.coerceAtLeast(1))
    val fraction = if (state.totalCount > 0) {
        state.completedCount.toFloat() / state.totalCount.toFloat()
    } else {
        0f
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bulk_progress_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Re-evaluating $activeStep of ${state.totalCount}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        state.currentSessionLabel?.let { label ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("history_bulk_stop_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_stop_bulk),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            LinearProgressIndicator(
                progress = { fraction.coerceIn(0.05f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
            )
        }
    }
}

@Composable
private fun BulkCompletionBanner(
    message: String,
    hasErrors: Boolean,
    onDismiss: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (hasErrors) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bulk_completion_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (hasErrors) Icons.Outlined.Info else Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = if (hasErrors) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (hasErrors) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("history_bulk_dismiss_banner")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.cd_dismiss_banner),
                    tint = if (hasErrors) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                )
            }
        }
    }
}

@Composable
private fun StatMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionHistoryCard(
    analysis: SwingAnalysis,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    canReanalyze: Boolean,
    isBeingReanalyzed: Boolean,
    isBulkRunning: Boolean,
    scoreDelta: Pair<Int, Int>?,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val dateStr = remember(analysis.createdAtMillis) {
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
            .format(Date(analysis.createdAtMillis))
    }
    val topFix = analysis.improvements.firstOrNull()?.coachingCue
        ?: analysis.summary

    val cardBorder = when {
        isBeingReanalyzed -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        isSelectionMode && isSelected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.8f))
        else -> null
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = cardBorder,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isSelectionMode || canReanalyze, onClick = onClick)
            .testTag("session_card_${analysis.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    enabled = canReanalyze,
                    onCheckedChange = { onToggleSelect() },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("select_session_${analysis.id}")
                )
            }

            ScoreGaugeRing(
                score = analysis.overallScore,
                size = 64.dp,
                strokeWidth = 6.dp,
                label = null
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = analysis.strokeType,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    GradeTierBadge(
                        tier = analysis.gradeTier,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .testTag("session_grade_badge_${analysis.id}")
                    )
                    if (analysis.isBaselineAnchor) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .testTag("session_baseline_badge_${analysis.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Bookmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = stringResource(R.string.badge_baseline),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    if (isBeingReanalyzed) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(11.dp),
                                    strokeWidth = 1.8.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = stringResource(R.string.label_reevaluating_session),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    } else if (scoreDelta != null) {
                        val (oldScore, newScore) = scoreDelta
                        val diff = newScore - oldScore
                        val deltaText = when {
                            diff > 0 -> "$oldScore → $newScore (+$diff)"
                            diff < 0 -> "$oldScore → $newScore ($diff)"
                            else -> "$oldScore → $newScore"
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = when {
                                diff > 0 -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                diff < 0 -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f)
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .testTag("session_score_delta_${analysis.id}")
                        ) {
                            Text(
                                text = deltaText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    diff > 0 -> MaterialTheme.colorScheme.onPrimaryContainer
                                    diff < 0 -> MaterialTheme.colorScheme.onTertiaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    } else if (isSelectionMode && !canReanalyze) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = stringResource(R.string.label_no_saved_clip),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Text(
                    text = "$dateStr • ${analysis.handedness}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = "Cue: $topFix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isSelectionMode && !isBulkRunning) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_session_${analysis.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
