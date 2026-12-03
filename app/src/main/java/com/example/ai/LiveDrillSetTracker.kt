package com.example.ai

import com.example.data.TrainingDrill
import com.example.data.effectiveTargetSets

data class DrillSetTarget(
    val targetSets: Int,
    val repsPerSet: Int,
    val isWarmUp: Boolean = false,
    val initialCompletedSets: Int = 0
)

enum class DrillSessionPhase {
    PERFORMING,
    REP_RESET,
    SET_COMPLETE_REST,
    GET_READY_COUNTDOWN,
    ROUTINE_COMPLETE
}

sealed interface DrillTrackerEvent {
    data class RepCompleted(
        val repInSet: Int,
        val repsPerSet: Int,
        val currentSet: Int,
        val totalReps: Int
    ) : DrillTrackerEvent

    data class SetCompleted(
        val completedSets: Int,
        val targetSets: Int,
        val repsPerSet: Int,
        val allTargetSetsDone: Boolean,
        val bonusSetsCompleted: Int = 0,
        val isBonusSet: Boolean = false,
        val isWarmUp: Boolean = false
    ) : DrillTrackerEvent

    data object StepOneLocked : DrillTrackerEvent
}

data class DrillTrackerSnapshot(
    val phase: DrillSessionPhase,
    val setTarget: DrillSetTarget,
    val completedSets: Int,
    val currentSetNumber: Int,
    val repInSet: Int,
    val totalReps: Int,
    val holdElapsedMs: Long,
    val sequenceStep1Ready: Boolean,
    val phaseRemainingMs: Long,
    val phaseDurationMs: Long,
    val routineResetMessage: String?,
    val allTargetSetsDone: Boolean,
    val completedBonusSets: Int,
    val isBonusSetActive: Boolean,
    val bonusSetNumber: Int,
    val carriedCompletedSets: Int = 0,
    val sessionCompletedSets: Int = 0
) {
    val resetRemainingSecondsText: String
        get() = String.format(java.util.Locale.US, "%.1fs", (phaseRemainingMs / 1000f).coerceAtLeast(0f))
}

object DrillSetTargetParser {
    // Matches "3 sets x 10 reps", "3 sets of 12 swings", "3 x 8 holds" while ignoring "3 sets x 30s"
    private val SETS_AND_REPS_REGEX = Regex(
        """(\d+)\s*(?:sets?)?\s*(?:x|×|of|,)\s*(\d+)\s*(?!s\b|sec|secs|second|seconds|min|mins|minute|minutes)""",
        RegexOption.IGNORE_CASE
    )
    private val SETS_ONLY_REGEX = Regex("""(\d+)\s*sets?\b""", RegexOption.IGNORE_CASE)
    private val REPS_ONLY_REGEX = Regex(
        """(\d+)\s*(?:reps?|swings?|balls?|holds?|shots?|tries)\b""",
        RegexOption.IGNORE_CASE
    )

    fun parse(drill: TrainingDrill?): DrillSetTarget {
        val isMastered = drill?.isMastered == true
        val raw = drill?.repsOrSets?.trim().orEmpty()
        val base = parseBaseTarget(raw)
        return if (isMastered) {
            base.copy(targetSets = 1, isWarmUp = true, initialCompletedSets = 0)
        } else {
            val resolvedTargetSets = drill?.effectiveTargetSets() ?: base.targetSets
            val priorSets = (drill?.completedSessions ?: 0)
                .coerceIn(0, (resolvedTargetSets - 1).coerceAtLeast(0))
            base.copy(
                targetSets = resolvedTargetSets,
                initialCompletedSets = priorSets
            )
        }
    }

    fun parsePrescribedSets(repsOrSets: String?): Int {
        return parseBaseTarget(repsOrSets?.trim().orEmpty()).targetSets
    }

    private fun parseBaseTarget(raw: String): DrillSetTarget {
        if (raw.isEmpty()) {
            return DrillSetTarget(targetSets = 3, repsPerSet = 5)
        }

        SETS_AND_REPS_REGEX.find(raw)?.let { match ->
            val sets = match.groupValues[1].toIntOrNull()?.coerceIn(1, 10)
            val reps = match.groupValues[2].toIntOrNull()?.coerceIn(1, 30)
            if (sets != null && reps != null) {
                return DrillSetTarget(targetSets = sets, repsPerSet = reps)
            }
        }

        SETS_ONLY_REGEX.find(raw)?.let { match ->
            val sets = match.groupValues[1].toIntOrNull()?.coerceIn(1, 10)
            if (sets != null) {
                return DrillSetTarget(targetSets = sets, repsPerSet = 3)
            }
        }

        REPS_ONLY_REGEX.find(raw)?.let { match ->
            val reps = match.groupValues[1].toIntOrNull()?.coerceIn(1, 30)
            if (reps != null) {
                return DrillSetTarget(targetSets = 1, repsPerSet = reps)
            }
        }

        return DrillSetTarget(targetSets = 3, repsPerSet = 5)
    }
}

/**
 * Deterministic state machine tracking reps, sets, set-complete notifications,
 * brief jitter tolerance, a post-rep form reset window, bounded routine completion,
 * single-set Bonus Set opt-in, and Warm-Up mode for already-mastered drills.
 */
class LiveDrillSetTracker(
    private var setTarget: DrillSetTarget,
    private val repResetDurationMs: Long = DEFAULT_REP_RESET_MS,
    private val setRestDurationMs: Long = DEFAULT_SET_REST_MS,
    private val getReadyDurationMs: Long = DEFAULT_GET_READY_MS,
    private val badFormGraceDurationMs: Long = DEFAULT_BAD_FORM_GRACE_MS
) {
    private var phase: DrillSessionPhase = DrillSessionPhase.PERFORMING
    private var carriedCompletedSets: Int = setTarget.initialCompletedSets.coerceAtLeast(0)
    private var sessionCompletedSets: Int = 0
    private val completedSets: Int
        get() = carriedCompletedSets + sessionCompletedSets
    private var repInSet: Int = 0
    private var totalReps: Int = 0
    private var holdElapsedMs: Long = 0L
    private var sequenceStep1Ready: Boolean = false
    private var step1HoldMs: Long = 0L
    private var step2HoldMs: Long = 0L
    private var step1WaitMs: Long = 0L
    private var badFormGraceMs: Long = 0L
    private var phaseRemainingMs: Long = 0L
    private var phaseDurationMs: Long = 0L
    private var routineResetMessage: String? = null
    private var step1Baseline: PoseMotionSample? = null
    private var lastMotionSample: PoseMotionSample? = null
    private var step2PeakSpeed: Float = 0f
    private var lagCheckpointReached: Boolean = false
    private var lagAnchorWrist: RelativeJoint? = null
    private var serveLaunchPeakReached: Boolean = false
    private var awaitingStep2Reset: Boolean = false
    private var step2ExitClearMs: Long = 0L

    fun reset(newTarget: DrillSetTarget = setTarget) {
        setTarget = newTarget
        phase = DrillSessionPhase.PERFORMING
        carriedCompletedSets = newTarget.initialCompletedSets.coerceAtLeast(0)
        sessionCompletedSets = 0
        repInSet = 0
        totalReps = 0
        holdElapsedMs = 0L
        sequenceStep1Ready = false
        step1HoldMs = 0L
        step2HoldMs = 0L
        step1WaitMs = 0L
        badFormGraceMs = 0L
        phaseRemainingMs = 0L
        phaseDurationMs = 0L
        routineResetMessage = null
        awaitingStep2Reset = false
        step2ExitClearMs = 0L
        resetMotionTracking()
    }

    fun updateTarget(newTarget: DrillSetTarget) {
        if (newTarget == setTarget) return
        setTarget = newTarget
        if (sessionCompletedSets == 0 && phase != DrillSessionPhase.ROUTINE_COMPLETE) {
            carriedCompletedSets = newTarget.initialCompletedSets.coerceAtLeast(0)
        }
        if (repInSet >= setTarget.repsPerSet) {
            repInSet = (setTarget.repsPerSet - 1).coerceAtLeast(0)
        }
    }

    fun skipRestAndStartNextSet() {
        if (phase == DrillSessionPhase.SET_COMPLETE_REST || phase == DrillSessionPhase.GET_READY_COUNTDOWN) {
            if (phase == DrillSessionPhase.SET_COMPLETE_REST) {
                repInSet = 0
            }
            phase = DrillSessionPhase.PERFORMING
            phaseRemainingMs = 0L
            phaseDurationMs = 0L
            badFormGraceMs = 0L
            holdElapsedMs = 0L
            sequenceStep1Ready = false
            routineResetMessage = null
            resetMotionTracking()
        }
    }

    /**
     * Opts into ONE extra bonus set with a brief 2-second "step back into frame" countdown.
     * After that single bonus set finishes, tracking stops cleanly on ROUTINE_COMPLETE again.
     */
    fun startBonusSet() {
        repInSet = 0
        holdElapsedMs = 0L
        sequenceStep1Ready = false
        step1HoldMs = 0L
        step2HoldMs = 0L
        step1WaitMs = 0L
        badFormGraceMs = 0L
        routineResetMessage = null
        awaitingStep2Reset = false
        step2ExitClearMs = 0L
        resetMotionTracking()
        phase = DrillSessionPhase.GET_READY_COUNTDOWN
        phaseDurationMs = getReadyDurationMs
        phaseRemainingMs = getReadyDurationMs
    }

    /**
     * Restarts the full routine (or Warm-Up) from Set 1 with a brief 2-second get-ready countdown.
     */
    fun restartRoutine() {
        carriedCompletedSets = 0
        sessionCompletedSets = 0
        repInSet = 0
        totalReps = 0
        holdElapsedMs = 0L
        sequenceStep1Ready = false
        step1HoldMs = 0L
        step2HoldMs = 0L
        step1WaitMs = 0L
        badFormGraceMs = 0L
        routineResetMessage = null
        awaitingStep2Reset = false
        step2ExitClearMs = 0L
        resetMotionTracking()
        phase = DrillSessionPhase.GET_READY_COUNTDOWN
        phaseDurationMs = getReadyDurationMs
        phaseRemainingMs = getReadyDurationMs
    }

    fun tick(
        dtMs: Long,
        routineSpec: DrillRoutineSpec,
        feedback: LivePoseFeedback,
        setupFeedback: LivePoseFeedback?
    ): List<DrillTrackerEvent> {
        if (dtMs <= 0L) return emptyList()
        val events = mutableListOf<DrillTrackerEvent>()

        when (phase) {
            DrillSessionPhase.ROUTINE_COMPLETE -> {
                // Bounded terminal state: do not count any more reps until user opts into Bonus Set or Restart.
                return emptyList()
            }

            DrillSessionPhase.REP_RESET,
            DrillSessionPhase.GET_READY_COUNTDOWN -> {
                holdElapsedMs = 0L
                sequenceStep1Ready = false
                routineResetMessage = null
                resetMotionTracking()
                phaseRemainingMs = (phaseRemainingMs - dtMs).coerceAtLeast(0L)
                if (phaseRemainingMs == 0L) {
                    phase = DrillSessionPhase.PERFORMING
                    phaseDurationMs = 0L
                    badFormGraceMs = 0L
                }
            }

            DrillSessionPhase.SET_COMPLETE_REST -> {
                holdElapsedMs = 0L
                sequenceStep1Ready = false
                routineResetMessage = null
                resetMotionTracking()
                phaseRemainingMs = (phaseRemainingMs - dtMs).coerceAtLeast(0L)
                if (phaseRemainingMs == 0L) {
                    repInSet = 0
                    phase = DrillSessionPhase.PERFORMING
                    phaseDurationMs = 0L
                    badFormGraceMs = 0L
                }
            }

            DrillSessionPhase.PERFORMING -> {
                when (routineSpec.mode) {
                    DrillRoutineMode.STEADY_HOLD -> {
                        if (feedback.isGoodForm) {
                            badFormGraceMs = 0L
                            routineResetMessage = null
                            holdElapsedMs = (holdElapsedMs + dtMs).coerceAtMost(routineSpec.requiredHoldMs)
                            if (holdElapsedMs >= routineSpec.requiredHoldMs) {
                                events += completeRep()
                            }
                        } else {
                            badFormGraceMs += dtMs
                            if (badFormGraceMs >= badFormGraceDurationMs) {
                                if (holdElapsedMs in 350L until routineSpec.requiredHoldMs) {
                                    routineResetMessage = "${feedback.statusTitle} — ${routineSpec.holdBrokenHint}"
                                }
                                holdElapsedMs = 0L
                            }
                        }
                    }

                    DrillRoutineMode.TWO_STEP_SEQUENCE -> {
                        val sample = feedback.motionSample ?: setupFeedback?.motionSample
                        if (awaitingStep2Reset) {
                            if (!feedback.isGoodForm) {
                                step2ExitClearMs += dtMs
                                if (step2ExitClearMs >= STEP2_EXIT_CONFIRM_MS) {
                                    awaitingStep2Reset = false
                                    step2ExitClearMs = 0L
                                    routineResetMessage = null
                                    lastMotionSample = sample
                                }
                            } else {
                                step2ExitClearMs = 0L
                                routineResetMessage = "Reset to ready stance before your next rep."
                            }
                            return events
                        }

                        val frameDist = if (sample != null && lastMotionSample != null) {
                            maxWristDistance(sample, lastMotionSample!!)
                        } else {
                            0f
                        }
                        val instSpeed = frameDist / (dtMs / 1000f)
                        if (sample != null) {
                            lastMotionSample = sample
                        }

                        val step1Good = setupFeedback?.isGoodForm == true
                        if (!sequenceStep1Ready) {
                            // Step 1 (Ready Coil) can only lock cleanly BEFORE entering Step 2 (!feedback.isGoodForm).
                            if (step1Good && !feedback.isGoodForm) {
                                step1HoldMs += dtMs
                                if (step1HoldMs >= 180L) {
                                    sequenceStep1Ready = true
                                    step1HoldMs = 0L
                                    step2HoldMs = 0L
                                    step1WaitMs = 0L
                                    step1Baseline = sample
                                    step2PeakSpeed = 0f
                                    lagCheckpointReached = false
                                    lagAnchorWrist = null
                                    serveLaunchPeakReached = false
                                    routineResetMessage = null
                                    events += DrillTrackerEvent.StepOneLocked
                                }
                            } else {
                                step1HoldMs = 0L
                                routineResetMessage = if (feedback.isGoodForm) {
                                    routineSpec.holdBrokenHint
                                } else {
                                    null
                                }
                            }
                        } else if (routineSpec.requireFollowThroughWhipUp) {
                            // Wall Scratch / Racket Lag requires the complete swing arc after Step 1:
                            // Drop into Lag Slot (lagCheckpointReached) -> Whip Up & Forward!
                            step1WaitMs += dtMs
                            val curWrist = sample?.hittingWristRel
                            val baselineWrist = step1Baseline?.hittingWristRel

                            if (!lagCheckpointReached) {
                                if (feedback.isGoodForm && curWrist != null && baselineWrist != null) {
                                    val movedIntoSlot = kotlin.math.hypot(
                                        curWrist.dx - baselineWrist.dx,
                                        curWrist.dy - baselineWrist.dy
                                    )
                                    if (movedIntoSlot >= MIN_SLOT_ENTRY_TRAVEL || instSpeed >= MIN_ENTRY_SPEED) {
                                        lagCheckpointReached = true
                                        lagAnchorWrist = curWrist
                                        step2PeakSpeed = instSpeed
                                        routineResetMessage = "In lag slot — whip upward & forward to complete the swing!"
                                    } else {
                                        routineResetMessage = "Drop briskly into the lag slot, then whip upward!"
                                    }
                                } else {
                                    routineResetMessage = null
                                }
                            } else {
                                step2PeakSpeed = maxOf(step2PeakSpeed, instSpeed)
                                val anchor = lagAnchorWrist
                                if (curWrist != null && anchor != null) {
                                    if (feedback.isGoodForm && curWrist.dy > anchor.dy) {
                                        lagAnchorWrist = curWrist
                                    }
                                    val activeAnchor = lagAnchorWrist ?: anchor
                                    val riseUp = activeAnchor.dy - curWrist.dy
                                    val whipTravel = kotlin.math.hypot(
                                        curWrist.dx - activeAnchor.dx,
                                        curWrist.dy - activeAnchor.dy
                                    )
                                    if (riseUp >= MIN_WHIP_RISE_UP &&
                                        whipTravel >= MIN_WHIP_TRAVEL &&
                                        step2PeakSpeed >= MIN_WHIP_PEAK_SPEED
                                    ) {
                                        events += completeRep()
                                        return events
                                    } else if (feedback.isGoodForm) {
                                        routineResetMessage = "In lag slot — whip upward & forward to complete the swing!"
                                    }
                                }
                            }

                            if (step1WaitMs >= 4_500L) {
                                sequenceStep1Ready = false
                                step1HoldMs = 0L
                                step2HoldMs = 0L
                                step1WaitMs = 0L
                                step1Baseline = null
                                step2PeakSpeed = 0f
                                lagCheckpointReached = false
                                lagAnchorWrist = null
                                routineResetMessage = null
                            }
                        } else if (routineSpec.requireServeDriveSwing) {
                            // Step-In Leg Drive Serve:
                            // Step 1 (Trophy Load) -> Explode legs upward & drive hitting arm overhead!
                            step1WaitMs += dtMs
                            step2PeakSpeed = maxOf(step2PeakSpeed, instSpeed)
                            val curWrist = sample?.hittingWristRel
                            val base = step1Baseline
                            val baseWrist = base?.hittingWristRel

                            val wristMoved = if (curWrist != null && baseWrist != null) {
                                kotlin.math.hypot(curWrist.dx - baseWrist.dx, curWrist.dy - baseWrist.dy)
                            } else {
                                0f
                            }
                            val kneeGain = if (sample?.avgKneeAngle != null && base?.avgKneeAngle != null) {
                                sample.avgKneeAngle - base.avgKneeAngle
                            } else {
                                0.0
                            }
                            val shoulderRise = if (sample?.shoulderCenterY != null && base?.shoulderCenterY != null && base.torsoHeight != null) {
                                (base.shoulderCenterY - sample.shoulderCenterY) / base.torsoHeight.coerceAtLeast(0.06f)
                            } else {
                                0f
                            }
                            val legDriveOk = kneeGain >= MIN_SERVE_KNEE_EXTENSION_DEG ||
                                shoulderRise >= MIN_SERVE_SHOULDER_RISE ||
                                ((base?.avgKneeAngle ?: 180.0) < 160.0 && (sample?.avgKneeAngle ?: 0.0) >= 164.0)

                            val launchSwingValid = feedback.isGoodForm &&
                                legDriveOk &&
                                wristMoved >= MIN_SERVE_WRIST_TRAVEL &&
                                step2PeakSpeed >= MIN_SERVE_PEAK_SPEED

                            if (launchSwingValid) {
                                serveLaunchPeakReached = true
                                routineResetMessage = null
                                step2HoldMs += dtMs
                                if (step2HoldMs >= 100L) {
                                    events += completeRep()
                                }
                            } else if (serveLaunchPeakReached && curWrist != null && curWrist.dy > -0.25f) {
                                // Fast serve follow-through downward after hitting overhead launch peak
                                events += completeRep()
                            } else if (feedback.isGoodForm && !legDriveOk) {
                                step2HoldMs = 0L
                                routineResetMessage = "Drive upward through your legs as you reach overhead!"
                            } else if (feedback.isGoodForm) {
                                step2HoldMs = 0L
                                routineResetMessage = "Explode cleanly from Trophy into an active overhead swing."
                            } else {
                                step2HoldMs = 0L
                                if (step1WaitMs >= 4_500L) {
                                    sequenceStep1Ready = false
                                    step1HoldMs = 0L
                                    step1WaitMs = 0L
                                    step1Baseline = null
                                    step2PeakSpeed = 0f
                                    serveLaunchPeakReached = false
                                    routineResetMessage = null
                                }
                            }
                        } else {
                            step1WaitMs += dtMs
                            step2PeakSpeed = maxOf(step2PeakSpeed, instSpeed)
                            val hasSwingMotion = if (sample?.hittingWristRel == null || step1Baseline == null) {
                                false
                            } else {
                                val movedSinceStep1 = maxWristDistance(sample, step1Baseline!!) >= MIN_CONTACT_WRIST_TRAVEL
                                movedSinceStep1 && step2PeakSpeed >= MIN_CONTACT_PEAK_SPEED
                            }

                            if (feedback.isGoodForm && hasSwingMotion) {
                                routineResetMessage = null
                                step2HoldMs += dtMs
                                if (step2HoldMs >= 140L) {
                                    events += completeRep()
                                }
                            } else if (feedback.isGoodForm && !hasSwingMotion) {
                                step2HoldMs = 0L
                                routineResetMessage = "Swing smoothly out in front — motion is required for each rep."
                            } else {
                                step2HoldMs = 0L
                                if (step1WaitMs >= 4_500L) {
                                    sequenceStep1Ready = false
                                    step1HoldMs = 0L
                                    step1WaitMs = 0L
                                    step1Baseline = null
                                    step2PeakSpeed = 0f
                                    routineResetMessage = null
                                }
                            }
                        }
                    }
                }
            }
        }

        return events
    }

    private fun completeRep(): DrillTrackerEvent {
        totalReps += 1
        repInSet += 1
        holdElapsedMs = 0L
        sequenceStep1Ready = false
        step1HoldMs = 0L
        step2HoldMs = 0L
        step1WaitMs = 0L
        badFormGraceMs = 0L
        routineResetMessage = null
        awaitingStep2Reset = true
        step2ExitClearMs = 0L
        resetMotionTracking()

        return if (repInSet >= setTarget.repsPerSet) {
            sessionCompletedSets += 1
            val currentTotalSets = completedSets
            val wasBonusSet = currentTotalSets > setTarget.targetSets
            val allTargetSetsDone = currentTotalSets >= setTarget.targetSets
            val bonusCompleted = (currentTotalSets - setTarget.targetSets).coerceAtLeast(0)

            if (allTargetSetsDone) {
                phase = DrillSessionPhase.ROUTINE_COMPLETE
                phaseDurationMs = 0L
                phaseRemainingMs = 0L
                awaitingStep2Reset = false
            } else {
                phase = DrillSessionPhase.SET_COMPLETE_REST
                phaseDurationMs = setRestDurationMs
                phaseRemainingMs = setRestDurationMs
            }

            DrillTrackerEvent.SetCompleted(
                completedSets = currentTotalSets,
                targetSets = setTarget.targetSets,
                repsPerSet = setTarget.repsPerSet,
                allTargetSetsDone = allTargetSetsDone,
                bonusSetsCompleted = bonusCompleted,
                isBonusSet = wasBonusSet,
                isWarmUp = setTarget.isWarmUp
            )
        } else {
            val activeSetNumber = completedSets + 1
            phase = DrillSessionPhase.REP_RESET
            phaseDurationMs = repResetDurationMs
            phaseRemainingMs = repResetDurationMs
            DrillTrackerEvent.RepCompleted(
                repInSet = repInSet,
                repsPerSet = setTarget.repsPerSet,
                currentSet = activeSetNumber,
                totalReps = totalReps
            )
        }
    }

    private fun resetMotionTracking() {
        step1Baseline = null
        lastMotionSample = null
        step2PeakSpeed = 0f
        lagCheckpointReached = false
        lagAnchorWrist = null
        serveLaunchPeakReached = false
    }

    private fun maxWristDistance(a: PoseMotionSample, b: PoseMotionSample): Float {
        if (a.hittingWristRel != null && b.hittingWristRel != null) {
            return kotlin.math.hypot(
                a.hittingWristRel.dx - b.hittingWristRel.dx,
                a.hittingWristRel.dy - b.hittingWristRel.dy
            )
        }
        val leftDist = if (a.leftWristRel != null && b.leftWristRel != null) {
            kotlin.math.hypot(a.leftWristRel.dx - b.leftWristRel.dx, a.leftWristRel.dy - b.leftWristRel.dy)
        } else {
            0f
        }
        val rightDist = if (a.rightWristRel != null && b.rightWristRel != null) {
            kotlin.math.hypot(a.rightWristRel.dx - b.rightWristRel.dx, a.rightWristRel.dy - b.rightWristRel.dy)
        } else {
            0f
        }
        return maxOf(leftDist, rightDist)
    }

    fun snapshot(): DrillTrackerSnapshot {
        val completedBonusSets = (completedSets - setTarget.targetSets).coerceAtLeast(0)
        val isBonusSetActive = completedSets >= setTarget.targetSets && phase != DrillSessionPhase.ROUTINE_COMPLETE
        val bonusSetNumber = if (isBonusSetActive) {
            completedBonusSets + 1
        } else {
            completedBonusSets
        }
        val displaySetNumber = when (phase) {
            DrillSessionPhase.SET_COMPLETE_REST,
            DrillSessionPhase.ROUTINE_COMPLETE -> completedSets.coerceAtLeast(1)
            else -> (completedSets + 1).coerceAtMost(setTarget.targetSets)
        }
        return DrillTrackerSnapshot(
            phase = phase,
            setTarget = setTarget,
            completedSets = completedSets,
            currentSetNumber = displaySetNumber,
            repInSet = repInSet,
            totalReps = totalReps,
            holdElapsedMs = holdElapsedMs,
            sequenceStep1Ready = sequenceStep1Ready,
            phaseRemainingMs = phaseRemainingMs,
            phaseDurationMs = phaseDurationMs,
            routineResetMessage = routineResetMessage,
            allTargetSetsDone = completedSets >= setTarget.targetSets,
            completedBonusSets = completedBonusSets,
            isBonusSetActive = isBonusSetActive,
            bonusSetNumber = bonusSetNumber,
            carriedCompletedSets = carriedCompletedSets,
            sessionCompletedSets = sessionCompletedSets
        )
    }

    companion object {
        const val DEFAULT_REP_RESET_MS = 1_500L
        const val DEFAULT_SET_REST_MS = 3_500L
        const val DEFAULT_GET_READY_MS = 2_000L
        const val DEFAULT_BAD_FORM_GRACE_MS = 280L
        private const val STEP2_EXIT_CONFIRM_MS = 160L
        private const val MIN_SLOT_ENTRY_TRAVEL = 0.14f
        private const val MIN_ENTRY_SPEED = 0.40f
        private const val MIN_WHIP_RISE_UP = 0.20f
        private const val MIN_WHIP_TRAVEL = 0.34f
        private const val MIN_WHIP_PEAK_SPEED = 0.65f
        private const val MIN_CONTACT_WRIST_TRAVEL = 0.30f
        private const val MIN_CONTACT_PEAK_SPEED = 0.55f
        private const val MIN_SERVE_KNEE_EXTENSION_DEG = 7.5
        private const val MIN_SERVE_SHOULDER_RISE = 0.055f
        private const val MIN_SERVE_WRIST_TRAVEL = 0.24f
        private const val MIN_SERVE_PEAK_SPEED = 0.55f
    }
}
