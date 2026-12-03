package com.example

import com.example.ai.BoneStatus
import com.example.ai.LandmarkId
import com.example.ai.LiveDrillPoseEvaluator
import com.example.ai.NormalizedLandmark
import com.example.data.ImprovementSuggestion
import com.example.data.SwingJsonCodec
import com.example.data.TrainingDrill
import com.example.ui.components.IdealFormTopic
import com.example.ui.components.resolveIdealFormSpec
import com.example.ui.components.resolveIdealFormSpecForDrill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SwingModelsTest {
    @Test
    fun `improvements json round trip preserves all fields`() {
        val original = listOf(
            ImprovementSuggestion(
                title = "Earlier Unit Turn",
                priority = "High",
                issue = "Shoulders rotate late after bounce.",
                coachingCue = "Turn shoulders as soon as the ball crosses the net.",
                targetMetric = "Unit Turn & Coil"
            ),
            ImprovementSuggestion(
                title = "Extend Through Contact",
                priority = "Medium",
                issue = "Wrist breaks early across the body.",
                coachingCue = "Keep racket head on target line through 3 balls.",
                targetMetric = "Contact Point"
            )
        )

        val encoded = SwingJsonCodec.encodeImprovements(original)
        val decoded = SwingJsonCodec.decodeImprovements(encoded)

        assertEquals(original, decoded)
    }

    @Test
    fun `string list json round trip preserves order`() {
        val steps = listOf("Split step on bounce", "Coil shoulders", "Accelerate low to high")
        val encoded = SwingJsonCodec.encodeStringList(steps)
        val decoded = SwingJsonCodec.decodeStringList(encoded)
        assertEquals(steps, decoded)
    }

    @Test
    fun `ideal form spec maps serve and groundstroke suggestions accurately`() {
        val serveTrophy = resolveIdealFormSpec(
            strokeType = "Serve",
            suggestion = ImprovementSuggestion(
                title = "Deepen Trophy Position",
                priority = "High",
                issue = "Elbow and racket head do not drop into a relaxed trophy pose.",
                coachingCue = "Scratch your back with the racket frame.",
                targetMetric = "Swing Path & Lag"
            )
        )
        assertEquals(IdealFormTopic.SERVE_TROPHY, serveTrophy.topic)
        assertTrue(serveTrophy.checkpoints.size >= 3)

        val torsoCoil = resolveIdealFormSpec(
            strokeType = "Serve",
            suggestion = ImprovementSuggestion(
                title = "Increase Torso Coil",
                priority = "Medium",
                issue = "Insufficient shoulder rotation away from target.",
                coachingCue = "Show your chest to the back fence during the toss.",
                targetMetric = "Unit Turn & Coil"
            )
        )
        assertEquals(IdealFormTopic.UNIT_TURN, torsoCoil.topic)

        val forehandContact = resolveIdealFormSpec(
            strokeType = "Topspin Forehand",
            suggestion = ImprovementSuggestion(
                title = "Meet Ball Earlier",
                priority = "High",
                issue = "Contact happens behind the front hip.",
                coachingCue = "Strike out in front.",
                targetMetric = "Contact Point"
            )
        )
        assertEquals(IdealFormTopic.CONTACT_POINT, forehandContact.topic)
    }

    @Test
    fun `resolveIdealFormSpecForDrill maps training drills to demo clip topics`() {
        val trophyDrill = TrainingDrill(
            id = 1L,
            analysisId = 1L,
            title = "Trophy Pose Hold Drill",
            focusArea = "Swing Path & Lag",
            durationMinutes = 10,
            repsOrSets = "3 sets x 10 reps",
            difficulty = "Beginner",
            equipment = "Racket",
            steps = listOf("Toss upward", "Hold trophy balance"),
            successCriteria = "Elbow near shoulder height",
            completedSessions = 0,
            targetSessions = 5,
            isMastered = false,
            createdAtMillis = 0L
        )
        assertEquals(IdealFormTopic.SERVE_TROPHY, resolveIdealFormSpecForDrill(trophyDrill).topic)

        val stanceDrill = trophyDrill.copy(
            title = "Wide Base Split-Step Balance",
            focusArea = "Stance & Balance",
            steps = listOf("Land wider than shoulders", "Bend knees athletically"),
            successCriteria = "Stable upright torso over balanced feet"
        )
        assertEquals(IdealFormTopic.STANCE_BALANCE, resolveIdealFormSpecForDrill(stanceDrill).topic)
    }

    @Test
    fun `live drill pose evaluator scores good stance and missing body states`() {
        val emptyEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.STANCE_BALANCE, emptyMap())
        assertFalse(emptyEval.isBodyVisible)
        assertFalse(emptyEval.isGoodForm)

        // Athletic stance: wide ankles (> shoulder width), bent knees (~138 deg), upright torso
        val goodStance = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.42f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.58f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.44f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.56f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.36f, 0.70f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.64f, 0.70f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.37f, 0.88f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.63f, 0.88f)
        )
        val goodStanceEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.STANCE_BALANCE, goodStance)
        assertTrue(goodStanceEval.isBodyVisible)
        assertTrue("Expected score >= 78 but was ${goodStanceEval.formScore}", goodStanceEval.formScore >= 78)
        assertTrue(goodStanceEval.isGoodForm)

        // Narrow straight-leg posture with torso leaning sideways
        val poorStance = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.52f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.68f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.44f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.56f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.46f, 0.72f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.54f, 0.72f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.47f, 0.90f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.53f, 0.90f)
        )
        val poorStanceEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.STANCE_BALANCE, poorStance)
        assertTrue(poorStanceEval.isBodyVisible)
        assertFalse(poorStanceEval.isGoodForm)
        assertTrue(poorStanceEval.coachingCue.isNotBlank())

        // Serve trophy: tossing arm raised high, hitting elbow at shoulder height, hitting wrist UP above elbow
        val goodTrophy = goodStance + mapOf(
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.40f, 0.21f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.39f, 0.12f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.68f, 0.31f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.71f, 0.18f)
        )
        val trophyEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SERVE_TROPHY, goodTrophy)
        assertTrue("Expected trophy score >= 78 but was ${trophyEval.formScore}", trophyEval.formScore >= 78)
        assertTrue(trophyEval.isGoodForm)
        assertTrue("Locked Trophy pose should have no delta ghost bones", trophyEval.ghostBones.isEmpty())
        assertEquals("Hold steady", trophyEval.voiceCue)

        // Trophy arms with straight legs visible MUST require bending knees before passing (matching the squat shadow!)
        val straightLegTrophy = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.42f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.58f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.44f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.56f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.44f, 0.72f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.56f, 0.72f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.44f, 0.90f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.56f, 0.90f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.40f, 0.21f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.39f, 0.12f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.68f, 0.31f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.71f, 0.18f)
        )
        val straightLegEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SERVE_TROPHY, straightLegTrophy)
        assertFalse("Straight visible legs should block Trophy pass when squat shadow is shown", straightLegEval.isGoodForm)
        assertTrue(straightLegEval.formScore < 78)
        assertTrue(straightLegEval.ghostBones.isNotEmpty())
        assertTrue(straightLegEval.voiceCue.contains("Bend your knees", ignoreCase = true))

        // Waist-up Trophy arms without legs in frame must NOT get a score until the whole pose (legs included) is visible
        val waistUpTrophy = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.42f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.58f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.44f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.56f, 0.54f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.40f, 0.21f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.39f, 0.12f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.68f, 0.31f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.71f, 0.18f)
        )
        val waistUpTrophyEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SERVE_TROPHY, waistUpTrophy)
        assertFalse("Waist-up Trophy without legs should not be scored", waistUpTrophyEval.isBodyVisible)
        assertEquals(0, waistUpTrophyEval.formScore)
        assertFalse(waistUpTrophyEval.isGoodForm)
        assertTrue(waistUpTrophyEval.statusTitle.contains("Legs Out of Frame", ignoreCase = true))
        assertTrue(waistUpTrophyEval.voiceCue.contains("Legs out of frame", ignoreCase = true))

        // Squat only without arms visible in frame must NOT score the squat for a Trophy drill
        val squatNoArmsEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SERVE_TROPHY, goodStance)
        assertFalse("Trophy drill without arms in frame should not be marked visible/scored", squatNoArmsEval.isBodyVisible)
        assertEquals(0, squatNoArmsEval.formScore)
        assertFalse(squatNoArmsEval.isGoodForm)
        assertTrue(squatNoArmsEval.statusTitle.contains("Arms Out of Frame", ignoreCase = true))
        assertTrue(squatNoArmsEval.voiceCue.contains("Arms out of frame", ignoreCase = true))

        // Back-scratch freeze: tossing arm & knees are good, hitting wrist dropped BELOW hitting elbow
        val backScratchPose = goodStance + mapOf(
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.40f, 0.21f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.39f, 0.12f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.65f, 0.22f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.60f, 0.42f)
        )
        val backScratchEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SERVE_TROPHY, backScratchPose)
        assertFalse("Back-scratch should NOT pass Trophy Pose check", backScratchEval.isGoodForm)
        assertTrue(backScratchEval.formScore < 78)
        assertTrue(backScratchEval.statusTitle.contains("Back-Scratch", ignoreCase = true))
        assertTrue("Expected small delta ghost ONLY for hitting arm (2 bones)", backScratchEval.ghostBones.size == 2)
        assertTrue(backScratchEval.bones.any { it.status == BoneStatus.GOOD })
        assertTrue(backScratchEval.bones.any { it.status == BoneStatus.ADJUST })
        assertTrue(backScratchEval.voiceCue.contains("racket hand up", ignoreCase = true))

        // Poor stance should generate leg/posture delta ghost bones and a concise voice cue
        assertTrue(poorStanceEval.ghostBones.isNotEmpty())
        assertTrue(poorStanceEval.voiceCue.isNotBlank())

        // Waist-up stance without knees/ankles visible should not pass stance check
        val waistUpOnly = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.42f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.58f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.44f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.56f, 0.54f)
        )
        val waistUpEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.STANCE_BALANCE, waistUpOnly)
        assertFalse(waistUpEval.isGoodForm)
    }

    @Test
    fun `resolveDrillRoutineSpec extracts explicit hold seconds and dynamic sequences`() {
        val holdThreeSecDrill = TrainingDrill(
            id = 2L,
            analysisId = 1L,
            title = "Trophy Pose Hold Drill",
            focusArea = "Swing Path & Lag",
            durationMinutes = 10,
            repsOrSets = "3 sets x 8 reps",
            difficulty = "Beginner",
            equipment = "Racket",
            steps = listOf("Toss upward", "Hold the trophy pose for 3 seconds cleanly"),
            successCriteria = "Keep racket hand up before dropping",
            completedSessions = 0,
            targetSessions = 5,
            isMastered = false,
            createdAtMillis = 0L
        )
        val holdSpec = LiveDrillPoseEvaluator.resolveDrillRoutineSpec(holdThreeSecDrill, IdealFormTopic.SERVE_TROPHY)
        assertEquals(com.example.ai.DrillRoutineMode.STEADY_HOLD, holdSpec.mode)
        assertEquals(3000L, holdSpec.requiredHoldMs)

        val dynamicContactDrill = holdThreeSecDrill.copy(
            title = "Coil & Extend Through Contact",
            focusArea = "Contact Point",
            steps = listOf("Turn chest sideways", "Swing forward and extend out in front"),
            successCriteria = "Smooth transfer into contact"
        )
        val seqSpec = LiveDrillPoseEvaluator.resolveDrillRoutineSpec(dynamicContactDrill, IdealFormTopic.CONTACT_POINT)
        assertEquals(com.example.ai.DrillRoutineMode.TWO_STEP_SEQUENCE, seqSpec.mode)
        assertEquals(IdealFormTopic.UNIT_TURN, seqSpec.setupTopic)
    }

    @Test
    fun `drill set target parser handles sets reps seconds and defaults`() {
        val baseDrill = TrainingDrill(
            id = 3L,
            analysisId = 1L,
            title = "Serve Drill",
            focusArea = "Serve",
            durationMinutes = 10,
            repsOrSets = "3 sets x 10 reps",
            difficulty = "Intermediate",
            equipment = "Racket",
            steps = emptyList(),
            successCriteria = "",
            completedSessions = 0,
            targetSessions = 5,
            isMastered = false,
            createdAtMillis = 0L
        )
        val parsedStandard = com.example.ai.DrillSetTargetParser.parse(baseDrill)
        assertEquals(3, parsedStandard.targetSets)
        assertEquals(10, parsedStandard.repsPerSet)

        val parsedCompact = com.example.ai.DrillSetTargetParser.parse(baseDrill.copy(repsOrSets = "4 x 6 holds"))
        assertEquals(4, parsedCompact.targetSets)
        assertEquals(6, parsedCompact.repsPerSet)

        val parsedTimed = com.example.ai.DrillSetTargetParser.parse(baseDrill.copy(repsOrSets = "3 sets x 30s"))
        assertEquals(3, parsedTimed.targetSets)
        assertEquals(3, parsedTimed.repsPerSet)

        val parsedRepsOnly = com.example.ai.DrillSetTargetParser.parse(baseDrill.copy(repsOrSets = "8 swings"))
        assertEquals(1, parsedRepsOnly.targetSets)
        assertEquals(8, parsedRepsOnly.repsPerSet)

        val parsedDefault = com.example.ai.DrillSetTargetParser.parse(null)
        assertEquals(3, parsedDefault.targetSets)
        assertEquals(5, parsedDefault.repsPerSet)
        assertFalse(parsedDefault.isWarmUp)

        val parsedMastered = com.example.ai.DrillSetTargetParser.parse(baseDrill.copy(isMastered = true))
        assertEquals(1, parsedMastered.targetSets)
        assertEquals(10, parsedMastered.repsPerSet)
        assertTrue(parsedMastered.isWarmUp)
    }

    @Test
    fun `live drill set tracker stops at routine complete and supports bounded bonus sets`() {
        val routineSpec = com.example.ai.DrillRoutineSpec(
            mode = com.example.ai.DrillRoutineMode.STEADY_HOLD,
            requiredHoldMs = 1_000L,
            setupTopic = null,
            routineLabel = "Hold 1s",
            holdBrokenHint = "Hold steady."
        )
        val goodFeedback = com.example.ai.LivePoseFeedback(
            isBodyVisible = true,
            formScore = 92,
            isGoodForm = true,
            statusTitle = "Locked In",
            coachingCue = "Great!"
        )
        val resetPoseFeedback = com.example.ai.LivePoseFeedback(
            isBodyVisible = true,
            formScore = 40,
            isGoodForm = false,
            statusTitle = "Resetting",
            coachingCue = "Step back"
        )

        val tracker = com.example.ai.LiveDrillSetTracker(
            setTarget = com.example.ai.DrillSetTarget(targetSets = 2, repsPerSet = 2),
            repResetDurationMs = 1_200L,
            setRestDurationMs = 2_000L,
            getReadyDurationMs = 1_500L,
            badFormGraceDurationMs = 250L
        )

        // Single 100ms bad-frame jitter partway through a hold must not lose hold progress
        repeat(10) { tracker.tick(50L, routineSpec, goodFeedback, null) } // 500ms
        repeat(2) { tracker.tick(50L, routineSpec, resetPoseFeedback, null) } // 100ms jitter
        assertEquals(500L, tracker.snapshot().holdElapsedMs)

        // Complete Rep 1 (another 500ms)
        val rep1Events = mutableListOf<com.example.ai.DrillTrackerEvent>()
        repeat(10) { rep1Events += tracker.tick(50L, routineSpec, goodFeedback, null) }
        assertEquals(1, rep1Events.size)
        val repEvent = rep1Events.first() as com.example.ai.DrillTrackerEvent.RepCompleted
        assertEquals(1, repEvent.repInSet)
        assertEquals(2, repEvent.repsPerSet)
        assertEquals(1, repEvent.currentSet)

        // Should now be in REP_RESET, giving the player a window to drop arms/reset without breaking hold
        assertEquals(com.example.ai.DrillSessionPhase.REP_RESET, tracker.snapshot().phase)
        repeat(10) {
            val resetEvents = tracker.tick(50L, routineSpec, resetPoseFeedback, null)
            assertTrue(resetEvents.isEmpty())
        }
        assertEquals(null, tracker.snapshot().routineResetMessage)
        assertEquals(com.example.ai.DrillSessionPhase.REP_RESET, tracker.snapshot().phase)

        // Finish remaining 700ms of REP_RESET window
        repeat(14) { tracker.tick(50L, routineSpec, resetPoseFeedback, null) }
        assertEquals(com.example.ai.DrillSessionPhase.PERFORMING, tracker.snapshot().phase)

        // Complete Rep 2 -> triggers Set 1 Complete notification
        val rep2Events = mutableListOf<com.example.ai.DrillTrackerEvent>()
        repeat(20) { rep2Events += tracker.tick(50L, routineSpec, goodFeedback, null) }
        assertEquals(1, rep2Events.size)
        val set1Event = rep2Events.first() as com.example.ai.DrillTrackerEvent.SetCompleted
        assertEquals(1, set1Event.completedSets)
        assertEquals(2, set1Event.targetSets)
        assertFalse(set1Event.allTargetSetsDone)
        assertEquals(com.example.ai.DrillSessionPhase.SET_COMPLETE_REST, tracker.snapshot().phase)

        // Skip rest into Set 2 and verify Rep 0/2, Set 2/2
        tracker.skipRestAndStartNextSet()
        assertEquals(com.example.ai.DrillSessionPhase.PERFORMING, tracker.snapshot().phase)
        assertEquals(2, tracker.snapshot().currentSetNumber)
        assertEquals(0, tracker.snapshot().repInSet)

        // Finish Rep 1 & Rep 2 of Set 2 -> stops at ROUTINE_COMPLETE
        repeat(20) { tracker.tick(50L, routineSpec, goodFeedback, null) } // Rep 1
        repeat(24) { tracker.tick(50L, routineSpec, resetPoseFeedback, null) } // 1.2s reset
        val finalSetEvents = mutableListOf<com.example.ai.DrillTrackerEvent>()
        repeat(20) { finalSetEvents += tracker.tick(50L, routineSpec, goodFeedback, null) }
        val finalEvent = finalSetEvents.first() as com.example.ai.DrillTrackerEvent.SetCompleted
        assertEquals(2, finalEvent.completedSets)
        assertTrue(finalEvent.allTargetSetsDone)
        assertFalse(finalEvent.isBonusSet)
        assertTrue(tracker.snapshot().allTargetSetsDone)
        assertEquals(com.example.ai.DrillSessionPhase.ROUTINE_COMPLETE, tracker.snapshot().phase)

        // Holding good form for 5 more seconds in ROUTINE_COMPLETE must NOT record more reps!
        repeat(100) {
            val extraEvents = tracker.tick(50L, routineSpec, goodFeedback, null)
            assertTrue(extraEvents.isEmpty())
        }
        assertEquals(4, tracker.snapshot().totalReps)
        assertEquals(2, tracker.snapshot().completedSets)

        // Opt into ONE Bonus Set -> enters 1.5s GET_READY_COUNTDOWN, runs 1 set, and stops again!
        tracker.startBonusSet()
        assertEquals(com.example.ai.DrillSessionPhase.GET_READY_COUNTDOWN, tracker.snapshot().phase)
        assertTrue(tracker.snapshot().isBonusSetActive)
        assertEquals(1, tracker.snapshot().bonusSetNumber)

        // Good form during GET_READY_COUNTDOWN must wait until countdown expires
        repeat(29) { tracker.tick(50L, routineSpec, goodFeedback, null) }
        assertEquals(com.example.ai.DrillSessionPhase.GET_READY_COUNTDOWN, tracker.snapshot().phase)
        tracker.tick(50L, routineSpec, goodFeedback, null)
        assertEquals(com.example.ai.DrillSessionPhase.PERFORMING, tracker.snapshot().phase)

        // Perform Rep 1 & Rep 2 of Bonus Set 1 -> returns to ROUTINE_COMPLETE
        repeat(20) { tracker.tick(50L, routineSpec, goodFeedback, null) } // Bonus Rep 1
        repeat(24) { tracker.tick(50L, routineSpec, resetPoseFeedback, null) } // 1.2s reset
        val bonusEvents = mutableListOf<com.example.ai.DrillTrackerEvent>()
        repeat(20) { bonusEvents += tracker.tick(50L, routineSpec, goodFeedback, null) } // Bonus Rep 2
        val bonusEvent = bonusEvents.first() as com.example.ai.DrillTrackerEvent.SetCompleted
        assertTrue(bonusEvent.isBonusSet)
        assertEquals(1, bonusEvent.bonusSetsCompleted)
        assertEquals(1, tracker.snapshot().completedBonusSets)
        assertEquals(6, tracker.snapshot().totalReps)
        assertEquals(com.example.ai.DrillSessionPhase.ROUTINE_COMPLETE, tracker.snapshot().phase)

        // Restart resets back cleanly into GET_READY_COUNTDOWN
        tracker.restartRoutine()
        assertEquals(com.example.ai.DrillSessionPhase.GET_READY_COUNTDOWN, tracker.snapshot().phase)
        assertEquals(0, tracker.snapshot().completedSets)
        assertEquals(0, tracker.snapshot().totalReps)
    }

    @Test
    fun `swing lag requires coiled torso bent knees and outward bent lag arm`() {
        // Coiled torso (shoulderWidth = 0.08, torsoHeight = 0.24 -> turnRatio = 0.33), bent knees (~138 deg)
        val coiledBentBase = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.46f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.54f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.47f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.53f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.39f, 0.70f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.59f, 0.70f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.42f, 0.88f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.58f, 0.88f)
        )

        // 1. Turning sideways with arms hanging passively by sides MUST NOT score
        val turnedArmsAtSides = coiledBentBase + mapOf(
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.45f, 0.42f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.46f, 0.53f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.55f, 0.42f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.56f, 0.52f)
        )
        val hangingEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, turnedArmsAtSides)
        assertFalse("Turning with arms at sides must NOT score", hangingEval.isGoodForm)
        assertTrue(hangingEval.formScore < 78)
        assertTrue(hangingEval.ghostBones.isNotEmpty())

        // 2. Turning sideways with elbow bent ~110 deg tucked tight at torso (not extended into lag slot) MUST NOT score
        val tuckedBend = coiledBentBase + mapOf(
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.45f, 0.41f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.47f, 0.47f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.54f, 0.41f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.56f, 0.45f)
        )
        val tuckedEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, tuckedBend)
        assertFalse("Tucked arms next to waist must NOT score Swing Lag", tuckedEval.isGoodForm)
        assertTrue(tuckedEval.formScore < 78)

        // 3. Facing flat forward with good lag arm MUST NOT score (turnRatio = 0.20 / 0.24 = 0.83 > 0.68)
        val flatFacingLag = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.40f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.60f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.43f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.57f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.36f, 0.70f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.64f, 0.70f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.37f, 0.88f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.63f, 0.88f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.41f, 0.41f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.46f, 0.44f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.63f, 0.41f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.73f, 0.45f)
        )
        val flatEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, flatFacingLag)
        assertFalse("Flat-facing stance must NOT pass Wall Scratch Drill", flatEval.isGoodForm)
        assertTrue(flatEval.formScore < 78)

        // 4. Turned sideways + valid lag slot arm, but locked straight legs MUST NOT score
        val straightLegsLag = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.46f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.54f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.47f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.53f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.47f, 0.72f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.53f, 0.72f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.47f, 0.90f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.53f, 0.90f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.45f, 0.42f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.46f, 0.52f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.57f, 0.41f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.67f, 0.45f)
        )
        val straightLegsEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, straightLegsLag)
        assertFalse("Straight visible legs must block Swing Lag pass", straightLegsEval.isGoodForm)
        assertTrue(straightLegsEval.formScore < 78)
        assertTrue(straightLegsEval.ghostBones.isNotEmpty())

        // 5. Full valid Wall Scratch / Racket Lag form: coiled torso + bent knees + hitting arm dropped & extended ~125 deg into lag slot
        val validLag = coiledBentBase + mapOf(
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.45f, 0.42f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.47f, 0.48f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.57f, 0.41f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.67f, 0.45f)
        )
        val validEval = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, validLag)
        assertTrue("Expected valid Swing Lag score >= 78 but was ${validEval.formScore}", validEval.formScore >= 78)
        assertTrue(validEval.isGoodForm)
        assertTrue("Valid Swing Lag pose should have no delta ghost bones", validEval.ghostBones.isEmpty())
    }

    @Test
    fun `incrementDrillSessionById records multiple completed sets accurately`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.AceFormDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val dao = db.swingDao()
            val repo = com.example.data.SwingRepository(
                dao = dao,
                videoProcessor = com.example.ai.VideoProcessor(context),
                aiCoachService = com.example.ai.TennisAiCoachService()
            )
            kotlinx.coroutines.runBlocking {
                dao.insertDrills(
                    listOf(
                        com.example.data.TrainingDrillEntity(
                            id = 42L,
                            analysisId = 1L,
                            title = "Wall Scratch Drill",
                            focusArea = "Swing Path & Lag",
                            durationMinutes = 15,
                            repsOrSets = "3 sets x 15 reps",
                            difficulty = "Intermediate",
                            equipment = "Wall & Racket",
                            stepsJson = SwingJsonCodec.encodeStringList(listOf("Coil", "Drop into lag", "Whip up")),
                            successCriteria = "Clean lag slot",
                            completedSessions = 0,
                            targetSessions = 5,
                            isMastered = false,
                            createdAtMillis = 0L
                        )
                    )
                )

                // Completing 2 sets in Live Coach advances progress from 0/3 to 2/3 (aligning with "3 sets x 15 reps")
                repo.incrementDrillSessionById(42L, count = 2)
                val afterTwoSets = repo.getDrillById(42L)!!
                assertEquals(2, afterTwoSets.completedSessions)
                assertEquals(3, afterTwoSets.targetSessions)
                assertFalse(afterTwoSets.isMastered)

                // Completing remaining sets caps cleanly at 3/3 and marks mastered
                repo.incrementDrillSessionById(42L, count = 2)
                val afterTotal = repo.getDrillById(42L)!!
                assertEquals(3, afterTotal.completedSessions)
                assertEquals(3, afterTotal.targetSessions)
                assertTrue(afterTotal.isMastered)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `wall scratch drill does not score when motionless and requires swing motion per rep`() {
        val specWithoutDrill = LiveDrillPoseEvaluator.resolveDrillRoutineSpec(null, IdealFormTopic.SWING_LAG)
        assertEquals(com.example.ai.DrillRoutineMode.TWO_STEP_SEQUENCE, specWithoutDrill.mode)

        val readyCoilPose = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.46f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.54f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.47f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.53f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.39f, 0.70f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.59f, 0.70f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.42f, 0.88f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.58f, 0.88f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.44f, 0.40f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.48f, 0.38f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.52f, 0.41f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.47f, 0.40f)
        )
        val lagSlotPose = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.46f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.54f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.47f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.53f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.39f, 0.70f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.59f, 0.70f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.42f, 0.88f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.58f, 0.88f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.45f, 0.42f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.47f, 0.48f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.57f, 0.41f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.67f, 0.45f)
        )

        val whipUpFinishPose = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.46f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.54f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.47f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.53f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.39f, 0.70f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.59f, 0.70f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.42f, 0.88f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.58f, 0.88f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.45f, 0.42f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.47f, 0.48f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.53f, 0.36f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.46f, 0.28f)
        )

        val setupAtReady = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.UNIT_TURN, readyCoilPose)
        val lagAtReady = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, readyCoilPose)
        val setupAtLag = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.UNIT_TURN, lagSlotPose)
        val lagAtLag = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, lagSlotPose)
        val setupAtWhip = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.UNIT_TURN, whipUpFinishPose)
        val lagAtWhip = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, whipUpFinishPose)

        assertTrue(setupAtReady.isGoodForm)
        assertFalse(lagAtReady.isGoodForm)
        assertTrue(lagAtLag.isGoodForm)
        assertFalse(lagAtWhip.isGoodForm)

        val tracker = com.example.ai.LiveDrillSetTracker(
            setTarget = com.example.ai.DrillSetTarget(targetSets = 1, repsPerSet = 3),
            repResetDurationMs = 1_000L
        )

        // 1. Standing completely motionless in a valid lag pose for 6 seconds MUST score ZERO reps
        repeat(120) {
            val events = tracker.tick(50L, specWithoutDrill, lagAtLag, setupAtLag)
            assertTrue("Motionless lag pose must never score a rep", events.none { it is com.example.ai.DrillTrackerEvent.RepCompleted || it is com.example.ai.DrillTrackerEvent.SetCompleted })
        }
        assertEquals(0, tracker.snapshot().totalReps)

        // 2. Locking Step 1 (Coil) then moving into Lag Slot and FREEZING without whipping up MUST score ZERO reps!
        tracker.reset()
        repeat(5) { tracker.tick(50L, specWithoutDrill, lagAtReady, setupAtReady) } // Step 1 lock
        assertTrue(tracker.snapshot().sequenceStep1Ready)
        repeat(30) {
            val noWhipEvents = tracker.tick(50L, specWithoutDrill, lagAtLag, setupAtLag)
            assertTrue("Posing in lag without whipping up must NOT score", noWhipEvents.none { it is com.example.ai.DrillTrackerEvent.RepCompleted })
        }
        assertEquals(0, tracker.snapshot().totalReps)

        // 3. Whipping upward/forward out of the lag slot completes Rep 1!
        val rep1Events = mutableListOf<com.example.ai.DrillTrackerEvent>()
        rep1Events += tracker.tick(50L, specWithoutDrill, lagAtWhip, setupAtWhip)
        assertTrue("Whip up from lag slot should complete Rep 1", rep1Events.any { it is com.example.ai.DrillTrackerEvent.RepCompleted })
        assertEquals(1, tracker.snapshot().totalReps)

        // Wait through 1s REP_RESET, remain motionless in lag pose -> must NOT score Rep 2!
        repeat(20) { tracker.tick(50L, specWithoutDrill, lagAtLag, setupAtLag) }
        assertEquals(com.example.ai.DrillSessionPhase.PERFORMING, tracker.snapshot().phase)
        repeat(30) {
            val frozenEvents = tracker.tick(50L, specWithoutDrill, lagAtLag, setupAtLag)
            assertTrue("Staying motionless after Rep 1 must not score Rep 2", frozenEvents.none { it is com.example.ai.DrillTrackerEvent.RepCompleted || it is com.example.ai.DrillTrackerEvent.SetCompleted })
        }
        assertEquals(1, tracker.snapshot().totalReps)

        // 4. Moving back from Lag pose to Ready stance MUST NOT score Rep 2!
        repeat(8) {
            val readyEvents = tracker.tick(50L, specWithoutDrill, lagAtReady, setupAtReady)
            assertTrue("Returning to Ready stance must NOT score Rep 2", readyEvents.none { it is com.example.ai.DrillTrackerEvent.RepCompleted })
        }
        assertEquals(1, tracker.snapshot().totalReps)
        assertTrue("Cleanly resetting to Ready should now lock Step 1 for the next rep", tracker.snapshot().sequenceStep1Ready)

        // 5. Perform genuine second swing: Drop into Lag -> Whip Up -> scores Rep 2!
        tracker.tick(50L, specWithoutDrill, lagAtLag, setupAtLag)
        val rep2Events = tracker.tick(50L, specWithoutDrill, lagAtWhip, setupAtWhip)
        assertTrue(rep2Events.any { it is com.example.ai.DrillTrackerEvent.RepCompleted })
        assertEquals(2, tracker.snapshot().totalReps)
    }

    @Test
    fun `unit turn and swing lag reject opposite-side turns and respect left vs right handedness`() {
        // Right-handed coil: right shoulder farther back (larger z), left shoulder closer to camera (smaller z)
        val rightyTurnedLag = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.46f, 0.30f, z = -0.09f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.54f, 0.30f, z = 0.09f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.47f, 0.54f, z = -0.04f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.53f, 0.54f, z = 0.04f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.39f, 0.70f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.59f, 0.70f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.42f, 0.88f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.58f, 0.88f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.45f, 0.42f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.47f, 0.48f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.57f, 0.41f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.67f, 0.45f)
        )

        // Left-handed coil: left shoulder farther back (larger z), right shoulder closer (smaller z), LEFT arm in lag slot
        val leftyTurnedLag = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.46f, 0.30f, z = 0.09f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.54f, 0.30f, z = -0.09f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.47f, 0.54f, z = 0.04f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.53f, 0.54f, z = -0.04f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.39f, 0.70f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.59f, 0.70f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.42f, 0.88f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.58f, 0.88f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.43f, 0.41f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.33f, 0.45f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.55f, 0.42f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.53f, 0.48f)
        )

        // Right-handed mode: accepts righty coil+lag, rejects opposite (left-shoulder-back) turn & left arm
        assertTrue(LiveDrillPoseEvaluator.evaluate(IdealFormTopic.UNIT_TURN, rightyTurnedLag, isRightHanded = true).isGoodForm)
        assertTrue(LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, rightyTurnedLag, isRightHanded = true).isGoodForm)

        val wrongWayUnitTurn = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.UNIT_TURN, leftyTurnedLag, isRightHanded = true)
        assertFalse("Turning opposite shoulder back must NOT pass righty UNIT_TURN", wrongWayUnitTurn.isGoodForm)
        assertEquals("Wrong Side Turn", wrongWayUnitTurn.statusTitle)

        val wrongWayLag = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, leftyTurnedLag, isRightHanded = true)
        assertFalse("Opposite turn & left arm must NOT pass righty SWING_LAG", wrongWayLag.isGoodForm)
        assertEquals("Wrong Side Turn", wrongWayLag.statusTitle)

        // Even if turned the right way, extending only the NON-dominant (left) arm must NOT pass righty SWING_LAG
        val wrongArmLag = rightyTurnedLag.toMutableMap().apply {
            this[LandmarkId.LEFT_ELBOW] = NormalizedLandmark(0.43f, 0.41f)
            this[LandmarkId.LEFT_WRIST] = NormalizedLandmark(0.33f, 0.45f)
            this[LandmarkId.RIGHT_ELBOW] = NormalizedLandmark(0.55f, 0.42f)
            this[LandmarkId.RIGHT_WRIST] = NormalizedLandmark(0.54f, 0.52f)
        }
        assertFalse(
            "Extending left arm while right arm hangs passively must NOT pass righty SWING_LAG",
            LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, wrongArmLag, isRightHanded = true).isGoodForm
        )

        // Left-handed mode: accepts lefty coil+lag, rejects righty coil+lag
        assertTrue(LiveDrillPoseEvaluator.evaluate(IdealFormTopic.UNIT_TURN, leftyTurnedLag, isRightHanded = false).isGoodForm)
        assertTrue(LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, leftyTurnedLag, isRightHanded = false).isGoodForm)
        assertFalse(
            "Righty turn must NOT pass lefty SWING_LAG",
            LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SWING_LAG, rightyTurnedLag, isRightHanded = false).isGoodForm
        )
    }

    @Test
    fun `step-in leg drive serve routes to dynamic two-step serve launch and requires leg drive plus overhead swing`() {
        val serveDriveDrill = TrainingDrill(
            id = 55L,
            analysisId = 1L,
            title = "Step-In Leg Drive Serve",
            focusArea = "Stance & Balance",
            durationMinutes = 12,
            repsOrSets = "3 sets x 8 reps",
            difficulty = "Intermediate",
            equipment = "Racket & Balls",
            steps = listOf(
                "Step in with balanced base and bend knees in Trophy",
                "Explode upward with leg drive and swing high overhead"
            ),
            successCriteria = "Knees extend cleanly into overhead contact",
            completedSessions = 0,
            targetSessions = 5,
            isMastered = false,
            createdAtMillis = 0L
        )
        assertEquals(IdealFormTopic.SERVE_TROPHY, resolveIdealFormSpecForDrill(serveDriveDrill).topic)
        val driveSpec = LiveDrillPoseEvaluator.resolveDrillRoutineSpec(serveDriveDrill, IdealFormTopic.SERVE_TROPHY)
        assertEquals(com.example.ai.DrillRoutineMode.TWO_STEP_SEQUENCE, driveSpec.mode)
        assertTrue(driveSpec.requireServeDriveSwing)

        // Trophy load: knees bent (~142 deg), tossing arm up, right hitting arm in L-shape
        val trophyLoadPose = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.42f, 0.32f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.58f, 0.32f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.44f, 0.56f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.56f, 0.56f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.37f, 0.72f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.63f, 0.72f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.39f, 0.90f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.61f, 0.90f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.40f, 0.22f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.39f, 0.13f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.68f, 0.33f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.71f, 0.20f)
        )
        // Driven serve launch: knees extend tall (~176 deg) & hitting wrist drives high overhead with extended elbow (~165 deg)
        val serveLaunchPose = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.42f, 0.28f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.58f, 0.28f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.44f, 0.52f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.56f, 0.52f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.44f, 0.70f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.56f, 0.70f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.44f, 0.88f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.56f, 0.88f),
            LandmarkId.LEFT_ELBOW to NormalizedLandmark(0.40f, 0.34f),
            LandmarkId.LEFT_WRIST to NormalizedLandmark(0.42f, 0.40f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.60f, 0.17f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.58f, 0.06f)
        )

        val setupTrophy = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SERVE_TROPHY, trophyLoadPose, isRightHanded = true)
        val launchAtTrophy = LiveDrillPoseEvaluator.evaluateServeDriveLaunch(trophyLoadPose, isRightHanded = true)
        val setupLaunch = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SERVE_TROPHY, serveLaunchPose, isRightHanded = true)
        val launchAtPeak = LiveDrillPoseEvaluator.evaluateServeDriveLaunch(serveLaunchPose, isRightHanded = true)

        assertTrue(setupTrophy.isGoodForm)
        assertFalse(launchAtTrophy.isGoodForm)
        assertFalse(setupLaunch.isGoodForm)
        assertTrue("Extended legs + overhead arm should score good Serve Drive Launch", launchAtPeak.isGoodForm)

        val tracker = com.example.ai.LiveDrillSetTracker(
            setTarget = com.example.ai.DrillSetTarget(targetSets = 1, repsPerSet = 4),
            repResetDurationMs = 1_000L
        )

        // 1. Holding Trophy motionless forever MUST score 0 reps
        repeat(60) {
            val ev = tracker.tick(50L, driveSpec, launchAtTrophy, setupTrophy)
            assertTrue("Holding Trophy alone must not score dynamic serve rep", ev.none { it is com.example.ai.DrillTrackerEvent.RepCompleted })
        }
        assertTrue(tracker.snapshot().sequenceStep1Ready)
        assertEquals(0, tracker.snapshot().totalReps)

        // 2. Reaching high overhead while keeping knees bent (no leg drive!) MUST NOT score
        val noLegDrivePose = trophyLoadPose.toMutableMap().apply {
            this[LandmarkId.RIGHT_ELBOW] = NormalizedLandmark(0.60f, 0.19f)
            this[LandmarkId.RIGHT_WRIST] = NormalizedLandmark(0.58f, 0.08f)
        }
        val launchNoLegs = LiveDrillPoseEvaluator.evaluateServeDriveLaunch(noLegDrivePose, isRightHanded = true)
        val setupNoLegs = LiveDrillPoseEvaluator.evaluate(IdealFormTopic.SERVE_TROPHY, noLegDrivePose, isRightHanded = true)
        assertFalse("Overhead arm without extending knees must fail leg drive launch", launchNoLegs.isGoodForm)
        repeat(10) {
            val ev = tracker.tick(50L, driveSpec, launchNoLegs, setupNoLegs)
            assertTrue(ev.none { it is com.example.ai.DrillTrackerEvent.RepCompleted })
        }
        assertEquals(0, tracker.snapshot().totalReps)

        // Reset cleanly -> load Trophy -> explode upward into overhead serve launch -> scores Rep 1!
        tracker.reset()
        repeat(5) { tracker.tick(50L, driveSpec, launchAtTrophy, setupTrophy) } // Step 1 lock
        assertTrue(tracker.snapshot().sequenceStep1Ready)

        val rep1Events = mutableListOf<com.example.ai.DrillTrackerEvent>()
        repeat(4) { rep1Events += tracker.tick(50L, driveSpec, launchAtPeak, setupLaunch) }
        assertTrue("Leg drive + overhead launch should complete Rep 1", rep1Events.any { it is com.example.ai.DrillTrackerEvent.RepCompleted })
        assertEquals(1, tracker.snapshot().totalReps)

        // Wait through REP_RESET, then lower back down into Trophy -> must NOT score Rep 2!
        repeat(20) { tracker.tick(50L, driveSpec, launchAtPeak, setupLaunch) }
        repeat(8) {
            val resetEvents = tracker.tick(50L, driveSpec, launchAtTrophy, setupTrophy)
            assertTrue("Resetting back down into Trophy must NOT score Rep 2", resetEvents.none { it is com.example.ai.DrillTrackerEvent.RepCompleted })
        }
        assertEquals(1, tracker.snapshot().totalReps)
    }

    @Test
    fun `partially completed drill carries over progress and waits at completion for exit or bonus set`() {
        val partialDrill = TrainingDrill(
            id = 77L,
            analysisId = 1L,
            title = "Step-In Leg Drive Serve",
            focusArea = "Stance & Balance",
            durationMinutes = 15,
            repsOrSets = "3 sets x 2 serves",
            difficulty = "Intermediate",
            equipment = "Racket & Balls",
            steps = listOf("Trophy load", "Explode legs and swing"),
            successCriteria = "Clean leg drive",
            completedSessions = 2,
            targetSessions = 5,
            isMastered = false,
            createdAtMillis = 0L
        )

        val parsedPartial = com.example.ai.DrillSetTargetParser.parse(partialDrill)
        assertEquals(3, parsedPartial.targetSets)
        assertEquals(2, parsedPartial.repsPerSet)
        assertEquals(2, parsedPartial.initialCompletedSets)
        assertFalse(parsedPartial.isWarmUp)

        val parsedMastered = com.example.ai.DrillSetTargetParser.parse(partialDrill.copy(isMastered = true))
        assertEquals(1, parsedMastered.targetSets)
        assertEquals(0, parsedMastered.initialCompletedSets)
        assertTrue(parsedMastered.isWarmUp)

        // Simulate LiveDrillCoachScreen initializing before async Room load completes, then calling updateTarget
        val tracker = com.example.ai.LiveDrillSetTracker(
            setTarget = com.example.ai.DrillSetTarget(targetSets = 3, repsPerSet = 5, initialCompletedSets = 0),
            repResetDurationMs = 500L,
            setRestDurationMs = 1_500L,
            getReadyDurationMs = 1_000L
        )
        tracker.updateTarget(parsedPartial)
        val initialSnap = tracker.snapshot()
        assertEquals(2, initialSnap.carriedCompletedSets)
        assertEquals(2, initialSnap.completedSets)
        assertEquals(0, initialSnap.sessionCompletedSets)
        assertEquals(3, initialSnap.currentSetNumber)
        assertEquals(com.example.ai.DrillSessionPhase.PERFORMING, initialSnap.phase)

        val holdSpec = com.example.ai.DrillRoutineSpec(
            mode = com.example.ai.DrillRoutineMode.STEADY_HOLD,
            requiredHoldMs = 500L,
            setupTopic = null,
            routineLabel = "Hold 0.5s",
            holdBrokenHint = "Hold steady."
        )
        val goodFeedback = com.example.ai.LivePoseFeedback(
            isBodyVisible = true,
            formScore = 90,
            isGoodForm = true,
            statusTitle = "Locked",
            coachingCue = "Nice"
        )
        val resetFeedback = com.example.ai.LivePoseFeedback(
            isBodyVisible = true,
            formScore = 40,
            isGoodForm = false,
            statusTitle = "Reset",
            coachingCue = "Reset"
        )

        // Complete the remaining 1 set (2 reps) -> should reach ROUTINE_COMPLETE immediately (3/3 sets)
        repeat(10) { tracker.tick(50L, holdSpec, goodFeedback, null) } // Rep 1
        repeat(10) { tracker.tick(50L, holdSpec, resetFeedback, null) } // 500ms REP_RESET
        val setDoneEvents = mutableListOf<com.example.ai.DrillTrackerEvent>()
        repeat(10) { setDoneEvents += tracker.tick(50L, holdSpec, goodFeedback, null) } // Rep 2 -> Set 3 complete

        val doneEvent = setDoneEvents.single() as com.example.ai.DrillTrackerEvent.SetCompleted
        assertEquals(3, doneEvent.completedSets)
        assertEquals(3, doneEvent.targetSets)
        assertTrue(doneEvent.allTargetSetsDone)
        assertFalse(doneEvent.isBonusSet)

        val completedSnap = tracker.snapshot()
        assertEquals(com.example.ai.DrillSessionPhase.ROUTINE_COMPLETE, completedSnap.phase)
        assertEquals(3, completedSnap.completedSets)
        assertEquals(1, completedSnap.sessionCompletedSets) // Only 1 new set to persist on Exit!
        assertTrue(completedSnap.allTargetSetsDone)

        // Must wait indefinitely on ROUTINE_COMPLETE without counting any more reps
        repeat(200) {
            val idleEvents = tracker.tick(50L, holdSpec, goodFeedback, null)
            assertTrue(idleEvents.isEmpty())
        }
        assertEquals(com.example.ai.DrillSessionPhase.ROUTINE_COMPLETE, tracker.snapshot().phase)
        assertEquals(1, tracker.snapshot().sessionCompletedSets)

        // User chooses Bonus Set -> enters GET_READY_COUNTDOWN, completes 1 bonus set, then waits again
        tracker.startBonusSet()
        assertEquals(com.example.ai.DrillSessionPhase.GET_READY_COUNTDOWN, tracker.snapshot().phase)
        assertTrue(tracker.snapshot().isBonusSetActive)
        repeat(20) { tracker.tick(50L, holdSpec, goodFeedback, null) } // 1s countdown
        assertEquals(com.example.ai.DrillSessionPhase.PERFORMING, tracker.snapshot().phase)

        repeat(10) { tracker.tick(50L, holdSpec, goodFeedback, null) } // Bonus Rep 1
        repeat(10) { tracker.tick(50L, holdSpec, resetFeedback, null) } // 500ms reset
        val bonusEvents = mutableListOf<com.example.ai.DrillTrackerEvent>()
        repeat(10) { bonusEvents += tracker.tick(50L, holdSpec, goodFeedback, null) } // Bonus Rep 2
        val bonusDone = bonusEvents.single() as com.example.ai.DrillTrackerEvent.SetCompleted
        assertTrue(bonusDone.isBonusSet)
        assertEquals(1, bonusDone.bonusSetsCompleted)
        assertEquals(com.example.ai.DrillSessionPhase.ROUTINE_COMPLETE, tracker.snapshot().phase)
        assertEquals(2, tracker.snapshot().sessionCompletedSets)
    }

    @Test
    fun `swing grade tier covers 0 to 100 contiguously in strict ascending progression`() {
        val tiers = com.example.data.SwingGradeTier.entries
        assertEquals(
            listOf(
                "Novice",
                "Recreational",
                "Intermediate",
                "Intermediate Club",
                "Competitive Club",
                "Advanced Competitive",
                "Tournament",
                "Pro Form"
            ),
            tiers.map { it.label }
        )

        // Verify strict ordering: Competitive Club > Intermediate Club > Intermediate
        assertTrue(com.example.data.SwingGradeTier.INTERMEDIATE_CLUB.rank > com.example.data.SwingGradeTier.INTERMEDIATE.rank)
        assertTrue(com.example.data.SwingGradeTier.COMPETITIVE_CLUB.rank > com.example.data.SwingGradeTier.INTERMEDIATE_CLUB.rank)
        assertEquals(com.example.data.SwingGradeTier.INTERMEDIATE_CLUB, com.example.data.SwingGradeTier.INTERMEDIATE.nextTier)
        assertEquals(com.example.data.SwingGradeTier.COMPETITIVE_CLUB, com.example.data.SwingGradeTier.INTERMEDIATE_CLUB.nextTier)
        assertEquals(null, com.example.data.SwingGradeTier.PRO_FORM.nextTier)

        // Verify every score from 0 to 100 maps monotonically with no gaps
        var prevRank = 0
        for (score in 0..100) {
            val tier = com.example.data.SwingGradeTier.fromScore(score)
            assertTrue("Score $score should fall inside ${tier.rangeText}", score in tier.minScore..tier.maxScore)
            assertTrue("Rank must be non-decreasing at score $score", tier.rank >= prevRank)
            prevRank = tier.rank
        }

        // Spot check boundaries
        assertEquals(com.example.data.SwingGradeTier.NOVICE, com.example.data.SwingGradeTier.fromScore(0))
        assertEquals(com.example.data.SwingGradeTier.NOVICE, com.example.data.SwingGradeTier.fromScore(39))
        assertEquals(com.example.data.SwingGradeTier.RECREATIONAL, com.example.data.SwingGradeTier.fromScore(40))
        assertEquals(com.example.data.SwingGradeTier.RECREATIONAL, com.example.data.SwingGradeTier.fromScore(54))
        assertEquals(com.example.data.SwingGradeTier.INTERMEDIATE, com.example.data.SwingGradeTier.fromScore(55))
        assertEquals(com.example.data.SwingGradeTier.INTERMEDIATE, com.example.data.SwingGradeTier.fromScore(64))
        assertEquals(com.example.data.SwingGradeTier.INTERMEDIATE_CLUB, com.example.data.SwingGradeTier.fromScore(65))
        assertEquals(com.example.data.SwingGradeTier.INTERMEDIATE_CLUB, com.example.data.SwingGradeTier.fromScore(72))
        assertEquals(com.example.data.SwingGradeTier.COMPETITIVE_CLUB, com.example.data.SwingGradeTier.fromScore(73))
        assertEquals(com.example.data.SwingGradeTier.COMPETITIVE_CLUB, com.example.data.SwingGradeTier.fromScore(79))
        assertEquals(com.example.data.SwingGradeTier.ADVANCED_COMPETITIVE, com.example.data.SwingGradeTier.fromScore(80))
        assertEquals(com.example.data.SwingGradeTier.TOURNAMENT, com.example.data.SwingGradeTier.fromScore(87))
        assertEquals(com.example.data.SwingGradeTier.PRO_FORM, com.example.data.SwingGradeTier.fromScore(94))
        assertEquals(com.example.data.SwingGradeTier.PRO_FORM, com.example.data.SwingGradeTier.fromScore(100))
    }

    @Test
    fun `serve follow-through drills route to SERVE_FOLLOW_THROUGH instead of groundstroke STANCE_BALANCE`() {
        val baseDrill = TrainingDrill(
            id = 101L,
            analysisId = 1L,
            title = "Shadow Serve Follow-Through Flow",
            focusArea = "Swing Fluidity and Complete Release",
            durationMinutes = 8,
            repsOrSets = "3 sets x 12 continuous swings",
            difficulty = "Intermediate",
            equipment = "Racket",
            steps = listOf("Start in Trophy", "Accelerate overhead with pronation", "Release smoothly across left hip"),
            successCriteria = "Relaxed deceleration beside non-dominant hip",
            completedSessions = 0,
            targetSessions = 3,
            isMastered = false,
            createdAtMillis = 0L
        )
        assertEquals(IdealFormTopic.SERVE_FOLLOW_THROUGH, resolveIdealFormSpecForDrill(baseDrill).topic)

        val mirrorServe = baseDrill.copy(
            id = 102L,
            title = "Shadow Serve Mirror Work",
            focusArea = "Follow-Through & Recovery",
            repsOrSets = "2 sets x 15 reps"
        )
        assertEquals(IdealFormTopic.SERVE_FOLLOW_THROUGH, resolveIdealFormSpecForDrill(mirrorServe).topic)

        // Live Coach routine for SERVE_FOLLOW_THROUGH should be a two-step serve sequence starting from Trophy
        val routineSpec = LiveDrillPoseEvaluator.resolveDrillRoutineSpec(baseDrill, IdealFormTopic.SERVE_FOLLOW_THROUGH)
        assertEquals(com.example.ai.DrillRoutineMode.TWO_STEP_SEQUENCE, routineSpec.mode)
        assertEquals(IdealFormTopic.SERVE_TROPHY, routineSpec.setupTopic)

        // Pose evaluation: right-handed serve finishing down and across toward left hip passes
        val goodFinishPose = mapOf(
            LandmarkId.LEFT_SHOULDER to NormalizedLandmark(0.42f, 0.30f),
            LandmarkId.RIGHT_SHOULDER to NormalizedLandmark(0.58f, 0.30f),
            LandmarkId.LEFT_HIP to NormalizedLandmark(0.44f, 0.54f),
            LandmarkId.RIGHT_HIP to NormalizedLandmark(0.56f, 0.54f),
            LandmarkId.LEFT_KNEE to NormalizedLandmark(0.40f, 0.72f),
            LandmarkId.RIGHT_KNEE to NormalizedLandmark(0.58f, 0.72f),
            LandmarkId.LEFT_ANKLE to NormalizedLandmark(0.41f, 0.90f),
            LandmarkId.RIGHT_ANKLE to NormalizedLandmark(0.59f, 0.89f),
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.50f, 0.44f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.41f, 0.56f)
        )
        val finishEval = LiveDrillPoseEvaluator.evaluate(
            IdealFormTopic.SERVE_FOLLOW_THROUGH,
            goodFinishPose,
            isRightHanded = true
        )
        assertTrue("Expected cross-body serve finish to pass, score=${finishEval.formScore}", finishEval.isGoodForm)

        // Unfinished arm still stuck high overhead should NOT pass SERVE_FOLLOW_THROUGH
        val unfinishedOverheadPose = goodFinishPose + mapOf(
            LandmarkId.RIGHT_ELBOW to NormalizedLandmark(0.60f, 0.19f),
            LandmarkId.RIGHT_WRIST to NormalizedLandmark(0.62f, 0.08f)
        )
        val unfinishedEval = LiveDrillPoseEvaluator.evaluate(
            IdealFormTopic.SERVE_FOLLOW_THROUGH,
            unfinishedOverheadPose,
            isRightHanded = true
        )
        assertFalse("Overhead arm without follow-through should fail SERVE_FOLLOW_THROUGH", unfinishedEval.isGoodForm)
    }

    @Test
    fun `drills with dedicated mechanical nuances map to distinct nuance animations and specs`() {
        val template = TrainingDrill(
            id = 300L,
            analysisId = 1L,
            title = "",
            focusArea = "",
            durationMinutes = 8,
            repsOrSets = "3 sets x 10 reps",
            difficulty = "Beginner",
            equipment = "Racket & Balls",
            steps = emptyList(),
            successCriteria = "",
            completedSessions = 0,
            targetSessions = 3,
            isMastered = false,
            createdAtMillis = 0L
        )

        val targetBoxSpec = resolveIdealFormSpecForDrill(
            template.copy(
                title = "Target Box Ball Toss Consistency Drill",
                focusArea = "Serve Ball Toss",
                steps = listOf("Place a target box in front of your lead foot", "Toss straight up and let ball land in the box")
            )
        )
        assertEquals(com.example.ui.components.DrillMotionNuance.SERVE_TOSS_TARGET_BOX, targetBoxSpec.nuance)
        assertEquals("Serve Ball Toss & Target Box", targetBoxSpec.title)

        val kneelingTossSpec = resolveIdealFormSpecForDrill(
            template.copy(
                title = "Toss and Catch Kneeling Drill",
                focusArea = "Serve Toss Control",
                steps = listOf("Kneel on your back knee", "Lift the ball straight up and catch it cleanly")
            )
        )
        assertEquals(com.example.ui.components.DrillMotionNuance.SERVE_TOSS_KNEELING_CATCH, kneelingTossSpec.nuance)
        assertEquals("Kneeling Toss & Catch Control", kneelingTossSpec.title)

        val trophyHoldSpec = resolveIdealFormSpecForDrill(
            template.copy(
                title = "Trophy Pose Hold Drill",
                focusArea = "Serve Trophy",
                steps = listOf("Hold the trophy pose for 3 seconds")
            )
        )
        assertEquals(com.example.ui.components.DrillMotionNuance.SERVE_TROPHY_HOLD, trophyHoldSpec.nuance)

        val legDriveSpec = resolveIdealFormSpecForDrill(
            template.copy(
                title = "Step-In Leg Drive Serve",
                focusArea = "Stance & Balance",
                steps = listOf("Step in and explode upward with leg drive")
            )
        )
        assertEquals(com.example.ui.components.DrillMotionNuance.SERVE_STEP_IN_LEG_DRIVE, legDriveSpec.nuance)

        val flowServeSpec = resolveIdealFormSpecForDrill(
            template.copy(
                title = "Shadow Serve Follow-Through Flow",
                focusArea = "Swing Fluidity and Complete Release"
            )
        )
        assertEquals(com.example.ui.components.DrillMotionNuance.SERVE_CONTINUOUS_FLOW, flowServeSpec.nuance)

        val mirrorServeSpec = resolveIdealFormSpecForDrill(
            template.copy(
                title = "Shadow Serve Mirror Work",
                focusArea = "Follow-Through & Recovery"
            )
        )
        assertEquals(com.example.ui.components.DrillMotionNuance.SERVE_MIRROR_CHECK, mirrorServeSpec.nuance)

        val seatedTowelSpec = resolveIdealFormSpecForDrill(
            template.copy(
                title = "Seated Towel Serve Release",
                focusArea = "Serve Follow-Through",
                steps = listOf(
                    "Sit upright on a stable chair facing the net or hitting target.",
                    "Hold a small towel in your serving hand and simulate the upward throwing motion.",
                    "Focus on high extension over your ear and finishing across your opposite hip."
                )
            )
        )
        assertEquals(com.example.ui.components.DrillMotionNuance.SERVE_SEATED_TOWEL, seatedTowelSpec.nuance)

        val wallLagSpec = resolveIdealFormSpecForDrill(
            template.copy(
                title = "Wall Scratch Racket Drop",
                focusArea = "Swing Path & Lag",
                steps = listOf("Stand near a fence/wall and drop racket into the lag slot")
            )
        )
        assertEquals(com.example.ui.components.DrillMotionNuance.WALL_OR_FENCE_SWING_LAG, wallLagSpec.nuance)
    }

    @Test
    fun `drill deduplicator blocks identical and same-nuance drills while preserving genuinely distinct nuances`() {
        val existingList = listOf(
            TrainingDrill(
                id = 201L,
                analysisId = 1L,
                title = "Target Box Ball Toss Consistency Drill",
                focusArea = "Serve Ball Toss",
                durationMinutes = 8,
                repsOrSets = "3 sets x 15 tosses",
                difficulty = "Beginner",
                equipment = "Balls & Target Box",
                steps = listOf("Lift ball straight up so it drops in the target box"),
                successCriteria = "8 of 10 land inside box",
                completedSessions = 3,
                targetSessions = 3,
                isMastered = true, // Already in the list (even if mastered!) -> do not re-add identical drill
                createdAtMillis = 1000L
            ),
            TrainingDrill(
                id = 202L,
                analysisId = 1L,
                title = "Shadow Serve Follow-Through Flow",
                focusArea = "Swing Fluidity and Complete Release",
                durationMinutes = 8,
                repsOrSets = "3 sets x 12 continuous swings",
                difficulty = "Intermediate",
                equipment = "Racket",
                steps = listOf("Swing smoothly across your opposite hip"),
                successCriteria = "Fluid release",
                completedSessions = 1,
                targetSessions = 3,
                isMastered = false,
                createdAtMillis = 2000L
            )
        )

        val candidates = listOf(
            // Exact duplicate of mastered drill already in list -> MUST be blocked
            com.example.data.GeneratedDrill(
                title = "Target Box Ball Toss Consistency",
                focusArea = "Serve Toss",
                durationMinutes = 8,
                repsOrSets = "3 sets x 12 tosses",
                difficulty = "Beginner",
                equipment = "Balls",
                steps = listOf("Toss into a floor target box"),
                successCriteria = "Consistent box landing"
            ),
            // Same nuance (SERVE_TOSS_TARGET_BOX) rephrased -> MUST be blocked
            com.example.data.GeneratedDrill(
                title = "Serve Toss Target Zone Placement",
                focusArea = "Ball Toss Consistency",
                durationMinutes = 10,
                repsOrSets = "3 sets x 10 tosses",
                difficulty = "Beginner",
                equipment = "Cones & Balls",
                steps = listOf("Toss ball so it lands in target zone"),
                successCriteria = "Clean placement"
            ),
            // Same nuance (SERVE_CONTINUOUS_FLOW) rephrased -> MUST be blocked
            com.example.data.GeneratedDrill(
                title = "Continuous Serve Fluid Release Drill",
                focusArea = "Serve Follow-Through",
                durationMinutes = 10,
                repsOrSets = "3 sets x 10 reps",
                difficulty = "Intermediate",
                equipment = "Racket",
                steps = listOf("Continuous fluid release across opposite hip"),
                successCriteria = "Zero braking"
            ),
            // DISTINCT nuance (SERVE_TOSS_KNEELING_CATCH) -> KEPT!
            com.example.data.GeneratedDrill(
                title = "Toss and Catch Kneeling Drill",
                focusArea = "Serve Toss Control",
                durationMinutes = 6,
                repsOrSets = "3 sets x 10 reps",
                difficulty = "Beginner",
                equipment = "Ball",
                steps = listOf("Kneel on back knee", "Toss vertically and catch cleanly"),
                successCriteria = "Catch without leaning"
            ),
            // Intra-batch duplicate of Kneeling Toss & Catch -> MUST be blocked
            com.example.data.GeneratedDrill(
                title = "Kneeling Ball Toss Catch",
                focusArea = "Serve Toss",
                durationMinutes = 6,
                repsOrSets = "2 sets x 12 reps",
                difficulty = "Beginner",
                equipment = "Ball",
                steps = listOf("Kneel down and toss-and-catch vertically"),
                successCriteria = "Quiet torso"
            ),
            // DISTINCT nuance (SERVE_STEP_IN_LEG_DRIVE) -> KEPT!
            com.example.data.GeneratedDrill(
                title = "Step-In Leg Drive Serve",
                focusArea = "Stance & Balance",
                durationMinutes = 12,
                repsOrSets = "3 sets x 10 serves",
                difficulty = "Intermediate",
                equipment = "Racket & Balls",
                steps = listOf("Step in to bend knees in Trophy", "Explode upward with leg drive"),
                successCriteria = "Explosive upward launch"
            )
        )

        val reconciliation = com.example.ai.DrillDeduplicator.reconcileWithExistingDrills(
            candidates = candidates,
            existingDrills = existingList
        )

        // Mastered "Target Box Ball Toss Consistency Drill" matched by candidate #1 -> reactivated ONCE (candidate #2 skipped as duplicate)
        assertEquals(
            listOf("Target Box Ball Toss Consistency Drill"),
            reconciliation.masteredDrillsToReactivate.map { it.first.title }
        )

        // Active "Shadow Serve Follow-Through Flow" matched -> skipped; distinct nuances kept once
        assertEquals(
            listOf("Toss and Catch Kneeling Drill", "Step-In Leg Drive Serve"),
            reconciliation.newDrillsToInsert.map { it.title }
        )
    }

    @Test
    fun `swing phase detector isolates active serve window inside a 10_5s clip with walk-in and walk-out`() {
        val durationMs = 10_500L
        val samples = listOf(
            // 0.5s - 3.5s: Walking into frame from edge with low wrists
            com.example.ai.PoseFrameSample(timeMs = 500L, bodyVisible = false),
            com.example.ai.PoseFrameSample(timeMs = 1500L, bodyVisible = true, hipCenterX = 0.12f, hipCenterY = 0.58f, shoulderCenterX = 0.12f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.14f, domWristY = 0.56f, domWristVisible = true),
            com.example.ai.PoseFrameSample(timeMs = 2800L, bodyVisible = true, hipCenterX = 0.35f, hipCenterY = 0.58f, shoulderCenterX = 0.35f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.38f, domWristY = 0.55f, domWristVisible = true),
            com.example.ai.PoseFrameSample(timeMs = 4200L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.52f, domWristY = 0.52f, domWristVisible = true, nonDomWristX = 0.54f, nonDomWristY = 0.50f, nonDomWristVisible = true),
            // 5.5s: Ready stance & ball toss initiation
            com.example.ai.PoseFrameSample(timeMs = 5500L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.48f, domWristY = 0.48f, domWristVisible = true, nonDomWristX = 0.56f, nonDomWristY = 0.44f, nonDomWristVisible = true, kneeBendRatio = 0.15f),
            // 6.1s: Trophy pose (tossing hand high above shoulder + knee squat load)
            com.example.ai.PoseFrameSample(timeMs = 6100L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.61f, shoulderCenterX = 0.49f, shoulderCenterY = 0.41f, torsoHeight = 0.20f, domWristX = 0.42f, domWristY = 0.34f, domWristVisible = true, domElbowY = 0.40f, domElbowVisible = true, nonDomWristX = 0.55f, nonDomWristY = 0.18f, nonDomWristVisible = true, kneeBendRatio = 0.65f),
            // 6.5s: Racket drop / lag behind spine (wrist dips below shoulder while elbow stays elevated)
            com.example.ai.PoseFrameSample(timeMs = 6500L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.44f, domWristY = 0.47f, domWristVisible = true, domElbowY = 0.32f, domElbowVisible = true, nonDomWristX = 0.52f, nonDomWristY = 0.34f, nonDomWristVisible = true, kneeBendRatio = 0.40f),
            // 6.8s: Explosive overhead Contact (dominant wrist way above head + peak relative speed)
            com.example.ai.PoseFrameSample(timeMs = 6800L, bodyVisible = true, hipCenterX = 0.53f, hipCenterY = 0.52f, shoulderCenterX = 0.53f, shoulderCenterY = 0.32f, torsoHeight = 0.20f, domWristX = 0.56f, domWristY = 0.08f, domWristVisible = true, domElbowY = 0.19f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.45f, nonDomWristVisible = true, kneeBendRatio = 0.05f),
            // 7.3s: Cross-hip Finish
            com.example.ai.PoseFrameSample(timeMs = 7300L, bodyVisible = true, hipCenterX = 0.55f, hipCenterY = 0.57f, shoulderCenterX = 0.56f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, domWristX = 0.46f, domWristY = 0.56f, domWristVisible = true, nonDomWristX = 0.48f, nonDomWristY = 0.48f, nonDomWristVisible = true),
            // 8.6s - 10.0s: Walking back toward camera to stop recording
            com.example.ai.PoseFrameSample(timeMs = 8600L, bodyVisible = true, hipCenterX = 0.72f, hipCenterY = 0.58f, shoulderCenterX = 0.72f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.70f, domWristY = 0.54f, domWristVisible = true),
            com.example.ai.PoseFrameSample(timeMs = 9900L, bodyVisible = true, hipCenterX = 0.88f, hipCenterY = 0.58f, shoulderCenterX = 0.88f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.85f, domWristY = 0.52f, domWristVisible = true)
        )

        val detected = com.example.ai.SwingPhaseDetector.detectPhasesFromSamples(
            samples = samples,
            durationMs = durationMs,
            requestedStroke = "Serve"
        )

        assertTrue("Expected serve-like detection", detected.detectedServeLike)
        assertTrue("Expected pose detection flag", detected.usedPoseDetection)
        assertEquals(6800L, detected.contactMs)
        assertEquals(6500L, detected.lagMs)
        assertEquals(6100L, detected.coilMs)
        assertEquals(5500L, detected.readyMs)
        assertEquals(7300L, detected.finishMs)
        assertTrue("Active window should exclude early walk-in: ${detected.windowStartMs}", detected.windowStartMs >= 4800L)
        assertTrue("Active window should exclude late walk-out: ${detected.windowEndMs}", detected.windowEndMs <= 8000L)

        // Valid AI phase timestamps override on-device estimates cleanly
        val mergedValid = com.example.ai.SwingPhaseDetector.mergeWithAiPhaseTimestamps(
            aiTimestampsSeconds = listOf(5.4, 6.05, 6.45, 6.78, 7.35),
            fallback = detected,
            durationMs = durationMs
        )
        assertEquals(listOf(5400L, 6050L, 6450L, 6780L, 7350L), mergedValid)

        // Out-of-order AI timestamps fall back safely to on-device pose phases
        val mergedInvalid = com.example.ai.SwingPhaseDetector.mergeWithAiPhaseTimestamps(
            aiTimestampsSeconds = listOf(5.4, 6.8, 6.2, 6.7, 7.3),
            fallback = detected,
            durationMs = durationMs
        )
        assertEquals(detected.phaseTimestampsMs, mergedInvalid)

        // Long-list codec round trip
        val encoded = SwingJsonCodec.encodeLongList(mergedValid)
        assertEquals(mergedValid, SwingJsonCodec.decodeLongList(encoded))
    }

    @Test
    fun `high-toss serve with long trophy hold separates trophy lag and true overhead contact`() {
        val durationMs = 10_500L
        val samples = listOf(
            // Walk-in & setup
            com.example.ai.PoseFrameSample(timeMs = 2000L, bodyVisible = true, hipCenterX = 0.25f, hipCenterY = 0.58f, shoulderCenterX = 0.25f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.27f, domWristY = 0.56f, domWristVisible = true, nonDomWristX = 0.23f, nonDomWristY = 0.56f, nonDomWristVisible = true),
            // 5.1s: Pre-toss Ready stance (both hands low in front before lifting toss)
            com.example.ai.PoseFrameSample(timeMs = 5100L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.48f, domWristY = 0.52f, domWristVisible = true, domElbowY = 0.48f, domElbowVisible = true, nonDomWristX = 0.53f, nonDomWristY = 0.50f, nonDomWristVisible = true, kneeBendRatio = 0.12f),
            // 5.8s - 6.55s: Patient high-toss Trophy Pose hold (~0.8s+ where BOTH domWrist & tossing wrist are high, elbow near shoulder)
            com.example.ai.PoseFrameSample(timeMs = 5800L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.60f, shoulderCenterX = 0.50f, shoulderCenterY = 0.40f, torsoHeight = 0.20f, domWristX = 0.43f, domWristY = 0.22f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.58f, nonDomWristY = 0.16f, nonDomWristVisible = true, kneeBendRatio = 0.55f),
            com.example.ai.PoseFrameSample(timeMs = 6150L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.61f, shoulderCenterX = 0.50f, shoulderCenterY = 0.41f, torsoHeight = 0.20f, domWristX = 0.42f, domWristY = 0.20f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.59f, nonDomWristY = 0.14f, nonDomWristVisible = true, kneeBendRatio = 0.72f),
            com.example.ai.PoseFrameSample(timeMs = 6500L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.61f, shoulderCenterX = 0.50f, shoulderCenterY = 0.41f, torsoHeight = 0.20f, domWristX = 0.42f, domWristY = 0.21f, domWristVisible = true, domElbowY = 0.38f, domElbowVisible = true, nonDomWristX = 0.57f, nonDomWristY = 0.17f, nonDomWristVisible = true, kneeBendRatio = 0.68f),
            // 6.8s: Racket Drop / Lag (racket dips behind head/back, elbow elevated, tossing arm dropping)
            com.example.ai.PoseFrameSample(timeMs = 6800L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.58f, shoulderCenterX = 0.51f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.44f, domWristY = 0.45f, domWristVisible = true, domElbowY = 0.31f, domElbowVisible = true, nonDomWristX = 0.52f, nonDomWristY = 0.35f, nonDomWristVisible = true, kneeBendRatio = 0.38f),
            // 7.05s: True Overhead Contact (dominant wrist & elbow fully extended high overhead, tossing arm tucked down)
            com.example.ai.PoseFrameSample(timeMs = 7050L, bodyVisible = true, hipCenterX = 0.53f, hipCenterY = 0.52f, shoulderCenterX = 0.53f, shoulderCenterY = 0.32f, torsoHeight = 0.20f, domWristX = 0.55f, domWristY = 0.08f, domWristVisible = true, domElbowY = 0.18f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.46f, nonDomWristVisible = true, kneeBendRatio = 0.04f),
            // 7.35s: Rapid downward cross-body Finish
            com.example.ai.PoseFrameSample(timeMs = 7350L, bodyVisible = true, hipCenterX = 0.55f, hipCenterY = 0.57f, shoulderCenterX = 0.55f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, domWristX = 0.45f, domWristY = 0.57f, domWristVisible = true, domElbowY = 0.49f, domElbowVisible = true, nonDomWristX = 0.48f, nonDomWristY = 0.48f, nonDomWristVisible = true),
            // Walk-out
            com.example.ai.PoseFrameSample(timeMs = 9200L, bodyVisible = true, hipCenterX = 0.78f, hipCenterY = 0.58f, shoulderCenterX = 0.78f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.76f, domWristY = 0.55f, domWristVisible = true)
        )

        val detected = com.example.ai.SwingPhaseDetector.detectPhasesFromSamples(
            samples = samples,
            durationMs = durationMs,
            requestedStroke = "Serve"
        )

        assertTrue("Expected serve-like detection", detected.detectedServeLike)
        assertEquals("True overhead Contact must be 7.05s, not Trophy hold or Racket Drop", 7050L, detected.contactMs)
        assertEquals("Lag / Racket Drop must be 6.8s", 6800L, detected.lagMs)
        assertTrue("Coil / Trophy should land inside the 5.8s-6.5s Trophy hold, was ${detected.coilMs}", detected.coilMs in 5800L..6500L)
        assertEquals("Ready should land at pre-toss setup before Trophy lift", 5100L, detected.readyMs)
        assertEquals("Finish should land after rapid post-contact follow-through", 7350L, detected.finishMs)
    }
}



