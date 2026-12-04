package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import java.util.Locale

private const val PHASE_TAG = "SwingPhaseDetector"

/**
 * Normalized pose telemetry sampled from a single video frame.
 * Coordinates are normalized to [0f, 1f] of the frame width/height (Y increases downward).
 */
data class PoseFrameSample(
    val timeMs: Long,
    val bodyVisible: Boolean,
    val hipCenterX: Float = 0.5f,
    val hipCenterY: Float = 0.55f,
    val shoulderCenterX: Float = 0.5f,
    val shoulderCenterY: Float = 0.35f,
    val torsoHeight: Float = 0.20f,
    val domWristX: Float = 0.5f,
    val domWristY: Float = 0.50f,
    val domWristVisible: Boolean = false,
    val domElbowY: Float = 0.45f,
    val domElbowVisible: Boolean = false,
    val nonDomWristX: Float = 0.5f,
    val nonDomWristY: Float = 0.50f,
    val nonDomWristVisible: Boolean = false,
    val kneeBendRatio: Float = 0f,
    val shoulderWidthRatio: Float = 0.5f,
    /** Pixel-space anatomical minimum knee angle in degrees (~175° straight, ~125° deep athletic bend). */
    val minKneeAngleDeg: Float? = null,
    /** Pixel-space anatomical hitting-arm elbow angle in degrees (~90° trophy/drop, ~170° full contact reach). */
    val domElbowAngleDeg: Float? = null,
    /** True when at least one knee + ankle pair is visible inside the frame (false during close-up camera setup). */
    val lowerBodyVisible: Boolean = true,
    /** True when head landmarks (nose/ears) are visible inside the frame (false when head is cropped near lens). */
    val headVisible: Boolean = true
) {
    /** Positive when dominant wrist is ABOVE shoulder center (measured in torso lengths). */
    val domWristAboveShoulder: Float
        get() = if (bodyVisible && domWristVisible && torsoHeight > 0.04f) {
            (shoulderCenterY - domWristY) / torsoHeight
        } else {
            -1f
        }

    /** Positive when dominant elbow is ABOVE shoulder center (high at true overhead contact, near 0 in Trophy). */
    val domElbowAboveShoulder: Float
        get() = if (bodyVisible && domElbowVisible && torsoHeight > 0.04f) {
            (shoulderCenterY - domElbowY) / torsoHeight
        } else {
            -0.5f
        }

    /** Positive when non-dominant (tossing) wrist is ABOVE shoulder center (high in Trophy, low/tucked at Contact). */
    val nonDomWristAboveShoulder: Float
        get() = if (bodyVisible && nonDomWristVisible && torsoHeight > 0.04f) {
            (shoulderCenterY - nonDomWristY) / torsoHeight
        } else {
            -1f
        }

    /** Dominant wrist position relative to hips (invariant to player walking across the frame). */
    val domWristRelX: Float
        get() = if (torsoHeight > 0.04f) (domWristX - hipCenterX) / torsoHeight else 0f

    val domWristRelY: Float
        get() = if (torsoHeight > 0.04f) (domWristY - hipCenterY) / torsoHeight else 0f
}

/**
 * Objective on-device kinematic measurements extracted from ML Kit Pose landmarks across the active swing.
 * Passed to the AI coach alongside crisp individual frames to prevent vague/compressed scoring.
 */
data class SwingBiomechanicsTelemetry(
    val isServeLike: Boolean,
    val cameraViewHint: String = "unknown",
    val trophyKneeAngleDeg: Int?,
    val contactKneeAngleDeg: Int?,
    val legDriveExtensionDeg: Int?,
    val hipDropTorso: Float? = null,
    val hipUpwardDriveTorso: Float? = null,
    val trophyHoldDurationMs: Long,
    val coilToLagMs: Long = 0L,
    val trophyDomElbowAngleDeg: Int? = null,
    val trophyMaxRaisedElbowDeg: Int? = null,
    val hasVerifiedFlagpoleTrophy: Boolean = false,
    val maxTossArmHeightTorso: Float?,
    val racketDropWhipGainTorso: Float?,
    val contactHeightTorso: Float?,
    val contactElbowAngleDeg: Int?,
    val tossingArmTuckedAtContact: Boolean?,
    val finishDownwardDropTorso: Float?,
    val finishCrossBodySweepTorso: Float?,
    val lagToContactMs: Long
) {
    fun toPromptSummary(): String = buildString {
        appendLine("On-device timing context (judge ALL body shapes, arm bend, knee load, racket drop, contact, and follow-through STRICTLY with your own eyes from the video and freeze-frames — never assume a fault from timing alone):")
        appendLine("- Estimated camera angle: $cameraViewHint (remember 2D front view foreshortens knee bend & forward arm reach, while 2D side view exaggerates knee silhouette — judge true 3D athleticism equally across all camera angles)")
        if (isServeLike) {
            appendLine("- Detected serve timing: ~${trophyHoldDurationMs}ms raised-arm Trophy window, ${coilToLagMs}ms from Trophy to Lag, ${lagToContactMs}ms from Lag to Contact")
            if (hasVerifiedFlagpoleTrophy) {
                appendLine("- Pose check: hitting arm extended nearly straight overhead (flagpole lift) during Trophy—verify elbow bend visually across BOTH Early Trophy and Peak Trophy frames before rating Trophy shape")
            }
        } else {
            appendLine("- Detected swing timing: ${coilToLagMs}ms from Coil to Lag, ${lagToContactMs}ms from Lag to Contact")
        }
        if (hipDropTorso != null && hipUpwardDriveTorso != null) {
            appendLine(
                String.format(
                    Locale.US,
                    "- Vertical center-of-mass motion (camera-invariant): hip drop %.2f torso-lengths in load, upward rise +%.2f torso-lengths into contact",
                    hipDropTorso,
                    hipUpwardDriveTorso
                )
            )
        }
    }.trimEnd()
}

/**
 * Result of automatic active-swing window and 5-phase detection:
 * [Ready, Coil, Lag, Contact, Finish].
 */
data class DetectedSwingPhases(
    val windowStartMs: Long,
    val windowEndMs: Long,
    val readyMs: Long,
    val coilMs: Long,
    val lagMs: Long,
    val contactMs: Long,
    val finishMs: Long,
    val detectedServeLike: Boolean,
    val usedPoseDetection: Boolean,
    val telemetry: SwingBiomechanicsTelemetry? = null
) {
    val phaseTimestampsMs: List<Long>
        get() = listOf(readyMs, coilMs, lagMs, contactMs, finishMs)
}

object SwingPhaseDetector {

    /**
     * Pure biomechanical phase detector operating on sampled [PoseFrameSample]s.
     * Strips walking lead-in/lead-out by measuring wrist motion RELATIVE to the player's hips,
     * and cleanly separates a patient Trophy Pose hold (tossing arm UP, sustained hold) from
     * true overhead Contact (arm extended UP, tossing arm TUCKED DOWN, followed immediately by
     * rapid downward cross-body follow-through).
     */
    fun detectPhasesFromSamples(
        samples: List<PoseFrameSample>,
        durationMs: Long,
        requestedStroke: String = "Auto-Detect"
    ): DetectedSwingPhases {
        val safeDuration = durationMs.coerceAtLeast(1000L)
        val sorted = samples.sortedBy { it.timeMs }
        val visible = sorted.filter { it.bodyVisible && it.domWristVisible }

        if (visible.size < 3) {
            return fallbackPhases(safeDuration, requestedStroke)
        }

        val strokeLower = requestedStroke.lowercase()
        val explicitlyServe = strokeLower.contains("serve") || strokeLower.contains("overhead")
        val explicitlyGroundstroke = strokeLower.contains("forehand") ||
            strokeLower.contains("backhand") ||
            strokeLower.contains("volley")

        // Compute relative wrist velocity, lateral walking speed, AND depth walking (scale change)
        val relSpeeds = FloatArray(visible.size)
        val hipWalkSpeeds = FloatArray(visible.size)
        val scaleChangeSpeeds = FloatArray(visible.size)
        for (i in visible.indices) {
            val prev = visible[(i - 1).coerceAtLeast(0)]
            val next = visible[(i + 1).coerceAtMost(visible.lastIndex)]
            val dtSec = ((next.timeMs - prev.timeMs) / 1000f).coerceAtLeast(0.05f)
            val dRelWrist = hypot(
                (next.domWristRelX - prev.domWristRelX).toDouble(),
                (next.domWristRelY - prev.domWristRelY).toDouble()
            ).toFloat()
            relSpeeds[i] = dRelWrist / dtSec

            val dHip = abs(next.hipCenterX - prev.hipCenterX) / visible[i].torsoHeight.coerceAtLeast(0.08f)
            hipWalkSpeeds[i] = dHip / dtSec

            scaleChangeSpeeds[i] = abs(next.torsoHeight - prev.torsoHeight) / dtSec
        }

        // Baseline full-body scale (ignores huge close-up torso frames when pressing Start/Stop on phone!)
        val fullBodyFrames = visible.filter { it.lowerBodyVisible && it.headVisible }
        val hasFullBodyClip = fullBodyFrames.size >= 3
        val scaleReferencePool = if (hasFullBodyClip) fullBodyFrames else visible
        val sortedTorsoHeights = scaleReferencePool.map { it.torsoHeight }.sorted()
        val baselineTorsoH = sortedTorsoHeights[sortedTorsoHeights.size / 2].coerceAtLeast(0.10f)
        val hasMiddleFullBody = hasFullBodyClip && fullBodyFrames.any {
            it.timeMs in 1200L..(safeDuration - 800L).coerceAtLeast(1200L)
        }

        val maxOverheadLift = scaleReferencePool.maxOf { it.domWristAboveShoulder }
        val isServeLike = explicitlyServe || (!explicitlyGroundstroke && maxOverheadLift >= 0.42f)

        // Score every visible frame for TRUE "peak contact / acceleration" likelihood
        var bestIdx = visible.size / 2
        var bestScore = Float.NEGATIVE_INFINITY
        for (i in visible.indices) {
            val s = visible[i]
            val speed = relSpeeds[i].coerceAtMost(14f)
            val walkPenalty = (hipWalkSpeeds[i] - 0.55f).coerceAtLeast(0f) * 1.4f
            val edgePenalty = if (s.hipCenterX < 0.14f || s.hipCenterX > 0.86f) 2.5f else 0f

            // Reject camera setup/teardown close-ups (cropped legs/head, oversized torso, rapid depth walk)
            val closeUpScalePenalty = if (s.torsoHeight > baselineTorsoH * 1.42f || (hasFullBodyClip && s.torsoHeight > 0.36f)) {
                8.5f
            } else {
                0f
            }
            val missingLowerBodyPenalty = if (hasFullBodyClip && !s.lowerBodyVisible) 6.5f else 0f
            val missingHeadPenalty = if (hasFullBodyClip && !s.headVisible) 4.5f else 0f
            val depthWalkPenalty = (scaleChangeSpeeds[i] - 0.08f).coerceAtLeast(0f) * 18.0f
            val cameraTapBoundaryPenalty = if (safeDuration >= 4500L && hasMiddleFullBody) {
                when {
                    s.timeMs < 1100L -> 5.5f
                    s.timeMs > safeDuration - 700L -> 4.0f
                    else -> 0f
                }
            } else {
                0f
            }
            val nonSwingPenalty = closeUpScalePenalty +
                missingLowerBodyPenalty +
                missingHeadPenalty +
                depthWalkPenalty +
                cameraTapBoundaryPenalty

            val score = if (isServeLike) {
                val overheadLift = s.domWristAboveShoulder.coerceAtLeast(-0.5f)
                val elbowLift = if (s.domElbowVisible) s.domElbowAboveShoulder.coerceAtLeast(-0.3f) else 0f

                // KEY DISCRIMINATOR #1: During Trophy Pose, the tossing arm is raised HIGH (> +0.22).
                // At true Contact, the tossing arm has pulled down into the ribs (< +0.15).
                val trophyTossArmPenalty = if (s.nonDomWristVisible && s.nonDomWristAboveShoulder > 0.22f) {
                    (s.nonDomWristAboveShoulder - 0.22f) * 3.8f
                } else {
                    0f
                }

                // KEY DISCRIMINATOR #2: True Contact is IMMEDIATELY followed (within 110..550ms) by a
                // sharp downward follow-through plunge of the dominant wrist below shoulder height!
                val afterWindow = visible.filter {
                    it.timeMs in (s.timeMs + 110L)..(s.timeMs + 550L) &&
                        (!hasFullBodyClip || it.lowerBodyVisible)
                }
                val lowestAfter = afterWindow.minOfOrNull { it.domWristAboveShoulder }
                val followThroughPlunge = if (lowestAfter != null) {
                    (s.domWristAboveShoulder - lowestAfter).coerceIn(0f, 2.6f)
                } else {
                    0f
                }

                // KEY DISCRIMINATOR #3: Immediately BEFORE true Contact (70..360ms prior), the wrist
                // accelerated UPWARD out of the racket drop/lag.
                val beforeWindow = visible.filter {
                    it.timeMs in (s.timeMs - 360L)..(s.timeMs - 70L) &&
                        (!hasFullBodyClip || it.lowerBodyVisible)
                }
                val lowestBefore = beforeWindow.minOfOrNull { it.domWristAboveShoulder }
                val upwardLaunchGain = if (lowestBefore != null) {
                    (s.domWristAboveShoulder - lowestBefore).coerceIn(0f, 2.0f)
                } else {
                    0f
                }

                // KEY DISCRIMINATOR #4: Real serves have a prior ball-toss / Trophy lift (140..1900ms before contact).
                // Tapping Start Record on the phone at 0.7s has NO prior tossing-arm raise!
                val tossWindow = visible.filter {
                    it.timeMs in (s.timeMs - 1900L)..(s.timeMs - 140L) &&
                        (!hasFullBodyClip || (it.lowerBodyVisible && it.headVisible))
                }
                val maxPriorToss = tossWindow
                    .filter { it.nonDomWristVisible }
                    .maxOfOrNull { it.nonDomWristAboveShoulder }
                val priorTossConfirmation = when {
                    maxPriorToss != null && maxPriorToss > 0.20f -> 3.2f
                    maxPriorToss != null && maxPriorToss > 0.0f -> 1.2f
                    tossWindow.isEmpty() && s.timeMs < 1400L -> -3.5f
                    else -> -1.5f
                }

                val contactExtensionBonus = if (overheadLift > 0.45f && s.domElbowAngleDeg != null) {
                    ((s.domElbowAngleDeg - 125f) / 50f).coerceIn(0f, 1.2f) * 1.1f
                } else {
                    0f
                }

                overheadLift * 3.6f +
                    elbowLift * 2.2f +
                    followThroughPlunge * 2.6f +
                    upwardLaunchGain * 1.4f +
                    contactExtensionBonus +
                    priorTossConfirmation +
                    speed * 0.45f -
                    trophyTossArmPenalty -
                    walkPenalty -
                    edgePenalty -
                    nonSwingPenalty
            } else {
                // Groundstroke / volley contact is dominated by explosive wrist whip relative to hips
                val nonLowBonus = if (s.domWristY < s.hipCenterY + s.torsoHeight * 0.35f) 0.8f else 0f
                speed * 1.35f + nonLowBonus - walkPenalty - edgePenalty - nonSwingPenalty
            }

            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }

        val contactSample = visible[bestIdx]
        val contactMs = contactSample.timeMs

        // Refine Lag, Coil, Ready, and Finish strictly around the detected Contact moment
        val lagMs: Long
        val coilMs: Long
        val readyMs: Long
        val finishMs: Long

        if (isServeLike) {
            // 1. Lag / Racket Drop: 95ms..390ms BEFORE contact where hitting elbow is raised & tightly folded behind head/back
            //    while the racket head drops down (captures faster confident drops at ~100-140ms without collapsing onto Contact).
            val tightLagCandidates = visible.filter {
                it.timeMs in (contactMs - 390L)..(contactMs - 95L) &&
                    (!hasFullBodyClip || it.lowerBodyVisible)
            }
            val lagCandidates = tightLagCandidates.ifEmpty {
                visible.filter { it.timeMs in (contactMs - 460L)..(contactMs - 85L) }
            }
            lagMs = lagCandidates
                .minByOrNull { s ->
                    val elbowDropPenalty = if (s.domElbowVisible) (s.domElbowY - s.shoulderCenterY) * 0.65f else 0f
                    val elbowAngleTerm = s.domElbowAngleDeg?.let { deg ->
                        ((deg - 70f) / 100f).coerceIn(-0.3f, 1.1f) * 0.95f
                    } ?: 0f
                    val isDeepFoldedDrop = s.domElbowAngleDeg != null && s.domElbowAngleDeg <= 92f
                    // Only penalize sky-high tossing arm when NOT already in a tightly folded behind-the-back drop
                    val stillInTrophyPenalty = if (!isDeepFoldedDrop && s.nonDomWristVisible && s.nonDomWristAboveShoulder > 0.58f) {
                        (s.nonDomWristAboveShoulder - 0.58f) * 1.4f
                    } else {
                        0f
                    }
                    s.domWristAboveShoulder + elbowDropPenalty + elbowAngleTerm + stillInTrophyPenalty
                }
                ?.timeMs
                ?: (contactMs - 220L).coerceAtLeast(0L)

            // 2. Coil / Trophy Pose: 200ms..1150ms BEFORE lag where tossing arm is raised high AND knees are loaded.
            // Keeps coilMs inside the true Trophy hold (not the late pre-drop elbow fold right before Lag), and
            // does NOT penalize a straight-up overhead flagpole arm so straight-arm Trophy faults are never hidden!
            val coilCandidates = visible.filter { it.timeMs in (lagMs - 1150L)..(lagMs - 200L) }
                .ifEmpty { visible.filter { it.timeMs in (lagMs - 1150L)..(lagMs - 150L) } }
            coilMs = coilCandidates
                .maxByOrNull { s ->
                    val tossLift = s.nonDomWristAboveShoulder.coerceAtLeast(-0.5f)
                    val racketPrep = if (s.domWristAboveShoulder >= 0.0f) 0.65f else 0f
                    // Slight preference for the core Trophy hold (~450ms before Lag)
                    val timingBonus = 0.25f * (1f - abs(s.timeMs - (lagMs - 450L)) / 800f).coerceIn(0f, 1f)
                    tossLift * 2.4f + s.kneeBendRatio * 1.7f + racketPrep + timingBonus
                }
                ?.timeMs
                ?: (lagMs - 500L).coerceAtLeast(0L)

            // 3. Ready / Pre-Toss Stance: search up to 2.4s BEFORE Trophy for the last calm stance
            // BEFORE either arm lifts above shoulder height (avoids landing mid-toss when racket is already up!)
            val preTossCandidates = visible.filter {
                it.timeMs in (coilMs - 2400L)..(coilMs - 280L) &&
                    (!it.nonDomWristVisible || it.nonDomWristAboveShoulder < 0.02f) &&
                    it.domWristAboveShoulder < 0.05f
            }
            readyMs = if (preTossCandidates.isNotEmpty()) {
                // Pick the latest calm pre-toss frame right as the player initiates the serve
                preTossCandidates.maxByOrNull { it.timeMs }!!.timeMs
            } else {
                val broadReady = visible.filter { it.timeMs in (coilMs - 2200L)..(coilMs - 300L) }
                broadReady
                    .minByOrNull { s ->
                        val tossHeight = if (s.nonDomWristVisible) s.nonDomWristAboveShoulder else 0f
                        tossHeight * 2.0f + s.domWristAboveShoulder * 1.4f
                    }
                    ?.timeMs
                    ?: (coilMs - 700L).coerceAtLeast(0L)
            }

            // 4. Finish / Cross-Hip Follow-Through: 260ms..950ms AFTER contact where dominant wrist sweeps down & across hip
            val finishCandidates = visible.filter { it.timeMs in (contactMs + 260L)..(contactMs + 950L) }
            finishMs = finishCandidates
                .maxByOrNull { s ->
                    val droppedDown = (s.domWristY - s.shoulderCenterY) / s.torsoHeight.coerceAtLeast(0.08f)
                    val crossSweep = abs(s.domWristRelX - contactSample.domWristRelX).coerceIn(0f, 2.2f)
                    val nearIdealDelay = (1f - abs(s.timeMs - (contactMs + 560L)) / 520f).coerceIn(0f, 1f)
                    droppedDown * 1.9f + crossSweep * 0.7f + nearIdealDelay
                }
                ?.timeMs
                ?: (contactMs + 580L).coerceAtMost(safeDuration)
        } else {
            // Groundstroke Lag: 90ms..360ms before contact
            val lagCandidates = visible.filter { it.timeMs in (contactMs - 360L)..(contactMs - 90L) }
            lagMs = lagCandidates
                .minByOrNull { abs(it.timeMs - (contactMs - 200L)) }
                ?.timeMs
                ?: (contactMs - 200L).coerceAtLeast(0L)

            // Unit Turn / Coil: 180ms..680ms before lag (narrowest apparent shoulder width = sideways coil)
            val coilCandidates = visible.filter { it.timeMs in (lagMs - 680L)..(lagMs - 180L) }
            coilMs = coilCandidates
                .minByOrNull { it.shoulderWidthRatio }
                ?.timeMs
                ?: (lagMs - 380L).coerceAtLeast(0L)

            // Ready Stance: 260ms..820ms before coil
            val readyCandidates = visible.filter { it.timeMs in (coilMs - 820L)..(coilMs - 260L) }
            readyMs = readyCandidates
                .minByOrNull { abs(it.timeMs - (coilMs - 480L)) }
                ?.timeMs
                ?: (coilMs - 480L).coerceAtLeast(0L)

            // Finish / Wrap: 240ms..760ms after contact
            val finishCandidates = visible.filter { it.timeMs in (contactMs + 240L)..(contactMs + 760L) }
            finishMs = finishCandidates
                .minByOrNull { abs(it.timeMs - (contactMs + 460L)) }
                ?.timeMs
                ?: (contactMs + 460L).coerceAtMost(safeDuration)
        }

        val normalized = normalizeOrderedPhases(
            rawPhases = listOf(readyMs, coilMs, lagMs, contactMs, finishMs),
            durationMs = safeDuration,
            detectedServeLike = isServeLike,
            usedPoseDetection = true
        )
        val telemetry = computeTelemetry(
            samples = visible,
            phases = normalized
        )
        return normalized.copy(telemetry = telemetry)
    }

    /**
     * Computes objective joint-angle and kinematic range telemetry from sampled poses
     * anchored around the detected 5 swing phases.
     */
    fun computeTelemetry(
        samples: List<PoseFrameSample>,
        phases: DetectedSwingPhases
    ): SwingBiomechanicsTelemetry {
        val visible = samples.filter { it.bodyVisible && it.domWristVisible }.sortedBy { it.timeMs }
        fun nearest(targetMs: Long): PoseFrameSample? =
            visible.minByOrNull { abs(it.timeMs - targetMs) }

        val readySample = nearest(phases.readyMs)
        val coilSample = nearest(phases.coilMs)
        val lagSample = nearest(phases.lagMs)
        val contactSample = nearest(phases.contactMs)
        val finishSample = nearest(phases.finishMs)

        // Estimate camera angle from median shoulderWidthRatio across active swing
        // Front-facing chest shows wide shoulders (>= 0.62 torso lengths); side profile shows narrow shoulders (<= 0.42)
        val activeSamples = visible.filter { it.timeMs in phases.readyMs..phases.finishMs }
        val sortedShoulderRatios = (activeSamples.ifEmpty { visible }).map { it.shoulderWidthRatio }.sorted()
        val medianShoulderRatio = sortedShoulderRatios[sortedShoulderRatios.size / 2]
        val cameraViewHint = when {
            medianShoulderRatio >= 0.62f -> "front-facing / chest view"
            medianShoulderRatio <= 0.42f -> "side-profile view"
            else -> "diagonal 3/4 view"
        }

        // Camera-angle-invariant vertical hip drop (load) & upward hip rise (leg drive into contact)
        val loadSamples = visible.filter { it.timeMs in (phases.coilMs - 220L)..(phases.lagMs + 60L) }
        val refTorso = (readySample?.torsoHeight ?: coilSample?.torsoHeight ?: 0.20f).coerceAtLeast(0.08f)
        val lowestHipY = loadSamples.maxOfOrNull { it.hipCenterY } ?: coilSample?.hipCenterY
        val hipDropTorso = if (readySample != null && lowestHipY != null) {
            ((lowestHipY - readySample.hipCenterY) / refTorso).coerceIn(0f, 1.5f)
        } else {
            null
        }
        val hipUpwardDriveTorso = if (lowestHipY != null && contactSample != null) {
            ((lowestHipY - contactSample.hipCenterY) / refTorso).coerceIn(0f, 1.8f)
        } else {
            null
        }

        // Deepest knee bend across the Trophy/Coil -> Lag load window
        val trophyKneeDeg = loadSamples.mapNotNull { it.minKneeAngleDeg }.minOrNull()?.roundToInt()
            ?: coilSample?.minKneeAngleDeg?.roundToInt()

        val contactKneeSamples = visible.filter { it.timeMs in (phases.contactMs - 100L)..(phases.contactMs + 100L) }
        val contactKneeDeg = contactKneeSamples.mapNotNull { it.minKneeAngleDeg }.maxOrNull()?.roundToInt()
            ?: contactSample?.minKneeAngleDeg?.roundToInt()

        val legDriveExtDeg = if (trophyKneeDeg != null && contactKneeDeg != null) {
            (contactKneeDeg - trophyKneeDeg).coerceIn(-30, 80)
        } else {
            null
        }

        // Trophy hold duration: span before lag where tossing wrist is raised & hitting wrist is prepared
        val trophyHoldFrames = visible.filter {
            it.timeMs in (phases.readyMs + 80L) until phases.lagMs &&
                it.nonDomWristVisible &&
                it.nonDomWristAboveShoulder >= 0.22f &&
                it.domWristAboveShoulder >= -0.05f
        }
        val trophyHoldMs = if (trophyHoldFrames.size >= 2) {
            (trophyHoldFrames.last().timeMs - trophyHoldFrames.first().timeMs).coerceAtLeast(0L)
        } else if (trophyHoldFrames.size == 1) {
            150L
        } else {
            0L
        }

        val maxTossHeight = visible
            .filter { it.timeMs in phases.readyMs..phases.lagMs && it.nonDomWristVisible }
            .maxOfOrNull { it.nonDomWristAboveShoulder }
            ?.coerceIn(-0.5f, 2.2f)

        val racketDropWhip = if (contactSample != null && lagSample != null) {
            (contactSample.domWristAboveShoulder - lagSample.domWristAboveShoulder).coerceIn(0f, 3.0f)
        } else {
            null
        }

        val contactHeight = contactSample?.domWristAboveShoulder?.coerceIn(-0.5f, 2.2f)
        val contactElbowDeg = contactSample?.domElbowAngleDeg?.roundToInt()
        val tossingTucked = contactSample?.takeIf { it.nonDomWristVisible }?.let {
            it.nonDomWristAboveShoulder < 0.15f
        }

        val finishDrop = if (contactSample != null && finishSample != null) {
            (contactSample.domWristAboveShoulder - finishSample.domWristAboveShoulder).coerceIn(0f, 3.5f)
        } else {
            null
        }
        val finishSweep = if (contactSample != null && finishSample != null) {
            abs(finishSample.domWristRelX - contactSample.domWristRelX).coerceIn(0f, 3.0f)
        } else {
            null
        }

        val coilToLagMs = (phases.lagMs - phases.coilMs).coerceAtLeast(0L)
        // Measure the hitting-elbow bend strictly during the CORE Trophy hold (excluding the final 140ms before Lag
        // where the elbow folds sharply into the racket drop!). Using median prevents single-frame noise AND prevents
        // a late pre-drop fold from hiding a straight-arm lift during early/peak Trophy.
        val coreTrophyEndMs = (phases.lagMs - 140L).coerceAtLeast(phases.coilMs)
        val coreTrophySamples = visible.filter {
            it.timeMs in (phases.readyMs + 100L)..coreTrophyEndMs &&
                it.nonDomWristVisible &&
                it.nonDomWristAboveShoulder >= 0.25f &&
                it.domWristAboveShoulder >= 0.12f &&
                it.domElbowAngleDeg != null
        }.ifEmpty {
            visible.filter {
                it.timeMs in (phases.coilMs - 280L)..coreTrophyEndMs &&
                    it.domElbowAngleDeg != null
            }
        }
        val sortedCoreElbows = coreTrophySamples.mapNotNull { it.domElbowAngleDeg }.sorted()
        val trophyDomElbowDeg = if (sortedCoreElbows.isNotEmpty()) {
            sortedCoreElbows[sortedCoreElbows.size / 2].roundToInt()
        } else {
            coilSample?.domElbowAngleDeg?.roundToInt()
        }
        val trophyMaxRaisedElbowDeg = coreTrophySamples
            .filter { it.domWristAboveShoulder >= 0.35f }
            .mapNotNull { it.domElbowAngleDeg }
            .maxOrNull()
            ?.roundToInt()
        // Geometrically 3D-safe flagpole detection: true ONLY when a core Trophy frame (tossing arm raised)
        // shows the hitting arm extended nearly straight overhead (wrist far above shoulder, elbow elevated
        // above shoulder, and straight elbow angle >= 152°). Perspective foreshortening cannot fake all three.
        val hasVerifiedFlagpoleTrophy = phases.detectedServeLike && coreTrophySamples.any {
            it.nonDomWristVisible &&
                it.nonDomWristAboveShoulder >= 0.25f &&
                it.domWristAboveShoulder >= 0.85f &&
                (!it.domElbowVisible || it.domElbowAboveShoulder >= 0.20f) &&
                (it.domElbowAngleDeg ?: 0f) >= 152f
        }

        return SwingBiomechanicsTelemetry(
            isServeLike = phases.detectedServeLike,
            cameraViewHint = cameraViewHint,
            trophyKneeAngleDeg = trophyKneeDeg,
            contactKneeAngleDeg = contactKneeDeg,
            legDriveExtensionDeg = legDriveExtDeg,
            hipDropTorso = hipDropTorso,
            hipUpwardDriveTorso = hipUpwardDriveTorso,
            trophyHoldDurationMs = trophyHoldMs,
            coilToLagMs = coilToLagMs,
            trophyDomElbowAngleDeg = trophyDomElbowDeg,
            trophyMaxRaisedElbowDeg = trophyMaxRaisedElbowDeg,
            hasVerifiedFlagpoleTrophy = hasVerifiedFlagpoleTrophy,
            maxTossArmHeightTorso = maxTossHeight,
            racketDropWhipGainTorso = racketDropWhip,
            contactHeightTorso = contactHeight,
            contactElbowAngleDeg = contactElbowDeg,
            tossingArmTuckedAtContact = tossingTucked,
            finishDownwardDropTorso = finishDrop,
            finishCrossBodySweepTorso = finishSweep,
            lagToContactMs = (phases.contactMs - phases.lagMs).coerceAtLeast(0L)
        )
    }

    /**
     * Fallback motion-energy window detector using per-frame pixel change when Pose landmarks aren't detected.
     */
    fun detectPhasesFromMotionEnergy(
        energySamples: List<Pair<Long, Float>>,
        durationMs: Long,
        requestedStroke: String = "Auto-Detect"
    ): DetectedSwingPhases {
        val safeDuration = durationMs.coerceAtLeast(1000L)
        if (energySamples.size < 3) {
            return fallbackPhases(safeDuration, requestedStroke)
        }
        val peakMs = energySamples.maxByOrNull { it.second }?.first ?: (safeDuration * 0.65f).roundToLong()
        val isServe = requestedStroke.contains("serve", ignoreCase = true)
        val raw = listOf(
            peakMs - if (isServe) 1550L else 1050L,
            peakMs - if (isServe) 750L else 600L,
            peakMs - if (isServe) 220L else 200L,
            peakMs,
            peakMs + 450L
        )
        return normalizeOrderedPhases(
            rawPhases = raw,
            durationMs = safeDuration,
            detectedServeLike = isServe,
            usedPoseDetection = false
        )
    }

    /**
     * Validates and merges Gemini-refined phase timestamps (in seconds) with our on-device detected phases.
     * Accepts AI timestamps only if all 5 are within bounds and strictly increasing with realistic spacing.
     */
    fun mergeWithAiPhaseTimestamps(
        aiTimestampsSeconds: List<Double>,
        fallback: DetectedSwingPhases,
        durationMs: Long
    ): List<Long> {
        if (aiTimestampsSeconds.size != 5) return fallback.phaseTimestampsMs
        val safeDuration = durationMs.coerceAtLeast(1000L)
        val candidateMs = aiTimestampsSeconds.map { (it * 1000.0).roundToLong() }.toMutableList()
        val inBounds = candidateMs.all { it in 0L..safeDuration }
        val strictlyIncreasing = (0 until 4).all { candidateMs[it + 1] - candidateMs[it] >= 40L }
        val reasonableSpan = (candidateMs.last() - candidateMs.first()) in 350L..6000L
        if (!inBounds || !strictlyIncreasing || !reasonableSpan) {
            return fallback.phaseTimestampsMs
        }
        // On serves, true behind-the-back Racket Drop / Lag always precedes Contact by >= 100ms
        // (fast confident serves peak ~110-150ms before contact; anything <100ms collapses onto Contact).
        if (fallback.detectedServeLike && candidateMs[3] - candidateMs[2] < 100L) {
            val minLag = (candidateMs[1] + 90L).coerceAtMost(candidateMs[3] - 60L)
            val maxLag = (candidateMs[3] - 120L).coerceAtLeast(minLag)
            val preferredLag = if (fallback.lagMs in minLag..maxLag) {
                fallback.lagMs
            } else {
                (candidateMs[3] - 200L).coerceIn(minLag, maxLag)
            }
            candidateMs[2] = preferredLag
        }
        return candidateMs
    }

    /**
     * Enforces monotonic ordering, safe bounds within [0, durationMs], and tight active swing window padding.
     */
    fun normalizeOrderedPhases(
        rawPhases: List<Long>,
        durationMs: Long,
        detectedServeLike: Boolean,
        usedPoseDetection: Boolean
    ): DetectedSwingPhases {
        val safeDuration = durationMs.coerceAtLeast(1000L)
        if (rawPhases.size != 5) {
            return fallbackPhases(safeDuration, if (detectedServeLike) "Serve" else "Auto-Detect")
        }

        val minGap = min(80L, (safeDuration / 10L).coerceAtLeast(40L))
        val clamped = rawPhases.map { it.coerceIn(0L, safeDuration) }.toMutableList()

        // Forward monotonic pass anchored cleanly
        for (i in 1 until 5) {
            if (clamped[i] < clamped[i - 1] + minGap) {
                clamped[i] = clamped[i - 1] + minGap
            }
        }
        // Backward pass if pushed beyond duration
        if (clamped[4] > safeDuration) {
            clamped[4] = safeDuration
            for (i in 3 downTo 0) {
                if (clamped[i] > clamped[i + 1] - minGap) {
                    clamped[i] = (clamped[i + 1] - minGap).coerceAtLeast(0L)
                }
            }
        }

        val padBefore = 220L
        val padAfter = 240L
        val windowStart = (clamped[0] - padBefore).coerceAtLeast(0L)
        val windowEnd = (clamped[4] + padAfter).coerceAtMost(safeDuration)
            .coerceAtLeast((windowStart + 900L).coerceAtMost(safeDuration))

        return DetectedSwingPhases(
            windowStartMs = windowStart,
            windowEndMs = windowEnd,
            readyMs = clamped[0],
            coilMs = clamped[1],
            lagMs = clamped[2],
            contactMs = clamped[3],
            finishMs = clamped[4],
            detectedServeLike = detectedServeLike,
            usedPoseDetection = usedPoseDetection
        )
    }

    fun fallbackPhases(durationMs: Long, requestedStroke: String = "Auto-Detect"): DetectedSwingPhases {
        val safeDuration = durationMs.coerceAtLeast(1000L)
        val fractions = if (safeDuration > 4500L) {
            listOf(0.32, 0.46, 0.56, 0.64, 0.76)
        } else {
            listOf(0.10, 0.30, 0.50, 0.70, 0.90)
        }
        val pts = fractions.map { (safeDuration * it).roundToLong() }
        return normalizeOrderedPhases(
            rawPhases = pts,
            durationMs = safeDuration,
            detectedServeLike = requestedStroke.contains("serve", ignoreCase = true),
            usedPoseDetection = false
        )
    }

    /**
     * Runs ML Kit on-device Pose Detection across a list of (timestampMs, Bitmap) frames
     * and converts each pose to a [PoseFrameSample].
     */
    suspend fun extractPoseSamples(
        frames: List<Pair<Long, Bitmap>>,
        isRightHanded: Boolean
    ): List<PoseFrameSample> {
        if (frames.isEmpty()) return emptyList()
        val options = PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
            .build()
        val detector = try {
            PoseDetection.getClient(options)
        } catch (e: Exception) {
            Log.w(PHASE_TAG, "PoseDetection client unavailable; falling back", e)
            return emptyList()
        }

        return try {
            frames.map { (timeMs, bmp) ->
                val pose = detectPoseOrNull(detector, bmp)
                poseToSample(
                    timeMs = timeMs,
                    pose = pose,
                    imgW = bmp.width.coerceAtLeast(1),
                    imgH = bmp.height.coerceAtLeast(1),
                    isRightHanded = isRightHanded
                )
            }
        } finally {
            runCatching { detector.close() }
        }
    }

    private suspend fun detectPoseOrNull(
        detector: com.google.mlkit.vision.pose.PoseDetector,
        bitmap: Bitmap
    ): Pose? = suspendCancellableCoroutine { cont ->
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        detector.process(inputImage)
            .addOnSuccessListener { pose ->
                if (cont.isActive) cont.resume(pose)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
    }

    private fun poseToSample(
        timeMs: Long,
        pose: Pose?,
        imgW: Int,
        imgH: Int,
        isRightHanded: Boolean
    ): PoseFrameSample {
        if (pose == null) return PoseFrameSample(timeMs = timeMs, bodyVisible = false)

        fun lm(type: Int, minLikelihood: Float = 0.35f): Pair<Float, Float>? {
            val landmark = pose.getPoseLandmark(type) ?: return null
            if (landmark.inFrameLikelihood < minLikelihood) return null
            return (landmark.position.x / imgW.toFloat()).coerceIn(0f, 1f) to
                (landmark.position.y / imgH.toFloat()).coerceIn(0f, 1f)
        }

        val lShoulder = lm(PoseLandmark.LEFT_SHOULDER)
        val rShoulder = lm(PoseLandmark.RIGHT_SHOULDER)
        val lHip = lm(PoseLandmark.LEFT_HIP)
        val rHip = lm(PoseLandmark.RIGHT_HIP)

        if (lShoulder == null || rShoulder == null || lHip == null || rHip == null) {
            return PoseFrameSample(timeMs = timeMs, bodyVisible = false)
        }

        val shX = (lShoulder.first + rShoulder.first) * 0.5f
        val shY = (lShoulder.second + rShoulder.second) * 0.5f
        val hipX = (lHip.first + rHip.first) * 0.5f
        val hipY = (lHip.second + rHip.second) * 0.5f
        val torsoH = hypot((shX - hipX).toDouble(), (shY - hipY).toDouble()).toFloat()
        if (torsoH < 0.08f) {
            return PoseFrameSample(timeMs = timeMs, bodyVisible = false)
        }

        fun lmPx(type: Int, minLikelihood: Float = 0.25f): Pair<Float, Float>? {
            val landmark = pose.getPoseLandmark(type) ?: return null
            if (landmark.inFrameLikelihood < minLikelihood) return null
            return landmark.position.x to landmark.position.y
        }

        val domShoulderType = if (isRightHanded) PoseLandmark.RIGHT_SHOULDER else PoseLandmark.LEFT_SHOULDER
        val domWristType = if (isRightHanded) PoseLandmark.RIGHT_WRIST else PoseLandmark.LEFT_WRIST
        val domElbowType = if (isRightHanded) PoseLandmark.RIGHT_ELBOW else PoseLandmark.LEFT_ELBOW
        val nonDomWristType = if (isRightHanded) PoseLandmark.LEFT_WRIST else PoseLandmark.RIGHT_WRIST

        val domWrist = lm(domWristType, minLikelihood = 0.25f)
        val domElbow = lm(domElbowType, minLikelihood = 0.25f)
        val nonDomWrist = lm(nonDomWristType, minLikelihood = 0.25f)

        val lKnee = lm(PoseLandmark.LEFT_KNEE, minLikelihood = 0.25f)
        val rKnee = lm(PoseLandmark.RIGHT_KNEE, minLikelihood = 0.25f)
        val lAnkle = lm(PoseLandmark.LEFT_ANKLE, minLikelihood = 0.25f)
        val rAnkle = lm(PoseLandmark.RIGHT_ANKLE, minLikelihood = 0.25f)
        val nose = lm(PoseLandmark.NOSE, minLikelihood = 0.25f)
        val lEar = lm(PoseLandmark.LEFT_EAR, minLikelihood = 0.25f)
        val rEar = lm(PoseLandmark.RIGHT_EAR, minLikelihood = 0.25f)

        val lowerBodyVisible = (lKnee != null && lAnkle != null && lAnkle.second <= 0.99f) ||
            (rKnee != null && rAnkle != null && rAnkle.second <= 0.99f)
        val headVisible = (nose != null && nose.second >= 0.02f) ||
            (lEar != null && lEar.second >= 0.02f) ||
            (rEar != null && rEar.second >= 0.02f)

        // Pixel-space joint angles (aspect-ratio accurate for both portrait 9:16 and landscape 16:9!)
        val leftKneeDeg = computeAngleDeg(
            lmPx(PoseLandmark.LEFT_HIP, 0.30f),
            lmPx(PoseLandmark.LEFT_KNEE, 0.25f),
            lmPx(PoseLandmark.LEFT_ANKLE, 0.25f)
        )
        val rightKneeDeg = computeAngleDeg(
            lmPx(PoseLandmark.RIGHT_HIP, 0.30f),
            lmPx(PoseLandmark.RIGHT_KNEE, 0.25f),
            lmPx(PoseLandmark.RIGHT_ANKLE, 0.25f)
        )
        val minKneeAngleDeg = listOfNotNull(leftKneeDeg, rightKneeDeg).minOrNull()

        val domElbowAngleDeg = computeAngleDeg(
            lmPx(domShoulderType, 0.30f),
            lmPx(domElbowType, 0.25f),
            lmPx(domWristType, 0.25f)
        )

        val kneeBendRatio = computeKneeBendRatio(lHip, lKnee, lAnkle, rHip, rKnee, rAnkle)
        val shoulderSpan = abs(lShoulder.first - rShoulder.first) / torsoH

        return PoseFrameSample(
            timeMs = timeMs,
            bodyVisible = true,
            hipCenterX = hipX,
            hipCenterY = hipY,
            shoulderCenterX = shX,
            shoulderCenterY = shY,
            torsoHeight = torsoH,
            domWristX = domWrist?.first ?: shX,
            domWristY = domWrist?.second ?: hipY,
            domWristVisible = domWrist != null,
            domElbowY = domElbow?.second ?: shY,
            domElbowVisible = domElbow != null,
            nonDomWristX = nonDomWrist?.first ?: shX,
            nonDomWristY = nonDomWrist?.second ?: hipY,
            nonDomWristVisible = nonDomWrist != null,
            kneeBendRatio = kneeBendRatio,
            shoulderWidthRatio = shoulderSpan.coerceIn(0f, 1.5f),
            minKneeAngleDeg = minKneeAngleDeg,
            domElbowAngleDeg = domElbowAngleDeg,
            lowerBodyVisible = lowerBodyVisible,
            headVisible = headVisible
        )
    }

    private fun computeAngleDeg(
        a: Pair<Float, Float>?,
        b: Pair<Float, Float>?,
        c: Pair<Float, Float>?
    ): Float? {
        if (a == null || b == null || c == null) return null
        val v1x = a.first - b.first
        val v1y = a.second - b.second
        val v2x = c.first - b.first
        val v2y = c.second - b.second
        val mag1 = hypot(v1x.toDouble(), v1y.toDouble())
        val mag2 = hypot(v2x.toDouble(), v2y.toDouble())
        if (mag1 < 1e-3 || mag2 < 1e-3) return null
        val cosTheta = ((v1x * v2x + v1y * v2y) / (mag1 * mag2)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cosTheta)).toFloat().coerceIn(0f, 180f)
    }

    private fun computeKneeBendRatio(
        lHip: Pair<Float, Float>,
        lKnee: Pair<Float, Float>?,
        lAnkle: Pair<Float, Float>?,
        rHip: Pair<Float, Float>,
        rKnee: Pair<Float, Float>?,
        rAnkle: Pair<Float, Float>?
    ): Float {
        fun singleLegBend(h: Pair<Float, Float>, k: Pair<Float, Float>?, a: Pair<Float, Float>?): Float? {
            if (k == null || a == null) return null
            val thigh = hypot((k.first - h.first).toDouble(), (k.second - h.second).toDouble()).toFloat()
            val shin = hypot((a.first - k.first).toDouble(), (a.second - k.second).toDouble()).toFloat()
            val straight = hypot((a.first - h.first).toDouble(), (a.second - h.second).toDouble()).toFloat()
            val sum = (thigh + shin).coerceAtLeast(0.05f)
            return (1f - (straight / sum)).coerceIn(0f, 0.5f) * 3.0f
        }

        val bends = listOfNotNull(
            singleLegBend(lHip, lKnee, lAnkle),
            singleLegBend(rHip, rKnee, rAnkle)
        )
        return if (bends.isEmpty()) 0f else bends.average().toFloat()
    }

    /**
     * Computes coarse motion-energy difference between consecutive small bitmaps as a zero-dependency fallback
     * when ML Kit Pose doesn't detect landmarks.
     */
    fun computeFrameDifferenceEnergy(frames: List<Pair<Long, Bitmap>>): List<Pair<Long, Float>> {
        if (frames.size < 2) return emptyList()
        val result = mutableListOf<Pair<Long, Float>>()
        for (i in 1 until frames.size) {
            val prev = frames[i - 1].second
            val curr = frames[i].second
            val w = min(prev.width, curr.width)
            val h = min(prev.height, curr.height)
            if (w <= 0 || h <= 0) continue
            val stepX = max(1, w / 24)
            val stepY = max(1, h / 24)
            var sumDiff = 0L
            var count = 0
            val startX = (w * 0.10f).toInt()
            val endX = (w * 0.90f).toInt()
            val startY = (h * 0.05f).toInt()
            val endY = (h * 0.85f).toInt()
            var y = startY
            while (y < endY) {
                var x = startX
                while (x < endX) {
                    val p1 = prev.getPixel(x, y)
                    val p2 = curr.getPixel(x, y)
                    val l1 = ((p1 shr 16) and 0xFF) + ((p1 shr 8) and 0xFF) + (p1 and 0xFF)
                    val l2 = ((p2 shr 16) and 0xFF) + ((p2 shr 8) and 0xFF) + (p2 and 0xFF)
                    sumDiff += abs(l1 - l2)
                    count++
                    x += stepX
                }
                y += stepY
            }
            val energy = if (count > 0) sumDiff.toFloat() / count.toFloat() else 0f
            result.add(frames[i].first to energy)
        }
        return result
    }
}
