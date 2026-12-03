package com.example.ai

import com.example.data.TrainingDrill
import com.example.ui.components.IdealFormTopic
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot

enum class DrillRoutineMode {
    STEADY_HOLD,
    TWO_STEP_SEQUENCE
}

data class DrillRoutineSpec(
    val mode: DrillRoutineMode,
    val requiredHoldMs: Long,
    val setupTopic: IdealFormTopic? = null,
    val routineLabel: String,
    val holdBrokenHint: String,
    val requireFollowThroughWhipUp: Boolean = false,
    val requireServeDriveSwing: Boolean = false
)

data class NormalizedLandmark(
    val x: Float,
    val y: Float,
    val likelihood: Float = 1f,
    val z: Float = 0f
)

enum class LandmarkId {
    NOSE,
    LEFT_SHOULDER,
    RIGHT_SHOULDER,
    LEFT_ELBOW,
    RIGHT_ELBOW,
    LEFT_WRIST,
    RIGHT_WRIST,
    LEFT_HIP,
    RIGHT_HIP,
    LEFT_KNEE,
    RIGHT_KNEE,
    LEFT_ANKLE,
    RIGHT_ANKLE
}

enum class BoneStatus {
    NEUTRAL,
    GOOD,
    ADJUST
}

data class SkeletonBone(
    val start: NormalizedLandmark,
    val end: NormalizedLandmark,
    val status: BoneStatus = BoneStatus.NEUTRAL,
    val highlighted: Boolean = status == BoneStatus.ADJUST
)

data class TargetGhostBone(
    val start: NormalizedLandmark,
    val end: NormalizedLandmark
)

data class TargetCorrectionArrow(
    val from: NormalizedLandmark,
    val to: NormalizedLandmark
)

data class RelativeJoint(
    val dx: Float,
    val dy: Float
)

data class PoseMotionSample(
    val leftWristRel: RelativeJoint? = null,
    val rightWristRel: RelativeJoint? = null,
    val hittingWristRel: RelativeJoint? = null,
    val avgKneeAngle: Double? = null,
    val shoulderCenterY: Float? = null,
    val torsoHeight: Float? = null
)

data class LivePoseFeedback(
    val isBodyVisible: Boolean,
    val formScore: Int,
    val isGoodForm: Boolean,
    val statusTitle: String,
    val coachingCue: String,
    val voiceCue: String = coachingCue,
    val joints: List<NormalizedLandmark> = emptyList(),
    val bones: List<SkeletonBone> = emptyList(),
    val ghostBones: List<TargetGhostBone> = emptyList(),
    val ghostJoints: List<NormalizedLandmark> = emptyList(),
    val correctionArrows: List<TargetCorrectionArrow> = emptyList(),
    val motionSample: PoseMotionSample? = null
)

object LiveDrillPoseEvaluator {

    private const val MIN_LIKELIHOOD = 0.45f
    private val SECONDS_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(?:seconds?|secs?|s)\b""", RegexOption.IGNORE_CASE)

    fun resolveDrillRoutineSpec(
        drill: TrainingDrill?,
        topic: IdealFormTopic
    ): DrillRoutineSpec {
        val rawText = if (drill != null) {
            "${drill.title} ${drill.steps.joinToString(" ")} ${drill.successCriteria}"
        } else {
            ""
        }.lowercase()

        val parsedSeconds = SECONDS_REGEX.find(rawText)
            ?.groupValues
            ?.getOrNull(1)
            ?.toFloatOrNull()
            ?.coerceIn(1.0f, 10.0f)

        val asksForHold = rawText.contains("hold") ||
            rawText.contains("freeze") ||
            rawText.contains("pause") ||
            rawText.contains("balance") ||
            rawText.contains("steady") ||
            parsedSeconds != null

        val isDynamicServeDrive = topic == IdealFormTopic.SERVE_TROPHY &&
            parsedSeconds == null &&
            drill?.title?.contains("hold", ignoreCase = true) != true &&
            !rawText.contains("hold the trophy") &&
            !rawText.contains("hold trophy") &&
            !rawText.contains("freeze in trophy") &&
            (
                rawText.contains("leg drive") ||
                    rawText.contains("step-in") ||
                    rawText.contains("step in") ||
                    rawText.contains("launch") ||
                    rawText.contains("explode") ||
                    rawText.contains("accelerate") ||
                    rawText.contains("swing") ||
                    rawText.contains("uncoil") ||
                    rawText.contains("pronat") ||
                    rawText.contains("follow")
            )

        if (isDynamicServeDrive) {
            return DrillRoutineSpec(
                mode = DrillRoutineMode.TWO_STEP_SEQUENCE,
                requiredHoldMs = 220L,
                setupTopic = IdealFormTopic.SERVE_TROPHY,
                routineLabel = "Sequence: Step 1 Trophy Load → Step 2 Leg Drive & Swing",
                holdBrokenHint = "Bend knees in Trophy first, then drive up and swing overhead.",
                requireServeDriveSwing = true
            )
        }

        if (topic == IdealFormTopic.SERVE_FOLLOW_THROUGH &&
            parsedSeconds == null &&
            drill?.title?.contains("hold", ignoreCase = true) != true
        ) {
            return DrillRoutineSpec(
                mode = DrillRoutineMode.TWO_STEP_SEQUENCE,
                requiredHoldMs = 220L,
                setupTopic = IdealFormTopic.SERVE_TROPHY,
                routineLabel = "Sequence: Step 1 Trophy Load → Step 2 Overhead Release & Follow-Through",
                holdBrokenHint = "Start in your Trophy load, then swing smoothly through and release across your opposite hip."
            )
        }

        val isDynamicSequence = when (topic) {
            IdealFormTopic.SWING_LAG -> parsedSeconds == null
            IdealFormTopic.CONTACT_POINT -> parsedSeconds == null && (
                drill == null || (!asksForHold && (
                    rawText.contains("swing") ||
                        rawText.contains("uncoil") ||
                        rawText.contains("extend") ||
                        rawText.contains("whip") ||
                        rawText.contains("follow") ||
                        rawText.contains("drop")
                    ))
                )
            else -> false
        }

        if (isDynamicSequence) {
            val setup = IdealFormTopic.UNIT_TURN
            val isLagWhip = topic == IdealFormTopic.SWING_LAG
            val step2Label = if (topic == IdealFormTopic.CONTACT_POINT) "Extend to Contact" else "Drop to Lag & Whip Up"
            return DrillRoutineSpec(
                mode = DrillRoutineMode.TWO_STEP_SEQUENCE,
                requiredHoldMs = 220L,
                setupTopic = setup,
                routineLabel = "Sequence: Step 1 Torso Turn → Step 2 $step2Label",
                holdBrokenHint = "Start with your sideways torso turn, drop into lag, then whip upward to finish.",
                requireFollowThroughWhipUp = isLagWhip
            )
        }

        val defaultHoldSeconds = when {
            parsedSeconds != null -> parsedSeconds
            topic == IdealFormTopic.SERVE_TROPHY -> 3.0f
            topic == IdealFormTopic.SERVE_FOLLOW_THROUGH -> 2.0f
            topic == IdealFormTopic.STANCE_BALANCE -> 2.5f
            topic == IdealFormTopic.UNIT_TURN -> 2.0f
            else -> 1.5f
        }
        val holdMs = (defaultHoldSeconds * 1000f).toLong()
        val poseName = when (topic) {
            IdealFormTopic.SERVE_TROPHY -> "Trophy Pose"
            IdealFormTopic.SERVE_FOLLOW_THROUGH -> "Serve Follow-Through"
            IdealFormTopic.UNIT_TURN -> "Torso Coil"
            IdealFormTopic.SWING_LAG -> "Racket Lag Slot"
            IdealFormTopic.CONTACT_POINT -> "Out-in-Front Contact"
            IdealFormTopic.STANCE_BALANCE -> "Athletic Stance"
        }
        val formattedSec = if (defaultHoldSeconds % 1f == 0f) {
            "${defaultHoldSeconds.toInt()}s"
        } else {
            String.format(java.util.Locale.US, "%.1fs", defaultHoldSeconds)
        }
        val brokenHint = when (topic) {
            IdealFormTopic.SERVE_TROPHY -> "Stay in Trophy L-shape for the full $formattedSec — don't drop into back-scratch."
            IdealFormTopic.SERVE_FOLLOW_THROUGH -> "Hold your relaxed cross-body serve finish balanced for the full $formattedSec."
            IdealFormTopic.STANCE_BALANCE -> "Keep feet wide and knees bent for the full $formattedSec."
            else -> "Hold steady in $poseName for the full $formattedSec."
        }

        return DrillRoutineSpec(
            mode = DrillRoutineMode.STEADY_HOLD,
            requiredHoldMs = holdMs,
            setupTopic = null,
            routineLabel = "Routine: Hold $poseName steadily for $formattedSec",
            holdBrokenHint = brokenHint
        )
    }

    fun extractNormalizedLandmarks(
        pose: Pose,
        imageWidth: Int,
        imageHeight: Int,
        mirrorX: Boolean
    ): Map<LandmarkId, NormalizedLandmark> {
        if (imageWidth <= 0 || imageHeight <= 0) return emptyMap()
        val mapping = mapOf(
            LandmarkId.NOSE to PoseLandmark.NOSE,
            LandmarkId.LEFT_SHOULDER to PoseLandmark.LEFT_SHOULDER,
            LandmarkId.RIGHT_SHOULDER to PoseLandmark.RIGHT_SHOULDER,
            LandmarkId.LEFT_ELBOW to PoseLandmark.LEFT_ELBOW,
            LandmarkId.RIGHT_ELBOW to PoseLandmark.RIGHT_ELBOW,
            LandmarkId.LEFT_WRIST to PoseLandmark.LEFT_WRIST,
            LandmarkId.RIGHT_WRIST to PoseLandmark.RIGHT_WRIST,
            LandmarkId.LEFT_HIP to PoseLandmark.LEFT_HIP,
            LandmarkId.RIGHT_HIP to PoseLandmark.RIGHT_HIP,
            LandmarkId.LEFT_KNEE to PoseLandmark.LEFT_KNEE,
            LandmarkId.RIGHT_KNEE to PoseLandmark.RIGHT_KNEE,
            LandmarkId.LEFT_ANKLE to PoseLandmark.LEFT_ANKLE,
            LandmarkId.RIGHT_ANKLE to PoseLandmark.RIGHT_ANKLE
        )

        val result = mutableMapOf<LandmarkId, NormalizedLandmark>()
        mapping.forEach { (id, mlKitType) ->
            val lm = pose.getPoseLandmark(mlKitType) ?: return@forEach
            val rawNx = lm.position.x / imageWidth.toFloat()
            val rawNy = lm.position.y / imageHeight.toFloat()
            // Do not clamp out-of-frame extrapolated landmarks into 0..1; ignore them if outside frame
            val insideFrame = rawNx in -0.02f..1.02f && rawNy in -0.02f..1.02f
            val minConfidence = when (id) {
                LandmarkId.LEFT_WRIST, LandmarkId.RIGHT_WRIST,
                LandmarkId.LEFT_ELBOW, LandmarkId.RIGHT_ELBOW -> 0.58f
                else -> MIN_LIKELIHOOD
            }
            if (!insideFrame || lm.inFrameLikelihood < minConfidence) {
                return@forEach
            }
            val nx = rawNx.coerceIn(0f, 1f)
            val ny = rawNy.coerceIn(0f, 1f)
            result[id] = NormalizedLandmark(
                x = if (mirrorX) 1f - nx else nx,
                y = ny,
                likelihood = lm.inFrameLikelihood,
                z = lm.position3D.z / imageWidth.toFloat()
            )
        }
        return result
    }

    fun evaluate(
        topic: IdealFormTopic,
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        isRightHanded: Boolean = true,
        isBackhand: Boolean = false
    ): LivePoseFeedback {
        val lShoulder = landmarks[LandmarkId.LEFT_SHOULDER]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rShoulder = landmarks[LandmarkId.RIGHT_SHOULDER]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val lHip = landmarks[LandmarkId.LEFT_HIP]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rHip = landmarks[LandmarkId.RIGHT_HIP]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }

        val skeletonBones = buildSkeletonBones(landmarks)
        val visibleJoints = landmarks.values.filter { it.likelihood >= MIN_LIKELIHOOD }

        if (lShoulder == null || rShoulder == null || lHip == null || rHip == null) {
            return LivePoseFeedback(
                isBodyVisible = false,
                formScore = 0,
                isGoodForm = false,
                statusTitle = "Step Into Frame",
                coachingCue = "Stand 6–10 ft back so your shoulders, arms, and knees are clearly visible.",
                voiceCue = "Step back into frame",
                joints = visibleJoints,
                bones = skeletonBones
            )
        }

        val shoulderCenter = midpoint(lShoulder, rShoulder)
        val hipCenter = midpoint(lHip, rHip)
        val torsoHeight = hypot(
            shoulderCenter.x - hipCenter.x,
            shoulderCenter.y - hipCenter.y
        ).coerceAtLeast(0.06f)
        val shoulderWidth = abs(lShoulder.x - rShoulder.x)

        val lKnee = landmarks[LandmarkId.LEFT_KNEE]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rKnee = landmarks[LandmarkId.RIGHT_KNEE]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val lAnkle = landmarks[LandmarkId.LEFT_ANKLE]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rAnkle = landmarks[LandmarkId.RIGHT_ANKLE]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }

        val leftKneeAngle = angleIfPresent(lHip, lKnee, lAnkle)
        val rightKneeAngle = angleIfPresent(rHip, rKnee, rAnkle)
        val avgKneeAngle = listOfNotNull(leftKneeAngle, rightKneeAngle).averageOrNull()
        val hasFullLegs = lKnee != null && rKnee != null && avgKneeAngle != null

        val lElbow = landmarks[LandmarkId.LEFT_ELBOW]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rElbow = landmarks[LandmarkId.RIGHT_ELBOW]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val lWrist = landmarks[LandmarkId.LEFT_WRIST]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rWrist = landmarks[LandmarkId.RIGHT_WRIST]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }

        val leftElbowAngle = angleIfPresent(lShoulder, lElbow, lWrist)
        val rightElbowAngle = angleIfPresent(rShoulder, rElbow, rWrist)
        val hittingArmIsRight = if (isBackhand) !isRightHanded else isRightHanded
        val expectedBackIsRight = if (isBackhand) !isRightHanded else isRightHanded
        val expectedBackShoulder = if (expectedBackIsRight) rShoulder else lShoulder
        val expectedFrontShoulder = if (expectedBackIsRight) lShoulder else rShoulder
        val hasDepthSignal = abs(rShoulder.z - lShoulder.z) >= 1e-4f
        val coilDirectionOk = !hasDepthSignal || (expectedBackShoulder.z >= expectedFrontShoulder.z + torsoHeight * 0.05f)
        val hittingSideLabel = if (hittingArmIsRight) "right" else "left"
        val coilSideLabel = if (expectedBackIsRight) "right" else "left"

        val leftWristRel = lWrist?.let {
            RelativeJoint((it.x - shoulderCenter.x) / torsoHeight, (it.y - shoulderCenter.y) / torsoHeight)
        }
        val rightWristRel = rWrist?.let {
            RelativeJoint((it.x - shoulderCenter.x) / torsoHeight, (it.y - shoulderCenter.y) / torsoHeight)
        }
        val motionSample = PoseMotionSample(
            leftWristRel = leftWristRel,
            rightWristRel = rightWristRel,
            hittingWristRel = if (hittingArmIsRight) rightWristRel else leftWristRel,
            avgKneeAngle = avgKneeAngle,
            shoulderCenterY = shoulderCenter.y,
            torsoHeight = torsoHeight
        )

        return when (topic) {
            IdealFormTopic.SERVE_TROPHY -> {
                val hasBothArms = lWrist != null && rWrist != null && lElbow != null && rElbow != null
                if (!hasBothArms || !hasFullLegs) {
                    val (title, cue, voice) = when {
                        !hasBothArms && !hasFullLegs -> Triple(
                            "Full Body Out of Frame",
                            "Step back so your arms, torso, knees, and feet are all clearly visible.",
                            "Step back so your whole body fits in frame"
                        )
                        !hasBothArms -> Triple(
                            "Arms Out of Frame",
                            "Step back or tilt camera up so both arms, elbows, and hands fit clearly inside the frame.",
                            "Arms out of frame, step back"
                        )
                        else -> Triple(
                            "Legs Out of Frame",
                            "Step back or tilt camera down slightly so your knees and feet are visible for the full Trophy pose.",
                            "Legs out of frame, step back"
                        )
                    }
                    return LivePoseFeedback(
                        isBodyVisible = false,
                        formScore = 0,
                        isGoodForm = false,
                        statusTitle = title,
                        coachingCue = cue,
                        voiceCue = voice,
                        joints = visibleJoints,
                        bones = skeletonBones
                    )
                }

                // Tossing arm is non-dominant hand (left for right-handed, right for left-handed)
                val leftArmHigh = isRightHanded
                val tossWrist = if (leftArmHigh) lWrist else rWrist
                val hitShoulder = if (leftArmHigh) rShoulder else lShoulder
                val hitElbow = if (leftArmHigh) rElbow else lElbow
                val hitWrist = if (leftArmHigh) rWrist else lWrist

                val tossScore = when {
                    tossWrist.y < shoulderCenter.y - torsoHeight * 0.40f -> 35
                    tossWrist.y < shoulderCenter.y - torsoHeight * 0.15f -> 22
                    else -> 8
                }

                // Back-scratch detector: hitting wrist dropped clearly BELOW hitting elbow behind back/shoulder
                val isBackScratch = hitWrist.y > hitElbow.y + torsoHeight * 0.08f

                // Trophy L check: hitting elbow lifted near shoulder height AND hitting wrist stays AT OR ABOVE elbow
                val hittingElbowAtShoulder =
                    hitElbow.y <= hitShoulder.y + torsoHeight * 0.28f &&
                        hitElbow.y >= hitShoulder.y - torsoHeight * 0.42f

                val hittingForearmUp = hitWrist.y <= hitElbow.y + torsoHeight * 0.06f

                val trophyShapeScore = when {
                    isBackScratch -> 10
                    hittingElbowAtShoulder && hittingForearmUp -> 40
                    hittingElbowAtShoulder -> 24
                    else -> 12
                }

                val kneesMeasured = avgKneeAngle != null
                val kneesGood = !kneesMeasured || avgKneeAngle!! < 168.0
                val kneeScore = when {
                    !kneesMeasured -> 15
                    avgKneeAngle!! in 112.0..162.0 -> 25
                    avgKneeAngle < 168.0 -> 19
                    else -> 5
                }

                val rawTotal = (tossScore + trophyShapeScore + kneeScore).coerceIn(0, 100)
                val finalTotal = when {
                    isBackScratch -> rawTotal.coerceAtMost(56)
                    !kneesGood -> rawTotal.coerceAtMost(74)
                    else -> rawTotal
                }
                val isGoodTrophy = !isBackScratch && kneesGood && finalTotal >= 78

                val status = when {
                    isBackScratch -> "Back-Scratch Detected (Not Trophy)"
                    isGoodTrophy -> "Trophy Pose Locked!"
                    !kneesGood && tossScore >= 28 && hittingElbowAtShoulder && hittingForearmUp -> "Bend Knees to Load Trophy"
                    else -> "Load Trophy Pose"
                }

                val tip = when {
                    isBackScratch -> "Keep your racket hand UP above your hitting elbow in the Trophy L-shape — don't drop behind your back."
                    tossScore < 28 -> "Reach your tossing hand high above shoulder height."
                    !hittingElbowAtShoulder -> "Lift your hitting elbow up near shoulder height (~90°)."
                    !hittingForearmUp -> "Keep your hitting hand raised above your elbow in the Trophy L-shape."
                    !kneesGood -> "Bend both knees softly to load upward power."
                    else -> "Trophy L-shape locked! Hold steady."
                }

                val voiceTip = when {
                    isBackScratch -> "Keep your racket hand up, don't drop behind your back"
                    tossScore < 28 -> "Reach your tossing arm higher"
                    !hittingElbowAtShoulder -> "Lift your hitting elbow to shoulder height"
                    !hittingForearmUp -> "Raise your racket hand above your elbow"
                    !kneesGood -> "Bend your knees softly"
                    else -> "Hold steady"
                }

                val delta = LiveDrillTargetShadowBuilder.buildServeTrophyOverlay(
                    landmarks = landmarks,
                    shoulderCenter = shoulderCenter,
                    torsoHeight = torsoHeight,
                    leftArmHigh = leftArmHigh,
                    tossScore = tossScore,
                    hittingElbowAtShoulder = hittingElbowAtShoulder,
                    hittingForearmUp = hittingForearmUp,
                    isBackScratch = isBackScratch,
                    kneesMeasured = kneesMeasured,
                    kneesGood = kneesGood
                )

                LivePoseFeedback(
                    isBodyVisible = true,
                    formScore = finalTotal,
                    isGoodForm = isGoodTrophy,
                    statusTitle = status,
                    coachingCue = tip,
                    voiceCue = voiceTip,
                    joints = visibleJoints,
                    bones = delta.bones,
                    ghostBones = delta.ghostBones,
                    ghostJoints = delta.ghostJoints,
                    correctionArrows = delta.correctionArrows,
                    motionSample = motionSample
                )
            }

            IdealFormTopic.SERVE_FOLLOW_THROUGH -> {
                val hitShoulder = if (isRightHanded) rShoulder else lShoulder
                val hitElbow = if (isRightHanded) rElbow else lElbow
                val hitWrist = if (isRightHanded) rWrist else lWrist
                val oppositeShoulder = if (isRightHanded) lShoulder else rShoulder
                val hasHittingArm = hitElbow != null && hitWrist != null
                val servingSideLabel = if (isRightHanded) "right" else "left"
                val oppositeSideLabel = if (isRightHanded) "left" else "right"

                if (!hasHittingArm || !hasFullLegs) {
                    val (title, cue, voice) = missingPartsFeedback(
                        hasArms = hasHittingArm,
                        hasFullLegs = hasFullLegs,
                        subject = "$servingSideLabel serving arm and legs"
                    )
                    return LivePoseFeedback(
                        isBodyVisible = false,
                        formScore = 0,
                        isGoodForm = false,
                        statusTitle = title,
                        coachingCue = cue,
                        voiceCue = voice,
                        joints = visibleJoints,
                        bones = skeletonBones,
                        motionSample = motionSample
                    )
                }

                // Serve release finish: hitting wrist sweeps smoothly down below chest/mid-torso toward the opposite hip
                val wristDroppedToFinishBand = hitWrist!!.y >= shoulderCenter.y + torsoHeight * 0.35f
                val crossedTowardOppositeSide = if (oppositeShoulder.x < hitShoulder.x) {
                    hitWrist.x <= shoulderCenter.x + torsoHeight * 0.16f
                } else {
                    hitWrist.x >= shoulderCenter.x - torsoHeight * 0.16f
                }
                val releaseGood = wristDroppedToFinishBand && crossedTowardOppositeSide

                val releaseScore = when {
                    releaseGood -> 55
                    wristDroppedToFinishBand -> 32
                    crossedTowardOppositeSide -> 26
                    else -> 12
                }

                val spineOffset = abs(shoulderCenter.x - hipCenter.x) / torsoHeight
                val balanceGood = spineOffset <= 0.28f
                val balanceScore = when {
                    spineOffset <= 0.18f -> 25
                    balanceGood -> 19
                    else -> 8
                }
                val landingScore = when {
                    avgKneeAngle != null && avgKneeAngle in 115.0..172.0 -> 20
                    avgKneeAngle != null -> 14
                    else -> 10
                }

                val rawTotal = (releaseScore + balanceScore + landingScore).coerceIn(0, 100)
                val finalTotal = if (!releaseGood || !balanceGood) rawTotal.coerceAtMost(74) else rawTotal
                val isGoodFinish = releaseGood && balanceGood && finalTotal >= 78

                val tip = when {
                    !wristDroppedToFinishBand -> "Complete the full swing — let your $servingSideLabel hand release down beside your $oppositeSideLabel hip."
                    !crossedTowardOppositeSide -> "Sweep your racket smoothly across your body toward your $oppositeSideLabel side."
                    !balanceGood -> "Land smoothly with your chest balanced over your front hip."
                    else -> "Smooth cross-body serve release and balanced landing!"
                }
                val voiceTip = when {
                    !wristDroppedToFinishBand -> "Finish down beside your $oppositeSideLabel hip"
                    !crossedTowardOppositeSide -> "Release across to your $oppositeSideLabel side"
                    !balanceGood -> "Keep your chest balanced on landing"
                    else -> "Clean follow-through"
                }

                val delta = LiveDrillTargetShadowBuilder.buildServeFollowThroughOverlay(
                    landmarks = landmarks,
                    shoulderCenter = shoulderCenter,
                    hipCenter = hipCenter,
                    torsoHeight = torsoHeight,
                    useRight = isRightHanded,
                    releaseGood = releaseGood,
                    balanceGood = balanceGood
                )

                LivePoseFeedback(
                    isBodyVisible = true,
                    formScore = finalTotal,
                    isGoodForm = isGoodFinish,
                    statusTitle = if (isGoodFinish) "Clean Serve Release!" else "Finish Across Opposite Hip",
                    coachingCue = tip,
                    voiceCue = voiceTip,
                    joints = visibleJoints,
                    bones = delta.bones,
                    ghostBones = delta.ghostBones,
                    ghostJoints = delta.ghostJoints,
                    correctionArrows = delta.correctionArrows,
                    motionSample = motionSample
                )
            }

            IdealFormTopic.UNIT_TURN -> {
                val hasArms = (lElbow != null || rElbow != null) && (lWrist != null || rWrist != null)
                if (!hasArms || !hasFullLegs) {
                    val (title, cue, voice) = missingPartsFeedback(hasArms, hasFullLegs, "shoulders, arms, and knees")
                    return LivePoseFeedback(
                        isBodyVisible = false,
                        formScore = 0,
                        isGoodForm = false,
                        statusTitle = title,
                        coachingCue = cue,
                        voiceCue = voice,
                        joints = visibleJoints,
                        bones = skeletonBones
                    )
                }
                // Sideways shoulder compression relative to torso height + 3D turn direction
                val turnRatio = shoulderWidth / torsoHeight
                val compressedEnough = turnRatio <= 0.62f
                val coilScore = when {
                    !coilDirectionOk && compressedEnough -> 14
                    turnRatio <= 0.45f -> 50
                    turnRatio <= 0.62f -> 38
                    turnRatio <= 0.78f -> 24
                    else -> 12
                }
                val armsAcrossScore = when {
                    lWrist != null && rWrist != null &&
                        (lWrist.y < hipCenter.y && rWrist.y < hipCenter.y) -> 25
                    else -> 14
                }
                val kneeScore = when {
                    avgKneeAngle!! in 118.0..162.0 -> 25
                    avgKneeAngle < 168.0 -> 19
                    else -> 8
                }
                val wrongWayTurn = compressedEnough && !coilDirectionOk
                val coilGood = coilScore >= 35 && coilDirectionOk
                val kneesGood = kneeScore >= 18
                val totalRaw = (coilScore + armsAcrossScore + kneeScore).coerceIn(0, 100)
                val finalTotal = if (!coilGood || !kneesGood) totalRaw.coerceAtMost(74) else totalRaw
                val tip = when {
                    wrongWayTurn -> "Wrong turn side — rotate your $coilSideLabel shoulder back, not your ${if (expectedBackIsRight) "left" else "right"}."
                    !coilGood -> "Rotate your $coilSideLabel shoulder back ~90° so your chest faces sideways."
                    !kneesGood -> "Add an athletic knee bend to hold your turn."
                    else -> "Clean $coilSideLabel-side shoulder coil! Ready to drop & swing."
                }
                val voiceTip = when {
                    wrongWayTurn -> "Turn your $coilSideLabel shoulder back"
                    !coilGood -> "Turn your $coilSideLabel shoulder back"
                    !kneesGood -> "Bend your knees"
                    else -> "Hold steady"
                }
                val delta = LiveDrillTargetShadowBuilder.buildUnitTurnOverlay(
                    landmarks = landmarks,
                    shoulderCenter = shoulderCenter,
                    hipCenter = hipCenter,
                    torsoHeight = torsoHeight,
                    coilBackRight = expectedBackIsRight,
                    coilGood = coilGood,
                    armsGood = armsAcrossScore >= 20,
                    kneesGood = kneesGood
                )
                LivePoseFeedback(
                    isBodyVisible = true,
                    formScore = finalTotal,
                    isGoodForm = coilGood && kneesGood && finalTotal >= 78,
                    statusTitle = when {
                        coilGood && kneesGood && finalTotal >= 78 -> "Strong Torso Coil!"
                        wrongWayTurn -> "Wrong Side Turn"
                        else -> "Turn ${coilSideLabel.replaceFirstChar { it.uppercase() }} Shoulder Back"
                    },
                    coachingCue = tip,
                    voiceCue = voiceTip,
                    joints = visibleJoints,
                    bones = delta.bones,
                    ghostBones = delta.ghostBones,
                    ghostJoints = delta.ghostJoints,
                    correctionArrows = delta.correctionArrows,
                    motionSample = motionSample
                )
            }

            IdealFormTopic.SWING_LAG -> {
                val hitShoulder = if (hittingArmIsRight) rShoulder else lShoulder
                val hitElbow = if (hittingArmIsRight) rElbow else lElbow
                val hitWrist = if (hittingArmIsRight) rWrist else lWrist
                val hitElbowAngle = if (hittingArmIsRight) rightElbowAngle else leftElbowAngle
                val hasHittingArm = hitElbow != null && hitWrist != null && hitElbowAngle != null

                if (!hasHittingArm || !hasFullLegs) {
                    val (title, cue, voice) = missingPartsFeedback(
                        hasArms = hasHittingArm,
                        hasFullLegs = hasFullLegs,
                        subject = "$hittingSideLabel hitting arm and legs"
                    )
                    return LivePoseFeedback(
                        isBodyVisible = false,
                        formScore = 0,
                        isGoodForm = false,
                        statusTitle = title,
                        coachingCue = cue,
                        voiceCue = voice,
                        joints = visibleJoints,
                        bones = skeletonBones
                    )
                }

                val hittingEval = evaluateLagArm(
                    useRight = hittingArmIsRight,
                    shoulder = hitShoulder,
                    elbow = hitElbow!!,
                    wrist = hitWrist!!,
                    elbowAngle = hitElbowAngle!!,
                    shoulderCenter = shoulderCenter,
                    hipCenter = hipCenter,
                    torsoHeight = torsoHeight
                )

                val turnRatio = shoulderWidth / torsoHeight
                val compressedEnough = turnRatio <= 0.60f
                val wrongWayTurn = compressedEnough && !coilDirectionOk
                val turnGood = compressedEnough && coilDirectionOk
                val turnScore = when {
                    !turnGood -> 6
                    turnRatio <= 0.48f -> 22
                    else -> 18
                }
                val slotScore = when {
                    hittingEval.slotGood -> 32
                    hittingEval.inSlotHeight && (hittingEval.outFromTorso || hittingEval.forearmNotHanging) -> 18
                    else -> 8
                }
                val lagScore = if (hittingEval.elbowLagOk) 24 else 8
                val baseScore = when {
                    avgKneeAngle == null -> 6
                    avgKneeAngle in 115.0..162.0 -> 22
                    avgKneeAngle < 168.0 -> 17
                    else -> 6
                }

                val slotGood = hittingEval.slotGood
                val lagGood = hittingEval.elbowLagOk
                val kneesGood = avgKneeAngle != null && avgKneeAngle < 168.0
                val allGood = turnGood && slotGood && lagGood && kneesGood

                val totalRaw = (turnScore + slotScore + lagScore + baseScore).coerceIn(0, 100)
                val finalTotal = if (!allGood) totalRaw.coerceAtMost(74) else totalRaw
                val isGoodLag = allGood && finalTotal >= 78

                val status = when {
                    isGoodLag -> "Clean Lag Position!"
                    wrongWayTurn -> "Wrong Side Turn"
                    !turnGood -> "Turn ${coilSideLabel.replaceFirstChar { it.uppercase() }} Shoulder Back"
                    !kneesGood && slotGood && lagGood -> "Bend Knees to Load"
                    else -> "Drop ${hittingSideLabel.replaceFirstChar { it.uppercase() }} Arm Into Slot"
                }
                val tip = when {
                    wrongWayTurn -> "Turn your $coilSideLabel shoulder back and drop your $hittingSideLabel hand — not the opposite side."
                    !turnGood -> "Coil your $coilSideLabel shoulder back before dropping your $hittingSideLabel arm into the lag slot."
                    !slotGood -> "Extend your $hittingSideLabel hand outward behind your hip between chest and waist height."
                    !lagGood -> "Keep a relaxed ~110° bend in your $hittingSideLabel elbow as you drop into the slot."
                    !kneesGood -> "Sink into an athletic knee bend to drive low-to-high."
                    else -> "Clean $hittingSideLabel-side racket lag! Whip smoothly low to high."
                }
                val voiceTip = when {
                    wrongWayTurn || !turnGood -> "Turn your $coilSideLabel shoulder back"
                    !slotGood -> "Drop your $hittingSideLabel hand out into the lag slot"
                    !lagGood -> "Keep your $hittingSideLabel elbow bent in the lag slot"
                    !kneesGood -> "Bend your knees"
                    else -> "Hold steady"
                }
                val delta = LiveDrillTargetShadowBuilder.buildSwingLagOverlay(
                    landmarks = landmarks,
                    shoulderCenter = shoulderCenter,
                    hipCenter = hipCenter,
                    torsoHeight = torsoHeight,
                    useRight = hittingArmIsRight,
                    turnGood = turnGood,
                    slotGood = slotGood,
                    lagGood = lagGood,
                    kneesGood = kneesGood
                )
                LivePoseFeedback(
                    isBodyVisible = true,
                    formScore = finalTotal,
                    isGoodForm = isGoodLag,
                    statusTitle = status,
                    coachingCue = tip,
                    voiceCue = voiceTip,
                    joints = visibleJoints,
                    bones = delta.bones,
                    ghostBones = delta.ghostBones,
                    ghostJoints = delta.ghostJoints,
                    correctionArrows = delta.correctionArrows,
                    motionSample = motionSample
                )
            }

            IdealFormTopic.CONTACT_POINT -> {
                val hitElbow = if (hittingArmIsRight) rElbow else lElbow
                val hitWrist = if (hittingArmIsRight) rWrist else lWrist
                val hitElbowAngle = if (hittingArmIsRight) rightElbowAngle else leftElbowAngle
                val hasHittingArm = hitElbow != null && hitWrist != null && hitElbowAngle != null
                if (!hasHittingArm || !hasFullLegs) {
                    val (title, cue, voice) = missingPartsFeedback(
                        hasArms = hasHittingArm,
                        hasFullLegs = hasFullLegs,
                        subject = "$hittingSideLabel extended arm and legs"
                    )
                    return LivePoseFeedback(
                        isBodyVisible = false,
                        formScore = 0,
                        isGoodForm = false,
                        statusTitle = title,
                        coachingCue = cue,
                        voiceCue = voice,
                        joints = visibleJoints,
                        bones = skeletonBones
                    )
                }
                val reachRatio = abs(hitWrist!!.x - shoulderCenter.x) / torsoHeight
                val inContactBand = hitWrist.y in (shoulderCenter.y - torsoHeight * 0.25f)..(hipCenter.y + torsoHeight * 0.14f)
                val extScore = when {
                    hitElbowAngle!! >= 145.0 -> 45
                    hitElbowAngle >= 125.0 -> 30
                    else -> 14
                }
                val reachScore = when {
                    reachRatio >= 0.65f && inContactBand -> 35
                    reachRatio >= 0.42f && inContactBand -> 24
                    else -> 12
                }
                val spineTilt = abs(shoulderCenter.x - hipCenter.x) / torsoHeight
                val balanceScore = if (spineTilt <= 0.25f) 20 else 10
                val extGood = extScore >= 35
                val reachGood = reachScore >= 30
                val balanceGood = balanceScore >= 16
                val totalRaw = (extScore + reachScore + balanceScore).coerceIn(0, 100)
                val finalTotal = if (!extGood || !reachGood) totalRaw.coerceAtMost(74) else totalRaw
                val tip = when {
                    !extGood -> "Extend your $hittingSideLabel arm through the contact zone."
                    !reachGood -> "Reach cleanly out in front with your $hittingSideLabel hand."
                    !balanceGood -> "Keep your torso upright over your hips."
                    else -> "Crisp $hittingSideLabel-arm contact extension! Hold your head still."
                }
                val voiceTip = when {
                    !extGood -> "Extend your $hittingSideLabel arm forward"
                    !reachGood -> "Reach out in front of your shoulder"
                    !balanceGood -> "Keep your torso upright"
                    else -> "Hold steady"
                }
                val delta = LiveDrillTargetShadowBuilder.buildContactPointOverlay(
                    landmarks = landmarks,
                    shoulderCenter = shoulderCenter,
                    hipCenter = hipCenter,
                    torsoHeight = torsoHeight,
                    useRight = hittingArmIsRight,
                    extGood = extGood,
                    reachGood = reachGood,
                    balanceGood = balanceGood
                )
                LivePoseFeedback(
                    isBodyVisible = true,
                    formScore = finalTotal,
                    isGoodForm = extGood && reachGood && finalTotal >= 78,
                    statusTitle = if (extGood && reachGood && finalTotal >= 78) "Clean Extension!" else "Extend Out In Front",
                    coachingCue = tip,
                    voiceCue = voiceTip,
                    joints = visibleJoints,
                    bones = delta.bones,
                    ghostBones = delta.ghostBones,
                    ghostJoints = delta.ghostJoints,
                    correctionArrows = delta.correctionArrows,
                    motionSample = motionSample
                )
            }

            IdealFormTopic.STANCE_BALANCE -> {
                if (!hasFullLegs) {
                    return LivePoseFeedback(
                        isBodyVisible = false,
                        formScore = 0,
                        isGoodForm = false,
                        statusTitle = "Legs Out of Frame",
                        coachingCue = "Step back slightly so both knees and feet are visible in frame.",
                        voiceCue = "Legs out of frame, step back",
                        joints = visibleJoints,
                        bones = skeletonBones
                    )
                }
                val stanceWidth = when {
                    lAnkle != null && rAnkle != null -> abs(lAnkle.x - rAnkle.x)
                    lKnee != null && rKnee != null -> abs(lKnee.x - rKnee.x) * 1.15f
                    else -> null
                }
                val wideBaseScore = when {
                    stanceWidth == null -> 12
                    stanceWidth >= shoulderWidth.coerceAtLeast(torsoHeight * 0.45f) * 1.10f -> 40
                    stanceWidth >= shoulderWidth * 0.85f -> 26
                    else -> 12
                }
                val kneeBendScore = when {
                    avgKneeAngle == null -> 12
                    avgKneeAngle in 112.0..158.0 -> 35
                    avgKneeAngle < 168.0 -> 24
                    else -> 10
                }
                val spineOffset = abs(shoulderCenter.x - hipCenter.x) / torsoHeight
                val postureScore = when {
                    spineOffset <= 0.16f -> 25
                    spineOffset <= 0.28f -> 17
                    else -> 8
                }
                val baseGood = wideBaseScore >= 26
                val kneesGood = kneeBendScore >= 24
                val postureGood = postureScore >= 17
                val allGood = baseGood && kneesGood && postureGood
                val totalRaw = (wideBaseScore + kneeBendScore + postureScore).coerceIn(0, 100)
                val finalTotal = if (!allGood) totalRaw.coerceAtMost(74) else totalRaw
                val tip = when {
                    !baseGood -> "Widen your stance slightly wider than your shoulders."
                    !kneesGood -> "Sink lower into an athletic knee bend."
                    !postureGood -> "Keep your chest stacked cleanly over your hips."
                    else -> "Locked-in athletic base! Balanced and ready to explode."
                }
                val voiceTip = when {
                    !baseGood -> "Widen your stance"
                    !kneesGood -> "Bend your knees lower"
                    !postureGood -> "Keep your chest upright"
                    else -> "Hold steady"
                }
                val delta = LiveDrillTargetShadowBuilder.buildStanceBalanceOverlay(
                    landmarks = landmarks,
                    shoulderCenter = shoulderCenter,
                    hipCenter = hipCenter,
                    shoulderWidth = shoulderWidth,
                    torsoHeight = torsoHeight,
                    baseGood = baseGood,
                    kneesGood = kneesGood,
                    postureGood = postureGood
                )
                LivePoseFeedback(
                    isBodyVisible = true,
                    formScore = finalTotal,
                    isGoodForm = allGood && finalTotal >= 78,
                    statusTitle = if (allGood && finalTotal >= 78) "Balanced Base!" else "Adjust Athletic Stance",
                    coachingCue = tip,
                    voiceCue = voiceTip,
                    joints = visibleJoints,
                    bones = delta.bones,
                    ghostBones = delta.ghostBones,
                    ghostJoints = delta.ghostJoints,
                    correctionArrows = delta.correctionArrows
                )
            }
        }
    }

    /**
     * Evaluates Step 2 of dynamic serve drills (e.g., Step-In Leg Drive Serve):
     * driving knees upward out of the Trophy load while accelerating the dominant hitting arm
     * high overhead toward contact.
     */
    fun evaluateServeDriveLaunch(
        landmarks: Map<LandmarkId, NormalizedLandmark>,
        isRightHanded: Boolean = true
    ): LivePoseFeedback {
        val lShoulder = landmarks[LandmarkId.LEFT_SHOULDER]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rShoulder = landmarks[LandmarkId.RIGHT_SHOULDER]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val lHip = landmarks[LandmarkId.LEFT_HIP]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rHip = landmarks[LandmarkId.RIGHT_HIP]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }

        val skeletonBones = buildSkeletonBones(landmarks)
        val visibleJoints = landmarks.values.filter { it.likelihood >= MIN_LIKELIHOOD }

        if (lShoulder == null || rShoulder == null || lHip == null || rHip == null) {
            return LivePoseFeedback(
                isBodyVisible = false,
                formScore = 0,
                isGoodForm = false,
                statusTitle = "Step Into Frame",
                coachingCue = "Stand 6–10 ft back so your whole body fits in view.",
                voiceCue = "Step back into frame",
                joints = visibleJoints,
                bones = skeletonBones
            )
        }

        val shoulderCenter = midpoint(lShoulder, rShoulder)
        val hipCenter = midpoint(lHip, rHip)
        val torsoHeight = hypot(
            shoulderCenter.x - hipCenter.x,
            shoulderCenter.y - hipCenter.y
        ).coerceAtLeast(0.06f)

        val lKnee = landmarks[LandmarkId.LEFT_KNEE]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rKnee = landmarks[LandmarkId.RIGHT_KNEE]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val lAnkle = landmarks[LandmarkId.LEFT_ANKLE]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rAnkle = landmarks[LandmarkId.RIGHT_ANKLE]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val avgKneeAngle = listOfNotNull(
            angleIfPresent(lHip, lKnee, lAnkle),
            angleIfPresent(rHip, rKnee, rAnkle)
        ).averageOrNull()
        val hasFullLegs = lKnee != null && rKnee != null && avgKneeAngle != null

        val lElbow = landmarks[LandmarkId.LEFT_ELBOW]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rElbow = landmarks[LandmarkId.RIGHT_ELBOW]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val lWrist = landmarks[LandmarkId.LEFT_WRIST]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }
        val rWrist = landmarks[LandmarkId.RIGHT_WRIST]?.takeIf { it.likelihood >= MIN_LIKELIHOOD }

        val hitElbow = if (isRightHanded) rElbow else lElbow
        val hitWrist = if (isRightHanded) rWrist else lWrist
        val hitShoulder = if (isRightHanded) rShoulder else lShoulder
        val hitElbowAngle = angleIfPresent(hitShoulder, hitElbow, hitWrist)
        val hasHittingArm = hitElbow != null && hitWrist != null && hitElbowAngle != null
        val hittingSideLabel = if (isRightHanded) "right" else "left"

        val leftWristRel = lWrist?.let {
            RelativeJoint((it.x - shoulderCenter.x) / torsoHeight, (it.y - shoulderCenter.y) / torsoHeight)
        }
        val rightWristRel = rWrist?.let {
            RelativeJoint((it.x - shoulderCenter.x) / torsoHeight, (it.y - shoulderCenter.y) / torsoHeight)
        }
        val motionSample = PoseMotionSample(
            leftWristRel = leftWristRel,
            rightWristRel = rightWristRel,
            hittingWristRel = if (isRightHanded) rightWristRel else leftWristRel,
            avgKneeAngle = avgKneeAngle,
            shoulderCenterY = shoulderCenter.y,
            torsoHeight = torsoHeight
        )

        if (!hasHittingArm || !hasFullLegs) {
            val (title, cue, voice) = missingPartsFeedback(
                hasArms = hasHittingArm,
                hasFullLegs = hasFullLegs,
                subject = "$hittingSideLabel serving arm and legs"
            )
            return LivePoseFeedback(
                isBodyVisible = false,
                formScore = 0,
                isGoodForm = false,
                statusTitle = title,
                coachingCue = cue,
                voiceCue = voice,
                joints = visibleJoints,
                bones = skeletonBones,
                motionSample = motionSample
            )
        }

        val wristHighAboveShoulder = hitWrist!!.y <= shoulderCenter.y - torsoHeight * 0.45f
        val elbowLiftedAndExtending = hitElbow!!.y <= hitShoulder.y + torsoHeight * 0.08f && hitElbowAngle!! >= 125.0
        val overheadArmGood = wristHighAboveShoulder && elbowLiftedAndExtending
        val legsExtendedGood = avgKneeAngle!! >= 158.0

        val legDriveScore = when {
            avgKneeAngle >= 165.0 -> 45
            avgKneeAngle >= 158.0 -> 36
            else -> 14
        }
        val armLaunchScore = when {
            overheadArmGood -> 55
            wristHighAboveShoulder || elbowLiftedAndExtending -> 32
            else -> 12
        }

        val totalRaw = (legDriveScore + armLaunchScore).coerceIn(0, 100)
        val finalTotal = if (!legsExtendedGood || !overheadArmGood) totalRaw.coerceAtMost(74) else totalRaw
        val isGoodLaunch = legsExtendedGood && overheadArmGood && finalTotal >= 78

        val status = when {
            isGoodLaunch -> "Serve Drive Launched!"
            !legsExtendedGood && overheadArmGood -> "Extend Legs Upward"
            else -> "Drive Up & Swing Overhead"
        }
        val tip = when {
            !legsExtendedGood -> "Push forcefully through the ground so your knees extend as you swing up."
            !overheadArmGood -> "Drive your $hittingSideLabel hand high overhead with strong upward arm extension."
            else -> "Explosive leg drive into high overhead contact!"
        }
        val voiceTip = when {
            !legsExtendedGood -> "Drive up through your legs"
            !overheadArmGood -> "Reach high overhead with your $hittingSideLabel hand"
            else -> "Great serve drive"
        }

        val delta = LiveDrillTargetShadowBuilder.buildServeDriveLaunchOverlay(
            landmarks = landmarks,
            shoulderCenter = shoulderCenter,
            torsoHeight = torsoHeight,
            useRight = isRightHanded,
            legsExtendedGood = legsExtendedGood,
            overheadArmGood = overheadArmGood
        )

        return LivePoseFeedback(
            isBodyVisible = true,
            formScore = finalTotal,
            isGoodForm = isGoodLaunch,
            statusTitle = status,
            coachingCue = tip,
            voiceCue = voiceTip,
            joints = visibleJoints,
            bones = delta.bones,
            ghostBones = delta.ghostBones,
            ghostJoints = delta.ghostJoints,
            correctionArrows = delta.correctionArrows,
            motionSample = motionSample
        )
    }

    private fun missingPartsFeedback(
        hasArms: Boolean,
        hasFullLegs: Boolean,
        subject: String
    ): Triple<String, String, String> = when {
        !hasArms && !hasFullLegs -> Triple(
            "Full Body Out of Frame",
            "Step back so your $subject fit clearly inside the frame.",
            "Step back so your whole body fits in frame"
        )
        !hasArms -> Triple(
            "Arms Out of Frame",
            "Step back slightly so your arms and hands stay visible in frame.",
            "Arms out of frame, step back"
        )
        else -> Triple(
            "Legs Out of Frame",
            "Step back or tilt camera down slightly so your knees and feet are visible in frame.",
            "Legs out of frame, step back"
        )
    }

    private fun buildSkeletonBones(
        landmarks: Map<LandmarkId, NormalizedLandmark>
    ): List<SkeletonBone> = LiveDrillTargetShadowBuilder.buildBaseBones(
        landmarks = landmarks,
        shoulderStatus = BoneStatus.NEUTRAL,
        torsoStatus = BoneStatus.NEUTRAL,
        leftArmStatus = BoneStatus.NEUTRAL,
        rightArmStatus = BoneStatus.NEUTRAL,
        legStatus = BoneStatus.NEUTRAL,
        minLikelihood = MIN_LIKELIHOOD
    )

    private fun angleIfPresent(
        a: NormalizedLandmark?,
        b: NormalizedLandmark?,
        c: NormalizedLandmark?
    ): Double? {
        if (a == null || b == null || c == null) return null
        val bax = (a.x - b.x).toDouble()
        val bay = (a.y - b.y).toDouble()
        val bcx = (c.x - b.x).toDouble()
        val bcy = (c.y - b.y).toDouble()
        val mag1 = hypot(bax, bay)
        val mag2 = hypot(bcx, bcy)
        if (mag1 < 1e-4 || mag2 < 1e-4) return null
        val cosVal = ((bax * bcx + bay * bcy) / (mag1 * mag2)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cosVal))
    }

    private fun midpoint(a: NormalizedLandmark, b: NormalizedLandmark): NormalizedLandmark {
        return NormalizedLandmark(
            x = (a.x + b.x) * 0.5f,
            y = (a.y + b.y) * 0.5f,
            likelihood = minOf(a.likelihood, b.likelihood)
        )
    }

    private data class LagArmEvaluation(
        val useRight: Boolean,
        val outwardRatio: Float,
        val inSlotHeight: Boolean,
        val outFromTorso: Boolean,
        val forearmNotHanging: Boolean,
        val elbowLagOk: Boolean
    ) {
        val slotGood: Boolean get() = inSlotHeight && outFromTorso && forearmNotHanging
        val rank: Int
            get() = (if (slotGood) 4 else 0) +
                (if (elbowLagOk) 2 else 0) +
                (if (inSlotHeight) 1 else 0)
    }

    private data class ContactArmEvaluation(
        val useRight: Boolean,
        val elbowAngle: Double,
        val reachRatio: Float,
        val inContactBand: Boolean
    ) {
        val rank: Int
            get() = (if (elbowAngle >= 145.0) 2 else 0) +
                (if (reachRatio >= 0.65f && inContactBand) 2 else if (inContactBand) 1 else 0)
    }

    private fun evaluateLagArm(
        useRight: Boolean,
        shoulder: NormalizedLandmark,
        elbow: NormalizedLandmark,
        wrist: NormalizedLandmark,
        elbowAngle: Double,
        shoulderCenter: NormalizedLandmark,
        hipCenter: NormalizedLandmark,
        torsoHeight: Float
    ): LagArmEvaluation {
        val inSlotHeight = wrist.y in (shoulderCenter.y + torsoHeight * 0.25f)..(hipCenter.y + torsoHeight * 0.20f)
        val wristFromShoulderX = abs(wrist.x - shoulder.x) / torsoHeight
        val wristFromCenterX = abs(wrist.x - shoulderCenter.x) / torsoHeight
        val forearmSpanX = abs(wrist.x - elbow.x) / torsoHeight
        val outFromTorso = wristFromShoulderX >= 0.26f && wristFromCenterX >= 0.34f
        val forearmNotHanging = forearmSpanX >= 0.16f || wrist.y <= elbow.y + torsoHeight * 0.08f
        val elbowLagOk = elbowAngle in 70.0..145.0
        return LagArmEvaluation(
            useRight = useRight,
            outwardRatio = wristFromCenterX,
            inSlotHeight = inSlotHeight,
            outFromTorso = outFromTorso,
            forearmNotHanging = forearmNotHanging,
            elbowLagOk = elbowLagOk
        )
    }

    private fun List<Double>.averageOrNull(): Double? =
        if (isEmpty()) null else sum() / size.toDouble()
}
