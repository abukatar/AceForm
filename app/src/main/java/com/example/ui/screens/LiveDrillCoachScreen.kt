package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VoiceOverOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ai.BoneStatus
import com.example.ai.CoachSoundCuePlayer
import com.example.ai.CoachVoicePlayer
import com.example.ai.DrillRoutineMode
import com.example.ai.DrillSessionPhase
import com.example.ai.DrillSetTargetParser
import com.example.ai.DrillTrackerEvent
import com.example.ai.LiveDrillPoseEvaluator
import com.example.ai.LiveDrillSetTracker
import com.example.ai.LivePoseFeedback
import com.example.data.TrainingDrill
import com.example.ui.components.IdealFormTopic
import com.example.ui.components.IdealMotionMiniCanvas
import com.example.ui.components.resolveIdealFormSpecForDrill
import com.example.ui.components.specForTopic
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.util.concurrent.Executors
import kotlin.math.max

private const val TAG = "LiveDrillCoachScreen"

private val TOPIC_CHIPS = listOf(
    IdealFormTopic.STANCE_BALANCE to "Stance",
    IdealFormTopic.SERVE_TROPHY to "Serve Trophy",
    IdealFormTopic.SERVE_FOLLOW_THROUGH to "Serve Finish",
    IdealFormTopic.UNIT_TURN to "Torso Coil",
    IdealFormTopic.SWING_LAG to "Racket Lag",
    IdealFormTopic.CONTACT_POINT to "Contact"
)

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveDrillCoachScreen(
    drillTitle: String,
    initialTopic: IdealFormTopic,
    canLogSet: Boolean,
    onFinishAndLogSet: (Int) -> Unit,
    onBack: () -> Unit,
    drillId: Long = -1L,
    loadDrill: suspend (Long) -> TrainingDrill? = { null },
    loadHandedness: suspend (Long) -> String? = { null },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    var loadedDrill by remember(drillId) { mutableStateOf<TrainingDrill?>(null) }
    var isRightHanded by remember(drillId) { mutableStateOf(true) }
    LaunchedEffect(drillId) {
        loadedDrill = loadDrill(drillId)
        loadHandedness(drillId)?.let { handedness ->
            if (handedness.isNotBlank()) {
                isRightHanded = !handedness.contains("left", ignoreCase = true)
            }
        }
    }
    val isBackhand = remember(loadedDrill, drillTitle) {
        val contextText = "${loadedDrill?.title.orEmpty()} ${loadedDrill?.focusArea.orEmpty()} $drillTitle"
        contextText.contains("backhand", ignoreCase = true)
    }

    var activeTopic by remember(initialTopic) { mutableStateOf(initialTopic) }
    val routineSpec = remember(loadedDrill, activeTopic) {
        LiveDrillPoseEvaluator.resolveDrillRoutineSpec(loadedDrill, activeTopic)
    }

    var useFrontCamera by remember { mutableStateOf(true) }
    var soundEnabled by remember { mutableStateOf(true) }
    var voiceEnabled by remember { mutableStateOf(true) }
    var showTargetShadow by remember { mutableStateOf(true) }
    var showReferenceClip by remember { mutableStateOf(true) }
    var previewPhotoMode by remember { mutableStateOf(false) }
    var isFullScreen by remember { mutableStateOf(false) }
    var isExiting by remember { mutableStateOf(false) }

    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var feedback by remember {
        mutableStateOf(
            LivePoseFeedback(
                isBodyVisible = false,
                formScore = 0,
                isGoodForm = false,
                statusTitle = "Ready",
                coachingCue = "Stand back 6–10 ft so your whole body fits in view.",
                voiceCue = "Step back into frame"
            )
        )
    }
    var setupFeedback by remember { mutableStateOf<LivePoseFeedback?>(null) }
    var analysisSize by remember { mutableStateOf(480 to 640) }

    val setTarget = remember(loadedDrill, activeTopic) {
        DrillSetTargetParser.parse(loadedDrill)
    }
    val tracker = remember(activeTopic) {
        LiveDrillSetTracker(setTarget)
    }
    var trackerSnapshot by remember(activeTopic) {
        mutableStateOf(tracker.snapshot())
    }
    LaunchedEffect(setTarget) {
        tracker.updateTarget(setTarget)
        trackerSnapshot = tracker.snapshot()
    }

    val shouldLogOnFinish = canLogSet && !trackerSnapshot.setTarget.isWarmUp
    val exitLiveSession: (Boolean) -> Unit = { forceManualIfZero ->
        if (!isExiting) {
            val newSetsToLog = trackerSnapshot.sessionCompletedSets
            if (shouldLogOnFinish && (newSetsToLog > 0 || forceManualIfZero)) {
                isExiting = true
                onFinishAndLogSet(newSetsToLog.coerceAtLeast(1))
            } else {
                isExiting = true
                onBack()
            }
        }
    }

    BackHandler(enabled = isFullScreen) {
        isFullScreen = false
    }
    BackHandler(enabled = !isFullScreen && shouldLogOnFinish && trackerSnapshot.sessionCompletedSets > 0) {
        exitLiveSession(false)
    }

    var lastChimeMs by remember { mutableLongStateOf(0L) }
    var lastSpokenCue by remember { mutableStateOf("") }
    var lastSpokenMs by remember { mutableLongStateOf(0L) }
    var showGoodFlash by remember { mutableStateOf(false) }
    var repFlashText by remember { mutableStateOf("GOOD FORM! +1") }

    val soundPlayer = remember { CoachSoundCuePlayer() }
    val voicePlayer = remember(context) { CoachVoicePlayer(context) }
    val currentSoundEnabled by rememberUpdatedState(soundEnabled)
    val currentVoiceEnabled by rememberUpdatedState(voiceEnabled)
    DisposableEffect(voicePlayer) {
        onDispose {
            soundPlayer.release()
            voicePlayer.release()
        }
    }

    // Show Step 1 feedback/shadow during step 1 of a two-step sequence drill
    val displayedFeedback = if (
        routineSpec.mode == DrillRoutineMode.TWO_STEP_SEQUENCE &&
        !trackerSnapshot.sequenceStep1Ready &&
        setupFeedback != null
    ) {
        setupFeedback!!
    } else {
        feedback
    }

    // Reset routine progress whenever user switches drill topic, mode, or handedness
    LaunchedEffect(activeTopic, routineSpec, isRightHanded) {
        tracker.reset(setTarget)
        trackerSnapshot = tracker.snapshot()
        lastSpokenCue = ""
        voicePlayer.stop()
    }

    // Deterministic 50ms routine verification loop:
    // - Tracks reps within each set and sets toward the drill target
    // - Tolerates brief single-frame jitter (~280ms grace)
    // - Gives a 1.5s form-reset window after every rep before tracking the next rep
    // - Fires visual, chime, voice, and haptic notifications when a set completes
    val currentRawFeedback by rememberUpdatedState(feedback)
    val currentSetupFeedback by rememberUpdatedState(setupFeedback)
    val currentRoutineSpec by rememberUpdatedState(routineSpec)
    LaunchedEffect(hasCameraPermission, activeTopic, routineSpec, isRightHanded) {
        if (!hasCameraPermission) return@LaunchedEffect
        val tickMs = 50L
        while (true) {
            delay(tickMs)
            val events = tracker.tick(
                dtMs = tickMs,
                routineSpec = currentRoutineSpec,
                feedback = currentRawFeedback,
                setupFeedback = currentSetupFeedback
            )
            val updated = tracker.snapshot()
            trackerSnapshot = updated

            events.forEach { event ->
                when (event) {
                    DrillTrackerEvent.StepOneLocked -> {
                        if (currentSoundEnabled && currentVoiceEnabled) {
                            val now = SystemClock.elapsedRealtime()
                            val stepCue = when {
                                currentRoutineSpec.requireServeDriveSwing ->
                                    "Trophy loaded, drive legs and swing"
                                currentRoutineSpec.setupTopic == IdealFormTopic.SERVE_TROPHY ->
                                    "Trophy loaded, swing through and release"
                                else ->
                                    "Step one good, swing forward"
                            }
                            voicePlayer.speak(stepCue)
                            lastSpokenCue = stepCue
                            lastSpokenMs = now
                        }
                    }

                    is DrillTrackerEvent.RepCompleted -> {
                        val now = SystemClock.elapsedRealtime()
                        lastChimeMs = now
                        repFlashText = "REP ${event.repInSet}/${event.repsPerSet} ✓"
                        showGoodFlash = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (currentSoundEnabled) {
                            voicePlayer.stop()
                            soundPlayer.playGoodFormChime()
                            if (currentVoiceEnabled) {
                                val repSpeech = "Rep ${event.repInSet}, reset"
                                lastSpokenCue = repSpeech
                                lastSpokenMs = now
                                coroutineScope.launch {
                                    delay(360L)
                                    if (currentSoundEnabled && currentVoiceEnabled) {
                                        voicePlayer.speak(repSpeech)
                                    }
                                }
                            }
                        }
                    }

                    is DrillTrackerEvent.SetCompleted -> {
                        val now = SystemClock.elapsedRealtime()
                        lastChimeMs = now
                        showGoodFlash = false
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (currentSoundEnabled) {
                            voicePlayer.stop()
                            soundPlayer.playSetCompleteChime()
                            if (currentVoiceEnabled) {
                                val setSpeech = when {
                                    event.isWarmUp && event.isBonusSet ->
                                        "Bonus set complete! Great warm up."
                                    event.isWarmUp ->
                                        "Warm up complete! Great session."
                                    event.isBonusSet ->
                                        "Bonus set ${event.bonusSetsCompleted} complete! Great work."
                                    event.allTargetSetsDone ->
                                        "All ${event.targetSets} sets complete! Great work."
                                    else ->
                                        "Set ${event.completedSets} complete! Take a second to reset for set ${event.completedSets + 1}."
                                }
                                lastSpokenCue = setSpeech
                                lastSpokenMs = now
                                coroutineScope.launch {
                                    delay(520L)
                                    if (currentSoundEnabled && currentVoiceEnabled) {
                                        voicePlayer.speak(setSpeech)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Debounced spoken voice corrections so the player hears adjustments without staring at text.
    // Keyed only on enabled state & topic so frame-to-frame pose updates never cancel/starve speech.
    val currentDisplayedFeedback by rememberUpdatedState(displayedFeedback)
    val currentTrackerSnapshot by rememberUpdatedState(trackerSnapshot)
    LaunchedEffect(
        hasCameraPermission,
        voiceEnabled,
        soundEnabled,
        activeTopic
    ) {
        if (!hasCameraPermission || !voiceEnabled || !soundEnabled) {
            voicePlayer.stop()
            return@LaunchedEffect
        }
        var candidateCue = ""
        var candidateSinceMs = 0L
        while (true) {
            delay(250L)
            val now = SystemClock.elapsedRealtime()
            val snap = currentTrackerSnapshot
            // Pause corrective cues while resetting form after a rep or celebrating set completion
            if (snap.phase != DrillSessionPhase.PERFORMING || now - lastChimeMs < 1800L) {
                candidateCue = ""
                candidateSinceMs = 0L
                continue
            }

            val latest = currentDisplayedFeedback
            val spec = currentRoutineSpec
            val targetCue = if (latest.isGoodForm) {
                if (spec.mode == DrillRoutineMode.STEADY_HOLD &&
                    spec.requiredHoldMs >= 1500L &&
                    lastSpokenCue != "Hold steady"
                ) {
                    "Hold steady"
                } else {
                    ""
                }
            } else {
                latest.voiceCue
            }

            if (targetCue.isBlank()) {
                candidateCue = ""
                candidateSinceMs = 0L
                continue
            }

            if (targetCue != candidateCue) {
                candidateCue = targetCue
                candidateSinceMs = now
                continue
            }

            // Speak once the same cue has remained stable for >= 450ms and cooldown passed
            if (now - candidateSinceMs >= 450L) {
                val cooldownMs = if (candidateCue == lastSpokenCue) 6000L else 2800L
                if (now - lastSpokenMs >= cooldownMs) {
                    voicePlayer.speak(candidateCue)
                    lastSpokenCue = candidateCue
                    lastSpokenMs = now
                }
            }
        }
    }

    LaunchedEffect(showGoodFlash, lastChimeMs) {
        if (showGoodFlash) {
            delay(950L)
            showGoodFlash = false
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            if (!isFullScreen) {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.live_coach_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    setTarget.isWarmUp -> "$drillTitle • Mastered (Warm-Up)"
                                    trackerSnapshot.carriedCompletedSets > 0 && !trackerSnapshot.allTargetSetsDone ->
                                        "$drillTitle • Resuming Set ${trackerSnapshot.currentSetNumber}/${setTarget.targetSets}"
                                    else -> drillTitle
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { exitLiveSession(false) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("live_coach_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showReferenceClip = !showReferenceClip },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_ref_clip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SlowMotionVideo,
                                contentDescription = "Toggle target demo clip",
                                tint = if (showReferenceClip) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = {
                                soundEnabled = !soundEnabled
                                if (soundEnabled) {
                                    soundPlayer.playGoodFormChime()
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_sound_button")
                        ) {
                            Icon(
                                imageVector = if (soundEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = if (soundEnabled) "Mute form chime" else "Unmute form chime",
                                tint = if (soundEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (hasCameraPermission) {
                            IconButton(
                                onClick = { useFrontCamera = !useFrontCamera },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("flip_camera_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Cameraswitch,
                                    contentDescription = "Switch front or rear camera"
                                )
                            }
                            IconButton(
                                onClick = { isFullScreen = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("topbar_fullscreen_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Fullscreen,
                                    contentDescription = "Enter full screen mode"
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        }
    ) { innerPadding ->
        if (!hasCameraPermission) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 460.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(72.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Videocam,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.live_coach_permission_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.live_coach_permission_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("grant_camera_permission_button")
                    ) {
                        Icon(imageVector = Icons.Filled.Videocam, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_grant_camera))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { soundPlayer.playGoodFormChime() },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("test_chime_button")
                        ) {
                            Icon(imageVector = Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Chime", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { voicePlayer.speak("Voice coach ready") },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("test_voice_button")
                        ) {
                            Icon(imageVector = Icons.Filled.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Voice", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        } else {
            val poseDetector = remember {
                val opts = PoseDetectorOptions.Builder()
                    .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                    .build()
                PoseDetection.getClient(opts)
            }
            val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

            DisposableEffect(Unit) {
                onDispose {
                    runCatching { poseDetector.close() }
                    runCatching { analysisExecutor.shutdown() }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (!isFullScreen) {
                    // Handedness + drill focus selector pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = true,
                            onClick = { isRightHanded = !isRightHanded },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.SportsTennis,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = if (isRightHanded) "Righty" else "Lefty",
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            modifier = Modifier.testTag("live_handedness_toggle")
                        )
                        TOPIC_CHIPS.forEach { (topic, label) ->
                            FilterChip(
                                selected = activeTopic == topic,
                                enabled = trackerSnapshot.phase != DrillSessionPhase.ROUTINE_COMPLETE,
                                onClick = { activeTopic = topic },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier.testTag("live_topic_${topic.name.lowercase()}")
                            )
                        }
                    }

                    // Live Target Drill Preview (visible by default so the user always sees how to perform the drill)
                    AnimatedVisibility(visible = showReferenceClip) {
                        val spec = remember(activeTopic, loadedDrill, initialTopic) {
                            val drill = loadedDrill
                            if (drill != null && activeTopic == initialTopic) {
                                resolveIdealFormSpecForDrill(drill)
                            } else {
                                specForTopic(activeTopic)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .testTag("live_coach_preview_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 132.dp, height = 98.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { previewPhotoMode = !previewPhotoMode }
                                        .testTag("live_preview_media_toggle")
                                ) {
                                    if (previewPhotoMode) {
                                        Image(
                                            painter = painterResource(id = spec.imageRes),
                                            contentDescription = spec.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        IdealMotionMiniCanvas(
                                            topic = activeTopic,
                                            nuance = spec.nuance,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = Color.Black.copy(alpha = 0.68f),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(6.dp)
                                    ) {
                                        Text(
                                            text = if (previewPhotoMode) "Photo • Tap" else "Clip • Tap",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = spec.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = routineSpec.routineLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = loadedDrill?.successCriteria ?: spec.checkpoints.firstOrNull().orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            onClick = { previewPhotoMode = !previewPhotoMode },
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                        ) {
                                            Text(
                                                text = if (previewPhotoMode) "Show Motion" else "Show Photo",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                        Surface(
                                            onClick = { showReferenceClip = false },
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                                        ) {
                                            Text(
                                                text = "Hide",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val isResetPhase = trackerSnapshot.phase == DrillSessionPhase.REP_RESET
                val isGetReadyPhase = trackerSnapshot.phase == DrillSessionPhase.GET_READY_COUNTDOWN
                val isSetRestPhase = trackerSnapshot.phase == DrillSessionPhase.SET_COMPLETE_REST
                val isRoutineCompletePhase = trackerSnapshot.phase == DrillSessionPhase.ROUTINE_COMPLETE
                val statusHeadline = when (trackerSnapshot.phase) {
                    DrillSessionPhase.REP_RESET ->
                        "Rep ${trackerSnapshot.repInSet}/${trackerSnapshot.setTarget.repsPerSet} ✓ • Reset Form"
                    DrillSessionPhase.GET_READY_COUNTDOWN -> if (trackerSnapshot.isBonusSetActive) {
                        "Bonus Set ${trackerSnapshot.bonusSetNumber} • Get Ready"
                    } else {
                        "Get Ready • Step Back"
                    }
                    DrillSessionPhase.SET_COMPLETE_REST ->
                        "Set ${trackerSnapshot.completedSets} Complete!"
                    DrillSessionPhase.ROUTINE_COMPLETE -> when {
                        trackerSnapshot.setTarget.isWarmUp && trackerSnapshot.completedBonusSets > 0 ->
                            "Warm-Up +${trackerSnapshot.completedBonusSets} Bonus Complete!"
                        trackerSnapshot.setTarget.isWarmUp ->
                            "Warm-Up Complete!"
                        trackerSnapshot.completedBonusSets > 0 ->
                            "${trackerSnapshot.setTarget.targetSets} Sets + ${trackerSnapshot.completedBonusSets} Bonus Complete!"
                        else ->
                            "All ${trackerSnapshot.setTarget.targetSets} Sets Complete!"
                    }
                    DrillSessionPhase.PERFORMING -> displayedFeedback.statusTitle
                }
                val routineStatusText = when (trackerSnapshot.phase) {
                    DrillSessionPhase.REP_RESET -> "Reset ${trackerSnapshot.resetRemainingSecondsText}"
                    DrillSessionPhase.GET_READY_COUNTDOWN -> "Starts in ${trackerSnapshot.resetRemainingSecondsText}"
                    DrillSessionPhase.SET_COMPLETE_REST -> "Next set ${trackerSnapshot.resetRemainingSecondsText}"
                    DrillSessionPhase.ROUTINE_COMPLETE -> "Paused • ${trackerSnapshot.totalReps} reps"
                    DrillSessionPhase.PERFORMING -> when (routineSpec.mode) {
                        DrillRoutineMode.STEADY_HOLD -> String.format(
                            java.util.Locale.US,
                            "Hold %.1fs / %.1fs",
                            trackerSnapshot.holdElapsedMs / 1000f,
                            routineSpec.requiredHoldMs / 1000f
                        )
                        DrillRoutineMode.TWO_STEP_SEQUENCE -> when {
                            routineSpec.requireServeDriveSwing && trackerSnapshot.sequenceStep1Ready ->
                                "Step 1 ✓ → Drive & Swing"
                            routineSpec.setupTopic == IdealFormTopic.SERVE_TROPHY && trackerSnapshot.sequenceStep1Ready ->
                                "Step 1 ✓ → Release & Finish"
                            routineSpec.setupTopic == IdealFormTopic.SERVE_TROPHY ->
                                "Step 1/2: Load Trophy"
                            trackerSnapshot.sequenceStep1Ready ->
                                "Step 1 ✓ → Do Step 2"
                            else ->
                                "Step 1/2: Turn Sideways"
                        }
                    }
                }
                val barProgress = when (trackerSnapshot.phase) {
                    DrillSessionPhase.REP_RESET,
                    DrillSessionPhase.GET_READY_COUNTDOWN,
                    DrillSessionPhase.SET_COMPLETE_REST ->
                        (trackerSnapshot.phaseRemainingMs.toFloat() / trackerSnapshot.phaseDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                    DrillSessionPhase.ROUTINE_COMPLETE -> 1f
                    DrillSessionPhase.PERFORMING -> when (routineSpec.mode) {
                        DrillRoutineMode.STEADY_HOLD ->
                            (trackerSnapshot.holdElapsedMs.toFloat() / routineSpec.requiredHoldMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                        DrillRoutineMode.TWO_STEP_SEQUENCE -> when {
                            trackerSnapshot.sequenceStep1Ready && feedback.isGoodForm && trackerSnapshot.routineResetMessage == null -> 1f
                            trackerSnapshot.sequenceStep1Ready -> 0.5f
                            else -> (displayedFeedback.formScore / 100f * 0.45f).coerceIn(0f, 0.45f)
                        }
                    }
                }
                val activeCueText = when (trackerSnapshot.phase) {
                    DrillSessionPhase.REP_RESET ->
                        "Good rep! Take a second to reset your form for Rep ${trackerSnapshot.repInSet + 1}."
                    DrillSessionPhase.GET_READY_COUNTDOWN ->
                        "Step back into full-body frame — tracking begins in ${trackerSnapshot.resetRemainingSecondsText}."
                    DrillSessionPhase.SET_COMPLETE_REST ->
                        "Nice set! Reset your stance — Set ${trackerSnapshot.completedSets + 1} starts shortly."
                    DrillSessionPhase.ROUTINE_COMPLETE -> if (trackerSnapshot.setTarget.isWarmUp) {
                        "Warm-up complete! Choose Exit or Do Bonus Set."
                    } else if (canLogSet) {
                        "Drill complete! Choose Save & Exit or Do Bonus Set."
                    } else {
                        "Drill complete! Choose Exit or Do Bonus Set."
                    }
                    DrillSessionPhase.PERFORMING ->
                        trackerSnapshot.routineResetMessage ?: displayedFeedback.coachingCue
                }
                val finishButtonLabel = when {
                    shouldLogOnFinish && trackerSnapshot.allTargetSetsDone ->
                        "Save & Exit"
                    shouldLogOnFinish && trackerSnapshot.sessionCompletedSets > 0 ->
                        "Save (${trackerSnapshot.completedSets}/${trackerSnapshot.setTarget.targetSets})"
                    shouldLogOnFinish -> stringResource(R.string.action_finish_log_set)
                    trackerSnapshot.setTarget.isWarmUp && trackerSnapshot.allTargetSetsDone ->
                        "Exit"
                    trackerSnapshot.setTarget.isWarmUp ->
                        "Exit"
                    else -> "Exit (${trackerSnapshot.completedSets}s • ${trackerSnapshot.totalReps}r)"
                }
                val startBonusSetWithCue: () -> Unit = {
                    val now = SystemClock.elapsedRealtime()
                    lastChimeMs = now
                    tracker.startBonusSet()
                    trackerSnapshot = tracker.snapshot()
                    if (soundEnabled && voiceEnabled) {
                        val speech = "Bonus set, step back"
                        lastSpokenCue = speech
                        lastSpokenMs = now
                        voicePlayer.speak(speech)
                    }
                }

                // Live CameraX Preview + Real-Time Pose Skeleton Overlay + Feedback HUD
                val cameraShape = if (isFullScreen) RoundedCornerShape(0.dp) else RoundedCornerShape(22.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (isFullScreen) 0.dp else 12.dp,
                            vertical = if (isFullScreen) 0.dp else 6.dp
                        )
                        .clip(cameraShape)
                        .then(
                            if (isFullScreen) {
                                Modifier
                            } else {
                                Modifier.border(
                                    width = if (feedback.isGoodForm) 3.dp else 1.dp,
                                    color = if (feedback.isGoodForm) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = cameraShape
                                )
                            }
                        )
                        .background(Color.Black)
                ) {
                    CameraPosePreview(
                        useFrontCamera = useFrontCamera,
                        activeTopic = activeTopic,
                        setupTopic = routineSpec.setupTopic,
                        requireServeDriveSwing = routineSpec.requireServeDriveSwing,
                        isRightHanded = isRightHanded,
                        isBackhand = isBackhand,
                        poseDetector = poseDetector,
                        analysisExecutor = analysisExecutor,
                        lifecycleOwner = lifecycleOwner,
                        onFrameEvaluated = { eval, setupEval, w, h ->
                            feedback = eval
                            setupFeedback = setupEval
                            analysisSize = w to h
                        }
                    )

                    // Live skeleton + small-delta target shadow overlay aligned to FILL_CENTER PreviewView
                    val limeColor = MaterialTheme.colorScheme.primary
                    val adjustCoral = Color(0xFFFF7043)
                    val ghostCyan = Color(0xFF67E8F9)
                    val ghostGlow = Color(0xFF38BDF8)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (displayedFeedback.joints.isEmpty() && displayedFeedback.bones.isEmpty()) return@Canvas
                        val (imgW, imgH) = analysisSize
                        val scale = max(
                            size.width / imgW.toFloat().coerceAtLeast(1f),
                            size.height / imgH.toFloat().coerceAtLeast(1f)
                        )
                        val drawnW = imgW * scale
                        val drawnH = imgH * scale
                        val dx = (size.width - drawnW) * 0.5f
                        val dy = (size.height - drawnH) * 0.5f

                        fun toScreen(nx: Float, ny: Float): Offset =
                            Offset(dx + nx * drawnW, dy + ny * drawnH)

                        // 1. Draw small-delta target shadow ONLY for limbs needing adjustment
                        if (showTargetShadow && displayedFeedback.ghostBones.isNotEmpty()) {
                            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f)
                            val fineDash = PathEffect.dashPathEffect(floatArrayOf(8f, 10f), 0f)

                            displayedFeedback.correctionArrows.forEach { arrow ->
                                drawLine(
                                    color = ghostGlow.copy(alpha = 0.50f),
                                    start = toScreen(arrow.from.x, arrow.from.y),
                                    end = toScreen(arrow.to.x, arrow.to.y),
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    pathEffect = fineDash
                                )
                            }

                            displayedFeedback.ghostBones.forEach { ghost ->
                                val s = toScreen(ghost.start.x, ghost.start.y)
                                val e = toScreen(ghost.end.x, ghost.end.y)
                                drawLine(
                                    color = ghostGlow.copy(alpha = 0.24f),
                                    start = s,
                                    end = e,
                                    strokeWidth = 9.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                                drawLine(
                                    color = ghostCyan.copy(alpha = 0.92f),
                                    start = s,
                                    end = e,
                                    strokeWidth = 3.5.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    pathEffect = dashEffect
                                )
                            }

                            displayedFeedback.ghostJoints.forEach { targetJoint ->
                                val c = toScreen(targetJoint.x, targetJoint.y)
                                drawCircle(
                                    color = ghostCyan.copy(alpha = 0.92f),
                                    radius = 8.dp.toPx(),
                                    center = c,
                                    style = Stroke(width = 2.2.dp.toPx())
                                )
                                drawCircle(
                                    color = ghostCyan,
                                    radius = 2.5.dp.toPx(),
                                    center = c
                                )
                            }
                        }

                        // 2. Draw user's live skeleton colored per limb (Green = Good, Coral = Adjust)
                        displayedFeedback.bones.forEach { bone ->
                            val lineColor = when {
                                displayedFeedback.isGoodForm -> limeColor
                                bone.status == BoneStatus.GOOD -> limeColor
                                bone.status == BoneStatus.ADJUST -> adjustCoral
                                else -> Color.White.copy(alpha = 0.72f)
                            }
                            val strokeDp = if (bone.status == BoneStatus.ADJUST) 4.dp else 2.8.dp
                            drawLine(
                                color = lineColor,
                                start = toScreen(bone.start.x, bone.start.y),
                                end = toScreen(bone.end.x, bone.end.y),
                                strokeWidth = strokeDp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        displayedFeedback.joints.forEach { joint ->
                            drawCircle(
                                color = if (displayedFeedback.isGoodForm) limeColor else Color.White,
                                radius = 5.dp.toPx(),
                                center = toScreen(joint.x, joint.y)
                            )
                        }
                    }

                    // Bottom-left overlay legend & Target Ghost toggle pill (normal mode; full screen shows inside HUD)
                    if (!isFullScreen) {
                        Surface(
                            onClick = { showTargetShadow = !showTargetShadow },
                            shape = RoundedCornerShape(50),
                            color = Color.Black.copy(alpha = 0.68f),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_ghost_shadow_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Text(
                                    text = "Good",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFF7043))
                                )
                                Text(
                                    text = "Fix",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (showTargetShadow) Color(0xFF67E8F9) else Color.Gray
                                        )
                                )
                                Text(
                                    text = if (showTargetShadow) "Ghost On" else "Ghost Off",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (showTargetShadow) Color(0xFF67E8F9) else Color.LightGray,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        // Bottom-right Full Screen expand button right on the camera frame
                        Surface(
                            onClick = { isFullScreen = true },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.68f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("live_toggle_fullscreen_button")
                        ) {
                            Box(
                                modifier = Modifier.size(40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Fullscreen,
                                    contentDescription = "Full screen mode",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    // Top overlay badges: Set & Rep counters, quick controls (in full screen), & Form Score
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isFullScreen) {
                                Surface(
                                    onClick = { isFullScreen = false },
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.68f),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("live_exit_fullscreen_button")
                                ) {
                                    Box(
                                        modifier = Modifier.size(36.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.FullscreenExit,
                                            contentDescription = "Exit full screen mode",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            val setBadgeLabel = when {
                                trackerSnapshot.isBonusSetActive ->
                                    "Bonus ${trackerSnapshot.bonusSetNumber}"
                                trackerSnapshot.setTarget.isWarmUp && trackerSnapshot.completedBonusSets > 0 ->
                                    "Warm-Up +${trackerSnapshot.completedBonusSets} ✓"
                                trackerSnapshot.setTarget.isWarmUp && trackerSnapshot.allTargetSetsDone ->
                                    "Warm-Up ✓"
                                trackerSnapshot.setTarget.isWarmUp ->
                                    "Warm-Up"
                                trackerSnapshot.completedBonusSets > 0 && trackerSnapshot.allTargetSetsDone ->
                                    "Sets ${trackerSnapshot.setTarget.targetSets}/${trackerSnapshot.setTarget.targetSets} +${trackerSnapshot.completedBonusSets}"
                                trackerSnapshot.allTargetSetsDone ->
                                    "Sets ${trackerSnapshot.setTarget.targetSets}/${trackerSnapshot.setTarget.targetSets} ✓"
                                else ->
                                    "Set ${trackerSnapshot.currentSetNumber}/${trackerSnapshot.setTarget.targetSets}"
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (trackerSnapshot.allTargetSetsDone && !trackerSnapshot.isBonusSetActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.Black.copy(alpha = 0.68f)
                                },
                                modifier = Modifier.testTag("live_set_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.EmojiEvents,
                                        contentDescription = null,
                                        tint = if (trackerSnapshot.allTargetSetsDone && !trackerSnapshot.isBonusSetActive) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            Color(0xFFFFD54F)
                                        },
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = setBadgeLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (trackerSnapshot.allTargetSetsDone && !trackerSnapshot.isBonusSetActive) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            Color.White
                                        },
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.Black.copy(alpha = 0.68f),
                                modifier = Modifier.testTag("live_reps_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Rep ${trackerSnapshot.repInSet}/${trackerSnapshot.setTarget.repsPerSet}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isFullScreen) {
                                Surface(
                                    onClick = { useFrontCamera = !useFrontCamera },
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.68f),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("fullscreen_flip_camera_button")
                                ) {
                                    Box(
                                        modifier = Modifier.size(36.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Cameraswitch,
                                            contentDescription = "Switch front or rear camera",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (displayedFeedback.isGoodForm) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.Black.copy(alpha = 0.68f)
                                }
                            ) {
                                Text(
                                    text = when {
                                        displayedFeedback.isBodyVisible -> "${displayedFeedback.formScore}/100"
                                        displayedFeedback.joints.isNotEmpty() -> "Adjust Frame"
                                        else -> "Scanning…"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (displayedFeedback.isGoodForm) MaterialTheme.colorScheme.onPrimary else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    // Bounded Drill Complete Choice Modal (pauses tracking and waits for user to choose Exit or Bonus Set)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isRoutineCompletePhase,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.56f))
                                .clickable(enabled = true, onClick = {}),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                                shadowElevation = 8.dp,
                                modifier = Modifier
                                    .padding(horizontal = 20.dp)
                                    .testTag("routine_complete_banner")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .widthIn(max = 350.dp)
                                        .padding(horizontal = 20.dp, vertical = 20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(54.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Filled.EmojiEvents,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(30.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = statusHeadline.uppercase(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.Center
                                    )
                                    val completionSummary = when {
                                        trackerSnapshot.setTarget.isWarmUp ->
                                            "${trackerSnapshot.totalReps} good reps finished. Choose to exit or add a bonus set."
                                        trackerSnapshot.completedBonusSets > 0 ->
                                            "${trackerSnapshot.totalReps} good reps completed this session (${trackerSnapshot.completedSets}/${trackerSnapshot.setTarget.targetSets} + ${trackerSnapshot.completedBonusSets} bonus). Exit or add another bonus set?"
                                        trackerSnapshot.carriedCompletedSets > 0 ->
                                            "Completed ${trackerSnapshot.sessionCompletedSets} more ${if (trackerSnapshot.sessionCompletedSets == 1) "set" else "sets"} (${trackerSnapshot.totalReps} reps) to finish ${trackerSnapshot.completedSets}/${trackerSnapshot.setTarget.targetSets} sets. Exit or do a bonus set?"
                                        else ->
                                            "${trackerSnapshot.totalReps} good reps completed across ${trackerSnapshot.completedSets} sets. Exit or do a bonus set?"
                                    }
                                    Text(
                                        text = completionSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Button(
                                        onClick = { exitLiveSession(true) },
                                        shape = RoundedCornerShape(50),
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("routine_finish_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = if (shouldLogOnFinish) "Save & Exit" else "Exit",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = startBonusSetWithCue,
                                        shape = RoundedCornerShape(50),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("do_bonus_set_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (trackerSnapshot.completedBonusSets > 0) {
                                                "Do Another Bonus Set"
                                            } else {
                                                "Do Bonus Set (+1 Set)"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Intermediate Set Complete Notification Banner (between Set 1 -> 2 -> 3)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isSetRestPhase,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                            shadowElevation = 8.dp,
                            modifier = Modifier.testTag("set_complete_banner")
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 340.dp)
                                    .padding(horizontal = 20.dp, vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.EmojiEvents,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "SET ${trackerSnapshot.completedSets} OF ${trackerSnapshot.setTarget.targetSets} COMPLETE!",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Reset your form — Set ${trackerSnapshot.completedSets + 1} starts in ${trackerSnapshot.resetRemainingSecondsText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                OutlinedButton(
                                    onClick = {
                                        tracker.skipRestAndStartNextSet()
                                        trackerSnapshot = tracker.snapshot()
                                    },
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(44.dp)
                                        .minimumInteractiveComponentSize()
                                        .testTag("skip_set_rest_button")
                                ) {
                                    Text(
                                        text = "Start Set ${trackerSnapshot.completedSets + 1}",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }

                    // Brief 2-second Get Ready banner after tapping Do Bonus Set or Restart
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isGetReadyPhase,
                        modifier = Modifier
                            .align(Alignment.Center)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.Black.copy(alpha = 0.82f),
                            border = BorderStroke(1.5.dp, Color(0xFF67E8F9)),
                            modifier = Modifier.testTag("get_ready_banner")
                        ) {
                            Text(
                                text = "STEP BACK • ${trackerSnapshot.resetRemainingSecondsText}",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color(0xFF67E8F9),
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                            )
                        }
                    }

                    // Celebratory center pulse badge when a good rep chime fires
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showGoodFlash && !isSetRestPhase && !isRoutineCompletePhase && !isGetReadyPhase,
                        modifier = Modifier
                            .align(Alignment.Center)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                            modifier = Modifier.testTag("rep_complete_flash")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SportsTennis,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                                Text(
                                    text = repFlashText,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    // Floating compact coaching HUD at bottom when in Full Screen mode
                    if (isFullScreen) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = statusHeadline,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            isResetPhase || isGetReadyPhase -> Color(0xFF67E8F9)
                                            isSetRestPhase || isRoutineCompletePhase || displayedFeedback.isGoodForm ->
                                                MaterialTheme.colorScheme.primary
                                            else -> Color.White
                                        },
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (soundEnabled) routineStatusText else "$routineStatusText • Muted",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            isResetPhase || isGetReadyPhase -> Color(0xFF67E8F9)
                                            isSetRestPhase || isRoutineCompletePhase || trackerSnapshot.holdElapsedMs > 0L || trackerSnapshot.sequenceStep1Ready ->
                                                MaterialTheme.colorScheme.primary
                                            else -> Color.LightGray
                                        },
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                LinearProgressIndicator(
                                    progress = { barProgress },
                                    color = when {
                                        isResetPhase || isGetReadyPhase -> Color(0xFF67E8F9)
                                        isSetRestPhase || isRoutineCompletePhase || displayedFeedback.isGoodForm || trackerSnapshot.sequenceStep1Ready ->
                                            MaterialTheme.colorScheme.primary
                                        else -> Color(0xFFFFB74D)
                                    },
                                    trackColor = Color.White.copy(alpha = 0.2f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(50))
                                )

                                Text(
                                    text = activeCueText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when {
                                        isResetPhase || isGetReadyPhase -> Color(0xFF67E8F9)
                                        trackerSnapshot.routineResetMessage != null && trackerSnapshot.phase == DrillSessionPhase.PERFORMING ->
                                            Color(0xFFFF8A80)
                                        else -> Color.White.copy(alpha = 0.88f)
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        onClick = { isRightHanded = !isRightHanded },
                                        shape = RoundedCornerShape(50),
                                        color = Color.White.copy(alpha = 0.14f),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("fullscreen_handedness_button")
                                    ) {
                                        Text(
                                            text = if (isRightHanded) "Righty" else "Lefty",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }

                                    Surface(
                                        onClick = { showTargetShadow = !showTargetShadow },
                                        shape = RoundedCornerShape(50),
                                        color = Color.White.copy(alpha = 0.14f),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("fullscreen_ghost_button")
                                    ) {
                                        Text(
                                            text = if (showTargetShadow) "Ghost On" else "Ghost Off",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (showTargetShadow) Color(0xFF67E8F9) else Color.LightGray,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }

                                    Surface(
                                        onClick = {
                                            voiceEnabled = !voiceEnabled
                                            if (voiceEnabled && soundEnabled) {
                                                voicePlayer.speak("Voice coach on")
                                                lastSpokenMs = SystemClock.elapsedRealtime()
                                                lastSpokenCue = "Voice coach on"
                                            } else {
                                                voicePlayer.stop()
                                            }
                                        },
                                        shape = RoundedCornerShape(50),
                                        color = if (voiceEnabled) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                                        } else {
                                            Color.White.copy(alpha = 0.14f)
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("fullscreen_voice_button")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (voiceEnabled) Icons.Filled.RecordVoiceOver else Icons.Filled.VoiceOverOff,
                                                contentDescription = if (voiceEnabled) "Mute voice cues" else "Enable voice cues",
                                                tint = if (voiceEnabled) MaterialTheme.colorScheme.primary else Color.LightGray,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = if (voiceEnabled) "Voice" else "Silent",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color.White
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.weight(1f))

                                    Button(
                                        onClick = { exitLiveSession(true) },
                                        shape = RoundedCornerShape(50),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier
                                            .height(40.dp)
                                            .minimumInteractiveComponentSize()
                                            .testTag("fullscreen_done_button")
                                    ) {
                                        Text(
                                            text = finishButtonLabel,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Live Coaching Telemetry & Finish Bar (hidden in Full Screen mode)
                if (!isFullScreen) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = statusHeadline,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isResetPhase || isGetReadyPhase -> Color(0xFF00838F)
                                        isSetRestPhase || isRoutineCompletePhase || displayedFeedback.isGoodForm ->
                                            MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (soundEnabled) routineStatusText else "$routineStatusText • Muted",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        isResetPhase || isGetReadyPhase -> Color(0xFF00838F)
                                        isSetRestPhase || isRoutineCompletePhase || trackerSnapshot.holdElapsedMs > 0L || trackerSnapshot.sequenceStep1Ready ->
                                            MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            LinearProgressIndicator(
                                progress = { barProgress },
                                color = when {
                                    isResetPhase || isGetReadyPhase -> Color(0xFF00ACC1)
                                    isSetRestPhase || isRoutineCompletePhase || displayedFeedback.isGoodForm || trackerSnapshot.sequenceStep1Ready ->
                                        MaterialTheme.colorScheme.primary
                                    else -> Color(0xFFFFB74D)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50))
                            )

                            Text(
                                text = activeCueText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = when {
                                    isResetPhase || isGetReadyPhase -> Color(0xFF00838F)
                                    trackerSnapshot.routineResetMessage != null && trackerSnapshot.phase == DrillSessionPhase.PERFORMING ->
                                        MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { soundPlayer.playGoodFormChime() },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("live_test_chime_button")
                                ) {
                                    Icon(imageVector = Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Chime", maxLines = 1)
                                }

                                OutlinedButton(
                                    onClick = {
                                        voiceEnabled = !voiceEnabled
                                        if (voiceEnabled && soundEnabled) {
                                            voicePlayer.speak("Voice coach on")
                                            lastSpokenMs = SystemClock.elapsedRealtime()
                                            lastSpokenCue = "Voice coach on"
                                        } else {
                                            voicePlayer.stop()
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (voiceEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (voiceEnabled) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                        } else {
                                            Color.Transparent
                                        }
                                    ),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("live_toggle_voice_button")
                                ) {
                                    Icon(
                                        imageVector = if (voiceEnabled) Icons.Filled.RecordVoiceOver else Icons.Filled.VoiceOverOff,
                                        contentDescription = if (voiceEnabled) "Mute voice cues" else "Enable voice cues",
                                        tint = if (voiceEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (voiceEnabled) "Voice" else "Silent", maxLines = 1)
                                }

                                Button(
                                    onClick = { exitLiveSession(true) },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("live_finish_button")
                                ) {
                                    Text(
                                        text = finishButtonLabel,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraPosePreview(
    useFrontCamera: Boolean,
    activeTopic: IdealFormTopic,
    setupTopic: IdealFormTopic?,
    requireServeDriveSwing: Boolean,
    isRightHanded: Boolean,
    isBackhand: Boolean,
    poseDetector: com.google.mlkit.vision.pose.PoseDetector,
    analysisExecutor: java.util.concurrent.ExecutorService,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onFrameEvaluated: (LivePoseFeedback, LivePoseFeedback?, Int, Int) -> Unit
) {
    val context = LocalContext.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    var latestTopic by remember { mutableStateOf(activeTopic) }
    latestTopic = activeTopic
    var latestSetupTopic by remember { mutableStateOf(setupTopic) }
    latestSetupTopic = setupTopic
    var latestServeDriveSwing by remember { mutableStateOf(requireServeDriveSwing) }
    latestServeDriveSwing = requireServeDriveSwing
    var latestFront by remember { mutableStateOf(useFrontCamera) }
    latestFront = useFrontCamera
    var latestRightHanded by remember { mutableStateOf(isRightHanded) }
    latestRightHanded = isRightHanded
    var latestBackhand by remember { mutableStateOf(isBackhand) }
    latestBackhand = isBackhand

    DisposableEffect(useFrontCamera, lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)

        cameraProviderFuture.addListener({
            runCatching {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    val mediaImage = imageProxy.image
                    if (mediaImage == null) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    val rotation = imageProxy.imageInfo.rotationDegrees
                    val uprightW = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
                    val uprightH = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height
                    val inputImage = InputImage.fromMediaImage(mediaImage, rotation)

                    poseDetector.process(inputImage)
                        .addOnSuccessListener { pose ->
                            val landmarks = LiveDrillPoseEvaluator.extractNormalizedLandmarks(
                                pose = pose,
                                imageWidth = uprightW,
                                imageHeight = uprightH,
                                mirrorX = latestFront
                            )
                            val eval = if (latestServeDriveSwing) {
                                LiveDrillPoseEvaluator.evaluateServeDriveLaunch(
                                    landmarks = landmarks,
                                    isRightHanded = latestRightHanded
                                )
                            } else {
                                LiveDrillPoseEvaluator.evaluate(
                                    topic = latestTopic,
                                    landmarks = landmarks,
                                    isRightHanded = latestRightHanded,
                                    isBackhand = latestBackhand
                                )
                            }
                            val setupEval = latestSetupTopic?.let {
                                LiveDrillPoseEvaluator.evaluate(
                                    topic = it,
                                    landmarks = landmarks,
                                    isRightHanded = latestRightHanded,
                                    isBackhand = latestBackhand
                                )
                            }
                            mainExecutor.execute {
                                onFrameEvaluated(eval, setupEval, uprightW, uprightH)
                            }
                        }
                        .addOnFailureListener { e ->
                            Log.w(TAG, "Pose detection failed on frame", e)
                        }
                        .addOnCompleteListener {
                            imageProxy.close()
                        }
                }

                val selector = if (useFrontCamera && cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
            }.onFailure { e ->
                Log.e(TAG, "Failed to bind CameraX use cases", e)
            }
        }, mainExecutor)

        onDispose {
            runCatching {
                cameraProviderFuture.get().unbindAll()
            }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize()
    )
}
