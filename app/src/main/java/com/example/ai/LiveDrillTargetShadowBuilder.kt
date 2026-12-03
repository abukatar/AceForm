package com.example.ai

import com.example.ui.components.IdealFormTopic
import kotlin.math.abs
import kotlin.math.hypot

internal data class DeltaOverlay(
    val bones: List<SkeletonBone>,
    val ghostBones: List<TargetGhostBone>,
    val ghostJoints: List<NormalizedLandmark>,
    val correctionArrows: List<TargetCorrectionArrow>
)

/**
 * Builds per-limb color statuses (GOOD vs ADJUST) and small-delta target shadow projections
 * anchored to the user's live shoulders, hips, and anatomical segment lengths.
 */
internal object LiveDrillTargetShadowBuilder {

    fun buildServeTrophyOverlay(
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        shoulderCenter: NormalizedLandmark,
        torsoHeight: Float,
        leftArmHigh: Boolean,
        tossScore: Int,
        hittingElbowAtShoulder: Boolean,
        hittingForearmUp: Boolean,
        isBackScratch: Boolean,
        kneesMeasured: Boolean,
        kneesGood: Boolean
    ): DeltaOverlay {
        val lShoulder = landmarks[LandmarkId.LEFT_SHOULDER]
        val rShoulder = landmarks[LandmarkId.RIGHT_SHOULDER]
        val lElbow = landmarks[LandmarkId.LEFT_ELBOW]
        val rElbow = landmarks[LandmarkId.RIGHT_ELBOW]
        val lWrist = landmarks[LandmarkId.LEFT_WRIST]
        val rWrist = landmarks[LandmarkId.RIGHT_WRIST]
        val lHip = landmarks[LandmarkId.LEFT_HIP]
        val rHip = landmarks[LandmarkId.RIGHT_HIP]
        val lKnee = landmarks[LandmarkId.LEFT_KNEE]
        val rKnee = landmarks[LandmarkId.RIGHT_KNEE]
        val lAnkle = landmarks[LandmarkId.LEFT_ANKLE]
        val rAnkle = landmarks[LandmarkId.RIGHT_ANKLE]

        val tossShoulder = if (leftArmHigh) lShoulder else rShoulder
        val tossElbow = if (leftArmHigh) lElbow else rElbow
        val tossWrist = if (leftArmHigh) lWrist else rWrist

        val hitShoulder = if (leftArmHigh) rShoulder else lShoulder
        val hitElbow = if (leftArmHigh) rElbow else lElbow
        val hitWrist = if (leftArmHigh) rWrist else lWrist

        val tossGood = tossScore >= 28
        val hitGood = !isBackScratch && hittingElbowAtShoulder && hittingForearmUp

        val tossStatus = if (tossGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val hitStatus = if (hitGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val legStatus = when {
            !kneesMeasured -> BoneStatus.NEUTRAL
            kneesGood -> BoneStatus.GOOD
            else -> BoneStatus.ADJUST
        }

        val leftArmStatus = if (leftArmHigh) tossStatus else hitStatus
        val rightArmStatus = if (leftArmHigh) hitStatus else tossStatus

        val bones = buildBaseBones(
            landmarks = landmarks,
            shoulderStatus = BoneStatus.NEUTRAL,
            torsoStatus = BoneStatus.NEUTRAL,
            leftArmStatus = leftArmStatus,
            rightArmStatus = rightArmStatus,
            legStatus = legStatus
        )

        val ghostBones = mutableListOf<TargetGhostBone>()
        val ghostJoints = mutableListOf<NormalizedLandmark>()
        val arrows = mutableListOf<TargetCorrectionArrow>()

        // Small delta ghost for Tossing Arm ONLY when it needs adjustment
        if (!tossGood && tossShoulder != null) {
            val upperLen = segmentLen(tossShoulder, tossElbow, torsoHeight * 0.48f, torsoHeight)
            val foreLen = segmentLen(tossElbow, tossWrist, torsoHeight * 0.44f, torsoHeight)
            val outX = outwardSign(tossShoulder.x, shoulderCenter.x, defaultSign = -1f)

            val targetElbow = NormalizedLandmark(
                x = (tossShoulder.x + outX * upperLen * 0.16f).coerceIn(0.04f, 0.96f),
                y = (tossShoulder.y - upperLen * 0.94f).coerceIn(0.04f, 0.94f)
            )
            val targetWrist = NormalizedLandmark(
                x = (targetElbow.x + outX * foreLen * 0.08f).coerceIn(0.03f, 0.97f),
                y = (targetElbow.y - foreLen * 0.95f).coerceIn(0.02f, 0.92f)
            )
            ghostBones += TargetGhostBone(tossShoulder, targetElbow)
            ghostBones += TargetGhostBone(targetElbow, targetWrist)
            ghostJoints += targetElbow
            ghostJoints += targetWrist
            if (tossWrist != null) {
                arrows += TargetCorrectionArrow(tossWrist, targetWrist)
            }
        }

        // Small delta ghost for Hitting Arm (Trophy L-shape) ONLY when it needs adjustment
        if (!hitGood && hitShoulder != null) {
            val upperLen = segmentLen(hitShoulder, hitElbow, torsoHeight * 0.48f, torsoHeight)
            val foreLen = segmentLen(hitElbow, hitWrist, torsoHeight * 0.44f, torsoHeight)
            val outX = outwardSign(hitShoulder.x, shoulderCenter.x, defaultSign = 1f)

            val targetElbow = NormalizedLandmark(
                x = (hitShoulder.x + outX * upperLen * 0.94f).coerceIn(0.04f, 0.96f),
                y = (hitShoulder.y - torsoHeight * 0.05f).coerceIn(0.05f, 0.94f)
            )
            val targetWrist = NormalizedLandmark(
                x = (targetElbow.x + outX * foreLen * 0.12f).coerceIn(0.03f, 0.97f),
                y = (targetElbow.y - foreLen * 0.96f).coerceIn(0.02f, 0.92f)
            )
            ghostBones += TargetGhostBone(hitShoulder, targetElbow)
            ghostBones += TargetGhostBone(targetElbow, targetWrist)
            ghostJoints += targetElbow
            ghostJoints += targetWrist
            if (hitElbow != null && !hittingElbowAtShoulder) {
                arrows += TargetCorrectionArrow(hitElbow, targetElbow)
            }
            if (hitWrist != null) {
                arrows += TargetCorrectionArrow(hitWrist, targetWrist)
            }
        }

        // Small delta ghost for Knee Bend ONLY when knees are measured and straight
        if (kneesMeasured && !kneesGood) {
            addKneeBendGhost(
                lHip = lHip,
                rHip = rHip,
                lKnee = lKnee,
                rKnee = rKnee,
                lAnkle = lAnkle,
                rAnkle = rAnkle,
                torsoHeight = torsoHeight,
                wideSpread = null,
                ghostBones = ghostBones,
                ghostJoints = ghostJoints
            )
        }

        return DeltaOverlay(bones, ghostBones, ghostJoints, arrows)
    }

    fun buildUnitTurnOverlay(
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        shoulderCenter: NormalizedLandmark,
        hipCenter: NormalizedLandmark,
        torsoHeight: Float,
        coilBackRight: Boolean = true,
        coilGood: Boolean,
        armsGood: Boolean,
        kneesGood: Boolean
    ): DeltaOverlay {
        val shoulderStatus = if (coilGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val armStatus = if (armsGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val legStatus = if (kneesGood) BoneStatus.GOOD else BoneStatus.ADJUST

        val bones = buildBaseBones(
            landmarks = landmarks,
            shoulderStatus = shoulderStatus,
            torsoStatus = shoulderStatus,
            leftArmStatus = armStatus,
            rightArmStatus = armStatus,
            legStatus = legStatus
        )

        val ghostBones = mutableListOf<TargetGhostBone>()
        val ghostJoints = mutableListOf<NormalizedLandmark>()
        val arrows = mutableListOf<TargetCorrectionArrow>()

        if (!coilGood) {
            // Compact coiled shoulder line showing sideways ~90° chest rotation
            val halfCoiled = torsoHeight * 0.18f
            val dir = if (coilBackRight) 1f else -1f
            val targetL = NormalizedLandmark(
                x = (shoulderCenter.x - halfCoiled).coerceIn(0.05f, 0.95f),
                y = shoulderCenter.y
            )
            val targetR = NormalizedLandmark(
                x = (shoulderCenter.x + halfCoiled).coerceIn(0.05f, 0.95f),
                y = shoulderCenter.y
            )
            val anchorShoulder = if (coilBackRight) targetR else targetL
            val targetChestArmWrist = NormalizedLandmark(
                x = (shoulderCenter.x + dir * halfCoiled * 0.95f).coerceIn(0.05f, 0.95f),
                y = ((shoulderCenter.y + hipCenter.y) * 0.5f).coerceIn(0.05f, 0.95f)
            )
            ghostBones += TargetGhostBone(targetL, targetR)
            ghostBones += TargetGhostBone(anchorShoulder, targetChestArmWrist)
            ghostJoints += targetL
            ghostJoints += targetR
            ghostJoints += targetChestArmWrist
        }

        if (!kneesGood) {
            addKneeBendGhost(
                lHip = landmarks[LandmarkId.LEFT_HIP],
                rHip = landmarks[LandmarkId.RIGHT_HIP],
                lKnee = landmarks[LandmarkId.LEFT_KNEE],
                rKnee = landmarks[LandmarkId.RIGHT_KNEE],
                lAnkle = landmarks[LandmarkId.LEFT_ANKLE],
                rAnkle = landmarks[LandmarkId.RIGHT_ANKLE],
                torsoHeight = torsoHeight,
                wideSpread = null,
                ghostBones = ghostBones,
                ghostJoints = ghostJoints
            )
        }

        return DeltaOverlay(bones, ghostBones, ghostJoints, arrows)
    }

    fun buildSwingLagOverlay(
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        shoulderCenter: NormalizedLandmark,
        hipCenter: NormalizedLandmark,
        torsoHeight: Float,
        useRight: Boolean,
        turnGood: Boolean,
        slotGood: Boolean,
        lagGood: Boolean,
        kneesGood: Boolean
    ): DeltaOverlay {
        val lShoulder = landmarks[LandmarkId.LEFT_SHOULDER]
        val rShoulder = landmarks[LandmarkId.RIGHT_SHOULDER]
        val lElbow = landmarks[LandmarkId.LEFT_ELBOW]
        val rElbow = landmarks[LandmarkId.RIGHT_ELBOW]
        val lWrist = landmarks[LandmarkId.LEFT_WRIST]
        val rWrist = landmarks[LandmarkId.RIGHT_WRIST]

        val hitShoulder = if (useRight) rShoulder else lShoulder
        val hitElbow = if (useRight) rElbow else lElbow
        val hitWrist = if (useRight) rWrist else lWrist

        val armGood = slotGood && lagGood
        val activeArmStatus = if (armGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val torsoStatus = if (turnGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val bones = buildBaseBones(
            landmarks = landmarks,
            shoulderStatus = torsoStatus,
            torsoStatus = torsoStatus,
            leftArmStatus = if (!useRight) activeArmStatus else BoneStatus.NEUTRAL,
            rightArmStatus = if (useRight) activeArmStatus else BoneStatus.NEUTRAL,
            legStatus = if (kneesGood) BoneStatus.GOOD else BoneStatus.ADJUST
        )

        val ghostBones = mutableListOf<TargetGhostBone>()
        val ghostJoints = mutableListOf<NormalizedLandmark>()
        val arrows = mutableListOf<TargetCorrectionArrow>()

        if (!turnGood) {
            val halfCoiled = torsoHeight * 0.18f
            val targetL = NormalizedLandmark(
                x = (shoulderCenter.x - halfCoiled).coerceIn(0.05f, 0.95f),
                y = shoulderCenter.y
            )
            val targetR = NormalizedLandmark(
                x = (shoulderCenter.x + halfCoiled).coerceIn(0.05f, 0.95f),
                y = shoulderCenter.y
            )
            ghostBones += TargetGhostBone(targetL, targetR)
            ghostJoints += targetL
            ghostJoints += targetR
        }

        if (!armGood && hitShoulder != null) {
            val upperLen = segmentLen(hitShoulder, hitElbow, torsoHeight * 0.46f, torsoHeight)
            val foreLen = segmentLen(hitElbow, hitWrist, torsoHeight * 0.42f, torsoHeight)
            val preferredSign = when {
                hitWrist != null && abs(hitWrist.x - shoulderCenter.x) > 0.03f ->
                    if (hitWrist.x >= shoulderCenter.x) 1f else -1f
                else -> if (useRight) 1f else -1f
            }
            val outX = outwardSign(hitShoulder.x, shoulderCenter.x, defaultSign = preferredSign)

            val targetElbow = NormalizedLandmark(
                x = (hitShoulder.x + outX * upperLen * 0.34f).coerceIn(0.05f, 0.95f),
                y = (hitShoulder.y + upperLen * 0.88f).coerceIn(0.05f, 0.95f)
            )
            val slotY = (targetElbow.y + torsoHeight * 0.14f)
                .coerceIn(
                    (shoulderCenter.y + torsoHeight * 0.30f).coerceAtMost(0.90f),
                    (hipCenter.y + torsoHeight * 0.10f).coerceIn(0.10f, 0.94f)
                )
            val targetWrist = NormalizedLandmark(
                x = (targetElbow.x + outX * foreLen * 0.94f).coerceIn(0.04f, 0.96f),
                y = slotY
            )
            ghostBones += TargetGhostBone(hitShoulder, targetElbow)
            ghostBones += TargetGhostBone(targetElbow, targetWrist)
            ghostJoints += targetElbow
            ghostJoints += targetWrist
            if (hitWrist != null) {
                arrows += TargetCorrectionArrow(hitWrist, targetWrist)
            }
        }

        if (!kneesGood) {
            addKneeBendGhost(
                lHip = landmarks[LandmarkId.LEFT_HIP],
                rHip = landmarks[LandmarkId.RIGHT_HIP],
                lKnee = landmarks[LandmarkId.LEFT_KNEE],
                rKnee = landmarks[LandmarkId.RIGHT_KNEE],
                lAnkle = landmarks[LandmarkId.LEFT_ANKLE],
                rAnkle = landmarks[LandmarkId.RIGHT_ANKLE],
                torsoHeight = torsoHeight,
                wideSpread = null,
                ghostBones = ghostBones,
                ghostJoints = ghostJoints
            )
        }

        return DeltaOverlay(bones, ghostBones, ghostJoints, arrows)
    }

    fun buildContactPointOverlay(
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        shoulderCenter: NormalizedLandmark,
        hipCenter: NormalizedLandmark,
        torsoHeight: Float,
        useRight: Boolean,
        extGood: Boolean,
        reachGood: Boolean,
        balanceGood: Boolean
    ): DeltaOverlay {
        val lShoulder = landmarks[LandmarkId.LEFT_SHOULDER]
        val rShoulder = landmarks[LandmarkId.RIGHT_SHOULDER]
        val lElbow = landmarks[LandmarkId.LEFT_ELBOW]
        val rElbow = landmarks[LandmarkId.RIGHT_ELBOW]
        val lWrist = landmarks[LandmarkId.LEFT_WRIST]
        val rWrist = landmarks[LandmarkId.RIGHT_WRIST]

        val hitShoulder = if (useRight) rShoulder else lShoulder
        val hitElbow = if (useRight) rElbow else lElbow
        val hitWrist = if (useRight) rWrist else lWrist

        val armGood = extGood && reachGood
        val activeArmStatus = if (armGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val bones = buildBaseBones(
            landmarks = landmarks,
            shoulderStatus = if (balanceGood) BoneStatus.GOOD else BoneStatus.ADJUST,
            torsoStatus = if (balanceGood) BoneStatus.GOOD else BoneStatus.ADJUST,
            leftArmStatus = if (!useRight) activeArmStatus else BoneStatus.NEUTRAL,
            rightArmStatus = if (useRight) activeArmStatus else BoneStatus.NEUTRAL,
            legStatus = BoneStatus.NEUTRAL
        )

        val ghostBones = mutableListOf<TargetGhostBone>()
        val ghostJoints = mutableListOf<NormalizedLandmark>()
        val arrows = mutableListOf<TargetCorrectionArrow>()

        if (!armGood && hitShoulder != null) {
            val upperLen = segmentLen(hitShoulder, hitElbow, torsoHeight * 0.46f, torsoHeight)
            val foreLen = segmentLen(hitElbow, hitWrist, torsoHeight * 0.42f, torsoHeight)
            val outX = outwardSign(hitShoulder.x, shoulderCenter.x, defaultSign = 1f)
            val contactY = ((hitShoulder.y + hipCenter.y) * 0.5f).coerceIn(0.06f, 0.92f)

            val targetElbow = NormalizedLandmark(
                x = (hitShoulder.x + outX * upperLen * 0.92f).coerceIn(0.04f, 0.96f),
                y = (hitShoulder.y + (contactY - hitShoulder.y) * 0.55f).coerceIn(0.05f, 0.94f)
            )
            val targetWrist = NormalizedLandmark(
                x = (targetElbow.x + outX * foreLen * 0.95f).coerceIn(0.03f, 0.97f),
                y = contactY
            )
            ghostBones += TargetGhostBone(hitShoulder, targetElbow)
            ghostBones += TargetGhostBone(targetElbow, targetWrist)
            ghostJoints += targetElbow
            ghostJoints += targetWrist
            if (hitWrist != null) {
                arrows += TargetCorrectionArrow(hitWrist, targetWrist)
            }
        }

        return DeltaOverlay(bones, ghostBones, ghostJoints, arrows)
    }

    fun buildServeDriveLaunchOverlay(
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        shoulderCenter: NormalizedLandmark,
        torsoHeight: Float,
        useRight: Boolean,
        legsExtendedGood: Boolean,
        overheadArmGood: Boolean
    ): DeltaOverlay {
        val lShoulder = landmarks[LandmarkId.LEFT_SHOULDER]
        val rShoulder = landmarks[LandmarkId.RIGHT_SHOULDER]
        val lElbow = landmarks[LandmarkId.LEFT_ELBOW]
        val rElbow = landmarks[LandmarkId.RIGHT_ELBOW]
        val lWrist = landmarks[LandmarkId.LEFT_WRIST]
        val rWrist = landmarks[LandmarkId.RIGHT_WRIST]

        val hitShoulder = if (useRight) rShoulder else lShoulder
        val hitElbow = if (useRight) rElbow else lElbow
        val hitWrist = if (useRight) rWrist else lWrist

        val armStatus = if (overheadArmGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val legStatus = if (legsExtendedGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val bones = buildBaseBones(
            landmarks = landmarks,
            shoulderStatus = BoneStatus.NEUTRAL,
            torsoStatus = BoneStatus.NEUTRAL,
            leftArmStatus = if (!useRight) armStatus else BoneStatus.NEUTRAL,
            rightArmStatus = if (useRight) armStatus else BoneStatus.NEUTRAL,
            legStatus = legStatus
        )

        val ghostBones = mutableListOf<TargetGhostBone>()
        val ghostJoints = mutableListOf<NormalizedLandmark>()
        val arrows = mutableListOf<TargetCorrectionArrow>()

        if (!overheadArmGood && hitShoulder != null) {
            val upperLen = segmentLen(hitShoulder, hitElbow, torsoHeight * 0.46f, torsoHeight)
            val foreLen = segmentLen(hitElbow, hitWrist, torsoHeight * 0.42f, torsoHeight)
            val sideX = outwardSign(hitShoulder.x, shoulderCenter.x, defaultSign = if (useRight) 1f else -1f)

            val targetElbow = NormalizedLandmark(
                x = (hitShoulder.x + sideX * upperLen * 0.22f).coerceIn(0.04f, 0.96f),
                y = (hitShoulder.y - upperLen * 0.92f).coerceIn(0.04f, 0.94f)
            )
            val targetWrist = NormalizedLandmark(
                x = (targetElbow.x - sideX * foreLen * 0.08f).coerceIn(0.03f, 0.97f),
                y = (targetElbow.y - foreLen * 0.96f).coerceIn(0.02f, 0.90f)
            )
            ghostBones += TargetGhostBone(hitShoulder, targetElbow)
            ghostBones += TargetGhostBone(targetElbow, targetWrist)
            ghostJoints += targetElbow
            ghostJoints += targetWrist
            if (hitWrist != null) {
                arrows += TargetCorrectionArrow(hitWrist, targetWrist)
            }
        }

        return DeltaOverlay(bones, ghostBones, ghostJoints, arrows)
    }

    fun buildServeFollowThroughOverlay(
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        shoulderCenter: NormalizedLandmark,
        hipCenter: NormalizedLandmark,
        torsoHeight: Float,
        useRight: Boolean,
        releaseGood: Boolean,
        balanceGood: Boolean
    ): DeltaOverlay {
        val lShoulder = landmarks[LandmarkId.LEFT_SHOULDER]
        val rShoulder = landmarks[LandmarkId.RIGHT_SHOULDER]
        val lElbow = landmarks[LandmarkId.LEFT_ELBOW]
        val rElbow = landmarks[LandmarkId.RIGHT_ELBOW]
        val lWrist = landmarks[LandmarkId.LEFT_WRIST]
        val rWrist = landmarks[LandmarkId.RIGHT_WRIST]

        val hitShoulder = if (useRight) rShoulder else lShoulder
        val hitElbow = if (useRight) rElbow else lElbow
        val hitWrist = if (useRight) rWrist else lWrist
        val oppositeHip = if (useRight) landmarks[LandmarkId.LEFT_HIP] else landmarks[LandmarkId.RIGHT_HIP]

        val armStatus = if (releaseGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val torsoStatus = if (balanceGood) BoneStatus.GOOD else BoneStatus.ADJUST
        val bones = buildBaseBones(
            landmarks = landmarks,
            shoulderStatus = torsoStatus,
            torsoStatus = torsoStatus,
            leftArmStatus = if (!useRight) armStatus else BoneStatus.NEUTRAL,
            rightArmStatus = if (useRight) armStatus else BoneStatus.NEUTRAL,
            legStatus = torsoStatus
        )

        val ghostBones = mutableListOf<TargetGhostBone>()
        val ghostJoints = mutableListOf<NormalizedLandmark>()
        val arrows = mutableListOf<TargetCorrectionArrow>()

        if (!releaseGood && hitShoulder != null) {
            val upperLen = segmentLen(hitShoulder, hitElbow, torsoHeight * 0.46f, torsoHeight)
            val foreLen = segmentLen(hitElbow, hitWrist, torsoHeight * 0.42f, torsoHeight)
            // Sweep across torso toward the opposite hip
            val acrossSign = if (oppositeHip != null) {
                if (oppositeHip.x >= hitShoulder.x) 1f else -1f
            } else {
                if (useRight) -1f else 1f
            }
            val targetElbow = NormalizedLandmark(
                x = (hitShoulder.x + acrossSign * upperLen * 0.38f).coerceIn(0.05f, 0.95f),
                y = (hitShoulder.y + upperLen * 0.82f).coerceIn(0.05f, 0.94f)
            )
            val targetWristX = oppositeHip?.let { it.x + acrossSign * torsoHeight * 0.16f }
                ?: (targetElbow.x + acrossSign * foreLen * 0.72f)
            val targetWrist = NormalizedLandmark(
                x = targetWristX.coerceIn(0.04f, 0.96f),
                y = (hipCenter.y + torsoHeight * 0.08f).coerceIn(0.08f, 0.95f)
            )
            ghostBones += TargetGhostBone(hitShoulder, targetElbow)
            ghostBones += TargetGhostBone(targetElbow, targetWrist)
            ghostJoints += targetElbow
            ghostJoints += targetWrist
            if (hitWrist != null) {
                arrows += TargetCorrectionArrow(hitWrist, targetWrist)
            }
        }

        if (!balanceGood) {
            val targetShoulderCenter = NormalizedLandmark(
                x = hipCenter.x,
                y = (hipCenter.y - torsoHeight).coerceIn(0.05f, 0.90f)
            )
            ghostBones += TargetGhostBone(hipCenter, targetShoulderCenter)
            ghostJoints += targetShoulderCenter
            arrows += TargetCorrectionArrow(shoulderCenter, targetShoulderCenter)
        }

        return DeltaOverlay(bones, ghostBones, ghostJoints, arrows)
    }

    fun buildStanceBalanceOverlay(
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        shoulderCenter: NormalizedLandmark,
        hipCenter: NormalizedLandmark,
        shoulderWidth: Float,
        torsoHeight: Float,
        baseGood: Boolean,
        kneesGood: Boolean,
        postureGood: Boolean
    ): DeltaOverlay {
        val legsGood = baseGood && kneesGood
        val bones = buildBaseBones(
            landmarks = landmarks,
            shoulderStatus = if (postureGood) BoneStatus.GOOD else BoneStatus.ADJUST,
            torsoStatus = if (postureGood) BoneStatus.GOOD else BoneStatus.ADJUST,
            leftArmStatus = BoneStatus.NEUTRAL,
            rightArmStatus = BoneStatus.NEUTRAL,
            legStatus = if (legsGood) BoneStatus.GOOD else BoneStatus.ADJUST
        )

        val ghostBones = mutableListOf<TargetGhostBone>()
        val ghostJoints = mutableListOf<NormalizedLandmark>()
        val arrows = mutableListOf<TargetCorrectionArrow>()

        if (!legsGood) {
            val targetHalfBase = maxOf(shoulderWidth * 0.65f, torsoHeight * 0.34f)
            addKneeBendGhost(
                lHip = landmarks[LandmarkId.LEFT_HIP],
                rHip = landmarks[LandmarkId.RIGHT_HIP],
                lKnee = landmarks[LandmarkId.LEFT_KNEE],
                rKnee = landmarks[LandmarkId.RIGHT_KNEE],
                lAnkle = landmarks[LandmarkId.LEFT_ANKLE],
                rAnkle = landmarks[LandmarkId.RIGHT_ANKLE],
                torsoHeight = torsoHeight,
                wideSpread = targetHalfBase,
                ghostBones = ghostBones,
                ghostJoints = ghostJoints
            )
        }

        if (!postureGood) {
            val targetShoulderCenter = NormalizedLandmark(
                x = hipCenter.x,
                y = (hipCenter.y - torsoHeight).coerceIn(0.05f, 0.90f)
            )
            ghostBones += TargetGhostBone(hipCenter, targetShoulderCenter)
            ghostJoints += targetShoulderCenter
            arrows += TargetCorrectionArrow(shoulderCenter, targetShoulderCenter)
        }

        return DeltaOverlay(bones, ghostBones, ghostJoints, arrows)
    }

    private fun addKneeBendGhost(
        lHip: NormalizedLandmark?,
        rHip: NormalizedLandmark?,
        lKnee: NormalizedLandmark?,
        rKnee: NormalizedLandmark?,
        lAnkle: NormalizedLandmark?,
        rAnkle: NormalizedLandmark?,
        torsoHeight: Float,
        wideSpread: Float?,
        ghostBones: MutableList<TargetGhostBone>,
        ghostJoints: MutableList<NormalizedLandmark>
    ) {
        if (lHip == null || rHip == null) return
        val hipMidX = (lHip.x + rHip.x) * 0.5f
        val lOut = outwardSign(lHip.x, hipMidX, -1f)
        val rOut = outwardSign(rHip.x, hipMidX, 1f)

        val lBaseAnkle = lAnkle ?: NormalizedLandmark(
            x = (hipMidX + lOut * (wideSpread ?: torsoHeight * 0.28f)).coerceIn(0.05f, 0.95f),
            y = (lHip.y + torsoHeight * 1.18f).coerceIn(0.15f, 0.96f)
        )
        val rBaseAnkle = rAnkle ?: NormalizedLandmark(
            x = (hipMidX + rOut * (wideSpread ?: torsoHeight * 0.28f)).coerceIn(0.05f, 0.95f),
            y = (rHip.y + torsoHeight * 1.18f).coerceIn(0.15f, 0.96f)
        )

        val targetLAnkle = if (wideSpread != null) {
            lBaseAnkle.copy(x = (hipMidX + lOut * wideSpread).coerceIn(0.05f, 0.95f))
        } else {
            lBaseAnkle
        }
        val targetRAnkle = if (wideSpread != null) {
            rBaseAnkle.copy(x = (hipMidX + rOut * wideSpread).coerceIn(0.05f, 0.95f))
        } else {
            rBaseAnkle
        }

        val targetLKnee = NormalizedLandmark(
            x = ((lHip.x + targetLAnkle.x) * 0.5f + lOut * torsoHeight * 0.11f).coerceIn(0.04f, 0.96f),
            y = ((lHip.y + targetLAnkle.y) * 0.5f + torsoHeight * 0.04f).coerceIn(0.10f, 0.94f)
        )
        val targetRKnee = NormalizedLandmark(
            x = ((rHip.x + targetRAnkle.x) * 0.5f + rOut * torsoHeight * 0.11f).coerceIn(0.04f, 0.96f),
            y = ((rHip.y + targetRAnkle.y) * 0.5f + torsoHeight * 0.04f).coerceIn(0.10f, 0.94f)
        )

        ghostBones += TargetGhostBone(lHip, targetLKnee)
        ghostBones += TargetGhostBone(targetLKnee, targetLAnkle)
        ghostBones += TargetGhostBone(rHip, targetRKnee)
        ghostBones += TargetGhostBone(targetRKnee, targetRAnkle)
        ghostJoints += targetLKnee
        ghostJoints += targetRKnee
        if (wideSpread != null) {
            ghostJoints += targetLAnkle
            ghostJoints += targetRAnkle
        }
    }

    fun buildBaseBones(
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        shoulderStatus: BoneStatus,
        torsoStatus: BoneStatus,
        leftArmStatus: BoneStatus,
        rightArmStatus: BoneStatus,
        legStatus: BoneStatus,
        minLikelihood: Float = 0.45f
    ): List<SkeletonBone> {
        val pairs = listOf(
            Triple(LandmarkId.LEFT_SHOULDER, LandmarkId.RIGHT_SHOULDER, shoulderStatus),
            Triple(LandmarkId.LEFT_SHOULDER, LandmarkId.LEFT_HIP, torsoStatus),
            Triple(LandmarkId.RIGHT_SHOULDER, LandmarkId.RIGHT_HIP, torsoStatus),
            Triple(LandmarkId.LEFT_HIP, LandmarkId.RIGHT_HIP, legStatus),
            Triple(LandmarkId.LEFT_SHOULDER, LandmarkId.LEFT_ELBOW, leftArmStatus),
            Triple(LandmarkId.LEFT_ELBOW, LandmarkId.LEFT_WRIST, leftArmStatus),
            Triple(LandmarkId.RIGHT_SHOULDER, LandmarkId.RIGHT_ELBOW, rightArmStatus),
            Triple(LandmarkId.RIGHT_ELBOW, LandmarkId.RIGHT_WRIST, rightArmStatus),
            Triple(LandmarkId.LEFT_HIP, LandmarkId.LEFT_KNEE, legStatus),
            Triple(LandmarkId.LEFT_KNEE, LandmarkId.LEFT_ANKLE, legStatus),
            Triple(LandmarkId.RIGHT_HIP, LandmarkId.RIGHT_KNEE, legStatus),
            Triple(LandmarkId.RIGHT_KNEE, LandmarkId.RIGHT_ANKLE, legStatus)
        )
        return pairs.mapNotNull { (aId, bId, status) ->
            val a = landmarks[aId]?.takeIf { it.likelihood >= minLikelihood }
            val b = landmarks[bId]?.takeIf { it.likelihood >= minLikelihood }
            if (a != null && b != null) SkeletonBone(a, b, status) else null
        }
    }

    private fun segmentLen(
        a: NormalizedLandmark?,
        b: NormalizedLandmark?,
        fallback: Float,
        torsoHeight: Float
    ): Float {
        if (a == null || b == null) return fallback
        val measured = hypot(b.x - a.x, b.y - a.y)
        return measured.coerceIn(torsoHeight * 0.34f, torsoHeight * 0.62f)
    }

    private fun outwardSign(jointX: Float, centerX: Float, defaultSign: Float): Float {
        val diff = jointX - centerX
        return when {
            diff > 0.01f -> 1f
            diff < -0.01f -> -1f
            else -> defaultSign
        }
    }
}
