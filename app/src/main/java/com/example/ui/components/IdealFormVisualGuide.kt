package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.ImprovementSuggestion
import com.example.data.TrainingDrill
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class IdealFormTopic {
    SERVE_TROPHY,
    SERVE_FOLLOW_THROUGH,
    UNIT_TURN,
    SWING_LAG,
    CONTACT_POINT,
    STANCE_BALANCE
}

data class IdealFormSpec(
    val topic: IdealFormTopic,
    val title: String,
    @DrawableRes val imageRes: Int,
    val phaseLabels: List<String>,
    val checkpoints: List<String>,
    val nuance: DrillMotionNuance = DrillMotionNuance.NONE
)

fun resolveIdealFormSpec(
    strokeType: String,
    suggestion: ImprovementSuggestion
): IdealFormSpec {
    val primary = "${suggestion.title} ${suggestion.targetMetric}"
    val secondary = "${strokeType} ${suggestion.issue} ${suggestion.coachingCue}"
    return specForTopic(resolveTopicForText(primary = primary, fallback = secondary, strokeHint = strokeType))
}

fun resolveIdealFormSpecForDrill(drill: TrainingDrill): IdealFormSpec {
    val primary = "${drill.title} ${drill.focusArea}"
    val secondary = "${drill.steps.joinToString(" ")} ${drill.successCriteria}"
    val topic = resolveTopicForText(primary = primary, fallback = secondary, strokeHint = drill.title)
    val nuance = resolveDrillMotionNuance(topic = topic, drill = drill)
    return applyNuanceToSpec(specForTopic(topic), nuance)
}

private fun resolveTopicForText(
    primary: String,
    fallback: String,
    strokeHint: String = ""
): IdealFormTopic {
    val primaryLower = primary.lowercase()
    val combined = "$primaryLower ${fallback.lowercase()}"
    val isServe = strokeHint.contains("serve", ignoreCase = true) ||
        combined.contains("trophy") ||
        combined.contains("toss") ||
        combined.contains("serve")

    matchSpecificTopic(primaryLower, isServe)?.let { return it }
    matchSpecificTopic(combined, isServe)?.let { return it }

    return if (isServe) IdealFormTopic.SERVE_TROPHY else IdealFormTopic.SWING_LAG
}

private fun matchSpecificTopic(text: String, isServe: Boolean): IdealFormTopic? {
    val isServeTrophyCue = text.contains("trophy") ||
        text.contains("leg drive") ||
        text.contains("step-in") ||
        text.contains("step in") ||
        text.contains("back-scratch") ||
        text.contains("back scratch") ||
        text.contains("scratch") ||
        text.contains("toss")

    val isServeFollowThroughCue = text.contains("follow") ||
        text.contains("release") ||
        text.contains("fluid") ||
        text.contains("deceler") ||
        text.contains("finish") ||
        text.contains("across") ||
        text.contains("recovery") ||
        text.contains("pronat") ||
        text.contains("mirror") ||
        text.contains("shadow")

    return when {
        isServe && isServeFollowThroughCue && !isServeTrophyCue -> IdealFormTopic.SERVE_FOLLOW_THROUGH

        isServe && (isServeTrophyCue ||
            text.contains("drop") ||
            text.contains("lag") ||
            text.contains("swing path") ||
            text.contains("elbow") ||
            text.contains("launch") ||
            text.contains("explode") ||
            text.contains("accelerate")) -> IdealFormTopic.SERVE_TROPHY

        text.contains("unit turn") ||
            text.contains("coil") ||
            text.contains("torso") ||
            text.contains("rotate chest") ||
            text.contains("turn shoulders") -> IdealFormTopic.UNIT_TURN

        text.contains("lag") ||
            text.contains("swing path") ||
            text.contains("slot") ||
            text.contains("wrist") ||
            text.contains("drop") -> IdealFormTopic.SWING_LAG

        text.contains("contact") ||
            text.contains("impact") ||
            text.contains("in front") ||
            text.contains("extension") ||
            text.contains("pronation") -> IdealFormTopic.CONTACT_POINT

        text.contains("stance") ||
            text.contains("balance") ||
            text.contains("split-step") ||
            text.contains("split step") ||
            text.contains("knee") ||
            text.contains("base") ||
            text.contains("foot") ||
            text.contains("follow") ||
            text.contains("recovery") -> IdealFormTopic.STANCE_BALANCE

        text.contains("turn") || text.contains("chest") || text.contains("shoulder") -> IdealFormTopic.UNIT_TURN
        else -> null
    }
}

fun specForTopic(topic: IdealFormTopic): IdealFormSpec {
    return when (topic) {
        IdealFormTopic.SERVE_TROPHY -> IdealFormSpec(
            topic = topic,
            title = "Ideal Serve Trophy & Racket Drop",
            imageRes = R.drawable.img_ideal_serve_trophy,
            phaseLabels = listOf("Toss", "Trophy", "Drop", "Launch"),
            checkpoints = listOf(
                "Non-hitting arm reaches straight up toward the ball toss",
                "Knees bend into a coiled load while elbow lifts to ~90°",
                "Racket tip drops vertically behind your back before firing upward"
            )
        )

        IdealFormTopic.SERVE_FOLLOW_THROUGH -> IdealFormSpec(
            topic = topic,
            title = "Ideal Serve Pronation & Follow-Through",
            imageRes = R.drawable.img_ideal_serve_follow_through,
            phaseLabels = listOf("Trophy", "Pronate", "Release", "Recover"),
            checkpoints = listOf(
                "Load both knees into a coiled Trophy pose before dropping the racket down your spine",
                "Drive upward into overhead pronation while twisting your torso open toward the net",
                "Let the racket sweep across your opposite hip as your back leg kicks back and recovers"
            )
        )

        IdealFormTopic.UNIT_TURN -> IdealFormSpec(
            topic = topic,
            title = "Ideal Unit Turn & Torso Coil",
            imageRes = R.drawable.img_ideal_unit_turn,
            phaseLabels = listOf("Ready", "Turn", "90° Coil", "Uncoil"),
            checkpoints = listOf(
                "Rotate shoulders ~90° sideways so your chest faces the side fence",
                "Load weight onto the back leg while hips stay coiled behind shoulders",
                "Keep the non-hitting hand across to track the ball cleanly"
            )
        )

        IdealFormTopic.SWING_LAG -> IdealFormSpec(
            topic = topic,
            title = "Ideal Racket Lag & Low-to-High Path",
            imageRes = R.drawable.img_ideal_swing_lag,
            phaseLabels = listOf("Prepare", "Drop", "Lag", "Whip Up"),
            checkpoints = listOf(
                "Let the racket head drop softly below ball height behind your hip",
                "Lead forward with your hand & elbow while the racket head lags behind",
                "Sweep upward at ~25°–35° to brush spin and clear the net safely"
            )
        )

        IdealFormTopic.CONTACT_POINT -> IdealFormSpec(
            topic = topic,
            title = "Ideal Out-in-Front Contact Zone",
            imageRes = R.drawable.img_ideal_contact_point,
            phaseLabels = listOf("Load", "Drive", "Contact", "Extend"),
            checkpoints = listOf(
                "Strike the ball well out in front of your lead hip/shoulder",
                "Extend through impact with a stable, relaxed wrist and square strings",
                "Keep your head still and eyes locked on the contact zone after impact"
            )
        )

        IdealFormTopic.STANCE_BALANCE -> IdealFormSpec(
            topic = topic,
            title = "Ideal Athletic Base & High Finish",
            imageRes = R.drawable.img_ideal_stance_finish,
            phaseLabels = listOf("Split", "Base", "Transfer", "Finish"),
            checkpoints = listOf(
                "Keep feet wider than shoulder-width with soft, athletic knee bend",
                "Keep your spine upright along your center of gravity—avoid leaning back",
                "Finish relaxed high over the opposite shoulder with quick split recovery"
            )
        )
    }
}

@Composable
fun IdealFormVisualGuide(
    strokeType: String,
    suggestion: ImprovementSuggestion,
    modifier: Modifier = Modifier
) {
    val spec = remember(strokeType, suggestion) {
        resolveIdealFormSpec(strokeType, suggestion)
    }
    IdealFormVisualGuideCard(
        spec = spec,
        initialTab = 0,
        modifier = modifier
    )
}

@Composable
fun IdealMotionMiniCanvas(
    topic: IdealFormTopic,
    nuance: DrillMotionNuance = DrillMotionNuance.NONE,
    modifier: Modifier = Modifier
) {
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(topic, nuance) {
        var lastNanos = 0L
        val cycleSeconds = 3.2f
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = (frameNanos - lastNanos) / 1_000_000_000f
                    progress = (progress + dt / cycleSeconds) % 1f
                }
                lastNanos = frameNanos
            }
        }
    }

    val accentLime = MaterialTheme.colorScheme.primary
    val courtDarkTop = Color(0xFF0E261B)
    val courtDarkBottom = Color(0xFF07130E)

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(courtDarkBottom)
    ) {
        drawRect(brush = Brush.verticalGradient(listOf(courtDarkTop, courtDarkBottom)))
        drawCourtLines()
        drawNuanceAthleticKinematics(
            nuance = nuance,
            fallbackTopic = topic,
            t = progress,
            accentLime = accentLime
        )
    }
}

@Composable
fun IdealMotionKeyframeThumbnail(
    spec: IdealFormSpec,
    modifier: Modifier = Modifier
) {
    val accentLime = MaterialTheme.colorScheme.primary
    val courtDarkTop = Color(0xFF0E261B)
    val courtDarkBottom = Color(0xFF07130E)

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(courtDarkBottom)
    ) {
        drawRect(brush = Brush.verticalGradient(listOf(courtDarkTop, courtDarkBottom)))
        drawCourtLines()
        drawNuanceAthleticKinematics(
            nuance = spec.nuance,
            fallbackTopic = spec.topic,
            t = spec.nuance.thumbnailProgress,
            accentLime = accentLime
        )
    }
}

@Composable
fun IdealFormVisualGuideCard(
    spec: IdealFormSpec,
    initialTab: Int = 0,
    customCheckpoints: List<String> = emptyList(),
    modifier: Modifier = Modifier
) {
    var selectedTab by remember(spec.topic, initialTab) { mutableIntStateOf(initialTab) } // 0 = Picture, 1 = Motion Clip
    var showZoomDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(14.dp)
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = spec.title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        // Toggle between Reference Picture and Looping Motion Demo
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            GuideModePill(
                label = "Ideal Picture",
                icon = Icons.Filled.Image,
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                modifier = Modifier
                    .weight(1f)
                    .testTag("ideal_picture_tab")
            )
            GuideModePill(
                label = "Motion Clip",
                icon = Icons.Filled.SlowMotionVideo,
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                modifier = Modifier
                    .weight(1f)
                    .testTag("ideal_motion_tab")
            )
        }

        Crossfade(targetState = selectedTab, label = "ideal_form_mode") { tab ->
            if (tab == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showZoomDialog = true }
                        .testTag("ideal_form_picture_box")
                ) {
                    Image(
                        painter = painterResource(id = spec.imageRes),
                        contentDescription = "${spec.title} reference illustration",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.65f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ZoomOutMap,
                                contentDescription = "Expand image",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Tap to enlarge",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }
            } else {
                IdealMotionLoopPlayer(
                    spec = spec,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Visual checkpoints (uses drill-specific steps when provided so each drill shows its own cues)
        val displayedCheckpoints = remember(spec.checkpoints, customCheckpoints) {
            customCheckpoints.filter { it.isNotBlank() }.ifEmpty { spec.checkpoints }
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            displayedCheckpoints.forEach { checkpoint ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(15.dp)
                    )
                    Text(
                        text = checkpoint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }

    if (showZoomDialog) {
        Dialog(
            onDismissRequest = { showZoomDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(id = spec.imageRes),
                        contentDescription = spec.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(4f / 3f)
                            .clip(RoundedCornerShape(16.dp))
                    )
                    Text(
                        text = spec.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = { showZoomDialog = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 24.dp)
                        .minimumInteractiveComponentSize()
                        .background(Color.White.copy(alpha = 0.14f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close enlarged form image",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideModePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = modifier.minimumInteractiveComponentSize()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
fun IdealMotionLoopPlayer(
    spec: IdealFormSpec,
    modifier: Modifier = Modifier
) {
    var isPlaying by remember { mutableStateOf(true) }
    var slowMo by remember { mutableStateOf(true) }
    var progress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying, slowMo, spec.topic) {
        if (!isPlaying) return@LaunchedEffect
        var lastNanos = 0L
        val cycleSeconds = if (slowMo) 4.4f else 2.2f
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = (frameNanos - lastNanos) / 1_000_000_000f
                    progress = (progress + dt / cycleSeconds) % 1f
                }
                lastNanos = frameNanos
            }
        }
    }

    val phaseIndex = (progress * spec.phaseLabels.size).toInt().coerceIn(0, spec.phaseLabels.lastIndex)
    val currentPhaseLabel = spec.phaseLabels[phaseIndex]
    val accentLime = MaterialTheme.colorScheme.primary
    val courtDarkTop = Color(0xFF0E261B)
    val courtDarkBottom = Color(0xFF07130E)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(courtDarkBottom),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.verticalGradient(listOf(courtDarkTop, courtDarkBottom))
                )
                drawCourtLines()
                drawNuanceAthleticKinematics(
                    nuance = spec.nuance,
                    fallbackTopic = spec.topic,
                    t = progress,
                    accentLime = accentLime
                )
            }

            // Live phase label badge top-left
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Text(
                    text = "${phaseIndex + 1}/${spec.phaseLabels.size} • $currentPhaseLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentLime,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            // Speed toggle top-right
            Surface(
                onClick = { slowMo = !slowMo },
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .minimumInteractiveComponentSize()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Speed,
                        contentDescription = "Toggle ideal motion speed",
                        tint = accentLime,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (slowMo) "0.5x" else "1.0x",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }

            // Bottom transport + scrubber bar
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { isPlaying = !isPlaying },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause ideal motion" else "Play ideal motion",
                        tint = Color.White
                    )
                }
                Slider(
                    value = progress,
                    onValueChange = { value ->
                        isPlaying = false
                        progress = value.coerceIn(0f, 0.999f)
                    },
                    valueRange = 0f..0.999f,
                    colors = SliderDefaults.colors(
                        thumbColor = accentLime,
                        activeTrackColor = accentLime,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "→ NET",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentLime.copy(alpha = 0.85f),
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }

        // Interactive 4-phase step buttons so user can inspect any keyframe clearly
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0A1B13))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            spec.phaseLabels.forEachIndexed { idx, label ->
                val isCurrent = idx == phaseIndex
                Surface(
                    onClick = {
                        isPlaying = false
                        progress = ((idx + 0.55f) / spec.phaseLabels.size.toFloat()).coerceIn(0f, 0.98f)
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isCurrent) accentLime.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                    modifier = Modifier
                        .weight(1f)
                        .border(
                            width = if (isCurrent) 1.dp else 0.dp,
                            color = if (isCurrent) accentLime else Color.Transparent,
                            shape = RoundedCornerShape(8.dp)
                        )
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isCurrent) accentLime else Color.White.copy(alpha = 0.72f),
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

internal fun DrawScope.drawCourtLines() {
    val baselineY = size.height * 0.78f
    drawLine(
        color = Color.White.copy(alpha = 0.20f),
        start = Offset(0f, baselineY),
        end = Offset(size.width, baselineY),
        strokeWidth = 2.dp.toPx()
    )
    drawLine(
        color = Color.White.copy(alpha = 0.08f),
        start = Offset(size.width * 0.14f, baselineY),
        end = Offset(size.width * 0.03f, size.height),
        strokeWidth = 1.5.dp.toPx()
    )
    drawLine(
        color = Color.White.copy(alpha = 0.08f),
        start = Offset(size.width * 0.86f, baselineY),
        end = Offset(size.width * 0.97f, size.height),
        strokeWidth = 1.5.dp.toPx()
    )
}

/**
 * Forward-kinematics renderer using fixed anatomical bone lengths + joint angles.
 * Angles are in degrees clockwise from straight UP (0 = Up, +90 = Right/Net, 180 = Down, -90 = Left/Back).
 */
internal fun DrawScope.drawIdealAthleticKinematics(
    topic: IdealFormTopic,
    t: Float,
    accentLime: Color,
    showBall: Boolean = true
) {
    val w = size.width
    val h = size.height
    val cx = w * 0.46f
    val floorY = h * 0.80f

    val bodyLight = Color(0xFFF0F7F1)
    val backLimbMuted = Color(0xFFB7CDC0)
    val torsoFill = Color(0xFF1D4F38)
    val ballYellow = Color(0xFFE6FF2B)
    val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f)

    // Fixed anatomical proportions so limbs never stretch or distort
    val shinLen = h * 0.138f
    val thighLen = h * 0.138f
    val torsoLen = h * 0.195f
    val headR = h * 0.036f
    val upperArmLen = h * 0.112f
    val forearmLen = h * 0.104f
    val racketLen = h * 0.165f
    val limbWidth = 6.5.dp.toPx()
    val backLimbWidth = 5.5.dp.toPx()

    // Draw racket motion ribbon trail by sampling recent frames without wrapping across the 0/1 cycle reset
    fun drawRacketTrail(tipAt: (Float) -> Offset) {
        val trailSteps = 10
        val span = 0.18f
        val path = Path()
        var started = false
        for (i in 0..trailSteps) {
            val rawT = t - span * (1f - i.toFloat() / trailSteps)
            if (rawT < 0f) continue
            val pt = tipAt(rawT)
            if (!started) {
                path.moveTo(pt.x, pt.y)
                started = true
            } else {
                path.lineTo(pt.x, pt.y)
            }
        }
        if (started) {
            drawPath(
                path = path,
                color = accentLime.copy(alpha = 0.48f),
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }

    when (topic) {
        IdealFormTopic.SERVE_TROPHY -> {
            // Side profile serving toward RIGHT (+X), scaled cleanly so full overhead racket fits in frame
            val sScale = 0.82f
            val sShin = shinLen * sScale
            val sThigh = thighLen * sScale
            val sTorso = torsoLen * sScale
            val sHeadR = headR * 0.88f
            val sUpper = upperArmLen * sScale
            val sFore = forearmLen * sScale
            val sRacket = racketLen * 0.84f

            fun solveServeTip(p: Float): Offset {
                val poseP = serveAngles(p, cx, w, h, floorY, sShin, sThigh, sTorso)
                val projP = projectTorsoJoints(poseP.hip, poseP.shoulder, h * 0.036f, poseP.chestAngleDeg)
                val elbow = polar(projP.rightShoulder, sUpper, poseP.hitUpperDeg)
                val hand = polar(elbow, sFore * poseP.forearmScale, poseP.hitForeDeg)
                return polar(hand, sRacket * poseP.racketScale, poseP.racketDeg)
            }

            fun solveServeSweetSpot(p: Float): Offset {
                val poseP = serveAngles(p, cx, w, h, floorY, sShin, sThigh, sTorso)
                val projP = projectTorsoJoints(poseP.hip, poseP.shoulder, h * 0.036f, poseP.chestAngleDeg)
                val elbow = polar(projP.rightShoulder, sUpper, poseP.hitUpperDeg)
                val hand = polar(elbow, sFore * poseP.forearmScale, poseP.hitForeDeg)
                return polar(hand, sRacket * poseP.racketScale * 0.76f, poseP.racketDeg)
            }

            val pose = serveAngles(t, cx, w, h, floorY, sShin, sThigh, sTorso)
            val hip = pose.hip
            val shoulder = pose.shoulder
            val neck = polar(shoulder, h * 0.016f, pose.torsoDeg)
            val head = polar(neck, sHeadR * 1.15f, pose.torsoDeg * 0.4f)
            val proj = projectTorsoJoints(hip, shoulder, h * 0.036f, pose.chestAngleDeg)

            // Right-handed stance facing RIGHT (+X):
            // Left leg (opposite of racket) is the FRONT/LEAD leg (+X);
            // Right leg (same side as racket) is the BACK/TRAILING leg (-X).
            val load = pose.kneeLoad
            val frontLeftFoot = Offset(cx + w * 0.068f, floorY)
            val backRightFoot = Offset(cx - w * 0.062f, floorY - pose.heelLift)
            val kneeOffsetForward = w * (0.015f + 0.042f * load)
            val frontLeftKnee = Offset((frontLeftFoot.x + proj.leftHip.x) * 0.5f + kneeOffsetForward, (frontLeftFoot.y + proj.leftHip.y) * 0.5f)
            val backRightKnee = Offset((backRightFoot.x + proj.rightHip.x) * 0.5f + kneeOffsetForward, (backRightFoot.y + proj.rightHip.y) * 0.5f)

            // Tossing arm (left arm) anchored to 3D-projected leftShoulder
            val tossElbow = polar(proj.leftShoulder, sUpper, pose.tossUpperDeg)
            val tossHand = polar(tossElbow, sFore, pose.tossForeDeg)

            // Hitting arm (right arm) + racket anchored to 3D-projected rightShoulder with compact 3D whip foreshortening
            val hitElbow = polar(proj.rightShoulder, sUpper, pose.hitUpperDeg)
            val hitHand = polar(hitElbow, sFore * pose.forearmScale, pose.hitForeDeg)

            drawRacketTrail(::solveServeTip)

            // Far/left side first (depth ordering): lead left leg (+X) + left tossing arm
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, proj.leftHip, backLimbMuted, backLimbWidth)
            drawLimb(proj.leftShoulder, tossElbow, backLimbMuted, backLimbWidth)
            drawLimb(tossElbow, tossHand, backLimbMuted, backLimbWidth)

            // 3D-projected twisting torso: coiled sideways (broad chest to camera) -> twists open toward net (+X) on Whip!
            drawTwistingAthleticTorso(
                hip = hip,
                shoulder = shoulder,
                baseHalfWidth = h * 0.036f,
                chestAngleDeg = pose.chestAngleDeg,
                fillColor = torsoFill,
                outlineColor = bodyLight,
                accentColor = accentLime
            )
            if (t >= 0.62f) {
                val uncoilP = smoothstep(((t - 0.62f) / 0.38f).coerceIn(0f, 1f))
                val twistAlpha = 0.36f + 0.48f * sin(uncoilP * PI).toFloat()
                drawArc(
                    color = accentLime.copy(alpha = twistAlpha),
                    startAngle = 10f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(hip.x - w * 0.095f, (hip.y + shoulder.y) * 0.5f - h * 0.032f),
                    size = Size(w * 0.19f, h * 0.070f),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashedEffect)
                )
            }
            drawLimb(backRightFoot, backRightKnee, bodyLight, limbWidth)
            drawLimb(backRightKnee, proj.rightHip, bodyLight, limbWidth)

            // Head stays eyes-up toward net (+X) while shoulders coil & uncoil underneath
            drawAthleteHead(head, sHeadR, facingRight = true, bodyLight, accentLime)

            // Near/right hitting arm & racket in bright neon lime
            drawLimb(proj.rightShoulder, hitElbow, accentLime, limbWidth)
            drawLimb(hitElbow, hitHand, accentLime, limbWidth)
            drawDetailedRacket(hitHand, pose.racketDeg, sRacket * pose.racketScale, accentLime, Color(0xFFDCFCE7))

            if (showBall) {
                // Anchor ball peak to the exact overhead racket string sweet spot at launch (never near the head!)
                val contactSweetSpot = solveServeSweetSpot(0.94f)
                val ballPos = when {
                    t < 0.25f -> Offset(
                        lerp(tossHand.x, contactSweetSpot.x, smoothstep(t / 0.25f)),
                        lerp(tossHand.y - h * 0.02f, contactSweetSpot.y + h * 0.04f, smoothstep(t / 0.25f))
                    )
                    t < 0.90f -> Offset(
                        contactSweetSpot.x,
                        contactSweetSpot.y + sin(((t - 0.25f) / 0.65f) * PI).toFloat() * (-h * 0.03f)
                    )
                    else -> {
                        val strikeP = (t - 0.90f) / 0.10f
                        Offset(contactSweetSpot.x + w * 0.24f * strikeP, contactSweetSpot.y + h * 0.05f * strikeP)
                    }
                }
                drawCircle(color = ballYellow, radius = 5.5.dp.toPx(), center = ballPos)
            }
        }

        IdealFormTopic.SERVE_FOLLOW_THROUGH -> {
            // Side-3/4 serve release: Back-Drop -> High Pronation Contact -> Cross-Body Release -> Balanced Landing
            // Scaled cleanly (0.80f) so the full overhead arm + racket strings fit well inside the top of the frame
            val sScale = 0.80f
            val sShin = shinLen * sScale
            val sThigh = thighLen * sScale
            val sTorso = torsoLen * sScale
            val sHeadR = headR * 0.86f
            val sUpper = upperArmLen * sScale
            val sFore = forearmLen * sScale
            val sRacket = racketLen * 0.82f

            fun solveReleaseTip(p: Float): Offset {
                val poseP = serveFollowThroughAngles(p, cx, w, h, floorY, sShin, sThigh, sTorso)
                val projP = projectTorsoJoints(poseP.hip, poseP.shoulder, h * 0.035f, poseP.chestAngleDeg)
                val elbow = polar(projP.rightShoulder, sUpper, poseP.hitUpperDeg)
                val hand = polar(elbow, sFore * poseP.forearmScale, poseP.hitForeDeg)
                return polar(hand, sRacket * poseP.racketScale, poseP.racketDeg)
            }

            fun solveReleaseSweetSpot(p: Float): Offset {
                val poseP = serveFollowThroughAngles(p, cx, w, h, floorY, sShin, sThigh, sTorso)
                val projP = projectTorsoJoints(poseP.hip, poseP.shoulder, h * 0.035f, poseP.chestAngleDeg)
                val elbow = polar(projP.rightShoulder, sUpper, poseP.hitUpperDeg)
                val hand = polar(elbow, sFore * poseP.forearmScale, poseP.hitForeDeg)
                return polar(hand, sRacket * poseP.racketScale * 0.76f, poseP.racketDeg)
            }

            val pose = serveFollowThroughAngles(t, cx, w, h, floorY, sShin, sThigh, sTorso)
            val hip = pose.hip
            val shoulder = pose.shoulder
            val neck = polar(shoulder, h * 0.015f, pose.torsoDeg)
            val head = polar(neck, sHeadR * 1.15f, pose.torsoDeg * 0.45f)
            val proj = projectTorsoJoints(hip, shoulder, h * 0.035f, pose.chestAngleDeg)

            // Right-handed continuous serve leg drive & landing:
            // Far/left lead leg (+X) bends cleanly in Trophy squat load -> drives up -> lands balanced inside baseline;
            // Near/right back leg (-X) loads deep in Trophy squat -> explodes -> kicks back with bent knee -> swings down to recover!
            val load = pose.kneeLoad
            val landProgress = smoothstep(((t - 0.50f) / 0.30f).coerceIn(0f, 1f))
            val recoverProgress = smoothstep(((t - 0.82f) / 0.18f).coerceIn(0f, 1f))

            val frontLeftFootX = lerp(cx + w * 0.055f, cx + w * 0.105f, landProgress)
            val frontLeftFootY = floorY - (if (t in 0.38f..0.60f) sin(((t - 0.38f) / 0.22f) * PI).toFloat() * h * 0.036f else 0f)
            val frontLeftFoot = Offset(frontLeftFootX, frontLeftFootY)
            val frontLeftKnee = Offset(
                (frontLeftFoot.x + proj.leftHip.x) * 0.5f + w * (0.014f + 0.048f * load),
                (frontLeftFoot.y + proj.leftHip.y) * 0.5f
            )

            // Fixed-bone-length right leg: deep Trophy squat -> upward push-off -> bent-knee counterbalance -> recovery swing down
            val rightThighDeg = when {
                t < 0.26f -> lerp(172f, 148f, smoothstep(t / 0.26f))
                t < 0.46f -> lerp(148f, 188f, smoothstep((t - 0.26f) / 0.20f))
                t < 0.82f -> lerp(188f, 214f, smoothstep((t - 0.46f) / 0.36f))
                else -> lerp(214f, 184f, recoverProgress)
            }
            val rightShinDeg = when {
                t < 0.26f -> lerp(194f, 224f, smoothstep(t / 0.26f))
                t < 0.46f -> lerp(224f, 198f, smoothstep((t - 0.26f) / 0.20f))
                t < 0.82f -> lerp(198f, 252f, smoothstep((t - 0.46f) / 0.36f))
                else -> lerp(252f, 192f, recoverProgress)
            }
            val backRightKnee = polar(proj.rightHip, sThigh, rightThighDeg)
            val backRightFoot = polar(backRightKnee, sShin, rightShinDeg).let { pt ->
                Offset(pt.x, pt.y.coerceAtMost(floorY))
            }

            // Non-hitting far/left arm reaches high in Trophy, then tucks cleanly into left ribs as torso twists open
            val nonDomElbow = polar(proj.leftShoulder, sUpper * 0.92f, pose.tossUpperDeg)
            val nonDomHand = polar(nonDomElbow, sFore * 0.90f, pose.tossForeDeg)

            // Near/right hitting arm attached to 3D-projected rightShoulder: Trophy -> Compact Drop -> Overhead Pronation -> Cross-Hip Wrap
            val hitElbow = polar(proj.rightShoulder, sUpper, pose.hitUpperDeg)
            val hitHand = polar(hitElbow, sFore * pose.forearmScale, pose.hitForeDeg)

            // Exact overhead contact sweet spot computed from racket head at contact (high in front, never on head!)
            val impactPoint = solveReleaseSweetSpot(0.50f)
            if (showBall) {
                drawCircle(
                    color = accentLime.copy(alpha = if (t in 0.42f..0.58f) 0.55f else 0.16f),
                    radius = 10.dp.toPx(),
                    center = impactPoint,
                    style = Stroke(width = 1.8.dp.toPx(), pathEffect = dashedEffect)
                )
            }

            drawRacketTrail(::solveReleaseTip)

            // Far/left side first: lead landing left leg (+X) & tossing/tucking left arm
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, proj.leftHip, backLimbMuted, backLimbWidth)
            drawLimb(proj.leftShoulder, nonDomElbow, backLimbMuted, backLimbWidth)
            drawLimb(nonDomElbow, nonDomHand, backLimbMuted, backLimbWidth)

            // 3D-projected twisting torso: coiled sideways in Trophy -> opens through contact -> twists past square on cross-hip finish!
            drawTwistingAthleticTorso(
                hip = hip,
                shoulder = shoulder,
                baseHalfWidth = h * 0.035f,
                chestAngleDeg = pose.chestAngleDeg,
                fillColor = torsoFill,
                outlineColor = bodyLight,
                accentColor = accentLime
            )
            if (t in 0.36f..0.88f) {
                val twistAlpha = 0.34f + 0.44f * sin(((t - 0.36f) / 0.52f) * PI).toFloat()
                drawArc(
                    color = accentLime.copy(alpha = twistAlpha),
                    startAngle = 10f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(hip.x - w * 0.095f, (hip.y + shoulder.y) * 0.5f - h * 0.032f),
                    size = Size(w * 0.19f, h * 0.070f),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashedEffect)
                )
            }

            // Near/right leg: Trophy squat -> drive -> bent-knee counterbalance behind hip -> recovery step
            drawLimb(backRightFoot, backRightKnee, bodyLight, limbWidth)
            drawLimb(backRightKnee, proj.rightHip, bodyLight, limbWidth)
            drawAthleteHead(head, sHeadR, facingRight = true, bodyLight, accentLime)

            // Near/right hitting arm & racket sweeping cleanly ACROSS front of chest to opposite (left) hip
            drawLimb(proj.rightShoulder, hitElbow, accentLime, limbWidth)
            drawLimb(hitElbow, hitHand, accentLime, limbWidth)
            drawDetailedRacket(hitHand, pose.racketDeg, sRacket * pose.racketScale, accentLime, Color(0xFFDCFCE7))

            if (showBall) {
                // Ball rises cleanly to the exact racket sweet spot and launches off the strings toward net (+X)
                val ballPos = when {
                    t < 0.26f -> Offset(
                        lerp(nonDomHand.x, impactPoint.x, smoothstep(t / 0.26f)),
                        lerp(nonDomHand.y - h * 0.02f, impactPoint.y + h * 0.05f, smoothstep(t / 0.26f))
                    )
                    t < 0.50f -> Offset(
                        impactPoint.x,
                        lerp(impactPoint.y + h * 0.05f, impactPoint.y, smoothstep((t - 0.26f) / 0.24f))
                    )
                    else -> {
                        val flyP = ((t - 0.50f) / 0.50f).coerceIn(0f, 1f)
                        Offset(
                            impactPoint.x + w * 0.42f * flyP,
                            impactPoint.y + h * 0.12f * flyP
                        )
                    }
                }
                if (ballPos.x <= w * 0.96f) {
                    drawCircle(color = ballYellow, radius = 5.5.dp.toPx(), center = ballPos)
                }
            }
        }

        IdealFormTopic.UNIT_TURN -> {
            // Side-3/4 coil turning shoulders 90° toward back/side fence
            val coil = when {
                t < 0.25f -> 0f
                t < 0.72f -> smoothstep((t - 0.25f) / 0.47f)
                else -> 1f - smoothstep((t - 0.72f) / 0.28f)
            }
            val kneeDrop = coil * h * 0.035f
            val hip = Offset(cx, floorY - (shinLen + thighLen) * 0.90f + kneeDrop)
            val shoulderCenter = polar(hip, torsoLen, lerp(2f, -4f, coil))
            val head = polar(shoulderCenter, headR * 1.45f, 0f)

            val leftHip = Offset(hip.x + w * 0.008f, hip.y)
            val rightHip = Offset(hip.x - w * 0.008f, hip.y)
            val frontLeftFoot = Offset(cx + w * 0.085f, floorY)
            val backRightFoot = Offset(cx - w * 0.085f, floorY)
            val frontLeftKnee = Offset(cx + w * 0.068f + coil * w * 0.015f, (floorY + leftHip.y) * 0.5f)
            val backRightKnee = Offset(cx - w * 0.068f + coil * w * 0.015f, (floorY + rightHip.y) * 0.5f)

            // Shoulder line rotates sideways as torso coils
            val shoulderHalfSpan = lerp(w * 0.085f, w * 0.030f, coil)
            val frontShoulder = Offset(shoulderCenter.x + shoulderHalfSpan, shoulderCenter.y)
            val backShoulder = Offset(shoulderCenter.x - shoulderHalfSpan, shoulderCenter.y + coil * h * 0.015f)

            val nonDomElbow = polar(frontShoulder, upperArmLen * 0.95f, lerp(155f, 95f, coil))
            val nonDomHand = polar(nonDomElbow, forearmLen * 0.95f, lerp(110f, 55f, coil))

            val hitUpperDeg = lerp(-155f, -108f, coil)
            val hitForeDeg = lerp(95f, -38f, coil)
            val racketDeg = lerp(30f, -22f, coil)
            val hitElbow = polar(backShoulder, upperArmLen, hitUpperDeg)
            val hitHand = polar(hitElbow, forearmLen, hitForeDeg)

            // Glowing chest-coil rotation arc
            drawArc(
                color = accentLime.copy(alpha = 0.40f + coil * 0.50f),
                startAngle = 20f,
                sweepAngle = 140f * coil.coerceAtLeast(0.1f),
                useCenter = false,
                topLeft = Offset(cx - w * 0.15f, shoulderCenter.y - h * 0.055f),
                size = Size(w * 0.30f, h * 0.12f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashedEffect)
            )

            // Far/left lead leg (+X) & non-dominant left arm behind torso; near/right back leg (-X) & hitting arm in front
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, leftHip, backLimbMuted, backLimbWidth)
            drawLimb(frontShoulder, nonDomElbow, backLimbMuted, backLimbWidth)
            drawLimb(nonDomElbow, nonDomHand, backLimbMuted, backLimbWidth)
            drawAthleticTorso(hip, shoulderCenter, lerp(w * 0.075f, w * 0.042f, coil), torsoFill, bodyLight)
            drawLimb(backRightFoot, backRightKnee, bodyLight, limbWidth)
            drawLimb(backRightKnee, rightHip, bodyLight, limbWidth)
            drawLimb(backShoulder, frontShoulder, accentLime, limbWidth * 1.05f)
            drawLimb(backShoulder, hitElbow, accentLime, limbWidth)
            drawLimb(hitElbow, hitHand, accentLime, limbWidth)
            drawAthleteHead(head, headR, facingRight = true, bodyLight, accentLime)
            drawDetailedRacket(hitHand, racketDeg, racketLen, accentLime, Color(0xFFDCFCE7))
        }

        IdealFormTopic.SWING_LAG -> {
            fun lagAngles(p: Float): Triple<Float, Float, Float> {
                return when {
                    p < 0.28f -> {
                        // Unit turn takeback behind hip (+235° is down-back behind torso)
                        val s = smoothstep(p / 0.28f)
                        Triple(lerp(215f, 235f, s), lerp(190f, 265f, s), lerp(315f, 295f, s))
                    }
                    p < 0.64f -> {
                        // Drop racket head into the slot (+235° -> +140° under shoulder) while racket head lags (+245°)
                        val s = smoothstep((p - 0.28f) / 0.36f)
                        Triple(lerp(235f, 138f, s), lerp(265f, 118f, s), lerp(295f, 215f, s))
                    }
                    else -> {
                        // Whip low-to-high (+215° -> +15°) through the ball zone
                        val s = smoothstep((p - 0.64f) / 0.36f)
                        Triple(lerp(138f, 78f, s), lerp(118f, 62f, s), lerp(215f, 18f, s))
                    }
                }
            }

            val hip = Offset(cx - w * 0.02f, floorY - (shinLen + thighLen) * 0.88f)
            val shoulder = polar(hip, torsoLen, 6f)
            val head = polar(shoulder, headR * 1.45f, 4f)
            val chestAngle = lerp(10f, 102f, smoothstep(((t - 0.50f) / 0.50f).coerceIn(0f, 1f)))
            val proj = projectTorsoJoints(hip, shoulder, h * 0.040f, chestAngle)

            val frontLeftFoot = Offset(cx + w * 0.07f, floorY)
            val backRightFoot = Offset(cx - w * 0.09f, floorY)
            val frontLeftKnee = Offset(cx + w * 0.07f, (floorY + proj.leftHip.y) * 0.5f)
            val backRightKnee = Offset(cx - w * 0.06f, (floorY + proj.rightHip.y) * 0.5f)

            val (uDeg, fDeg, rDeg) = lagAngles(t)
            val hitElbow = polar(proj.rightShoulder, upperArmLen, uDeg)
            val hitHand = polar(hitElbow, forearmLen, fDeg)

            drawRacketTrail { sampleT ->
                val (su, sf, sr) = lagAngles(sampleT)
                val cP = lerp(10f, 102f, smoothstep(((sampleT - 0.50f) / 0.50f).coerceIn(0f, 1f)))
                val pP = projectTorsoJoints(hip, shoulder, h * 0.040f, cP)
                val se = polar(pP.rightShoulder, upperArmLen, su)
                val sh = polar(se, forearmLen, sf)
                polar(sh, racketLen, sr)
            }

            // Far/left lead leg (+X, opposite of racket) behind torso; near/right back leg (-X) in front of hip
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, proj.leftHip, backLimbMuted, backLimbWidth)
            drawTwistingAthleticTorso(hip, shoulder, h * 0.040f, chestAngle, torsoFill, bodyLight, accentLime)
            if (t >= 0.52f) {
                val uP = smoothstep(((t - 0.52f) / 0.48f).coerceIn(0f, 1f))
                drawArc(
                    color = accentLime.copy(alpha = 0.34f + 0.44f * sin(uP * PI).toFloat()),
                    startAngle = 10f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(hip.x - w * 0.095f, (hip.y + shoulder.y) * 0.5f - h * 0.032f),
                    size = Size(w * 0.19f, h * 0.070f),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashedEffect)
                )
            }
            drawLimb(backRightFoot, backRightKnee, bodyLight, limbWidth)
            drawLimb(backRightKnee, proj.rightHip, bodyLight, limbWidth)
            drawAthleteHead(head, headR, facingRight = true, bodyLight, accentLime)
            drawLimb(proj.rightShoulder, hitElbow, accentLime, limbWidth)
            drawLimb(hitElbow, hitHand, accentLime, limbWidth)
            drawDetailedRacket(hitHand, rDeg, racketLen, accentLime, Color(0xFFDCFCE7))

            drawCircle(
                color = ballYellow,
                radius = 6.dp.toPx(),
                center = Offset(cx + w * 0.24f, shoulder.y + h * 0.02f)
            )
        }

        IdealFormTopic.CONTACT_POINT -> {
            fun contactAngles(p: Float): Triple<Float, Float, Float> {
                val drive = if (p < 0.62f) smoothstep(p / 0.62f) else 1f - 0.10f * smoothstep((p - 0.62f) / 0.38f)
                // Sweep cleanly underneath shoulder (+225° -> +180° -> +96°) into out-in-front extension
                return Triple(
                    lerp(225f, 96f, drive),
                    lerp(215f, 88f, drive),
                    lerp(205f, 10f, drive)
                )
            }

            val hip = Offset(cx - w * 0.04f, floorY - (shinLen + thighLen) * 0.89f)
            val shoulder = polar(hip, torsoLen, 8f)
            val head = polar(shoulder, headR * 1.45f, 8f)
            val chestAngle = lerp(12f, 100f, smoothstep((t / 0.65f).coerceIn(0f, 1f)))
            val proj = projectTorsoJoints(hip, shoulder, h * 0.040f, chestAngle)

            val frontLeftFoot = Offset(cx + w * 0.06f, floorY)
            val backRightFoot = Offset(cx - w * 0.10f, floorY)
            val frontLeftKnee = Offset(cx + w * 0.06f, (floorY + proj.leftHip.y) * 0.5f)
            val backRightKnee = Offset(cx - w * 0.07f, (floorY + proj.rightHip.y) * 0.5f)

            val (uDeg, fDeg, rDeg) = contactAngles(t)
            val hitElbow = polar(proj.rightShoulder, upperArmLen, uDeg)
            val hitHand = polar(hitElbow, forearmLen, fDeg)
            val contactX = frontLeftFoot.x + w * 0.13f
            val contactY = shoulder.y + h * 0.03f

            // Reference plumb line showing contact is well in front of lead (left) foot
            drawLine(
                color = accentLime.copy(alpha = 0.42f),
                start = Offset(frontLeftFoot.x, floorY),
                end = Offset(frontLeftFoot.x, shoulder.y - h * 0.12f),
                strokeWidth = 1.6.dp.toPx(),
                pathEffect = dashedEffect
            )
            drawCircle(
                color = accentLime.copy(alpha = 0.48f),
                radius = 14.dp.toPx(),
                center = Offset(contactX, contactY),
                style = Stroke(width = 2.dp.toPx(), pathEffect = dashedEffect)
            )

            drawRacketTrail { sampleT ->
                val (su, sf, sr) = contactAngles(sampleT)
                val cP = lerp(12f, 100f, smoothstep((sampleT / 0.65f).coerceIn(0f, 1f)))
                val pP = projectTorsoJoints(hip, shoulder, h * 0.040f, cP)
                val se = polar(pP.rightShoulder, upperArmLen, su)
                val sh = polar(se, forearmLen, sf)
                polar(sh, racketLen, sr)
            }

            // Far/left lead leg (+X, opposite of racket) behind torso; near/right back leg (-X) on top of hip
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, proj.leftHip, backLimbMuted, backLimbWidth)
            drawTwistingAthleticTorso(hip, shoulder, h * 0.040f, chestAngle, torsoFill, bodyLight, accentLime)
            if (t in 0.20f..0.82f) {
                drawArc(
                    color = accentLime.copy(alpha = 0.34f + 0.42f * sin(((t - 0.20f) / 0.62f) * PI).toFloat()),
                    startAngle = 10f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(hip.x - w * 0.095f, (hip.y + shoulder.y) * 0.5f - h * 0.032f),
                    size = Size(w * 0.19f, h * 0.070f),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashedEffect)
                )
            }
            drawLimb(backRightFoot, backRightKnee, bodyLight, limbWidth)
            drawLimb(backRightKnee, proj.rightHip, bodyLight, limbWidth)
            drawAthleteHead(head, headR, facingRight = true, bodyLight, accentLime)
            drawLimb(proj.rightShoulder, hitElbow, accentLime, limbWidth)
            drawLimb(hitElbow, hitHand, accentLime, limbWidth)
            drawDetailedRacket(hitHand, rDeg, racketLen, accentLime, Color(0xFFDCFCE7))

            val ballX = if (t < 0.60f) {
                lerp(contactX + w * 0.18f, contactX, smoothstep(t / 0.60f))
            } else {
                lerp(contactX, contactX + w * 0.22f, smoothstep((t - 0.60f) / 0.40f))
            }
            drawCircle(color = ballYellow, radius = 6.dp.toPx(), center = Offset(ballX, contactY))
        }

        IdealFormTopic.STANCE_BALANCE -> {
            // Wide athletic stance + split-step settle + balanced high over-shoulder finish
            val splitAir = if (t < 0.22f) sin((t / 0.22f) * PI).toFloat() * h * 0.04f else 0f
            val kneeLoad = when {
                t < 0.22f -> 0.2f
                t < 0.55f -> smoothstep((t - 0.22f) / 0.33f)
                else -> 1f - 0.45f * smoothstep((t - 0.55f) / 0.45f)
            }
            val hipY = floorY - splitAir - (shinLen + thighLen) * lerp(0.95f, 0.80f, kneeLoad)
            val hip = Offset(cx, hipY)
            val shoulder = polar(hip, torsoLen, 0f)
            val head = polar(shoulder, headR * 1.45f, 0f)

            val spread = w * 0.125f
            val lFoot = Offset(cx - spread, floorY - splitAir)
            val rFoot = Offset(cx + spread, floorY - splitAir)
            val lKnee = Offset(cx - spread * 0.92f, (lFoot.y + hip.y) * 0.5f)
            val rKnee = Offset(cx + spread * 0.92f, (rFoot.y + hip.y) * 0.5f)

            // Center-of-gravity plumb line
            drawLine(
                color = accentLime.copy(alpha = 0.60f),
                start = Offset(cx, head.y - h * 0.06f),
                end = Offset(cx, floorY + h * 0.02f),
                strokeWidth = 2.dp.toPx(),
                pathEffect = dashedEffect
            )

            val swing = smoothstep(((t - 0.25f) / 0.75f).coerceIn(0f, 1f))
            val hitUpperDeg = lerp(135f, 235f, swing)
            val hitForeDeg = lerp(75f, -45f, swing)
            val racketDeg = lerp(35f, -60f, swing)
            val hitElbow = polar(shoulder, upperArmLen, hitUpperDeg)
            val hitHand = polar(hitElbow, forearmLen, hitForeDeg)

            drawLimb(lFoot, lKnee, accentLime, limbWidth)
            drawLimb(lKnee, hip, accentLime, limbWidth)
            drawLimb(rFoot, rKnee, accentLime, limbWidth)
            drawLimb(rKnee, hip, accentLime, limbWidth)
            drawAthleticTorso(hip, shoulder, w * 0.068f, torsoFill, bodyLight)
            drawAthleteHead(head, headR, facingRight = true, bodyLight, accentLime)
            drawLimb(shoulder, hitElbow, bodyLight, limbWidth)
            drawLimb(hitElbow, hitHand, bodyLight, limbWidth)
            drawDetailedRacket(hitHand, racketDeg, racketLen, bodyLight, Color(0xFFDCFCE7))
        }
    }
}

private data class ServePose(
    val hip: Offset,
    val shoulder: Offset,
    val hitUpperDeg: Float,
    val hitForeDeg: Float,
    val racketDeg: Float,
    val torsoDeg: Float = 0f,
    val tossUpperDeg: Float = 0f,
    val tossForeDeg: Float = 0f,
    val kneeLoad: Float = 0f,
    val heelLift: Float = 0f,
    val chestAngleDeg: Float = 0f,
    val forearmScale: Float = 1f,
    val racketScale: Float = 1f
)

private fun serveAngles(
    t: Float,
    cx: Float,
    w: Float,
    h: Float,
    floorY: Float,
    shinLen: Float,
    thighLen: Float,
    torsoLen: Float
): ServePose {
    // Phases: 0..0.30 Toss & Coil -> 0.30..0.52 Trophy Pose -> 0.52..0.74 Deep Back Drop -> 0.74..1.00 Torso-Twist Upward Whip
    val kneeLoad = when {
        t < 0.35f -> smoothstep(t / 0.35f)
        t < 0.68f -> 1f
        else -> 1f - smoothstep((t - 0.68f) / 0.32f)
    }
    val heelLift = if (t > 0.74f) smoothstep((t - 0.74f) / 0.26f) * h * 0.032f else 0f
    val legVertical = (shinLen + thighLen) * lerp(0.95f, 0.78f, kneeLoad)
    val hip = Offset(cx + lerp(0f, w * 0.015f, (t - 0.70f).coerceAtLeast(0f) / 0.30f), floorY - legVertical - heelLift)

    val torsoDeg = when {
        t < 0.55f -> lerp(2f, -10f, kneeLoad)
        t < 0.74f -> lerp(-10f, -4f, smoothstep((t - 0.55f) / 0.19f))
        else -> lerp(-4f, 11f, smoothstep((t - 0.74f) / 0.26f))
    }
    val shoulder = polar(hip, torsoLen, torsoDeg)

    // True 3D chest rotation: coils sideways (0° = chest facing camera, left shoulder pointing at net) -> twists open (104°) on Whip!
    val chestAngleDeg = when {
        t < 0.30f -> lerp(32f, 4f, smoothstep(t / 0.30f))
        t < 0.54f -> lerp(4f, 0f, smoothstep((t - 0.30f) / 0.24f))
        t < 0.72f -> lerp(0f, 20f, smoothstep((t - 0.54f) / 0.18f))
        else -> lerp(20f, 106f, smoothstep((t - 0.72f) / 0.28f))
    }

    val tossUpperDeg: Float
    val tossForeDeg: Float
    when {
        t < 0.30f -> {
            val s = smoothstep(t / 0.30f)
            tossUpperDeg = lerp(135f, 18f, s)
            tossForeDeg = lerp(110f, 12f, s)
        }
        t < 0.56f -> {
            tossUpperDeg = 18f
            tossForeDeg = 12f
        }
        else -> {
            // Left tossing arm pulls down and tucks compactly against left ribs to accelerate torso rotation
            val s = smoothstep((t - 0.56f) / 0.44f)
            tossUpperDeg = lerp(18f, 166f, s)
            tossForeDeg = lerp(12f, 146f, s)
        }
    }

    val hitUpperDeg: Float
    val hitForeDeg: Float
    val racketDeg: Float
    var forearmScale = 1f
    var racketScale = 1f
    when {
        t < 0.30f -> {
            val s = smoothstep(t / 0.30f)
            hitUpperDeg = lerp(148f, -86f, s)
            hitForeDeg = lerp(85f, -6f, s)
            racketDeg = lerp(45f, 8f, s)
        }
        t < 0.52f -> {
            // Classic Trophy Pose hold (elbow at shoulder height ~90°, forearm & racket pointing cleanly up)
            val s = smoothstep((t - 0.30f) / 0.22f)
            hitUpperDeg = lerp(-86f, -72f, s)
            hitForeDeg = lerp(-6f, -14f, s)
            racketDeg = lerp(8f, -8f, s)
        }
        t < 0.74f -> {
            // Compact vertical Racket Drop behind spine (deep Z-foreshortening keeps racket tight behind shoulder, clear of wall!)
            val s = smoothstep((t - 0.52f) / 0.22f)
            hitUpperDeg = lerp(-72f, -24f, s)
            hitForeDeg = lerp(-14f, -166f, s)
            racketDeg = lerp(-8f, -176f, s)
            forearmScale = 1f - 0.58f * sin(s * PI).toFloat()
            racketScale = 1f - 0.68f * sin(s * PI).toFloat()
        }
        else -> {
            // Elbow-led explosive upward whip tight beside ear into high forward-and-upward contact!
            val s = smoothstep((t - 0.74f) / 0.26f)
            hitUpperDeg = lerp(-24f, 18f, s)
            hitForeDeg = lerp(-166f, 18f, s)
            racketDeg = lerp(-176f, 20f, s)
            forearmScale = 1f - 0.56f * sin(s * PI).toFloat()
            racketScale = 1f - 0.66f * sin(s * PI).toFloat()
        }
    }

    return ServePose(
        hip = hip,
        shoulder = shoulder,
        hitUpperDeg = hitUpperDeg,
        hitForeDeg = hitForeDeg,
        racketDeg = racketDeg,
        torsoDeg = torsoDeg,
        tossUpperDeg = tossUpperDeg,
        tossForeDeg = tossForeDeg,
        kneeLoad = kneeLoad,
        heelLift = heelLift,
        chestAngleDeg = chestAngleDeg,
        forearmScale = forearmScale,
        racketScale = racketScale
    )
}

private fun serveFollowThroughAngles(
    t: Float,
    cx: Float,
    w: Float,
    h: Float,
    floorY: Float,
    shinLen: Float,
    thighLen: Float,
    torsoLen: Float
): ServePose {
    // Full stance-to-finish serve chain:
    // 0.00..0.26 Trophy Pose & Knee Squat Load -> 0.26..0.38 Compact Spine Drop -> 0.38..0.52 Leg Drive & Pronation -> 0.52..0.80 Cross-Hip Release -> 0.80..1.00 Recovery
    val kneeLoad = when {
        t < 0.26f -> lerp(0.25f, 1f, smoothstep(t / 0.26f))
        t < 0.46f -> lerp(1f, 0.06f, smoothstep((t - 0.26f) / 0.20f))
        t < 0.62f -> 0.06f
        else -> lerp(0.06f, 0.48f, smoothstep((t - 0.62f) / 0.38f))
    }
    val jumpArc = if (t in 0.34f..0.62f) sin(((t - 0.34f) / 0.28f) * PI).toFloat() * h * 0.042f else 0f
    val hipShiftX = lerp(-w * 0.015f, w * 0.080f, smoothstep(((t - 0.28f) / 0.54f).coerceIn(0f, 1f)))
    val legVertical = (shinLen + thighLen) * lerp(0.95f, 0.74f, kneeLoad)
    val hip = Offset(cx + hipShiftX, floorY - legVertical - jumpArc)

    val torsoDeg = when {
        t < 0.26f -> lerp(0f, -11f, smoothstep(t / 0.26f))
        t < 0.38f -> lerp(-11f, -2f, smoothstep((t - 0.26f) / 0.12f))
        t < 0.54f -> lerp(-2f, 13f, smoothstep((t - 0.38f) / 0.16f))
        else -> lerp(13f, 9f, smoothstep((t - 0.54f) / 0.46f))
    }
    val shoulder = polar(hip, torsoLen, torsoDeg)

    // True 3D chest rotation: coils sideways in Trophy (0°) -> opens square at contact (96°) -> twists past square (138°) on cross-hip finish!
    val chestAngleDeg = when {
        t < 0.26f -> lerp(26f, 0f, smoothstep(t / 0.26f))
        t < 0.38f -> lerp(0f, 24f, smoothstep((t - 0.26f) / 0.12f))
        t < 0.54f -> lerp(24f, 98f, smoothstep((t - 0.38f) / 0.16f))
        t < 0.82f -> lerp(98f, 138f, smoothstep((t - 0.54f) / 0.28f))
        else -> lerp(138f, 132f, smoothstep((t - 0.82f) / 0.18f))
    }

    // Non-dominant left arm reaches high in Trophy pose, then pulls down & tucks compactly against left ribs during acceleration
    val tossUpperDeg = when {
        t < 0.26f -> lerp(64f, 18f, smoothstep(t / 0.26f))
        t < 0.52f -> lerp(18f, 166f, smoothstep((t - 0.26f) / 0.26f))
        else -> 166f
    }
    val tossForeDeg = when {
        t < 0.26f -> lerp(46f, 12f, smoothstep(t / 0.26f))
        t < 0.52f -> lerp(12f, 146f, smoothstep((t - 0.26f) / 0.26f))
        else -> 146f
    }

    val hitUpperDeg: Float
    val hitForeDeg: Float
    val racketDeg: Float
    var forearmScale = 1f
    var racketScale = 1f
    when {
        t < 0.26f -> {
            // Classic Trophy Pose & knee squat load: hitting elbow at shoulder height (~90°), racket tip pointing cleanly up
            val s = smoothstep(t / 0.26f)
            hitUpperDeg = lerp(-92f, -72f, s)
            hitForeDeg = lerp(-4f, -10f, s)
            racketDeg = lerp(8f, -4f, s)
        }
        t < 0.38f -> {
            // Compact vertical back-scratch drop behind spine (deep Z-foreshortening avoids horizontal stick-out)
            val s = smoothstep((t - 0.26f) / 0.12f)
            hitUpperDeg = lerp(-72f, -24f, s)
            hitForeDeg = lerp(-10f, -166f, s)
            racketDeg = lerp(-4f, -176f, s)
            forearmScale = 1f - 0.62f * sin(s * PI).toFloat()
            racketScale = 1f - 0.72f * sin(s * PI).toFloat()
        }
        t < 0.52f -> {
            // Explosive upward leg drive + elbow-led whip + full overhead pronation snap
            val s = smoothstep((t - 0.38f) / 0.14f)
            hitUpperDeg = lerp(-24f, 28f, s)
            hitForeDeg = lerp(-166f, 30f, s)
            racketDeg = lerp(-176f, 46f, s)
            forearmScale = 1f - 0.58f * sin(s * PI).toFloat()
            racketScale = 1f - 0.68f * sin(s * PI).toFloat()
        }
        t < 0.80f -> {
            // Fluid deceleration sweeping down in front of chest & wrapping across to opposite (left) hip
            val s = smoothstep((t - 0.52f) / 0.28f)
            hitUpperDeg = lerp(28f, 136f, s)
            hitForeDeg = lerp(30f, 222f, s)
            racketDeg = lerp(46f, 204f, s)
        }
        else -> {
            // Relaxed cross-body finish beside opposite (left) hip as back leg recovers
            val s = smoothstep((t - 0.80f) / 0.20f)
            hitUpperDeg = lerp(136f, 148f, s)
            hitForeDeg = lerp(222f, 236f, s)
            racketDeg = lerp(204f, 194f, s)
        }
    }

    return ServePose(
        hip = hip,
        shoulder = shoulder,
        hitUpperDeg = hitUpperDeg,
        hitForeDeg = hitForeDeg,
        racketDeg = racketDeg,
        torsoDeg = torsoDeg,
        tossUpperDeg = tossUpperDeg,
        tossForeDeg = tossForeDeg,
        kneeLoad = kneeLoad,
        heelLift = jumpArc,
        chestAngleDeg = chestAngleDeg,
        forearmScale = forearmScale,
        racketScale = racketScale
    )
}

internal fun polar(origin: Offset, length: Float, degFromUpClockwise: Float): Offset {
    val rad = degFromUpClockwise * (PI / 180.0)
    return Offset(
        origin.x + (sin(rad) * length).toFloat(),
        origin.y - (cos(rad) * length).toFloat()
    )
}

internal data class TorsoProjection(
    val leftShoulder: Offset,
    val rightShoulder: Offset,
    val leftHip: Offset,
    val rightHip: Offset
)

/**
 * Projects left/right shoulder and hip joints for a right-handed player hitting toward +X:
 * - [chestAngleDeg] = 0°   -> Coiled sideways (broad chest facing camera +Z; left shoulder +X toward net, right shoulder -X)
 * - [chestAngleDeg] = 90°  -> Square to net (narrow side profile facing +X; right shoulder near camera, left shoulder far)
 * - [chestAngleDeg] = 135° -> Twisted past square into follow-through (right shoulder forward +X, left shoulder pulled back -X)
 */
internal fun projectTorsoJoints(
    hip: Offset,
    shoulder: Offset,
    baseHalfWidth: Float,
    chestAngleDeg: Float
): TorsoProjection {
    val dx = shoulder.x - hip.x
    val dy = shoulder.y - hip.y
    val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
    val nx = -dy / len
    val ny = dx / len

    val shRad = chestAngleDeg * (PI / 180.0)
    val shCos = cos(shRad).toFloat()
    // Hips lead ~14° ahead of shoulders for realistic kinetic-chain separation
    val hipRad = (chestAngleDeg + 14f).coerceIn(0f, 132f) * (PI / 180.0)
    val hipCos = cos(hipRad).toFloat()

    val shoulderSpan = baseHalfWidth * 1.48f
    val hipSpan = baseHalfWidth * 0.92f

    return TorsoProjection(
        leftShoulder = Offset(shoulder.x + nx * shoulderSpan * shCos, shoulder.y + ny * shoulderSpan * shCos),
        rightShoulder = Offset(shoulder.x - nx * shoulderSpan * shCos, shoulder.y - ny * shoulderSpan * shCos),
        leftHip = Offset(hip.x + nx * hipSpan * hipCos, hip.y + ny * hipSpan * hipCos),
        rightHip = Offset(hip.x - nx * hipSpan * hipCos, hip.y - ny * hipSpan * hipCos)
    )
}

/**
 * Draws a 3D-foreshortened athletic jersey torso with a sweeping sternum/V-collar centerline (front chest)
 * or upper-back spine seam (twisted follow-through) plus shoulder-joint caps so torso twist is unmistakable.
 */
internal fun DrawScope.drawTwistingAthleticTorso(
    hip: Offset,
    shoulder: Offset,
    baseHalfWidth: Float,
    chestAngleDeg: Float,
    fillColor: Color,
    outlineColor: Color,
    accentColor: Color
) {
    val dx = shoulder.x - hip.x
    val dy = shoulder.y - hip.y
    val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
    val nx = -dy / len
    val ny = dx / len

    val shRad = chestAngleDeg * (PI / 180.0)
    val shCos = cos(shRad).toFloat()
    val shSin = sin(shRad).toFloat()
    val hipRad = (chestAngleDeg + 14f).coerceIn(0f, 132f) * (PI / 180.0)
    val hipCos = cos(hipRad).toFloat()
    val hipSin = sin(hipRad).toFloat()

    val shW = kotlin.math.hypot(baseHalfWidth * 1.52f * shCos, baseHalfWidth * 0.74f * shSin)
    val hipW = kotlin.math.hypot(baseHalfWidth * 0.94f * hipCos, baseHalfWidth * 0.58f * hipSin)

    val showingBack = shCos < -0.18f
    val shadedFill = if (showingBack) Color(0xFF143828) else fillColor

    val torsoPath = Path().apply {
        moveTo(shoulder.x - nx * shW, shoulder.y - ny * shW)
        lineTo(shoulder.x + nx * shW, shoulder.y + ny * shW)
        lineTo(hip.x + nx * hipW, hip.y + ny * hipW)
        lineTo(hip.x - nx * hipW, hip.y - ny * hipW)
        close()
    }
    drawPath(torsoPath, color = shadedFill)

    // Sweeping sternum / jersey placket (front) or spine seam (twisted follow-through)
    val seamFactor = if (!showingBack) shSin.coerceIn(-0.92f, 0.92f) else (-shSin).coerceIn(-0.92f, 0.92f)
    val hipSeamFactor = if (!showingBack) hipSin.coerceIn(-0.92f, 0.92f) else (-hipSin).coerceIn(-0.92f, 0.92f)
    val seamTop = Offset(shoulder.x + nx * shW * 0.86f * seamFactor, shoulder.y + ny * shW * 0.86f * seamFactor)
    val seamBottom = Offset(hip.x + nx * hipW * 0.86f * hipSeamFactor, hip.y + ny * hipW * 0.86f * hipSeamFactor)
    drawLine(
        color = if (!showingBack) accentColor.copy(alpha = 0.58f) else outlineColor.copy(alpha = 0.34f),
        start = seamTop,
        end = seamBottom,
        strokeWidth = 2.dp.toPx(),
        cap = StrokeCap.Round
    )

    // Subtle chest V-collar cue when chest is visible to viewer
    if (!showingBack) {
        val collarDepth = len * 0.16f
        val collarTip = Offset(
            seamTop.x - (dx / len) * collarDepth,
            seamTop.y - (dy / len) * collarDepth
        )
        val collarSpread = shW * 0.34f * shCos.coerceAtLeast(0.18f)
        drawLine(
            color = outlineColor.copy(alpha = 0.72f),
            start = Offset(seamTop.x - nx * collarSpread, seamTop.y - ny * collarSpread),
            end = collarTip,
            strokeWidth = 1.8.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = outlineColor.copy(alpha = 0.72f),
            start = Offset(seamTop.x + nx * collarSpread, seamTop.y + ny * collarSpread),
            end = collarTip,
            strokeWidth = 1.8.dp.toPx(),
            cap = StrokeCap.Round
        )
    }

    drawPath(torsoPath, color = outlineColor, style = Stroke(width = 2.2.dp.toPx(), join = StrokeJoin.Round))

    // Visible 3D shoulder joint markers (muted far/left, crisp near/right)
    val proj = projectTorsoJoints(hip, shoulder, baseHalfWidth, chestAngleDeg)
    drawCircle(color = outlineColor.copy(alpha = 0.55f), radius = 3.dp.toPx(), center = proj.leftShoulder)
    drawCircle(color = accentColor, radius = 3.4.dp.toPx(), center = proj.rightShoulder)
}

internal fun DrawScope.drawAthleticTorso(
    hip: Offset,
    shoulder: Offset,
    halfWidth: Float,
    fillColor: Color,
    outlineColor: Color
) {
    val dx = shoulder.x - hip.x
    val dy = shoulder.y - hip.y
    val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
    val nx = -dy / len
    val ny = dx / len
    val shW = halfWidth * 1.15f
    val hipW = halfWidth * 0.72f

    val torsoPath = Path().apply {
        moveTo(shoulder.x - nx * shW, shoulder.y - ny * shW)
        lineTo(shoulder.x + nx * shW, shoulder.y + ny * shW)
        lineTo(hip.x + nx * hipW, hip.y + ny * hipW)
        lineTo(hip.x - nx * hipW, hip.y - ny * hipW)
        close()
    }
    drawPath(torsoPath, color = fillColor)
    drawPath(torsoPath, color = outlineColor, style = Stroke(width = 2.2.dp.toPx(), join = StrokeJoin.Round))
}

internal fun DrawScope.drawAthleteHead(
    center: Offset,
    radius: Float,
    facingRight: Boolean,
    bodyColor: Color,
    capAccent: Color
) {
    drawCircle(color = Color(0xFF153827), radius = radius, center = center)
    drawCircle(color = bodyColor, radius = radius, center = center, style = Stroke(width = 2.4.dp.toPx()))
    // Subtle athletic visor bill indicating facing direction
    val dir = if (facingRight) 1f else -1f
    drawLine(
        color = capAccent,
        start = Offset(center.x - dir * radius * 0.4f, center.y - radius * 0.55f),
        end = Offset(center.x + dir * radius * 1.25f, center.y - radius * 0.45f),
        strokeWidth = 2.6.dp.toPx(),
        cap = StrokeCap.Round
    )
}

internal fun DrawScope.drawLimb(start: Offset, end: Offset, color: Color, width: Float) {
    drawLine(
        color = Color(0xFF06120C),
        start = start,
        end = end,
        strokeWidth = width + 2.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = width,
        cap = StrokeCap.Round
    )
}

internal fun DrawScope.drawDetailedRacket(
    hand: Offset,
    angleDeg: Float,
    totalLength: Float,
    frameColor: Color,
    stringColor: Color
) {
    val handleEnd = polar(hand, totalLength * 0.30f, angleDeg)
    val throatCenter = polar(hand, totalLength * 0.48f, angleDeg)
    val headCenter = polar(hand, totalLength * 0.76f, angleDeg)
    val headW = totalLength * 0.34f
    val headH = totalLength * 0.48f

    // Grip & throat
    drawLine(
        color = frameColor,
        start = hand,
        end = handleEnd,
        strokeWidth = 3.2.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = frameColor,
        start = handleEnd,
        end = throatCenter,
        strokeWidth = 2.2.dp.toPx(),
        cap = StrokeCap.Round
    )

    rotate(degrees = angleDeg, pivot = headCenter) {
        val topLeft = Offset(headCenter.x - headW * 0.5f, headCenter.y - headH * 0.5f)
        // Subtle string bed lines
        for (i in 1..2) {
            val x = topLeft.x + headW * (i / 3f)
            drawLine(
                color = stringColor.copy(alpha = 0.32f),
                start = Offset(x, topLeft.y + 3f),
                end = Offset(x, topLeft.y + headH - 3f),
                strokeWidth = 1.dp.toPx()
            )
            val y = topLeft.y + headH * (i / 3f)
            drawLine(
                color = stringColor.copy(alpha = 0.32f),
                start = Offset(topLeft.x + 3f, y),
                end = Offset(topLeft.x + headW - 3f, y),
                strokeWidth = 1.dp.toPx()
            )
        }
        drawOval(
            color = frameColor,
            topLeft = topLeft,
            size = Size(headW, headH),
            style = Stroke(width = 2.8.dp.toPx(), join = StrokeJoin.Round)
        )
    }
}

internal fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

internal fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}
