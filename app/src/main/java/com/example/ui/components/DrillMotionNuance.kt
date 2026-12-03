package com.example.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.data.TrainingDrill
import kotlin.math.PI
import kotlin.math.sin

/**
 * Drill-specific mechanical nuances layered on top of [IdealFormTopic].
 * When a drill teaches a concrete variation (e.g., Target Box Ball Toss vs Kneeling Toss & Catch,
 * Trophy Freeze Hold vs Step-In Leg Drive, Mirror Check vs Continuous Release), the motion clip
 * and preview thumbnail explicitly illustrate that nuance.
 */
enum class DrillMotionNuance(val thumbnailProgress: Float) {
    NONE(0.55f),
    SERVE_TOSS_TARGET_BOX(0.76f),
    SERVE_TOSS_KNEELING_CATCH(0.52f),
    SERVE_TOSS_STANDING_CATCH(0.58f),
    SERVE_TROPHY_HOLD(0.56f),
    SERVE_STEP_IN_LEG_DRIVE(0.70f),
    SERVE_RACKET_DROP_SCRATCH(0.62f),
    SERVE_MIRROR_CHECK(0.54f),
    SERVE_CONTINUOUS_FLOW(0.66f),
    SERVE_SEATED_TOWEL(0.76f),
    WALL_OR_FENCE_SWING_LAG(0.54f),
    SPLIT_STEP_RECOVERY(0.42f),
    HIGH_FINISH_FOLLOW_THROUGH(0.78f)
}

fun resolveDrillMotionNuance(
    topic: IdealFormTopic,
    drill: TrainingDrill
): DrillMotionNuance {
    val primary = "${drill.title} ${drill.focusArea}".lowercase()
    val full = "$primary ${drill.equipment.lowercase()} ${drill.steps.joinToString(" ").lowercase()} ${drill.successCriteria.lowercase()}"
    val isServe = topic == IdealFormTopic.SERVE_TROPHY ||
        topic == IdealFormTopic.SERVE_FOLLOW_THROUGH ||
        full.contains("serve") ||
        full.contains("toss")

    if (isServe) {
        val mentionsToss = primary.contains("toss") ||
            (full.contains("ball toss") && !primary.contains("trophy") && !primary.contains("leg drive"))
        val mentionsKneel = full.contains("kneel") || full.contains("knee on")
        val mentionsTargetBox = full.contains("target box") ||
            full.contains("target zone") ||
            full.contains("racket on the ground") ||
            full.contains("cone") ||
            full.contains("spot") ||
            (mentionsToss && (full.contains("box") || full.contains("target") || full.contains("consistency") || full.contains("placement")))
        val mentionsCatch = primary.contains("catch") || (mentionsToss && full.contains("catch"))

        when {
            mentionsKneel && (mentionsToss || mentionsCatch || primary.contains("serve")) ->
                return DrillMotionNuance.SERVE_TOSS_KNEELING_CATCH

            mentionsTargetBox && mentionsToss ->
                return DrillMotionNuance.SERVE_TOSS_TARGET_BOX

            mentionsCatch && mentionsToss ->
                return DrillMotionNuance.SERVE_TOSS_STANDING_CATCH

            mentionsToss && !primary.contains("trophy") && !primary.contains("leg drive") && !primary.contains("step") ->
                return DrillMotionNuance.SERVE_TOSS_TARGET_BOX
        }

        val mentionsSeated = full.contains("sit upright") ||
            full.contains("sit on a chair") ||
            full.contains("sit on chair") ||
            full.contains("seated") ||
            (full.contains("chair") && (full.contains("sit") || full.contains("towel")))

        if (mentionsSeated) {
            return DrillMotionNuance.SERVE_SEATED_TOWEL
        }

        when (topic) {
            IdealFormTopic.SERVE_TROPHY -> {
                return when {
                    primary.contains("step-in") ||
                        primary.contains("step in") ||
                        primary.contains("leg drive") ||
                        primary.contains("pinpoint") ||
                        primary.contains("jump") ||
                        primary.contains("explode") ||
                        primary.contains("chair") ||
                        full.contains("leg drive") -> DrillMotionNuance.SERVE_STEP_IN_LEG_DRIVE

                    primary.contains("hold") ||
                        primary.contains("freeze") ||
                        primary.contains("pause") ||
                        primary.contains("statue") ||
                        full.contains("hold trophy") ||
                        full.contains("hold the trophy") -> DrillMotionNuance.SERVE_TROPHY_HOLD

                    primary.contains("scratch") ||
                        primary.contains("drop") ||
                        primary.contains("sock") ||
                        primary.contains("towel") ||
                        primary.contains("loop") -> DrillMotionNuance.SERVE_RACKET_DROP_SCRATCH

                    else -> DrillMotionNuance.NONE
                }
            }

            IdealFormTopic.SERVE_FOLLOW_THROUGH -> {
                return when {
                    primary.contains("mirror") || full.contains("mirror") ->
                        DrillMotionNuance.SERVE_MIRROR_CHECK

                    primary.contains("flow") ||
                        primary.contains("continuous") ||
                        primary.contains("fluid") ||
                        primary.contains("release") ||
                        primary.contains("follow") ->
                        DrillMotionNuance.SERVE_CONTINUOUS_FLOW

                    else -> DrillMotionNuance.NONE
                }
            }

            else -> Unit
        }
    }

    return when (topic) {
        IdealFormTopic.SWING_LAG -> {
            if (full.contains("wall") || full.contains("fence") || full.contains("curtain") || primary.contains("slot")) {
                DrillMotionNuance.WALL_OR_FENCE_SWING_LAG
            } else {
                DrillMotionNuance.NONE
            }
        }

        IdealFormTopic.STANCE_BALANCE -> when {
            primary.contains("split") ||
                primary.contains("footwork") ||
                primary.contains("base") ||
                primary.contains("stance") ||
                primary.contains("recovery") -> DrillMotionNuance.SPLIT_STEP_RECOVERY

            primary.contains("follow") ||
                primary.contains("finish") ||
                primary.contains("wrap") ||
                primary.contains("catch") -> DrillMotionNuance.HIGH_FINISH_FOLLOW_THROUGH

            else -> DrillMotionNuance.NONE
        }

        else -> DrillMotionNuance.NONE
    }
}

fun applyNuanceToSpec(base: IdealFormSpec, nuance: DrillMotionNuance): IdealFormSpec {
    return when (nuance) {
        DrillMotionNuance.NONE -> base
        DrillMotionNuance.SERVE_TOSS_TARGET_BOX -> base.copy(
            nuance = nuance,
            title = "Serve Ball Toss & Target Box",
            phaseLabels = listOf("Set", "Lift", "Peak", "Land Box"),
            checkpoints = listOf(
                "Keep your tossing arm straight and lift smoothly from the shoulder—no wrist flick",
                "Release the ball cleanly near forehead height along a vertical line",
                "Let the ball drop straight inside the target box slightly inside the baseline"
            )
        )

        DrillMotionNuance.SERVE_TOSS_KNEELING_CATCH -> base.copy(
            nuance = nuance,
            title = "Kneeling Toss & Catch Control",
            phaseLabels = listOf("Kneel", "Lift", "Peak", "Catch"),
            checkpoints = listOf(
                "Anchor your back knee solidly to isolate upper-body posture and prevent swaying",
                "Lift the ball straight upward with a straight arm and quiet wrist",
                "Catch the ball cleanly back in your tossing hand without lunging forward"
            )
        )

        DrillMotionNuance.SERVE_TOSS_STANDING_CATCH -> base.copy(
            nuance = nuance,
            title = "Vertical Toss & Quiet Catch",
            phaseLabels = listOf("Set", "Lift", "Peak", "Catch"),
            checkpoints = listOf(
                "Lift the ball vertically with a calm, straight tossing arm",
                "Keep your head and torso still while tracking the apex",
                "Catch the ball softly in the same launch pocket without stepping off balance"
            )
        )

        DrillMotionNuance.SERVE_TROPHY_HOLD -> base.copy(
            nuance = nuance,
            title = "Trophy Pose Freeze & 90° Hold",
            phaseLabels = listOf("Toss", "Load", "Hold 90°", "Check"),
            checkpoints = listOf(
                "Freeze in the Trophy L-shape with hitting elbow at shoulder height (~90°)",
                "Keep racket tip pointing cleanly upward—do not drop early into back-scratch",
                "Hold soft knee bend and vertical tossing-arm reach steadily without drifting"
            )
        )

        DrillMotionNuance.SERVE_STEP_IN_LEG_DRIVE -> base.copy(
            nuance = nuance,
            title = "Step-In Leg Drive & Upward Launch",
            phaseLabels = listOf("Step-In", "Deep Load", "Explode", "Reach"),
            checkpoints = listOf(
                "Slide your back foot smoothly forward into a balanced step-in load",
                "Sink deeply into both knees like sitting in a chair while coiling into Trophy",
                "Explode vertically through both legs into full overhead reach"
            )
        )

        DrillMotionNuance.SERVE_RACKET_DROP_SCRATCH -> base.copy(
            nuance = nuance,
            title = "Serve Racket Drop & Elastic Loop",
            phaseLabels = listOf("Trophy", "Edge Up", "Deep Drop", "Whip"),
            checkpoints = listOf(
                "Keep grip relaxed so the racket tip falls vertically deep behind your spine",
                "Lead upward with your elbow before whipping the strings to overhead contact",
                "Maintain smooth elastic rhythm without muscling or pausing at the bottom"
            )
        )

        DrillMotionNuance.SERVE_MIRROR_CHECK -> base.copy(
            nuance = nuance,
            title = "Mirror-Check Serve Form & Recovery",
            phaseLabels = listOf("Trophy", "Pronate", "Release", "Recover"),
            checkpoints = listOf(
                "Check your knee bend, coiled Trophy pose, and shoulder/hip alignment in the mirror",
                "Verify relaxed pronation and complete cross-body deceleration across your opposite hip",
                "Finish balanced on your front foot ready for an immediate split-step recovery"
            )
        )

        DrillMotionNuance.SERVE_CONTINUOUS_FLOW -> base.copy(
            nuance = nuance,
            title = "Continuous Serve Release & Flow",
            phaseLabels = listOf("Trophy", "Drop & Hit", "Sweep", "Flow"),
            checkpoints = listOf(
                "Bend both knees into a coiled Trophy pose before dropping the racket down your spine",
                "Drive upward through your legs into overhead pronation while twisting your torso open",
                "Sweep smoothly across your opposite hip as your back leg kicks back and recovers"
            )
        )

        DrillMotionNuance.SERVE_SEATED_TOWEL -> base.copy(
            nuance = nuance,
            title = "Seated Towel Serve & Cross-Hip Finish",
            phaseLabels = listOf("Sit & Coil", "Over Ear", "Snap", "Cross Hip"),
            checkpoints = listOf(
                "Sit tall on a stable chair with both feet planted to isolate torso rotation and arm whip",
                "Extend your serving hand high over your ear before snapping the towel forward",
                "Twist your chest through and finish relaxed across your opposite hip"
            )
        )

        DrillMotionNuance.WALL_OR_FENCE_SWING_LAG -> base.copy(
            nuance = nuance,
            title = "Wall / Fence Racket Lag Slot",
            phaseLabels = listOf("Turn", "Wall Drop", "Lag Slot", "Whip Up"),
            checkpoints = listOf(
                "Stay compact inside the wall clearance line as you coil sideways",
                "Drop the racket softly into the slot without letting the tip scrape behind you",
                "Whip upward from below ball height with relaxed wrist lag"
            )
        )

        DrillMotionNuance.SPLIT_STEP_RECOVERY -> base.copy(
            nuance = nuance,
            title = "Split-Step Landing & Wide Base",
            phaseLabels = listOf("Hop", "Wide Land", "Sink", "Push Off"),
            checkpoints = listOf(
                "Time a light athletic hop and land softly on the balls of both feet",
                "Land wider than shoulder-width with knees bent and chest upright over hips",
                "Stay coiled on your toes ready to push off explosively in either direction"
            )
        )

        DrillMotionNuance.HIGH_FINISH_FOLLOW_THROUGH -> base.copy(
            nuance = nuance,
            title = "Balanced High Finish & Catch",
            phaseLabels = listOf("Load", "Drive", "Wrap High", "Catch"),
            checkpoints = listOf(
                "Sweep smoothly low-to-high through contact while staying balanced over your base",
                "Wrap the racket relaxed high over your opposite shoulder",
                "Catch the racket throat lightly with your non-hitting hand to confirm balance"
            )
        )
    }
}

internal fun DrawScope.drawNuanceAthleticKinematics(
    nuance: DrillMotionNuance,
    fallbackTopic: IdealFormTopic,
    t: Float,
    accentLime: Color
) {
    val w = size.width
    val h = size.height
    val cx = w * 0.44f
    val floorY = h * 0.78f

    val bodyLight = Color(0xFFF0F7F1)
    val backLimbMuted = Color(0xFFB7CDC0)
    val torsoFill = Color(0xFF1D4F38)
    val ballYellow = Color(0xFFE6FF2B)
    val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f)

    val shinLen = h * 0.138f
    val thighLen = h * 0.138f
    val torsoLen = h * 0.195f
    val headR = h * 0.036f
    val upperArmLen = h * 0.112f
    val forearmLen = h * 0.104f
    val racketLen = h * 0.165f
    val limbWidth = 6.5.dp.toPx()
    val backLimbWidth = 5.5.dp.toPx()

    when (nuance) {
        DrillMotionNuance.SERVE_TOSS_TARGET_BOX -> {
            // Standing vertical ball toss dropping cleanly inside a glowing court Target Box
            val lift = when {
                t < 0.36f -> smoothstep(t / 0.36f)
                t < 0.72f -> 1f
                else -> 1f - 0.15f * smoothstep((t - 0.72f) / 0.28f)
            }
            val kneeSoft = 0.22f
            val hip = Offset(cx, floorY - (shinLen + thighLen) * lerp(0.95f, 0.82f, kneeSoft))
            val shoulder = polar(hip, torsoLen, 2f)
            val head = polar(shoulder, headR * 1.45f, 4f)

            // Right-handed side profile facing RIGHT (+X):
            // Far/left side = front lead left leg (+X) + highlighted left tossing arm (+X);
            // Near/right side = back trailing right leg (-X) + quiet right racket arm (-X).
            val leftHip = Offset(hip.x + w * 0.008f, hip.y)
            val rightHip = Offset(hip.x - w * 0.006f, hip.y)
            val frontLeftFoot = Offset(cx + w * 0.065f, floorY)
            val backRightFoot = Offset(cx - w * 0.055f, floorY)
            val frontLeftKnee = Offset((frontLeftFoot.x + leftHip.x) * 0.5f + w * 0.015f, (frontLeftFoot.y + leftHip.y) * 0.5f)
            val backRightKnee = Offset((backRightFoot.x + rightHip.x) * 0.5f + w * 0.015f, (backRightFoot.y + rightHip.y) * 0.5f)

            // Straight far/left tossing arm lifting smoothly from thigh to overhead alignment
            val tossUpperDeg = lerp(142f, 22f, lift)
            val tossForeDeg = lerp(136f, 20f, lift)
            val tossElbow = polar(shoulder, upperArmLen, tossUpperDeg)
            val tossHand = polar(tossElbow, forearmLen, tossForeDeg)

            // Quiet near/right hitting arm resting relaxed at right side
            val hitElbow = polar(shoulder, upperArmLen, -148f)
            val hitHand = polar(hitElbow, forearmLen, -125f)

            val boxCenterX = cx + w * 0.175f
            val boxW = w * 0.145f
            val boxH = h * 0.058f
            val ballLanded = t >= 0.78f

            // Glowing Target Box on court floor in front of lead (left) foot
            drawRoundRect(
                color = if (ballLanded) accentLime.copy(alpha = 0.28f) else accentLime.copy(alpha = 0.10f),
                topLeft = Offset(boxCenterX - boxW * 0.5f, floorY - boxH * 0.45f),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            drawRoundRect(
                color = if (ballLanded) accentLime else accentLime.copy(alpha = 0.72f),
                topLeft = Offset(boxCenterX - boxW * 0.5f, floorY - boxH * 0.45f),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                style = Stroke(width = 2.2.dp.toPx(), pathEffect = if (ballLanded) null else dashedEffect)
            )

            // Vertical toss guide path straight down to center of Target Box
            drawLine(
                color = accentLime.copy(alpha = 0.42f),
                start = Offset(boxCenterX, h * 0.14f),
                end = Offset(boxCenterX, floorY),
                strokeWidth = 1.8.dp.toPx(),
                pathEffect = dashedEffect
            )

            // Far/left side behind torso: lead left leg (+X) + highlighted straight left tossing arm
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, leftHip, backLimbMuted, backLimbWidth)
            drawLimb(shoulder, tossElbow, accentLime, limbWidth)
            drawLimb(tossElbow, tossHand, accentLime, limbWidth)

            // Torso + near/right trailing leg (-X) + quiet right racket arm on near side
            drawAthleticTorso(hip, shoulder, h * 0.048f, torsoFill, bodyLight)
            drawLimb(backRightFoot, backRightKnee, bodyLight, limbWidth)
            drawLimb(backRightKnee, rightHip, bodyLight, limbWidth)
            drawAthleteHead(head, headR, facingRight = true, bodyLight, accentLime)
            drawLimb(shoulder, hitElbow, Color(0xFFD4E5DC), backLimbWidth)
            drawLimb(hitElbow, hitHand, Color(0xFFD4E5DC), backLimbWidth)
            drawDetailedRacket(hitHand, -155f, racketLen, Color(0xFFD4E5DC), Color(0xFFDCFCE7))

            // Ball rises cleanly to apex and drops squarely into the Target Box
            val apexY = h * 0.14f
            val ballPos = when {
                t < 0.30f -> Offset(tossHand.x + 6.dp.toPx(), tossHand.y - 4.dp.toPx())
                t < 0.58f -> {
                    val s = smoothstep((t - 0.30f) / 0.28f)
                    Offset(lerp(tossHand.x, boxCenterX, s), lerp(tossHand.y, apexY, s))
                }
                t < 0.84f -> {
                    val s = ((t - 0.58f) / 0.26f).let { it * it }
                    Offset(boxCenterX, lerp(apexY, floorY - 5.dp.toPx(), s))
                }
                else -> {
                    val bounce = sin(((t - 0.84f) / 0.16f) * PI).toFloat() * h * 0.05f
                    Offset(boxCenterX, floorY - 5.dp.toPx() - bounce)
                }
            }
            if (ballLanded) {
                drawCircle(
                    color = accentLime.copy(alpha = 0.45f),
                    radius = 12.dp.toPx(),
                    center = Offset(boxCenterX, floorY - 4.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
            drawCircle(color = ballYellow, radius = 6.dp.toPx(), center = ballPos)
        }

        DrillMotionNuance.SERVE_TOSS_KNEELING_CATCH -> {
            // Half-kneeling athlete on the baseline isolating upper-body straight-arm toss & catch
            val lift = when {
                t < 0.35f -> smoothstep(t / 0.35f)
                t < 0.72f -> 1f
                else -> 1f - smoothstep((t - 0.72f) / 0.28f) * 0.42f
            }
            // Right-handed half-kneeling stance: near/right knee rests on baseline mat (-X); far/left foot planted forward (+X)
            val backRightKnee = Offset(cx - w * 0.035f, floorY - 3.dp.toPx())
            val backRightFoot = Offset(cx - w * 0.155f, floorY - 2.dp.toPx())
            val hip = Offset(cx - w * 0.025f, floorY - thighLen * 0.96f)
            val leftHip = Offset(hip.x + w * 0.008f, hip.y)
            val rightHip = Offset(hip.x - w * 0.006f, hip.y)
            val frontLeftKnee = Offset(cx + w * 0.095f, hip.y + h * 0.025f)
            val frontLeftFoot = Offset(cx + w * 0.105f, floorY)

            val shoulder = polar(hip, torsoLen, 2f)
            val head = polar(shoulder, headR * 1.45f, 2f)

            val tossUpperDeg = lerp(118f, 26f, lift)
            val tossForeDeg = lerp(96f, 22f, lift)
            val tossElbow = polar(shoulder, upperArmLen, tossUpperDeg)
            val tossHand = polar(tossElbow, forearmLen, tossForeDeg)

            // Near/right non-tossing hand rests calmly on right hip to reinforce quiet upper body
            val restElbow = polar(shoulder, upperArmLen * 0.9f, -145f)
            val restHand = Offset(rightHip.x - w * 0.015f, rightHip.y - h * 0.01f)

            // Baseline knee mat indicator under kneeling right knee
            drawRoundRect(
                color = accentLime.copy(alpha = 0.24f),
                topLeft = Offset(backRightKnee.x - w * 0.055f, floorY - 5.dp.toPx()),
                size = Size(w * 0.11f, 8.dp.toPx()),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )

            // Vertical toss-and-catch guide column directly above catching hand
            val guideX = cx + w * 0.105f
            drawLine(
                color = accentLime.copy(alpha = 0.42f),
                start = Offset(guideX, h * 0.16f),
                end = Offset(guideX, tossHand.y + h * 0.04f),
                strokeWidth = 1.8.dp.toPx(),
                pathEffect = dashedEffect
            )

            // Far/left side behind torso: planted forward left leg (+X) + highlighted left tossing arm
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, leftHip, backLimbMuted, backLimbWidth)
            drawLimb(shoulder, tossElbow, accentLime, limbWidth)
            drawLimb(tossElbow, tossHand, accentLime, limbWidth)

            // Torso + near/right kneeling leg (-X) + resting right arm on hip
            drawAthleticTorso(hip, shoulder, h * 0.048f, torsoFill, bodyLight)
            drawLimb(backRightFoot, backRightKnee, bodyLight, limbWidth)
            drawLimb(backRightKnee, rightHip, bodyLight, limbWidth)
            drawAthleteHead(head, headR, facingRight = true, bodyLight, accentLime)
            drawLimb(shoulder, restElbow, Color(0xFFD4E5DC), backLimbWidth)
            drawLimb(restElbow, restHand, Color(0xFFD4E5DC), backLimbWidth)

            // Ball rises straight up and drops right back into the tossing hand for a clean catch!
            val apexY = h * 0.17f
            val caught = t >= 0.80f
            val ballPos = when {
                t < 0.28f -> Offset(tossHand.x + 5.dp.toPx(), tossHand.y - 4.dp.toPx())
                t < 0.56f -> {
                    val s = smoothstep((t - 0.28f) / 0.28f)
                    Offset(lerp(tossHand.x, guideX, s), lerp(tossHand.y, apexY, s))
                }
                t < 0.82f -> {
                    val s = smoothstep((t - 0.56f) / 0.26f)
                    Offset(lerp(guideX, tossHand.x, s), lerp(apexY, tossHand.y - 5.dp.toPx(), s))
                }
                else -> Offset(tossHand.x + 4.dp.toPx(), tossHand.y - 4.dp.toPx())
            }
            if (caught) {
                drawCircle(
                    color = accentLime.copy(alpha = 0.55f),
                    radius = 12.dp.toPx(),
                    center = tossHand,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
            drawCircle(color = ballYellow, radius = 6.dp.toPx(), center = ballPos)
        }

        DrillMotionNuance.SERVE_TOSS_STANDING_CATCH -> {
            // Standing quiet vertical toss & catch back in tossing hand
            val lift = when {
                t < 0.34f -> smoothstep(t / 0.34f)
                t < 0.72f -> 1f
                else -> 1f - smoothstep((t - 0.72f) / 0.28f) * 0.38f
            }
            val hip = Offset(cx, floorY - (shinLen + thighLen) * 0.92f)
            val shoulder = polar(hip, torsoLen, 2f)
            val head = polar(shoulder, headR * 1.45f, 2f)
            val leftHip = Offset(hip.x + w * 0.008f, hip.y)
            val rightHip = Offset(hip.x - w * 0.006f, hip.y)
            val frontLeftFoot = Offset(cx + w * 0.065f, floorY)
            val backRightFoot = Offset(cx - w * 0.055f, floorY)
            val frontLeftKnee = Offset((frontLeftFoot.x + leftHip.x) * 0.5f + w * 0.014f, (frontLeftFoot.y + leftHip.y) * 0.5f)
            val backRightKnee = Offset((backRightFoot.x + rightHip.x) * 0.5f + w * 0.014f, (backRightFoot.y + rightHip.y) * 0.5f)

            val tossUpperDeg = lerp(136f, 24f, lift)
            val tossForeDeg = lerp(128f, 20f, lift)
            val tossElbow = polar(shoulder, upperArmLen, tossUpperDeg)
            val tossHand = polar(tossElbow, forearmLen, tossForeDeg)

            // Relaxed near/right arm resting at hip
            val restElbow = polar(shoulder, upperArmLen * 0.9f, -148f)
            val restHand = Offset(rightHip.x - w * 0.014f, rightHip.y - h * 0.01f)

            val guideX = cx + w * 0.115f
            drawLine(
                color = accentLime.copy(alpha = 0.42f),
                start = Offset(guideX, h * 0.14f),
                end = Offset(guideX, tossHand.y + h * 0.04f),
                strokeWidth = 1.8.dp.toPx(),
                pathEffect = dashedEffect
            )

            // Far/left side behind torso: lead left leg (+X) + highlighted left tossing arm
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, leftHip, backLimbMuted, backLimbWidth)
            drawLimb(shoulder, tossElbow, accentLime, limbWidth)
            drawLimb(tossElbow, tossHand, accentLime, limbWidth)

            // Torso + near/right trailing leg (-X) + relaxed right arm
            drawAthleticTorso(hip, shoulder, h * 0.048f, torsoFill, bodyLight)
            drawLimb(backRightFoot, backRightKnee, bodyLight, limbWidth)
            drawLimb(backRightKnee, rightHip, bodyLight, limbWidth)
            drawAthleteHead(head, headR, facingRight = true, bodyLight, accentLime)
            drawLimb(shoulder, restElbow, Color(0xFFD4E5DC), backLimbWidth)
            drawLimb(restElbow, restHand, Color(0xFFD4E5DC), backLimbWidth)

            val apexY = h * 0.14f
            val caught = t >= 0.80f
            val ballPos = when {
                t < 0.28f -> Offset(tossHand.x + 5.dp.toPx(), tossHand.y - 4.dp.toPx())
                t < 0.56f -> {
                    val s = smoothstep((t - 0.28f) / 0.28f)
                    Offset(lerp(tossHand.x, guideX, s), lerp(tossHand.y, apexY, s))
                }
                t < 0.82f -> {
                    val s = smoothstep((t - 0.56f) / 0.26f)
                    Offset(lerp(guideX, tossHand.x, s), lerp(apexY, tossHand.y - 5.dp.toPx(), s))
                }
                else -> Offset(tossHand.x + 4.dp.toPx(), tossHand.y - 4.dp.toPx())
            }
            if (caught) {
                drawCircle(
                    color = accentLime.copy(alpha = 0.55f),
                    radius = 12.dp.toPx(),
                    center = tossHand,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
            drawCircle(color = ballYellow, radius = 6.dp.toPx(), center = ballPos)
        }

        DrillMotionNuance.SERVE_TROPHY_HOLD -> {
            // Enters Trophy Pose and FREEZES steadily with 90° elbow & coiled knee markers (no back-scratch)
            val enter = when {
                t < 0.30f -> smoothstep(t / 0.30f)
                t < 0.86f -> 1f
                else -> 1f - 0.18f * smoothstep((t - 0.86f) / 0.14f)
            }
            val holding = t in 0.30f..0.86f
            val hip = Offset(cx, floorY - (shinLen + thighLen) * lerp(0.95f, 0.78f, enter))
            val shoulder = polar(hip, torsoLen, lerp(2f, -9f, enter))
            val head = polar(shoulder, headR * 1.45f, -4f * enter)

            val leftHip = Offset(hip.x + w * 0.008f, hip.y)
            val rightHip = Offset(hip.x - w * 0.006f, hip.y)
            val frontLeftFoot = Offset(cx + w * 0.065f, floorY)
            val backRightFoot = Offset(cx - w * 0.055f, floorY)
            val kneePush = w * (0.015f + 0.048f * enter)
            val frontLeftKnee = Offset((frontLeftFoot.x + leftHip.x) * 0.5f + kneePush, (frontLeftFoot.y + leftHip.y) * 0.5f)
            val backRightKnee = Offset((backRightFoot.x + rightHip.x) * 0.5f + kneePush, (backRightFoot.y + rightHip.y) * 0.5f)

            val tossElbow = polar(shoulder, upperArmLen, lerp(135f, 16f, enter))
            val tossHand = polar(tossElbow, forearmLen, lerp(110f, 10f, enter))

            val hitUpperDeg = lerp(145f, -86f, enter)
            val hitForeDeg = lerp(85f, -4f, enter)
            val racketDeg = lerp(45f, 4f, enter)
            val hitElbow = polar(shoulder, upperArmLen, hitUpperDeg)
            val hitHand = polar(hitElbow, forearmLen, hitForeDeg)

            // Glowing 90° Trophy lock ring around hitting elbow & loaded knee during the hold
            if (holding) {
                val pulse = 0.55f + 0.30f * sin(((t - 0.30f) / 0.56f) * 2f * PI).toFloat()
                drawCircle(
                    color = accentLime.copy(alpha = pulse),
                    radius = 13.dp.toPx(),
                    center = hitElbow,
                    style = Stroke(width = 2.4.dp.toPx(), pathEffect = dashedEffect)
                )
                drawCircle(
                    color = accentLime.copy(alpha = pulse * 0.75f),
                    radius = 11.dp.toPx(),
                    center = backRightKnee,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dashedEffect)
                )
            }

            // Far/left side behind torso: lead left leg (+X) + left tossing arm
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, leftHip, backLimbMuted, backLimbWidth)
            drawLimb(shoulder, tossElbow, backLimbMuted, backLimbWidth)
            drawLimb(tossElbow, tossHand, backLimbMuted, backLimbWidth)
            // Torso + near/right trailing leg (-X) + right hitting arm & racket
            drawAthleticTorso(hip, shoulder, h * 0.048f, torsoFill, bodyLight)
            drawLimb(backRightFoot, backRightKnee, bodyLight, limbWidth)
            drawLimb(backRightKnee, rightHip, bodyLight, limbWidth)
            drawAthleteHead(head, headR, facingRight = true, bodyLight, accentLime)

            drawLimb(shoulder, hitElbow, accentLime, limbWidth)
            drawLimb(hitElbow, hitHand, accentLime, limbWidth)
            drawDetailedRacket(hitHand, racketDeg, racketLen, accentLime, Color(0xFFDCFCE7))

            val ballPos = Offset(
                cx + w * 0.09f,
                lerp(tossHand.y - h * 0.04f, h * 0.14f, enter)
            )
            drawCircle(color = ballYellow, radius = 6.dp.toPx(), center = ballPos)
        }

        DrillMotionNuance.SERVE_STEP_IN_LEG_DRIVE -> {
            // Back foot slides in toward front foot -> deep chair squat -> explosive upward jump launch!
            val sScale = 0.80f
            val sShin = shinLen * sScale
            val sThigh = thighLen * sScale
            val sTorso = torsoLen * sScale
            val sHeadR = headR * 0.86f
            val sUpper = upperArmLen * sScale
            val sFore = forearmLen * sScale
            val sRacket = racketLen * 0.82f
            val driveFloorY = h * 0.80f

            val stepIn = smoothstep((t / 0.30f).coerceIn(0f, 1f))
            val kneeLoad = when {
                t < 0.25f -> smoothstep(t / 0.25f) * 0.45f
                t < 0.56f -> lerp(0.45f, 1f, smoothstep((t - 0.25f) / 0.31f))
                else -> 1f - smoothstep((t - 0.56f) / 0.30f)
            }
            val airLift = if (t > 0.62f) {
                sin((((t - 0.62f) / 0.38f).coerceIn(0f, 1f)) * PI).toFloat() * h * 0.055f
            } else {
                0f
            }

            val hipX = cx + lerp(0f, w * 0.050f, smoothstep(((t - 0.52f) / 0.48f).coerceIn(0f, 1f)))
            val hip = Offset(hipX, driveFloorY - (sShin + sThigh) * lerp(0.96f, 0.74f, kneeLoad) - airLift)
            val torsoDeg = when {
                t < 0.56f -> lerp(0f, -11f, kneeLoad)
                else -> lerp(-11f, 12f, smoothstep((t - 0.56f) / 0.44f))
            }
            val shoulder = polar(hip, sTorso, torsoDeg)
            val head = polar(shoulder, sHeadR * 1.45f, torsoDeg * 0.4f)

            // Right-handed pinpoint/step-in: far/left foot (+X) stays planted in front while near/right back foot (-X) slides in!
            val leftHip = Offset(hip.x + w * 0.008f, hip.y)
            val rightHip = Offset(hip.x - w * 0.006f, hip.y)
            val frontLeftFoot = Offset(cx + w * 0.065f + airLift * 0.3f, driveFloorY - airLift)
            val backRightFootStartX = cx - w * 0.115f
            val backRightFoot = Offset(
                lerp(backRightFootStartX, cx + w * 0.015f, stepIn),
                driveFloorY - airLift * 1.05f
            )
            val kneeFwd = w * (0.016f + 0.048f * kneeLoad)
            val frontLeftKnee = Offset((frontLeftFoot.x + leftHip.x) * 0.5f + kneeFwd, (frontLeftFoot.y + leftHip.y) * 0.5f)
            val backRightKnee = Offset((backRightFoot.x + rightHip.x) * 0.5f + kneeFwd, (backRightFoot.y + rightHip.y) * 0.5f)

            // Floor step-in slide arrow showing near/right back foot sliding up toward lead left foot
            drawArrowLine(
                start = Offset(backRightFootStartX, driveFloorY + 8.dp.toPx()),
                end = Offset(cx + w * 0.01f, driveFloorY + 8.dp.toPx()),
                color = accentLime.copy(alpha = 0.75f),
                strokeWidth = 2.2.dp.toPx()
            )

            // Explosive upward leg-drive force arrows during load -> launch
            if (t in 0.42f..0.88f) {
                val alpha = 0.40f + 0.55f * smoothstep(((t - 0.42f) / 0.28f).coerceIn(0f, 1f))
                drawArrowLine(
                    start = Offset(hip.x - w * 0.11f, driveFloorY - h * 0.04f),
                    end = Offset(hip.x - w * 0.11f, hip.y - h * 0.08f),
                    color = accentLime.copy(alpha = alpha),
                    strokeWidth = 2.5.dp.toPx()
                )
            }

            val launch = smoothstep(((t - 0.56f) / 0.34f).coerceIn(0f, 1f))
            val chestAngle = lerp(4f, 102f, launch)
            val proj = projectTorsoJoints(hip, shoulder, h * 0.035f, chestAngle)

            val tossElbow = polar(proj.leftShoulder, sUpper, lerp(18f, 162f, launch))
            val tossHand = polar(tossElbow, sFore, lerp(10f, 142f, launch))

            val hitUpperDeg = lerp(-84f, 16f, launch)
            val hitForeDeg = lerp(-12f, 18f, launch)
            val racketDeg = lerp(0f, 18f, launch)
            val hitElbow = polar(proj.rightShoulder, sUpper, hitUpperDeg)
            val hitHand = polar(hitElbow, sFore, hitForeDeg)

            // Far/left side behind torso: planted lead left leg (+X) + left tossing arm
            drawLimb(frontLeftFoot, frontLeftKnee, accentLime.copy(alpha = 0.72f), backLimbWidth)
            drawLimb(frontLeftKnee, proj.leftHip, accentLime.copy(alpha = 0.72f), backLimbWidth)
            drawLimb(proj.leftShoulder, tossElbow, backLimbMuted, backLimbWidth)
            drawLimb(tossElbow, tossHand, backLimbMuted, backLimbWidth)

            // 3D-projected twisting torso + near/right driving/sliding back leg (-X) in bright lime
            drawTwistingAthleticTorso(hip, shoulder, h * 0.035f, chestAngle, torsoFill, bodyLight, accentLime)
            if (t >= 0.56f) {
                drawArc(
                    color = accentLime.copy(alpha = 0.34f + 0.44f * sin(launch * PI).toFloat()),
                    startAngle = 10f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(hip.x - w * 0.095f, (hip.y + shoulder.y) * 0.5f - h * 0.032f),
                    size = Size(w * 0.19f, h * 0.070f),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashedEffect)
                )
            }
            drawLimb(backRightFoot, backRightKnee, accentLime, limbWidth)
            drawLimb(backRightKnee, proj.rightHip, accentLime, limbWidth)
            drawAthleteHead(head, sHeadR, facingRight = true, bodyLight, accentLime)

            drawLimb(proj.rightShoulder, hitElbow, bodyLight, limbWidth)
            drawLimb(hitElbow, hitHand, bodyLight, limbWidth)
            drawDetailedRacket(hitHand, racketDeg, sRacket, accentLime, Color(0xFFDCFCE7))

            // Compute exact overhead racket sweet spot at peak launch (t = 0.85) so ball meets strings cleanly
            val peakHip = Offset(cx + w * 0.036f, driveFloorY - (sShin + sThigh) * 0.95f - h * 0.052f)
            val peakShoulder = polar(peakHip, sTorso, 6f)
            val peakProj = projectTorsoJoints(peakHip, peakShoulder, h * 0.035f, 92f)
            val peakElbow = polar(peakProj.rightShoulder, sUpper, 16f)
            val peakHand = polar(peakElbow, sFore, 18f)
            val peakSweetSpot = polar(peakHand, sRacket * 0.76f, 18f)
            val ballPos = if (t < 0.84f) {
                peakSweetSpot
            } else {
                val flyP = (t - 0.84f) / 0.16f
                Offset(peakSweetSpot.x + w * 0.30f * flyP, peakSweetSpot.y + h * 0.06f * flyP)
            }
            drawCircle(color = ballYellow, radius = 5.5.dp.toPx(), center = ballPos)
        }

        DrillMotionNuance.SERVE_RACKET_DROP_SCRATCH -> {
            // Back-clearance wall/spine reference cleanly behind athlete + full Trophy -> Compact Drop -> Torso-Twist Whip
            val wallX = cx - w * 0.145f
            drawLine(
                color = accentLime.copy(alpha = 0.46f),
                start = Offset(wallX, h * 0.16f),
                end = Offset(wallX, floorY + h * 0.02f),
                strokeWidth = 2.2.dp.toPx(),
                pathEffect = dashedEffect
            )
            for (i in 0..4) {
                val y = h * (0.22f + i * 0.11f)
                drawLine(
                    color = accentLime.copy(alpha = 0.24f),
                    start = Offset(wallX - 8.dp.toPx(), y + 4.dp.toPx()),
                    end = Offset(wallX, y),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            drawIdealAthleticKinematics(IdealFormTopic.SERVE_TROPHY, t, accentLime, showBall = false)
        }

        DrillMotionNuance.SERVE_MIRROR_CHECK -> {
            // Vertical studio mirror frame in front of player + controlled shadow serve release (NO ball!)
            val mirrorX = w * 0.80f
            drawLine(
                color = Color(0xFF8BE9FD).copy(alpha = 0.65f),
                start = Offset(mirrorX, h * 0.12f),
                end = Offset(mirrorX, floorY + h * 0.04f),
                strokeWidth = 3.dp.toPx()
            )
            // Subtle glass reflection ticks along mirror
            for (i in 0..4) {
                val y = h * (0.20f + i * 0.12f)
                drawLine(
                    color = Color(0xFF8BE9FD).copy(alpha = 0.32f),
                    start = Offset(mirrorX + 3.dp.toPx(), y),
                    end = Offset(mirrorX + 10.dp.toPx(), y - 6.dp.toPx()),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            // Horizontal shoulder & hip mirror-check alignment lines
            drawLine(
                color = accentLime.copy(alpha = 0.26f),
                start = Offset(cx - w * 0.10f, h * 0.41f),
                end = Offset(mirrorX, h * 0.41f),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = dashedEffect
            )
            drawLine(
                color = accentLime.copy(alpha = 0.26f),
                start = Offset(cx - w * 0.10f, h * 0.58f),
                end = Offset(mirrorX, h * 0.58f),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = dashedEffect
            )
            drawIdealAthleticKinematics(IdealFormTopic.SERVE_FOLLOW_THROUGH, t, accentLime, showBall = false)
        }

        DrillMotionNuance.SERVE_CONTINUOUS_FLOW -> {
            // Smooth continuous shadow serve release & cross-body deceleration arc (NO ball!)
            drawIdealAthleticKinematics(IdealFormTopic.SERVE_FOLLOW_THROUGH, t, accentLime, showBall = false)
            // Flowing continuity arc showing uninterrupted overhead-to-opposite-hip sweep
            drawArc(
                color = accentLime.copy(alpha = 0.42f),
                startAngle = 225f,
                sweepAngle = 145f,
                useCenter = false,
                topLeft = Offset(cx - w * 0.04f, h * 0.16f),
                size = Size(w * 0.32f, h * 0.46f),
                style = Stroke(width = 2.dp.toPx(), pathEffect = dashedEffect, cap = StrokeCap.Round)
            )
        }

        DrillMotionNuance.SERVE_SEATED_TOWEL -> {
            // Seated upright on a chair: high overhead towel snap over the ear -> torso twist -> cross-body wrap to opposite (left) hip!
            val sScale = 0.84f
            val sShin = shinLen * sScale
            val sThigh = thighLen * sScale
            val sTorso = torsoLen * sScale
            val sHeadR = headR * 0.90f
            val sUpper = upperArmLen * sScale
            val sFore = forearmLen * sScale
            val seatY = floorY - sShin * 0.98f

            val chairColor = Color(0xFF8BE9FD).copy(alpha = 0.52f)
            val chairBackX = cx - w * 0.085f
            val chairFrontX = cx + w * 0.075f
            // Chair backrest, seat, and front leg
            drawLine(
                color = chairColor,
                start = Offset(chairBackX, seatY - sTorso * 0.92f),
                end = Offset(chairBackX, floorY),
                strokeWidth = 3.2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = chairColor,
                start = Offset(chairBackX, seatY),
                end = Offset(chairFrontX, seatY),
                strokeWidth = 3.8.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = chairColor,
                start = Offset(chairFrontX - 3.dp.toPx(), seatY),
                end = Offset(chairFrontX - 3.dp.toPx(), floorY),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Seated athlete anchored upright on the chair with unmistakable 3D chest twist (10° coil -> 136° cross-hip finish!)
            val hip = Offset(cx - w * 0.015f, seatY - 3.dp.toPx())
            val torsoTwist = smoothstep(((t - 0.18f) / 0.62f).coerceIn(0f, 1f))
            val chestAngle = lerp(10f, 136f, torsoTwist)
            val torsoTilt = lerp(-6f, 9f, torsoTwist)
            val shoulder = polar(hip, sTorso, torsoTilt)
            val head = polar(shoulder, sHeadR * 1.45f, torsoTilt * 0.45f)
            val proj = projectTorsoJoints(hip, shoulder, h * 0.038f, chestAngle)

            // Seated legs: both knees bent ~90° with feet planted flat on court floor
            val leftKnee = Offset(proj.leftHip.x + sThigh * 0.90f, proj.leftHip.y + h * 0.01f)
            val leftFoot = Offset(leftKnee.x + w * 0.014f, floorY)
            val rightKnee = Offset(proj.rightHip.x + sThigh * 0.84f, proj.rightHip.y + h * 0.016f)
            val rightFoot = Offset(rightKnee.x - w * 0.006f, floorY)

            // Non-dominant left arm tracks up at start and tucks into left ribs as torso twists
            val leftArmTuck = smoothstep(((t - 0.15f) / 0.45f).coerceIn(0f, 1f))
            val leftElbow = polar(proj.leftShoulder, sUpper * 0.90f, lerp(42f, 165f, leftArmTuck))
            val leftHand = polar(leftElbow, sFore * 0.88f, lerp(22f, 145f, leftArmTuck))

            // Right serving arm: Coil -> High Extension Over Ear -> Towel Snap -> Cross-Body Wrap to Opposite (Left) Hip
            val hitUpperDeg: Float
            val hitForeDeg: Float
            val towelWhipDeg: Float
            when {
                t < 0.24f -> {
                    val s = smoothstep(t / 0.24f)
                    hitUpperDeg = lerp(-80f, -28f, s)
                    hitForeDeg = lerp(-15f, -125f, s)
                    towelWhipDeg = lerp(175f, 195f, s)
                }
                t < 0.52f -> {
                    val s = smoothstep((t - 0.24f) / 0.28f)
                    hitUpperDeg = lerp(-28f, 22f, s)
                    hitForeDeg = lerp(-125f, 24f, s)
                    towelWhipDeg = lerp(195f, 38f, s)
                }
                t < 0.80f -> {
                    val s = smoothstep((t - 0.52f) / 0.28f)
                    hitUpperDeg = lerp(22f, 134f, s)
                    hitForeDeg = lerp(24f, 218f, s)
                    towelWhipDeg = lerp(38f, 206f, s)
                }
                else -> {
                    val s = smoothstep((t - 0.80f) / 0.20f)
                    hitUpperDeg = lerp(134f, 146f, s)
                    hitForeDeg = lerp(218f, 232f, s)
                    towelWhipDeg = lerp(206f, 194f, s)
                }
            }
            val hitElbow = polar(proj.rightShoulder, sUpper, hitUpperDeg)
            val hitHand = polar(hitElbow, sFore, hitForeDeg)

            // Far/left leg & tucking left arm behind torso
            drawLimb(leftFoot, leftKnee, backLimbMuted, backLimbWidth)
            drawLimb(leftKnee, proj.leftHip, backLimbMuted, backLimbWidth)
            drawLimb(proj.leftShoulder, leftElbow, backLimbMuted, backLimbWidth)
            drawLimb(leftElbow, leftHand, backLimbMuted, backLimbWidth)

            // 3D-projected twisting upright torso + waist rotation cue
            drawTwistingAthleticTorso(hip, shoulder, h * 0.038f, chestAngle, torsoFill, bodyLight, accentLime)
            if (t in 0.36f..0.90f) {
                drawArc(
                    color = accentLime.copy(alpha = 0.56f),
                    startAngle = 10f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(hip.x - w * 0.095f, (hip.y + shoulder.y) * 0.5f - h * 0.032f),
                    size = Size(w * 0.19f, h * 0.070f),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashedEffect)
                )
            }

            // Near/right seated leg & head
            drawLimb(rightFoot, rightKnee, bodyLight, limbWidth)
            drawLimb(rightKnee, proj.rightHip, bodyLight, limbWidth)
            drawAthleteHead(head, sHeadR, facingRight = true, bodyLight, accentLime)

            // Right serving arm + flowing towel ribbon snapping overhead & wrapping to opposite (left) hip
            drawLimb(proj.rightShoulder, hitElbow, accentLime, limbWidth)
            drawLimb(hitElbow, hitHand, accentLime, limbWidth)

            val towelMid = polar(hitHand, sFore * 0.65f, towelWhipDeg - 14f)
            val towelTip = polar(hitHand, sFore * 1.25f, towelWhipDeg + 8f)
            val towelPath = Path().apply {
                moveTo(hitHand.x, hitHand.y)
                quadraticTo(towelMid.x, towelMid.y, towelTip.x, towelTip.y)
            }
            drawPath(
                path = towelPath,
                color = Color(0xFFDCFCE7),
                style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = towelPath,
                color = accentLime,
                style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Highlight target finish pocket across the opposite hip
            if (t >= 0.72f) {
                drawCircle(
                    color = accentLime.copy(alpha = 0.62f),
                    radius = 11.dp.toPx(),
                    center = hitHand,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dashedEffect)
                )
            }
        }

        DrillMotionNuance.WALL_OR_FENCE_SWING_LAG -> {
            // Crisp vertical wall/fence boundary right behind the athlete's back hip
            val wallX = cx - w * 0.22f
            drawLine(
                color = Color(0xFFFFB74D).copy(alpha = 0.72f),
                start = Offset(wallX, h * 0.12f),
                end = Offset(wallX, floorY + h * 0.02f),
                strokeWidth = 3.2.dp.toPx()
            )
            for (i in 0..5) {
                val y = h * (0.16f + i * 0.10f)
                drawLine(
                    color = Color(0xFFFFB74D).copy(alpha = 0.30f),
                    start = Offset(wallX - 9.dp.toPx(), y + 5.dp.toPx()),
                    end = Offset(wallX, y),
                    strokeWidth = 1.5.dp.toPx()
                )
            }
            drawIdealAthleticKinematics(IdealFormTopic.SWING_LAG, t, accentLime)
        }

        DrillMotionNuance.SPLIT_STEP_RECOVERY -> {
            // Wide foot landing target pads on the baseline + split-step balance animation
            val spread = w * 0.125f
            val padW = w * 0.075f
            val padH = 8.dp.toPx()
            drawRoundRect(
                color = accentLime.copy(alpha = 0.30f),
                topLeft = Offset(cx - spread - padW * 0.5f, floorY - padH * 0.3f),
                size = Size(padW, padH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )
            drawRoundRect(
                color = accentLime.copy(alpha = 0.30f),
                topLeft = Offset(cx + spread - padW * 0.5f, floorY - padH * 0.3f),
                size = Size(padW, padH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )
            drawIdealAthleticKinematics(IdealFormTopic.STANCE_BALANCE, t, accentLime)
        }

        DrillMotionNuance.HIGH_FINISH_FOLLOW_THROUGH -> {
            // Groundstroke balanced wrap finishing high over opposite shoulder with non-dominant catch
            val swing = smoothstep(((t - 0.18f) / 0.68f).coerceIn(0f, 1f))
            val hip = Offset(cx, floorY - (shinLen + thighLen) * 0.87f)
            val shoulder = polar(hip, torsoLen, lerp(-4f, 6f, swing))
            val head = polar(shoulder, headR * 1.45f, 2f)

            val chestAngle = lerp(12f, 132f, swing)
            val proj = projectTorsoJoints(hip, shoulder, h * 0.042f, chestAngle)

            val frontLeftFoot = Offset(cx + w * 0.10f, floorY)
            val backRightFoot = Offset(cx - w * 0.10f, floorY)
            val frontLeftKnee = Offset(cx + w * 0.085f, (floorY + proj.leftHip.y) * 0.5f)
            val backRightKnee = Offset(cx - w * 0.085f, (floorY + proj.rightHip.y) * 0.5f)

            val hitUpperDeg = lerp(142f, -55f, swing)
            val hitForeDeg = lerp(95f, -118f, swing)
            val racketDeg = lerp(55f, -72f, swing)
            val hitElbow = polar(proj.rightShoulder, upperArmLen, hitUpperDeg)
            val hitHand = polar(hitElbow, forearmLen, hitForeDeg)

            // Non-hitting far/left hand rises smoothly to catch racket throat at high finish
            val catchElbow = polar(proj.leftShoulder, upperArmLen * 0.9f, lerp(110f, -68f, swing))
            val catchHand = if (swing > 0.72f) {
                Offset(
                    lerp(polar(catchElbow, forearmLen * 0.85f, -80f).x, hitHand.x - 4.dp.toPx(), (swing - 0.72f) / 0.28f),
                    lerp(polar(catchElbow, forearmLen * 0.85f, -80f).y, hitHand.y - 4.dp.toPx(), (swing - 0.72f) / 0.28f)
                )
            } else {
                polar(catchElbow, forearmLen * 0.85f, lerp(82f, -80f, swing))
            }

            // Sweeping low-to-high wrap arc guide
            val arcPath = Path().apply {
                moveTo(cx + w * 0.16f, hip.y)
                quadraticTo(cx + w * 0.12f, shoulder.y - h * 0.16f, hitHand.x, hitHand.y)
            }
            drawPath(
                path = arcPath,
                color = accentLime.copy(alpha = 0.45f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dashedEffect)
            )

            // Far/left lead leg (+X, opposite of racket) behind torso; near/right back leg (-X) on top of hip
            drawLimb(frontLeftFoot, frontLeftKnee, backLimbMuted, backLimbWidth)
            drawLimb(frontLeftKnee, proj.leftHip, backLimbMuted, backLimbWidth)
            drawTwistingAthleticTorso(hip, shoulder, h * 0.042f, chestAngle, torsoFill, bodyLight, accentLime)
            if (swing in 0.18f..0.92f) {
                drawArc(
                    color = accentLime.copy(alpha = 0.34f + 0.44f * sin(swing * PI).toFloat()),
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

            drawLimb(proj.leftShoulder, catchElbow, backLimbMuted, backLimbWidth)
            drawLimb(catchElbow, catchHand, backLimbMuted, backLimbWidth)
            drawLimb(proj.rightShoulder, hitElbow, accentLime, limbWidth)
            drawLimb(hitElbow, hitHand, accentLime, limbWidth)
            drawDetailedRacket(hitHand, racketDeg, racketLen, accentLime, Color(0xFFDCFCE7))

            if (swing >= 0.82f) {
                drawCircle(
                    color = accentLime.copy(alpha = 0.60f),
                    radius = 12.dp.toPx(),
                    center = hitHand,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        DrillMotionNuance.NONE -> drawIdealAthleticKinematics(fallbackTopic, t, accentLime)
    }
}

private fun DrawScope.drawArrowLine(
    start: Offset,
    end: Offset,
    color: Color,
    strokeWidth: Float
) {
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round
    )
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
    val ux = dx / len
    val uy = dy / len
    val headLen = 8.dp.toPx()
    val px = -uy
    val py = ux
    val leftWing = Offset(end.x - ux * headLen + px * headLen * 0.55f, end.y - uy * headLen + py * headLen * 0.55f)
    val rightWing = Offset(end.x - ux * headLen - px * headLen * 0.55f, end.y - uy * headLen - py * headLen * 0.55f)
    drawLine(color = color, start = end, end = leftWing, strokeWidth = strokeWidth, cap = StrokeCap.Round)
    drawLine(color = color, start = end, end = rightWing, strokeWidth = strokeWidth, cap = StrokeCap.Round)
}
