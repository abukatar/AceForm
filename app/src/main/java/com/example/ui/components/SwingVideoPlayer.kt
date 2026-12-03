package com.example.ui.components

import android.graphics.Bitmap
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.Build
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

private val PHASE_LABELS = listOf("Ready", "Coil", "Lag", "Contact", "Finish")
private val PHASE_FRACTIONS = listOf(0.10f, 0.30f, 0.50f, 0.70f, 0.90f)

@Composable
fun SwingVideoPlayer(
    videoUri: Uri? = null,
    videoFilePath: String? = null,
    phaseFrames: List<Bitmap> = emptyList(),
    phaseTimestampsMs: List<Long> = emptyList(),
    onPositionChanged: (Long) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val resolvedUri = remember(videoUri, videoFilePath) {
        when {
            !videoFilePath.isNullOrBlank() && File(videoFilePath).exists() -> Uri.fromFile(File(videoFilePath))
            else -> videoUri
        }
    } ?: return

    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableIntStateOf(1) }
    var positionMs by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var isScrubbing by remember { mutableStateOf(false) }

    LaunchedEffect(isPlaying, videoViewRef, isScrubbing) {
        while (isPlaying && !isScrubbing) {
            videoViewRef?.let { vv ->
                runCatching {
                    if (vv.isPlaying) {
                        positionMs = vv.currentPosition.coerceIn(0, durationMs)
                    }
                }
            }
            delay(60L)
        }
    }

    LaunchedEffect(positionMs) {
        onPositionChanged(positionMs.toLong())
    }

    DisposableEffect(resolvedUri) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            mediaPlayerRef = null
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setOnPreparedListener { mp ->
                            mediaPlayerRef = mp
                            mp.isLooping = true
                            durationMs = mp.duration.coerceAtLeast(1)
                            runCatching {
                                mp.playbackParams = PlaybackParams().setSpeed(speed)
                            }
                            val initialSeek = if (phaseTimestampsMs.size == 5) {
                                phaseTimestampsMs.first().toInt().coerceIn(0, durationMs)
                            } else {
                                100
                            }
                            seekExact(this, mp, initialSeek)
                            start()
                            isPlaying = true
                        }
                        setOnErrorListener { _, _, _ ->
                            isPlaying = false
                            true
                        }
                        setVideoURI(resolvedUri)
                        videoViewRef = this
                    }
                },
                update = { vv ->
                    videoViewRef = vv
                },
                modifier = Modifier.fillMaxSize()
            )

            // Slow-motion speed pill in top-right
            Surface(
                onClick = {
                    speed = when (speed) {
                        1.0f -> 0.5f
                        0.5f -> 0.25f
                        else -> 1.0f
                    }
                    mediaPlayerRef?.let { mp ->
                        runCatching {
                            mp.playbackParams = PlaybackParams().setSpeed(speed)
                            if (!isPlaying) {
                                mp.pause()
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.68f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .minimumInteractiveComponentSize()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Speed,
                        contentDescription = stringResource(R.string.cd_slow_motion),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${speed}x",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }

            // Bottom translucent transport bar
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        videoViewRef?.let { vv ->
                            if (vv.isPlaying) {
                                vv.pause()
                                isPlaying = false
                            } else {
                                vv.start()
                                isPlaying = true
                            }
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), CircleShape)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = Color.White
                    )
                }

                Slider(
                    value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                    onValueChange = { newValue ->
                        isScrubbing = true
                        positionMs = newValue.toInt()
                        seekExact(videoViewRef, mediaPlayerRef, positionMs)
                    },
                    onValueChangeFinished = {
                        isScrubbing = false
                    },
                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )

                Text(
                    text = formatTimeMs(positionMs) + " / " + formatTimeMs(durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
        }

        if (phaseFrames.isNotEmpty()) {
            val hasExactPhases = phaseTimestampsMs.size == 5
            val resolvedTargets = List(phaseFrames.take(5).size) { idx ->
                if (hasExactPhases) {
                    phaseTimestampsMs[idx].toInt().coerceIn(0, durationMs.coerceAtLeast(1))
                } else {
                    val fraction = PHASE_FRACTIONS.getOrElse(idx) { 0.5f }
                    (durationMs * fraction).toInt()
                }
            }
            val headerText = if (hasExactPhases) {
                "Active swing ${formatTimeMs(resolvedTargets.first())}–${formatTimeMs(resolvedTargets.last())} • Tap a phase to jump"
            } else {
                "Tap a swing phase to jump"
            }

            // Pick the single closest phase when playhead is near the active swing
            val nearestIdx = resolvedTargets.indices.minByOrNull { idx ->
                kotlin.math.abs(positionMs - resolvedTargets[idx])
            }
            val nearestDist = nearestIdx?.let { kotlin.math.abs(positionMs - resolvedTargets[it]) } ?: Int.MAX_VALUE
            val activeToleranceMs = if (hasExactPhases) {
                val span = (resolvedTargets.last() - resolvedTargets.first()).coerceAtLeast(400)
                (span / 4).coerceIn(180, 750)
            } else {
                (durationMs * 0.12f).toInt().coerceAtLeast(150)
            }

            Text(
                text = headerText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                phaseFrames.take(5).forEachIndexed { idx, bitmap ->
                    val targetMs = resolvedTargets[idx]
                    val isNear = idx == nearestIdx && nearestDist <= activeToleranceMs
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                width = if (isNear) 2.dp else 1.dp,
                                color = if (isNear) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                positionMs = targetMs
                                videoViewRef?.let { vv ->
                                    if (vv.isPlaying) {
                                        vv.pause()
                                        isPlaying = false
                                    }
                                    seekExact(vv, mediaPlayerRef, targetMs)
                                }
                            }
                            .padding(bottom = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp)
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = PHASE_LABELS.getOrElse(idx) { "Phase ${idx + 1}" },
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Text(
                            text = PHASE_LABELS.getOrElse(idx) { "P${idx + 1}" },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isNear) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                        if (hasExactPhases) {
                            Text(
                                text = formatTimeMs(targetMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isNear) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun seekExact(videoView: VideoView?, mediaPlayer: MediaPlayer?, targetMs: Int) {
    val safeMs = targetMs.coerceAtLeast(0)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mediaPlayer != null) {
        runCatching {
            mediaPlayer.seekTo(safeMs.toLong(), MediaPlayer.SEEK_CLOSEST)
            return
        }
    }
    runCatching { videoView?.seekTo(safeMs) }
}

private fun formatTimeMs(ms: Int): String {
    val totalSeconds = (ms / 1000.0)
    return String.format(Locale.US, "%.1fs", totalSeconds)
}
