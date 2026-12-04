package com.example

import com.example.ai.PoseFrameSample
import com.example.ai.SwingPhaseDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwingPhaseDetectorTest {

    @Test
    fun `high-toss serve with long trophy hold separates trophy lag and true overhead contact`() {
        val durationMs = 10_500L
        val samples = listOf(
            // Walk-in & setup
            PoseFrameSample(timeMs = 2000L, bodyVisible = true, hipCenterX = 0.25f, hipCenterY = 0.58f, shoulderCenterX = 0.25f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.27f, domWristY = 0.56f, domWristVisible = true, nonDomWristX = 0.23f, nonDomWristY = 0.56f, nonDomWristVisible = true),
            // 5.1s: Pre-toss Ready stance (both hands low in front before lifting toss)
            PoseFrameSample(timeMs = 5100L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.48f, domWristY = 0.52f, domWristVisible = true, domElbowY = 0.48f, domElbowVisible = true, nonDomWristX = 0.53f, nonDomWristY = 0.50f, nonDomWristVisible = true, kneeBendRatio = 0.12f),
            // 5.8s - 6.5s: Patient high-toss Trophy Pose hold (~0.8s+ where BOTH domWrist & tossing wrist are high, elbow near shoulder)
            PoseFrameSample(timeMs = 5800L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.60f, shoulderCenterX = 0.50f, shoulderCenterY = 0.40f, torsoHeight = 0.20f, domWristX = 0.43f, domWristY = 0.22f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.58f, nonDomWristY = 0.16f, nonDomWristVisible = true, kneeBendRatio = 0.55f),
            PoseFrameSample(timeMs = 6150L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.61f, shoulderCenterX = 0.50f, shoulderCenterY = 0.41f, torsoHeight = 0.20f, domWristX = 0.42f, domWristY = 0.20f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.59f, nonDomWristY = 0.14f, nonDomWristVisible = true, kneeBendRatio = 0.72f),
            PoseFrameSample(timeMs = 6500L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.61f, shoulderCenterX = 0.50f, shoulderCenterY = 0.41f, torsoHeight = 0.20f, domWristX = 0.42f, domWristY = 0.21f, domWristVisible = true, domElbowY = 0.38f, domElbowVisible = true, nonDomWristX = 0.57f, nonDomWristY = 0.17f, nonDomWristVisible = true, kneeBendRatio = 0.68f),
            // 6.8s: Racket Drop / Lag (racket dips behind head/back, elbow elevated, tossing arm dropping)
            PoseFrameSample(timeMs = 6800L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.58f, shoulderCenterX = 0.51f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.44f, domWristY = 0.45f, domWristVisible = true, domElbowY = 0.31f, domElbowVisible = true, nonDomWristX = 0.52f, nonDomWristY = 0.35f, nonDomWristVisible = true, kneeBendRatio = 0.38f),
            // 7.05s: True Overhead Contact (dominant wrist & elbow fully extended high overhead, tossing arm tucked down)
            PoseFrameSample(timeMs = 7050L, bodyVisible = true, hipCenterX = 0.53f, hipCenterY = 0.52f, shoulderCenterX = 0.53f, shoulderCenterY = 0.32f, torsoHeight = 0.20f, domWristX = 0.55f, domWristY = 0.08f, domWristVisible = true, domElbowY = 0.18f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.46f, nonDomWristVisible = true, kneeBendRatio = 0.04f),
            // 7.35s: Rapid downward cross-body Finish
            PoseFrameSample(timeMs = 7350L, bodyVisible = true, hipCenterX = 0.55f, hipCenterY = 0.57f, shoulderCenterX = 0.55f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, domWristX = 0.45f, domWristY = 0.57f, domWristVisible = true, domElbowY = 0.49f, domElbowVisible = true, nonDomWristX = 0.48f, nonDomWristY = 0.48f, nonDomWristVisible = true),
            // Walk-out
            PoseFrameSample(timeMs = 9200L, bodyVisible = true, hipCenterX = 0.78f, hipCenterY = 0.58f, shoulderCenterX = 0.78f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.76f, domWristY = 0.55f, domWristVisible = true)
        )

        val detected = SwingPhaseDetector.detectPhasesFromSamples(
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

    @Test
    fun `serve with standard timing isolates active window and excludes walk-in and walk-out`() {
        val durationMs = 10_500L
        val samples = listOf(
            PoseFrameSample(timeMs = 500L, bodyVisible = false),
            PoseFrameSample(timeMs = 1500L, bodyVisible = true, hipCenterX = 0.12f, hipCenterY = 0.58f, shoulderCenterX = 0.12f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.14f, domWristY = 0.56f, domWristVisible = true),
            PoseFrameSample(timeMs = 2800L, bodyVisible = true, hipCenterX = 0.35f, hipCenterY = 0.58f, shoulderCenterX = 0.35f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.38f, domWristY = 0.55f, domWristVisible = true),
            PoseFrameSample(timeMs = 4200L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.52f, domWristY = 0.52f, domWristVisible = true, nonDomWristX = 0.54f, nonDomWristY = 0.50f, nonDomWristVisible = true),
            PoseFrameSample(timeMs = 5500L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.48f, domWristY = 0.48f, domWristVisible = true, nonDomWristX = 0.56f, nonDomWristY = 0.44f, nonDomWristVisible = true, kneeBendRatio = 0.15f),
            PoseFrameSample(timeMs = 6100L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.61f, shoulderCenterX = 0.49f, shoulderCenterY = 0.41f, torsoHeight = 0.20f, domWristX = 0.42f, domWristY = 0.34f, domWristVisible = true, domElbowY = 0.40f, domElbowVisible = true, nonDomWristX = 0.55f, nonDomWristY = 0.18f, nonDomWristVisible = true, kneeBendRatio = 0.65f),
            PoseFrameSample(timeMs = 6500L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.44f, domWristY = 0.47f, domWristVisible = true, domElbowY = 0.32f, domElbowVisible = true, nonDomWristX = 0.52f, nonDomWristY = 0.34f, nonDomWristVisible = true, kneeBendRatio = 0.40f),
            PoseFrameSample(timeMs = 6800L, bodyVisible = true, hipCenterX = 0.53f, hipCenterY = 0.52f, shoulderCenterX = 0.53f, shoulderCenterY = 0.32f, torsoHeight = 0.20f, domWristX = 0.56f, domWristY = 0.08f, domWristVisible = true, domElbowY = 0.19f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.45f, nonDomWristVisible = true, kneeBendRatio = 0.05f),
            PoseFrameSample(timeMs = 7300L, bodyVisible = true, hipCenterX = 0.55f, hipCenterY = 0.57f, shoulderCenterX = 0.56f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, domWristX = 0.46f, domWristY = 0.56f, domWristVisible = true, nonDomWristX = 0.48f, nonDomWristY = 0.48f, nonDomWristVisible = true),
            PoseFrameSample(timeMs = 8600L, bodyVisible = true, hipCenterX = 0.72f, hipCenterY = 0.58f, shoulderCenterX = 0.72f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.70f, domWristY = 0.54f, domWristVisible = true),
            PoseFrameSample(timeMs = 9900L, bodyVisible = true, hipCenterX = 0.88f, hipCenterY = 0.58f, shoulderCenterX = 0.88f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.85f, domWristY = 0.52f, domWristVisible = true)
        )

        val detected = SwingPhaseDetector.detectPhasesFromSamples(
            samples = samples,
            durationMs = durationMs,
            requestedStroke = "Serve"
        )

        assertEquals(6800L, detected.contactMs)
        assertEquals(6500L, detected.lagMs)
        assertEquals(6100L, detected.coilMs)
        assertEquals(5500L, detected.readyMs)
        assertEquals(7300L, detected.finishMs)
    }

    @Test
    fun `biomechanics telemetry clearly separates deep-trophy high-contact serve from raw beginner serve`() {
        val durationMs = 8_000L

        // Strong serve: deep knee bend (128 deg -> 168 deg drive), ~700ms Trophy hold, high extended contact (168 deg elbow), deep cross-body finish
        val strongSamples = listOf(
            PoseFrameSample(timeMs = 3000L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.48f, domWristY = 0.52f, domWristVisible = true, nonDomWristX = 0.53f, nonDomWristY = 0.50f, nonDomWristVisible = true, minKneeAngleDeg = 166f),
            PoseFrameSample(timeMs = 3700L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.61f, shoulderCenterX = 0.50f, shoulderCenterY = 0.41f, torsoHeight = 0.20f, domWristX = 0.42f, domWristY = 0.22f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.58f, nonDomWristY = 0.14f, nonDomWristVisible = true, kneeBendRatio = 0.72f, minKneeAngleDeg = 132f, domElbowAngleDeg = 92f),
            PoseFrameSample(timeMs = 4400L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.62f, shoulderCenterX = 0.50f, shoulderCenterY = 0.42f, torsoHeight = 0.20f, domWristX = 0.42f, domWristY = 0.21f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.57f, nonDomWristY = 0.15f, nonDomWristVisible = true, kneeBendRatio = 0.78f, minKneeAngleDeg = 128f, domElbowAngleDeg = 88f),
            PoseFrameSample(timeMs = 4650L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.58f, shoulderCenterX = 0.51f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.44f, domWristY = 0.46f, domWristVisible = true, domElbowY = 0.31f, domElbowVisible = true, nonDomWristX = 0.52f, nonDomWristY = 0.35f, nonDomWristVisible = true, kneeBendRatio = 0.40f, minKneeAngleDeg = 144f, domElbowAngleDeg = 82f),
            PoseFrameSample(timeMs = 4900L, bodyVisible = true, hipCenterX = 0.53f, hipCenterY = 0.52f, shoulderCenterX = 0.53f, shoulderCenterY = 0.32f, torsoHeight = 0.20f, domWristX = 0.56f, domWristY = 0.08f, domWristVisible = true, domElbowY = 0.18f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.46f, nonDomWristVisible = true, kneeBendRatio = 0.04f, minKneeAngleDeg = 168f, domElbowAngleDeg = 168f),
            PoseFrameSample(timeMs = 5300L, bodyVisible = true, hipCenterX = 0.55f, hipCenterY = 0.57f, shoulderCenterX = 0.55f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, domWristX = 0.40f, domWristY = 0.58f, domWristVisible = true, domElbowY = 0.49f, domElbowVisible = true, nonDomWristX = 0.48f, nonDomWristY = 0.48f, nonDomWristVisible = true, minKneeAngleDeg = 158f)
        )

        // Raw beginner serve: straight knees (171 deg), no Trophy hold, shallow push, cramped bent elbow (126 deg), short finish
        val beginnerSamples = listOf(
            PoseFrameSample(timeMs = 3000L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.50f, domWristY = 0.52f, domWristVisible = true, nonDomWristX = 0.52f, nonDomWristY = 0.52f, nonDomWristVisible = true, minKneeAngleDeg = 174f),
            PoseFrameSample(timeMs = 3700L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.49f, domWristY = 0.42f, domWristVisible = true, domElbowY = 0.44f, domElbowVisible = true, nonDomWristX = 0.52f, nonDomWristY = 0.36f, nonDomWristVisible = true, kneeBendRatio = 0.04f, minKneeAngleDeg = 171f, domElbowAngleDeg = 110f),
            PoseFrameSample(timeMs = 4000L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.49f, domWristY = 0.37f, domWristVisible = true, domElbowY = 0.38f, domElbowVisible = true, nonDomWristX = 0.51f, nonDomWristY = 0.42f, nonDomWristVisible = true, kneeBendRatio = 0.03f, minKneeAngleDeg = 172f, domElbowAngleDeg = 118f),
            PoseFrameSample(timeMs = 4250L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.57f, shoulderCenterX = 0.51f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, domWristX = 0.52f, domWristY = 0.26f, domWristVisible = true, domElbowY = 0.33f, domElbowVisible = true, nonDomWristX = 0.50f, nonDomWristY = 0.46f, nonDomWristVisible = true, kneeBendRatio = 0.02f, minKneeAngleDeg = 173f, domElbowAngleDeg = 126f),
            PoseFrameSample(timeMs = 4650L, bodyVisible = true, hipCenterX = 0.52f, hipCenterY = 0.58f, shoulderCenterX = 0.52f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.51f, domWristY = 0.42f, domWristVisible = true, domElbowY = 0.45f, domElbowVisible = true, nonDomWristX = 0.50f, nonDomWristY = 0.50f, nonDomWristVisible = true, minKneeAngleDeg = 172f)
        )

        val strongDetected = SwingPhaseDetector.detectPhasesFromSamples(strongSamples, durationMs, "Serve")
        val beginnerDetected = SwingPhaseDetector.detectPhasesFromSamples(beginnerSamples, durationMs, "Serve")

        val strongT = strongDetected.telemetry!!
        val beginnerT = beginnerDetected.telemetry!!

        assertEquals(128, strongT.trophyKneeAngleDeg)
        assertEquals(40, strongT.legDriveExtensionDeg)
        assertTrue("Expected patient Trophy hold >= 600ms, was ${strongT.trophyHoldDurationMs}", strongT.trophyHoldDurationMs >= 600L)
        assertEquals(168, strongT.contactElbowAngleDeg)
        assertTrue("Clean bent-elbow Trophy must NOT trigger flagpole flag", !strongT.hasVerifiedFlagpoleTrophy)
        assertTrue("Prompt summary must include timing without injecting noisy 2D pixel joint angles", !strongT.toPromptSummary().contains("128°"))
        assertTrue(strongT.toPromptSummary().contains("Trophy window"))

        assertEquals(171, beginnerT.trophyKneeAngleDeg)
        assertEquals(0L, beginnerT.trophyHoldDurationMs)
        assertEquals(126, beginnerT.contactElbowAngleDeg)
        assertTrue(!beginnerT.toPromptSummary().contains("171°"))
    }

    @Test
    fun `camera setup close-up at 0_0-1_3s is rejected in favor of real full-body serve at 7_5s`() {
        val durationMs = 12_400L
        val samples = listOf(
            // 0.0s - 1.3s: Player standing right in front of phone setting up recording (cropped legs/head, huge torso, arm up tapping screen at 0.7s then lowering at 1.3s!)
            PoseFrameSample(timeMs = 100L, bodyVisible = true, hipCenterX = 0.45f, hipCenterY = 0.85f, shoulderCenterX = 0.45f, shoulderCenterY = 0.39f, torsoHeight = 0.46f, domWristX = 0.48f, domWristY = 0.25f, domWristVisible = true, domElbowY = 0.34f, domElbowVisible = true, lowerBodyVisible = false, headVisible = false),
            PoseFrameSample(timeMs = 400L, bodyVisible = true, hipCenterX = 0.46f, hipCenterY = 0.84f, shoulderCenterX = 0.46f, shoulderCenterY = 0.40f, torsoHeight = 0.44f, domWristX = 0.47f, domWristY = 0.42f, domWristVisible = true, domElbowY = 0.36f, domElbowVisible = true, lowerBodyVisible = false, headVisible = false),
            PoseFrameSample(timeMs = 700L, bodyVisible = true, hipCenterX = 0.47f, hipCenterY = 0.82f, shoulderCenterX = 0.47f, shoulderCenterY = 0.40f, torsoHeight = 0.42f, domWristX = 0.50f, domWristY = 0.05f, domWristVisible = true, domElbowY = 0.20f, domElbowVisible = true, nonDomWristX = 0.42f, nonDomWristY = 0.62f, nonDomWristVisible = true, lowerBodyVisible = false, headVisible = false),
            PoseFrameSample(timeMs = 1250L, bodyVisible = true, hipCenterX = 0.48f, hipCenterY = 0.72f, shoulderCenterX = 0.48f, shoulderCenterY = 0.42f, torsoHeight = 0.30f, domWristX = 0.48f, domWristY = 0.65f, domWristVisible = true, lowerBodyVisible = false, headVisible = true),
            // 3.0s - 5.5s: Walking back to baseline at normal full-body scale (torsoHeight ~0.20)
            PoseFrameSample(timeMs = 3500L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.52f, domWristY = 0.55f, domWristVisible = true, nonDomWristX = 0.48f, nonDomWristY = 0.55f, nonDomWristVisible = true, lowerBodyVisible = true, headVisible = true),
            // 6.0s: Pre-toss Ready at baseline
            PoseFrameSample(timeMs = 6000L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.49f, domWristY = 0.52f, domWristVisible = true, nonDomWristX = 0.53f, nonDomWristY = 0.50f, nonDomWristVisible = true, lowerBodyVisible = true, headVisible = true),
            // 6.8s: Toss & Trophy Pose
            PoseFrameSample(timeMs = 6800L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.60f, shoulderCenterX = 0.50f, shoulderCenterY = 0.40f, torsoHeight = 0.20f, domWristX = 0.44f, domWristY = 0.26f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.57f, nonDomWristY = 0.16f, nonDomWristVisible = true, kneeBendRatio = 0.55f, lowerBodyVisible = true, headVisible = true),
            // 7.2s: Racket Drop / Lag
            PoseFrameSample(timeMs = 7200L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.58f, shoulderCenterX = 0.51f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, domWristX = 0.45f, domWristY = 0.46f, domWristVisible = true, domElbowY = 0.33f, domElbowVisible = true, nonDomWristX = 0.52f, nonDomWristY = 0.36f, nonDomWristVisible = true, lowerBodyVisible = true, headVisible = true),
            // 7.5s: Real Serve Contact
            PoseFrameSample(timeMs = 7500L, bodyVisible = true, hipCenterX = 0.53f, hipCenterY = 0.53f, shoulderCenterX = 0.53f, shoulderCenterY = 0.33f, torsoHeight = 0.20f, domWristX = 0.55f, domWristY = 0.10f, domWristVisible = true, domElbowY = 0.20f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.46f, nonDomWristVisible = true, lowerBodyVisible = true, headVisible = true),
            // 7.95s: Follow-Through Finish
            PoseFrameSample(timeMs = 7950L, bodyVisible = true, hipCenterX = 0.55f, hipCenterY = 0.57f, shoulderCenterX = 0.55f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, domWristX = 0.44f, domWristY = 0.57f, domWristVisible = true, nonDomWristX = 0.48f, nonDomWristY = 0.49f, nonDomWristVisible = true, lowerBodyVisible = true, headVisible = true),
            // 11.8s: Walking back up to stop camera
            PoseFrameSample(timeMs = 11800L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.80f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.42f, domWristX = 0.52f, domWristY = 0.12f, domWristVisible = true, lowerBodyVisible = false, headVisible = false)
        )

        val detected = SwingPhaseDetector.detectPhasesFromSamples(samples, durationMs, "Serve")
        assertEquals("Must lock onto real full-body Contact at 7.5s, NOT camera tap at 0.7s", 7500L, detected.contactMs)
        assertEquals(7200L, detected.lagMs)
        assertEquals(6800L, detected.coilMs)
        assertEquals(6000L, detected.readyMs)
        assertEquals(7950L, detected.finishMs)
    }

    @Test
    fun `calibrated overall score computes weighted pillar score and separates beginner vs strong serves`() {
        val beginnerOverall = com.example.ai.TennisAiCoachService.computeCalibratedOverallScore(
            stanceScore = 50,
            unitTurnScore = 46,
            swingPathScore = 48,
            contactScore = 54,
            followThroughScore = 52,
            isServe = true
        )
        val strongOverall = com.example.ai.TennisAiCoachService.computeCalibratedOverallScore(
            stanceScore = 82,
            unitTurnScore = 86,
            swingPathScore = 84,
            contactScore = 88,
            followThroughScore = 83,
            isServe = true
        )
        assertEquals(50, beginnerOverall)
        assertEquals(85, strongOverall)
        assertTrue("Expected clear >=30-point separation", strongOverall - beginnerOverall >= 30)
    }

    @Test
    fun `front-facing camera view flags 2D knee foreshortening and reports vertical hip drop and drive`() {
        val durationMs = 10_500L
        val frontViewSamples = listOf(
            // Ready stance (front-facing wide shoulderWidthRatio ~0.74)
            PoseFrameSample(timeMs = 5200L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.56f, shoulderCenterX = 0.50f, shoulderCenterY = 0.36f, torsoHeight = 0.20f, shoulderWidthRatio = 0.74f, domWristX = 0.44f, domWristY = 0.50f, domWristVisible = true, nonDomWristX = 0.56f, nonDomWristY = 0.48f, nonDomWristVisible = true, minKneeAngleDeg = 170f),
            // Trophy pose: hips visibly drop (+0.055 = 0.275 torso) even though 2D front-view knee angle looks shallow (162 deg)
            PoseFrameSample(timeMs = 5900L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.615f, shoulderCenterX = 0.50f, shoulderCenterY = 0.415f, torsoHeight = 0.20f, shoulderWidthRatio = 0.72f, domWristX = 0.38f, domWristY = 0.22f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.62f, nonDomWristY = 0.14f, nonDomWristVisible = true, kneeBendRatio = 0.25f, minKneeAngleDeg = 162f),
            PoseFrameSample(timeMs = 6400L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.62f, shoulderCenterX = 0.50f, shoulderCenterY = 0.42f, torsoHeight = 0.20f, shoulderWidthRatio = 0.70f, domWristX = 0.38f, domWristY = 0.23f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.61f, nonDomWristY = 0.16f, nonDomWristVisible = true, kneeBendRatio = 0.24f, minKneeAngleDeg = 163f),
            // Lag / Racket Drop (tossing arm dropping, hitting wrist dipping)
            PoseFrameSample(timeMs = 6700L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, shoulderWidthRatio = 0.72f, domWristX = 0.42f, domWristY = 0.45f, domWristVisible = true, domElbowY = 0.31f, domElbowVisible = true, nonDomWristX = 0.54f, nonDomWristY = 0.37f, nonDomWristVisible = true, minKneeAngleDeg = 166f),
            // Contact: explosive upward hip rise (-0.10 = 0.50 torso above trophy hip) & extended reach
            PoseFrameSample(timeMs = 6920L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.52f, shoulderCenterX = 0.51f, shoulderCenterY = 0.32f, torsoHeight = 0.20f, shoulderWidthRatio = 0.71f, domWristX = 0.54f, domWristY = 0.08f, domWristVisible = true, domElbowY = 0.18f, domElbowVisible = true, nonDomWristX = 0.50f, nonDomWristY = 0.46f, nonDomWristVisible = true, minKneeAngleDeg = 175f, domElbowAngleDeg = 166f),
            // Cross-body finish
            PoseFrameSample(timeMs = 7300L, bodyVisible = true, hipCenterX = 0.53f, hipCenterY = 0.57f, shoulderCenterX = 0.53f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, shoulderWidthRatio = 0.68f, domWristX = 0.63f, domWristY = 0.58f, domWristVisible = true, domElbowY = 0.49f, domElbowVisible = true, nonDomWristX = 0.48f, nonDomWristY = 0.48f, nonDomWristVisible = true, minKneeAngleDeg = 168f)
        )

        val detected = SwingPhaseDetector.detectPhasesFromSamples(frontViewSamples, durationMs, "Serve")
        val telemetry = detected.telemetry!!
        val summary = telemetry.toPromptSummary()

        assertEquals(6700L, detected.lagMs)
        assertEquals(6920L, detected.contactMs)
        assertTrue("Expected front-facing camera view hint, was ${telemetry.cameraViewHint}", telemetry.cameraViewHint.contains("front-facing"))
        assertTrue("Expected positive vertical hip drop in torso units, was ${telemetry.hipDropTorso}", (telemetry.hipDropTorso ?: 0f) >= 0.25f)
        assertTrue("Expected positive upward hip drive in torso units, was ${telemetry.hipUpwardDriveTorso}", (telemetry.hipUpwardDriveTorso ?: 0f) >= 0.45f)
        assertTrue("Prompt summary must warn about 2D knee foreshortening on front-facing clips", summary.contains("foreshortens"))
    }

    @Test
    fun `four-tier checkpoint scoring prevents recreational serve inflation and spans full scale smoothly`() {
        val nonSwing = com.example.ai.TennisAiCoachService.scorePillarFromCheckpoints(
            checkpointSum = 0.0,
            rawModelScore = 24.0,
            isValidSwing = false
        )
        assertTrue("Non-swing clips must score <= 38, was $nonSwing", nonSwing <= 38)

        // Sum 0..6 across 2 checkpoints (each 0=NeedsWork, 1=Developing, 2=Solid, 3=Strong)
        val sum0 = com.example.ai.TennisAiCoachService.scorePillarFromCheckpoints(0.0, 40.0, true)
        val sum1 = com.example.ai.TennisAiCoachService.scorePillarFromCheckpoints(1.0, 49.0, true)
        val sum2 = com.example.ai.TennisAiCoachService.scorePillarFromCheckpoints(2.0, 57.0, true)
        val sum3 = com.example.ai.TennisAiCoachService.scorePillarFromCheckpoints(3.0, 66.0, true)
        val sum4 = com.example.ai.TennisAiCoachService.scorePillarFromCheckpoints(4.0, 75.0, true)
        val sum5 = com.example.ai.TennisAiCoachService.scorePillarFromCheckpoints(5.0, 83.0, true)
        val sum6 = com.example.ai.TennisAiCoachService.scorePillarFromCheckpoints(6.0, 92.0, true)

        assertTrue("Expected smooth monotonic ladder", sum0 < sum1 && sum1 < sum2 && sum2 < sum3 && sum3 < sum4 && sum4 < sum5 && sum5 < sum6)
        // A weak recreational serve (mostly Developing/NeedsWork -> sum 1..2) must land around 48..60, NEVER 74!
        assertTrue("Weak recreational pillar (0+1) must stay <= 53, was $sum1", sum1 <= 53)
        assertTrue("Developing pillar (1+1) must land in 53..62, was $sum2", sum2 in 53..62)
        // A trained athletic pillar (Solid+Strong -> sum 5) lands in 79..88
        assertTrue("Trained athletic pillar (2+3) must land in 79..88, was $sum5", sum5 in 79..88)
        // Single checkpoint step is smooth (~8-10 pts on one pillar = ~1.7 pts overall)
        val singleStepDiff = sum5 - sum4
        assertTrue("Single checkpoint step must be smooth (6..12 pts), was $singleStepDiff", singleStepDiff in 6..12)
    }

    @Test
    fun `two-pass consensus smooths single-pass checkpoint jitter and preserves anchor comparison note`() {
        fun makePass(coilShapeRating: Int, coilRawScore: Int, anchorNote: String): com.example.ai.ParsedCoachPass {
            val cps = com.example.ai.TennisAiCoachService.CHECKPOINT_SPECS.map { spec ->
                val rating = when (spec.id) {
                    "coil_shape" -> coilShapeRating
                    else -> 3 // Strong on all other checkpoints
                }
                com.example.data.SwingCheckpoint(
                    id = spec.id,
                    pillar = spec.pillar,
                    label = spec.defaultLabel,
                    rating = rating,
                    note = "Observed in clip"
                )
            }
            return com.example.ai.ParsedCoachPass(
                isValidSwing = true,
                detectedStroke = "Serve",
                summary = "Athletic serve.",
                anchorComparisonNote = anchorNote,
                rawStance = com.example.data.SubMetric("Stance & Balance", 88, "Good base"),
                rawUnitTurn = com.example.data.SubMetric("Unit Turn & Coil", coilRawScore, "Trophy hold"),
                rawSwingPath = com.example.data.SubMetric("Swing Path & Lag", 89, "Deep drop"),
                rawContact = com.example.data.SubMetric("Contact Point", 88, "High reach"),
                rawFollowThrough = com.example.data.SubMetric("Follow-Through", 88, "Full wrap"),
                checkpoints = cps,
                strengths = listOf("High toss"),
                improvements = emptyList(),
                personalizedDrills = emptyList(),
                phaseTimestampsSeconds = listOf(5.5, 6.2, 6.6, 6.9, 7.3)
            )
        }

        // Pass 1 had a harsh call (Developing=1, raw 66) while Pass 2 saw Strong=3 (raw 88)
        val pass1 = makePass(coilShapeRating = 1, coilRawScore = 66, anchorNote = "Cleaner Trophy bend and deeper drop than your baseline.")
        val pass2 = makePass(coilShapeRating = 3, coilRawScore = 88, anchorNote = "")

        val dummyAnchor = com.example.ai.ReferenceAnchorContext(
            strokeType = "Serve",
            overallScore = 62,
            stanceScore = 64,
            unitTurnScore = 54,
            swingPathScore = 60,
            contactScore = 68,
            followThroughScore = 62,
            checkpoints = emptyList(),
            comparisonPairs = emptyList()
        )
        val consensus = com.example.ai.TennisAiCoachService.buildConsensusReport(
            passes = listOf(pass1, pass2),
            isServeHint = true,
            referenceAnchor = dummyAnchor
        )

        val mergedCoilCp = consensus.checkpoints.first { it.id == "coil_shape" }
        assertEquals("Consensus of Developing(1) + Strong(3) must stabilize to Solid(2)", 2, mergedCoilCp.rating)
        assertTrue(
            "Consensus coil score (avg sum 5.0) must stabilize in 79..88; was ${consensus.unitTurnAndCoil.score}",
            consensus.unitTurnAndCoil.score in 79..88
        )
        assertEquals(
            "Cleaner Trophy bend and deeper drop than your baseline.",
            consensus.anchorComparisonNote
        )
    }

    @Test
    fun `blind side-by-side deltas lift pronounced trophy serve clearly above straight-arm baseline`() {
        val baselineAnchor = com.example.ai.ReferenceAnchorContext(
            strokeType = "Serve",
            overallScore = 58,
            stanceScore = 60,
            unitTurnScore = 50,
            swingPathScore = 58,
            contactScore = 64,
            followThroughScore = 56,
            checkpoints = emptyList(),
            comparisonPairs = emptyList()
        )
        val checkpoints = com.example.ai.TennisAiCoachService.CHECKPOINT_SPECS.map { spec ->
            com.example.data.SwingCheckpoint(spec.id, spec.pillar, spec.defaultLabel, 2, "Clean club form")
        }
        val improvedPass = com.example.ai.ParsedCoachPass(
            isValidSwing = true,
            detectedStroke = "Serve",
            summary = "Patient bent-elbow trophy and deep racket drop.",
            anchorComparisonNote = "",
            baselineDeltas = com.example.ai.BaselinePhaseDeltas(
                stanceDelta = 1, // Better
                coilDelta = 2, // MuchBetter (straight arm -> bent L-shape)
                lagDelta = 2, // MuchBetter (shallow -> deep vertical drop)
                contactDelta = 1, // Better
                finishDelta = 2, // MuchBetter (upright -> full cross-body wrap)
                coilDiff = "Right bends hitting elbow cleanly into Trophy L-shape vs straight arm on left.",
                lagDiff = "Right drops racket vertically behind back vs shallow lag on left.",
                finishDiff = "Right leans forward with full cross-body wrap vs flat-footed upright finish on left."
            ),
            rawStance = com.example.data.SubMetric("Stance & Balance", 76, "Wide athletic load"),
            rawUnitTurn = com.example.data.SubMetric("Unit Turn & Coil", 78, "Pronounced Trophy hold"),
            rawSwingPath = com.example.data.SubMetric("Swing Path & Lag", 78, "Deep vertical drop"),
            rawContact = com.example.data.SubMetric("Contact Point", 75, "Tall extension"),
            rawFollowThrough = com.example.data.SubMetric("Follow-Through", 77, "Cross-body finish"),
            checkpoints = checkpoints,
            strengths = listOf("Pronounced Trophy pose"),
            improvements = emptyList(),
            personalizedDrills = emptyList(),
            phaseTimestampsSeconds = listOf(5.5, 6.3, 6.5, 6.8, 7.2)
        )

        val report = com.example.ai.TennisAiCoachService.buildConsensusReport(
            passes = listOf(improvedPass),
            isServeHint = true,
            referenceAnchor = baselineAnchor
        )

        assertTrue(
            "Improved serve must score at least 14 points above straight-arm baseline (58); was ${report.overallScore}",
            report.overallScore >= baselineAnchor.overallScore + 14
        )
        assertTrue(
            "Coil pillar (MuchBetter) must beat baseline (50) by >= 12 pts; was ${report.unitTurnAndCoil.score}",
            report.unitTurnAndCoil.score >= baselineAnchor.unitTurnScore + 12
        )
        assertTrue(
            "Fallback anchorComparisonNote must populate from visual phase diffs",
            report.anchorComparisonNote.contains("Trophy L-shape")
        )

        // Similar vs Better boundary must be smooth (no harsh 10-point cliff when standalone checkpoints are strong)
        val similarPillar = com.example.ai.TennisAiCoachService.calibratePillarAgainstBaseline(
            standaloneScore = 72,
            baselineScore = 60,
            delta = 0,
            isValidSwing = true
        )
        val betterPillar = com.example.ai.TennisAiCoachService.calibratePillarAgainstBaseline(
            standaloneScore = 72,
            baselineScore = 60,
            delta = 1,
            isValidSwing = true
        )
        assertTrue("Similar pillar must smoothly blend baseline (60) and standalone (72), was $similarPillar", similarPillar in 64..69)
        assertTrue("Borderline Similar vs Better step must be smooth (<= 5 pts), was ${betterPillar - similarPillar}", (betterPillar - similarPillar) in 2..5)
    }

    @Test
    fun `mergeWithAiPhaseTimestamps prevents serve Lag from collapsing onto Contact`() {
        val fallback = com.example.ai.DetectedSwingPhases(
            windowStartMs = 5280L,
            windowEndMs = 7440L,
            readyMs = 5500L,
            coilMs = 6300L,
            lagMs = 6520L,
            contactMs = 6820L,
            finishMs = 7200L,
            detectedServeLike = true,
            usedPoseDetection = true
        )
        // AI mistakenly placed Lag at 6.76s right next to Contact at 6.84s (both would display as 6.8s!)
        val merged = SwingPhaseDetector.mergeWithAiPhaseTimestamps(
            aiTimestampsSeconds = listOf(5.5, 6.3, 6.76, 6.84, 7.2),
            fallback = fallback,
            durationMs = 10_500L
        )
        assertEquals("Lag must be separated from Contact and use true deep drop at 6.52s", 6520L, merged[2])
        assertTrue("Lag must precede Contact by >= 140ms", merged[3] - merged[2] >= 140L)
    }

    @Test
    fun `serve detector picks calm pre-toss Ready, peak extended Contact, and full cross-body Finish`() {
        val durationMs = 10_500L
        val samples = listOf(
            // 4.9s: True calm pre-toss Ready (both wrists below shoulder height)
            PoseFrameSample(timeMs = 4900L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.56f, shoulderCenterX = 0.50f, shoulderCenterY = 0.36f, torsoHeight = 0.20f, shoulderWidthRatio = 0.72f, domWristX = 0.45f, domWristY = 0.52f, domWristVisible = true, nonDomWristX = 0.55f, nonDomWristY = 0.50f, nonDomWristVisible = true),
            // 5.7s: Mid-toss (racket ALREADY raised overhead! Must NOT be chosen as Ready)
            PoseFrameSample(timeMs = 5700L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, shoulderWidthRatio = 0.72f, domWristX = 0.39f, domWristY = 0.26f, domWristVisible = true, domElbowY = 0.38f, domElbowVisible = true, nonDomWristX = 0.60f, nonDomWristY = 0.24f, nonDomWristVisible = true),
            // 6.3s: Deep poised Trophy Pose
            PoseFrameSample(timeMs = 6300L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.62f, shoulderCenterX = 0.50f, shoulderCenterY = 0.42f, torsoHeight = 0.20f, shoulderWidthRatio = 0.70f, domWristX = 0.38f, domWristY = 0.22f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.62f, nonDomWristY = 0.14f, nonDomWristVisible = true, kneeBendRatio = 0.50f),
            // 6.7s: Racket Drop / Lag
            PoseFrameSample(timeMs = 6700L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, shoulderWidthRatio = 0.70f, domWristX = 0.42f, domWristY = 0.44f, domWristVisible = true, domElbowY = 0.32f, domElbowVisible = true, nonDomWristX = 0.54f, nonDomWristY = 0.36f, nonDomWristVisible = true),
            // 6.80s: Slightly early pre-contact (elbow still bent 122 deg)
            PoseFrameSample(timeMs = 6800L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.53f, shoulderCenterX = 0.51f, shoulderCenterY = 0.33f, torsoHeight = 0.20f, shoulderWidthRatio = 0.70f, domWristX = 0.52f, domWristY = 0.14f, domWristVisible = true, domElbowY = 0.22f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.44f, nonDomWristVisible = true, domElbowAngleDeg = 122f),
            // 6.95s: True peak overhead Contact (full reach + extended elbow 168 deg)
            PoseFrameSample(timeMs = 6950L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.51f, shoulderCenterX = 0.51f, shoulderCenterY = 0.31f, torsoHeight = 0.20f, shoulderWidthRatio = 0.70f, domWristX = 0.54f, domWristY = 0.08f, domWristVisible = true, domElbowY = 0.17f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.46f, nonDomWristVisible = true, domElbowAngleDeg = 168f),
            // 7.20s: Mid-air immediately post-contact (NOT finished yet!)
            PoseFrameSample(timeMs = 7200L, bodyVisible = true, hipCenterX = 0.52f, hipCenterY = 0.54f, shoulderCenterX = 0.52f, shoulderCenterY = 0.34f, torsoHeight = 0.20f, shoulderWidthRatio = 0.68f, domWristX = 0.56f, domWristY = 0.38f, domWristVisible = true, domElbowY = 0.36f, domElbowVisible = true),
            // 7.55s: Complete cross-body Finish across opposite hip
            PoseFrameSample(timeMs = 7550L, bodyVisible = true, hipCenterX = 0.53f, hipCenterY = 0.57f, shoulderCenterX = 0.53f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, shoulderWidthRatio = 0.68f, domWristX = 0.68f, domWristY = 0.61f, domWristVisible = true, domElbowY = 0.50f, domElbowVisible = true)
        )

        val detected = SwingPhaseDetector.detectPhasesFromSamples(samples, durationMs, "Serve")
        assertEquals("Ready must land at calm pre-toss 4.9s, not mid-toss 5.7s", 4900L, detected.readyMs)
        assertEquals("Contact must land at full overhead extension 6.95s, not bent-arm 6.80s", 6950L, detected.contactMs)
        assertEquals("Finish must land at full cross-body follow-through 7.55s, not mid-air 7.20s", 7550L, detected.finishMs)
        val summary = detected.telemetry!!.toPromptSummary()
        assertTrue("Front-view summary must omit raw 2D knee angle to avoid bias", !summary.contains("raw 2D="))
        assertEquals("Expected patient 400ms Coil->Lag patience", 400L, detected.telemetry.coilToLagMs)
    }

    @Test
    fun `stroke family matching and checkpoint rating labels map accurately`() {
        assertEquals("Serve", com.example.data.normalizeStrokeFamily("First Serve"))
        assertEquals("Serve", com.example.data.normalizeStrokeFamily("Kick Serve"))
        assertEquals("Forehand", com.example.data.normalizeStrokeFamily("Topspin Forehand"))
        assertEquals("Backhand", com.example.data.normalizeStrokeFamily("Two-Handed Backhand"))

        val strong = com.example.data.SwingCheckpoint("coil_shape", "Unit Turn & Coil", "Trophy Arm & Coil", 3, "Clean L-bend out to the side")
        val solid = com.example.data.SwingCheckpoint("racket_drop", "Swing Path & Lag", "Racket Drop Depth", 2, "Clean behind-the-back drop")
        val developing = com.example.data.SwingCheckpoint("stance_load", "Stance & Balance", "Athletic Base & Load", 1, "Modest knee bend")
        val needsWork = com.example.data.SwingCheckpoint("finish_wrap", "Follow-Through", "Cross-Body Wrap", 0, "Stops upright")
        assertEquals("Strong", strong.ratingLabel)
        assertEquals("Solid", solid.ratingLabel)
        assertEquals("Developing", developing.ratingLabel)
        assertEquals("Needs Work", needsWork.ratingLabel)
    }

    @Test
    fun `straight-arm early trophy telemetry is still accurately measured without hiding behind pre-drop fold`() {
        val durationMs = 13_000L
        val samples = listOf(
            PoseFrameSample(timeMs = 5300L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.58f, shoulderCenterX = 0.50f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, shoulderWidthRatio = 0.42f, domWristX = 0.48f, domWristY = 0.52f, domWristVisible = true, nonDomWristX = 0.54f, nonDomWristY = 0.50f, nonDomWristVisible = true),
            PoseFrameSample(timeMs = 5800L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.61f, shoulderCenterX = 0.50f, shoulderCenterY = 0.41f, torsoHeight = 0.20f, shoulderWidthRatio = 0.40f, domWristX = 0.45f, domWristY = 0.14f, domWristVisible = true, domElbowY = 0.27f, domElbowVisible = true, nonDomWristX = 0.58f, nonDomWristY = 0.16f, nonDomWristVisible = true, kneeBendRatio = 0.62f, domElbowAngleDeg = 166f),
            PoseFrameSample(timeMs = 6000L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.62f, shoulderCenterX = 0.50f, shoulderCenterY = 0.42f, torsoHeight = 0.20f, shoulderWidthRatio = 0.40f, domWristX = 0.44f, domWristY = 0.17f, domWristVisible = true, domElbowY = 0.29f, domElbowVisible = true, nonDomWristX = 0.57f, nonDomWristY = 0.15f, nonDomWristVisible = true, kneeBendRatio = 0.68f, domElbowAngleDeg = 152f),
            PoseFrameSample(timeMs = 6200L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.60f, shoulderCenterX = 0.50f, shoulderCenterY = 0.40f, torsoHeight = 0.20f, shoulderWidthRatio = 0.42f, domWristX = 0.43f, domWristY = 0.36f, domWristVisible = true, domElbowY = 0.30f, domElbowVisible = true, nonDomWristX = 0.54f, nonDomWristY = 0.24f, nonDomWristVisible = true, kneeBendRatio = 0.52f, domElbowAngleDeg = 84f),
            PoseFrameSample(timeMs = 6300L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.58f, shoulderCenterX = 0.51f, shoulderCenterY = 0.38f, torsoHeight = 0.20f, shoulderWidthRatio = 0.42f, domWristX = 0.43f, domWristY = 0.42f, domWristVisible = true, domElbowY = 0.29f, domElbowVisible = true, nonDomWristX = 0.52f, nonDomWristY = 0.35f, nonDomWristVisible = true, domElbowAngleDeg = 68f),
            PoseFrameSample(timeMs = 6500L, bodyVisible = true, hipCenterX = 0.52f, hipCenterY = 0.50f, shoulderCenterX = 0.52f, shoulderCenterY = 0.30f, torsoHeight = 0.20f, shoulderWidthRatio = 0.42f, domWristX = 0.55f, domWristY = 0.06f, domWristVisible = true, domElbowY = 0.17f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.45f, nonDomWristVisible = true, domElbowAngleDeg = 166f),
            PoseFrameSample(timeMs = 7000L, bodyVisible = true, hipCenterX = 0.55f, hipCenterY = 0.57f, shoulderCenterX = 0.55f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, shoulderWidthRatio = 0.44f, domWristX = 0.44f, domWristY = 0.57f, domWristVisible = true, domElbowY = 0.48f, domElbowVisible = true)
        )

        val detected = SwingPhaseDetector.detectPhasesFromSamples(samples, durationMs, "Serve")
        val telemetry = detected.telemetry!!
        assertTrue("Trophy coilMs must land on straight-arm Trophy (<= 6.0s), NOT late 6.2s pre-drop fold; was ${detected.coilMs}", detected.coilMs <= 6000L)
        assertTrue((telemetry.trophyDomElbowAngleDeg ?: 0) >= 150)
        assertTrue((telemetry.trophyMaxRaisedElbowDeg ?: 0) >= 160)
        assertTrue("Straight-arm overhead lift must set hasVerifiedFlagpoleTrophy = true", telemetry.hasVerifiedFlagpoleTrophy)
        assertTrue("Prompt summary should qualitatively flag flagpole Trophy", telemetry.toPromptSummary().contains("flagpole"))
        assertTrue("Prompt summary must stay timing-focused without raw 2D angle injection", !telemetry.toPromptSummary().contains("166°"))
    }

    @Test
    fun `verified flagpole trophy guardrail caps coil_shape at Developing and blocks MuchBetter coil inflation`() {
        val baselineAnchor = com.example.ai.ReferenceAnchorContext(
            strokeType = "Serve",
            overallScore = 58,
            stanceScore = 60,
            unitTurnScore = 54,
            swingPathScore = 58,
            contactScore = 62,
            followThroughScore = 56,
            checkpoints = emptyList(),
            comparisonPairs = emptyList()
        )
        val inflatedCheckpoints = com.example.ai.TennisAiCoachService.CHECKPOINT_SPECS.map { spec ->
            com.example.data.SwingCheckpoint(spec.id, spec.pillar, spec.defaultLabel, 2, "Solid")
        }
        val generousPass = com.example.ai.ParsedCoachPass(
            isValidSwing = true,
            detectedStroke = "Serve",
            summary = "Serve with straight-arm lift.",
            anchorComparisonNote = "",
            baselineDeltas = com.example.ai.BaselinePhaseDeltas(
                stanceDelta = 1,
                coilDelta = 2, // Model mistakenly claimed MuchBetter despite flagpole!
                lagDelta = 1,
                contactDelta = 0,
                finishDelta = 1
            ),
            rawStance = com.example.data.SubMetric("Stance & Balance", 74, "Good knee load"),
            rawUnitTurn = com.example.data.SubMetric("Unit Turn & Coil", 78, "Trophy"),
            rawSwingPath = com.example.data.SubMetric("Swing Path & Lag", 74, "Drop"),
            rawContact = com.example.data.SubMetric("Contact Point", 72, "Reach"),
            rawFollowThrough = com.example.data.SubMetric("Follow-Through", 74, "Wrap"),
            checkpoints = inflatedCheckpoints,
            strengths = listOf("Good knee load"),
            improvements = emptyList(),
            personalizedDrills = emptyList(),
            phaseTimestampsSeconds = listOf(5.3, 6.0, 6.3, 6.5, 7.0)
        )

        val unguarded = com.example.ai.TennisAiCoachService.buildConsensusReport(
            passes = listOf(generousPass),
            isServeHint = true,
            referenceAnchor = baselineAnchor,
            hasVerifiedFlagpoleTrophy = false
        )
        val guarded = com.example.ai.TennisAiCoachService.buildConsensusReport(
            passes = listOf(generousPass),
            isServeHint = true,
            referenceAnchor = baselineAnchor,
            hasVerifiedFlagpoleTrophy = true
        )

        val guardedCoilCp = guarded.checkpoints.first { it.id == "coil_shape" }
        assertTrue("Flagpole guardrail must cap coil_shape <= 1 (Developing), was ${guardedCoilCp.rating}", guardedCoilCp.rating <= 1)
        assertTrue(
            "Flagpole guardrail must drop Unit Turn & Coil significantly below unguarded MuchBetter (${unguarded.unitTurnAndCoil.score}); was ${guarded.unitTurnAndCoil.score}",
            guarded.unitTurnAndCoil.score <= unguarded.unitTurnAndCoil.score - 10
        )
    }

    @Test
    fun `serve lag locks onto deep elbow-folded back-drop even while tossing arm is descending`() {
        val durationMs = 10_500L
        val samples = listOf(
            // 5.5s: Pre-toss Ready
            PoseFrameSample(timeMs = 5500L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.56f, shoulderCenterX = 0.50f, shoulderCenterY = 0.36f, torsoHeight = 0.20f, shoulderWidthRatio = 0.72f, domWristX = 0.45f, domWristY = 0.52f, domWristVisible = true, nonDomWristX = 0.55f, nonDomWristY = 0.50f, nonDomWristVisible = true),
            // 6.3s: Trophy Pose
            PoseFrameSample(timeMs = 6300L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.62f, shoulderCenterX = 0.50f, shoulderCenterY = 0.42f, torsoHeight = 0.20f, shoulderWidthRatio = 0.70f, domWristX = 0.38f, domWristY = 0.22f, domWristVisible = true, domElbowY = 0.39f, domElbowVisible = true, nonDomWristX = 0.62f, nonDomWristY = 0.14f, nonDomWristVisible = true, kneeBendRatio = 0.50f, domElbowAngleDeg = 102f),
            // 6.60s: TRUE deep back-scratch Racket Drop (elbow raised high, tightly folded 62 deg, tossing arm still descending above shoulder!)
            PoseFrameSample(timeMs = 6600L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.59f, shoulderCenterX = 0.50f, shoulderCenterY = 0.39f, torsoHeight = 0.20f, shoulderWidthRatio = 0.70f, domWristX = 0.41f, domWristY = 0.33f, domWristVisible = true, domElbowY = 0.25f, domElbowVisible = true, nonDomWristX = 0.56f, nonDomWristY = 0.28f, nonDomWristVisible = true, domElbowAngleDeg = 62f),
            // 6.72s: Already swinging upward out of drop (elbow opening 118 deg, tossing arm lower)
            PoseFrameSample(timeMs = 6720L, bodyVisible = true, hipCenterX = 0.50f, hipCenterY = 0.56f, shoulderCenterX = 0.50f, shoulderCenterY = 0.36f, torsoHeight = 0.20f, shoulderWidthRatio = 0.70f, domWristX = 0.45f, domWristY = 0.24f, domWristVisible = true, domElbowY = 0.27f, domElbowVisible = true, nonDomWristX = 0.53f, nonDomWristY = 0.40f, nonDomWristVisible = true, domElbowAngleDeg = 118f),
            // 6.90s: Peak Overhead Contact
            PoseFrameSample(timeMs = 6900L, bodyVisible = true, hipCenterX = 0.51f, hipCenterY = 0.51f, shoulderCenterX = 0.51f, shoulderCenterY = 0.31f, torsoHeight = 0.20f, shoulderWidthRatio = 0.70f, domWristX = 0.54f, domWristY = 0.08f, domWristVisible = true, domElbowY = 0.17f, domElbowVisible = true, nonDomWristX = 0.49f, nonDomWristY = 0.46f, nonDomWristVisible = true, domElbowAngleDeg = 168f),
            // 7.35s: Full Cross-Body Finish
            PoseFrameSample(timeMs = 7350L, bodyVisible = true, hipCenterX = 0.53f, hipCenterY = 0.57f, shoulderCenterX = 0.53f, shoulderCenterY = 0.37f, torsoHeight = 0.20f, shoulderWidthRatio = 0.68f, domWristX = 0.68f, domWristY = 0.61f, domWristVisible = true, domElbowY = 0.50f, domElbowVisible = true)
        )

        val detected = SwingPhaseDetector.detectPhasesFromSamples(samples, durationMs, "Serve")
        assertEquals("Lag must lock onto true 6.60s deep back-drop, not 6.72s launch", 6600L, detected.lagMs)
        assertEquals(6900L, detected.contactMs)
        assertEquals(7350L, detected.finishMs)
    }
}
