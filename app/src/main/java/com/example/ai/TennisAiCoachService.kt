package com.example.ai

import android.util.Log
import com.example.data.AiSwingReport
import com.example.data.GeneratedDrill
import com.example.data.ImprovementSuggestion
import com.example.data.SubMetric
import com.example.data.SwingCheckpoint
import com.example.data.SwingGradeTier
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

private const val TAG = "TennisAiCoachService"
private const val PRIMARY_TIMEOUT_MS = 45_000L
private const val FALLBACK_TIMEOUT_MS = 30_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

/**
 * Visual + numeric context from the player's pinned Baseline Anchor session of the same stroke family.
 * When attached, Gemini compares the evaluated swing directly phase-by-phase against this fixed visual ruler.
 */
data class ReferenceAnchorContext(
    val strokeType: String,
    val overallScore: Int,
    val stanceScore: Int,
    val unitTurnScore: Int,
    val swingPathScore: Int,
    val contactScore: Int,
    val followThroughScore: Int,
    val checkpoints: List<SwingCheckpoint>,
    val stripJpegBytes: ByteArray
)

internal data class ParsedCoachPass(
    val isValidSwing: Boolean,
    val detectedStroke: String,
    val summary: String,
    val anchorComparisonNote: String,
    val rawStance: SubMetric,
    val rawUnitTurn: SubMetric,
    val rawSwingPath: SubMetric,
    val rawContact: SubMetric,
    val rawFollowThrough: SubMetric,
    val checkpoints: List<SwingCheckpoint>,
    val strengths: List<String>,
    val improvements: List<ImprovementSuggestion>,
    val personalizedDrills: List<GeneratedDrill>,
    val phaseTimestampsSeconds: List<Double>
)

class TennisAiCoachService {

    private val subMetricSchema = Schema.obj(
        properties = mapOf(
            "score" to Schema.integer(description = "Pillar score from 0 to 100 consistent with its two checkpoints"),
            "observation" to Schema.string(description = "Concise 1-sentence observation from the clip")
        )
    )

    private val checkpointSchema = Schema.obj(
        properties = mapOf(
            "id" to Schema.enumeration(
                values = CHECKPOINT_SPECS.map { it.id },
                description = "Exact checkpoint identifier"
            ),
            "label" to Schema.string(description = "Short plain-English checkpoint name (2-4 words)"),
            "rating" to Schema.enumeration(
                values = listOf("NeedsWork", "Developing", "Solid", "Strong"),
                description = "4-level visual execution rating: NeedsWork (flawed/missing), Developing (basic/recreational with clear leaks), Solid (clean repeatable club form), Strong (athletic competitive form)"
            ),
            "note" to Schema.string(description = "Short 1-sentence visual evidence seen in the frames/video")
        )
    )

    private val improvementSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short actionable fix title"),
            "priority" to Schema.string(description = "Priority: High, Medium, or Low"),
            "issue" to Schema.string(description = "Mechanical issue observed in the clip"),
            "coachingCue" to Schema.string(description = "Short physical cue to apply on court"),
            "targetMetric" to Schema.string(description = "Target biomechanics pillar")
        )
    )

    private val drillSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Name of the personalized tennis drill"),
            "focusArea" to Schema.string(description = "Primary skill area"),
            "durationMinutes" to Schema.integer(description = "Duration in minutes (5-20)"),
            "repsOrSets" to Schema.string(description = "Volume, e.g. 3 sets x 15 balls"),
            "difficulty" to Schema.string(description = "Beginner, Intermediate, or Advanced"),
            "equipment" to Schema.string(description = "Required equipment"),
            "steps" to Schema.array(
                items = Schema.string(),
                description = "3 concise execution steps"
            ),
            "successCriteria" to Schema.string(description = "Clear success indicator")
        )
    )

    private val phaseTimestampsSchema = Schema.obj(
        properties = mapOf(
            "readySec" to Schema.double(description = "Timestamp in seconds for Ready stance / toss setup"),
            "coilSec" to Schema.double(description = "Timestamp in seconds for Unit Turn / Trophy Pose coil"),
            "lagSec" to Schema.double(description = "Timestamp in seconds for deepest Racket Drop / Lag slot"),
            "contactSec" to Schema.double(description = "Timestamp in seconds for Ball Contact / Peak Extension"),
            "finishSec" to Schema.double(description = "Timestamp in seconds for Follow-Through / Finish")
        )
    )

    private val swingReportSchema = Schema.obj(
        properties = mapOf(
            "isValidSwing" to Schema.boolean(description = "True if a real tennis swing is clearly visible; false if only camera setup, walking, or cropped non-swing footage"),
            "detectedStroke" to Schema.string(description = "Detected tennis stroke, e.g. Serve, Topspin Forehand, Backhand"),
            "phaseTimestampsSeconds" to phaseTimestampsSchema,
            "checkpoints" to Schema.array(
                items = checkpointSchema,
                description = "All 10 concrete biomechanical checkpoints (2 per pillar, one for each checkpoint id)"
            ),
            "anchorComparisonNote" to Schema.string(description = "If a Pinned Baseline Strip was provided, 1 concise sentence explaining how this swing compares visually to the Baseline; otherwise empty string"),
            "overallScore" to Schema.integer(description = "Overall biomechanics score from 0 to 100"),
            "scoreTier" to Schema.string(description = "Skill grade: Novice (0-39), Recreational (40-54), Intermediate (55-64), Intermediate Club (65-72), Competitive Club (73-79), Advanced Competitive (80-86), Tournament (87-93), or Pro Form (94-100)"),
            "summary" to Schema.string(description = "Concise 2-sentence overall coaching assessment"),
            "stanceAndBalance" to subMetricSchema,
            "unitTurnAndCoil" to subMetricSchema,
            "swingPathAndLag" to subMetricSchema,
            "contactPoint" to subMetricSchema,
            "followThroughAndRecovery" to subMetricSchema,
            "strengths" to Schema.array(
                items = Schema.string(),
                description = "2 to 3 concrete mechanical strengths"
            ),
            "improvements" to Schema.array(
                items = improvementSchema,
                description = "2 to 3 prioritized improvement suggestions"
            ),
            "personalizedDrills" to Schema.array(
                items = drillSchema,
                description = "3 mechanically DISTINCT personalized drills, each targeting a different biomechanics pillar"
            )
        ),
        optionalProperties = listOf("phaseTimestampsSeconds", "anchorComparisonNote")
    )

    private val coachSystemInstruction = content {
        text(
            """
            You are an elite ATP/WTA biomechanics tennis coach focused on objective, consistent, camera-angle-fair evaluation.

            STEP 0 — VISUAL VERIFICATION:
            Inspect ONLY what is genuinely visible in the video clip and chronological freeze-frames.
            - If there is no real tennis swing (only walking, camera setup, or cropped torso), set isValidSwing = false, rate checkpoints NeedsWork, and score 0–38.
            - Never invent a fault you do not clearly see, and never praise a mechanic that is absent.

            STEP 1 — EXACT 5 PHASE TIMESTAMPS (phaseTimestampsSeconds, matching original clip timestamps on frame badges):
            - readySec: calm pre-toss / split-step setup before arms lift.
            - coilSec: poised Trophy Pose (serve) or coiled Unit Turn (groundstroke).
            - lagSec: deepest Racket Drop / Lag slot (on serves: hitting elbow high with racket head hanging vertically downward behind the shoulder/back right before upward acceleration).
            - contactSec: true Ball Contact / peak overhead or forward extension (tossing arm already pulled down on serves).
            - finishSec: full cross-body Follow-Through & landing recovery after contact.

            STEP 2 — REFERENCE BASELINE COMPARISON (HIGHEST PRIORITY WHEN PROVIDED):
            If a "PINNED BASELINE ANCHOR" 5-phase visual strip and its saved scores/checkpoints are provided:
            - Compare this new swing DIRECTLY phase-by-phase against the Baseline strip!
            - If a phase looks visually nearly identical to the Baseline, give the SAME checkpoint rating and keep that pillar within ±2 points of the Baseline.
            - If a phase is visibly cleaner, deeper, more patient, more extended, or more balanced than the Baseline, upgrade its checkpoint rating and score it clearly higher.
            - If a phase is visibly weaker, stiffer, more rushed, or shorter than the Baseline, downgrade its checkpoint rating and score it clearly lower.
            - Write a concise, factual 1-sentence visual comparison in anchorComparisonNote (if no Baseline was provided, return "").

            STEP 3 — CAMERA-ANGLE FAIRNESS:
            Judge true 3D body mechanics equally from front, 3/4, and side camera angles:
            - FRONT-FACING VIEW:
              * 2D perspective foreshortens knee flexion and forward arm reach into the court—do NOT penalize a front-view player for knees or contact arm looking flatter in 2D when thighs/hips visibly load and the hitting hand stretches tall overhead.
              * A high hitting elbow with the racket head hanging vertically downward behind the shoulder/back IS a deep behind-the-back racket drop (Strong).
              * During a full cross-body finish, the racket naturally wraps behind the opposite hip/leg out of front-camera view—when the shoulder rotates across and the hitting arm tucks across to the opposite hip onto the front leg, rate the follow-through wrap Strong.
              * Do not misread normal front-view upward pronation as a waiter's-tray push unless the strings clearly point flat to the sky early with a stiff pushing arm.
            - SIDE-PROFILE VIEW:
              * Do not over-reward dramatic 2D knee silhouette alone; verify true Trophy poise, hitting-elbow bend, racket drop depth, tall contact, and balanced cross-body wrap.

            STEP 4 — 10 TRANSPARENT MICRO-CHECKPOINTS (4-LEVEL ANTI-INFLATION SCALE):
            CRITICAL: Do NOT hand out "Solid" out of politeness just because the player made contact with the ball! Use all 4 levels strictly and honestly:
            - NeedsWork (0): Missing or clearly flawed mechanic (e.g., straight/stiff hitting arm held out or straight up in Trophy without an athletic elbow bend; no behind-the-back racket drop / horizontal frying-pan push; low cramped bent-elbow contact; standing straight upright flat-footed with feet together or stopping on the hitting side).
            - Developing (1): Basic recreational attempt with clear mechanical leaks (e.g., rushed Trophy, shallow behind-the-head drop, modest knee dip with weak upward launch, slightly cramped/off-balance contact, partial upright follow-through). This is the honest rating for developing/recreational mechanics!
            - Solid (2): Clean, repeatable club-level mechanics (genuine bent-elbow Trophy hold, real behind-the-back drop, tall contact reach, clear cross-body wrap).
            - Strong (3): Athletic, patient, deeply sequenced competitive mechanics (deep leg load & explosive upward drive, patient ~90°–120° L-shaped bent-elbow Trophy with shoulder tilt, deep vertical back-scratch racket drop, tall extended overhead contact, full cross-body wrap landing balanced on the front leg).

            Return EXACTLY ONE entry for each of the 10 IDs:
            1. stance_load (Stance & Balance): Athletic base & knee/hip load during preparation.
            2. kinetic_drive (Stance & Balance): Ground-up upward/forward leg drive and weight transfer into the hit.
            3. prep_poise (Unit Turn & Coil): Controlled toss height & unhurried Trophy hold (serve) or early shoulder turn (groundstroke).
            4. coil_shape (Unit Turn & Coil): Athletic bent-elbow Trophy L-shape & shoulder tilt (a straight/extended hitting arm in Trophy is ALWAYS NeedsWork or Developing, NEVER Solid/Strong!).
            5. racket_drop (Swing Path & Lag): Depth and looseness of the behind-the-back racket drop / lag slot (a horizontal/shallow racket behind the shoulder with no vertical drop is NeedsWork/Developing!).
            6. whip_path (Swing Path & Lag): Smooth elbow-led upward whip / low-to-high acceleration vs stiff pushing motion.
            7. contact_reach (Contact Point): Tall overhead reach / clean out-in-front contact extension (low cramped contact is NeedsWork/Developing!).
            8. contact_balance (Contact Point): Head stability, upward alignment, and athletic balance at contact.
            9. finish_wrap (Follow-Through): Complete cross-body / over-shoulder racket wrap across the opposite side (standing upright or stopping early is NeedsWork/Developing!).
            10. landing_recovery (Follow-Through): Controlled forward landing on front leg and athletic recovery vs flat-footed upright finish.

            Keep each pillar's score aligned with its two checkpoints (sum 0..6):
            - Sum 0 (0+0): 36–44 | Sum 1 (0+1): 44–53 | Sum 2 (1+1): 53–62 | Sum 3 (1+2): 61–71 | Sum 4 (2+2): 70–79 | Sum 5 (2+3): 79–88 | Sum 6 (3+3): 87–96.

            Write all coaching notes and cues in plain, visual everyday language. Always return 3 mechanically distinct drills targeting 3 different pillars.
            """.trimIndent()
        )
    }

    private val primaryModel by lazy {
        buildModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.MEDIUM)
    }

    private val fastFallbackModel by lazy {
        buildModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun buildModel(modelName: String, level: ThinkingLevel): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = swingReportSchema
                temperature = 0.0f
                maxOutputTokens = 6144
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = coachSystemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    suspend fun analyzeSwing(
        preparedVideo: PreparedSwingVideo,
        requestedStroke: String,
        handedness: String,
        focusNote: String,
        existingActiveDrillTitles: List<String> = emptyList(),
        referenceAnchor: ReferenceAnchorContext? = null
    ): AiSwingReport {
        val phases = preparedVideo.detectedPhases
        val windowSummary = String.format(
            Locale.US,
            "%.2fs to %.2fs (of %.1fs total clip)",
            phases.windowStartMs / 1000.0,
            phases.windowEndMs / 1000.0,
            preparedVideo.durationMs / 1000.0
        )
        val poseHint = String.format(
            Locale.US,
            "Ready %.2fs, Coil %.2fs, Lag %.2fs, Contact %.2fs, Finish %.2fs",
            phases.readyMs / 1000.0,
            phases.coilMs / 1000.0,
            phases.lagMs / 1000.0,
            phases.contactMs / 1000.0,
            phases.finishMs / 1000.0
        )

        val hasTrimmedVideo = preparedVideo.trimmedVideoClipBytes != null &&
            preparedVideo.trimmedVideoClipBytes.isNotEmpty()
        val videoSpanNote = if (hasTrimmedVideo && preparedVideo.trimmedClipStartSec != null && preparedVideo.trimmedClipEndSec != null) {
            String.format(
                Locale.US,
                "Attached active-swing video clip covers %.2fs to %.2fs of the original video (use the original video timestamps shown on Frames #1–#%d when filling phaseTimestampsSeconds).",
                preparedVideo.trimmedClipStartSec,
                preparedVideo.trimmedClipEndSec,
                preparedVideo.keyFrames.size
            )
        } else {
            null
        }

        val anchorText = referenceAnchor?.let { anchor ->
            buildString {
                appendLine("PINNED BASELINE ANCHOR FOR THIS PLAYER (${anchor.strokeType}) — USE AS YOUR VISUAL RULER:")
                appendLine(
                    "- Baseline Scores: Overall ${anchor.overallScore}/100 | " +
                        "Stance ${anchor.stanceScore}, Coil ${anchor.unitTurnScore}, Lag ${anchor.swingPathScore}, " +
                        "Contact ${anchor.contactScore}, Finish ${anchor.followThroughScore}"
                )
                if (anchor.checkpoints.isNotEmpty()) {
                    val cpSummary = anchor.checkpoints.joinToString("; ") { "${it.id}=${it.ratingLabel}" }
                    appendLine("- Baseline Checkpoints: $cpSummary")
                }
                appendLine("- Below is the Baseline's 5-phase visual strip (READY | COIL | LAG | CONTACT | FINISH). Compare the NEW swing directly against these 5 phases!")
            }
        }

        val headerText = buildString {
            if (hasTrimmedVideo) {
                appendLine("Analyze the NEW swing using the attached active-swing MP4 clip AND the ${preparedVideo.keyFrames.size} full-body freeze-frames covering active swing window $windowSummary:")
                videoSpanNote?.let { appendLine("- $it") }
            } else {
                appendLine("Analyze the NEW swing using these ${preparedVideo.keyFrames.size} individual full-body freeze-frames covering active swing window $windowSummary:")
            }
            appendLine("- Requested stroke: $requestedStroke")
            appendLine("- Dominant hand: $handedness")
            appendLine("- Initial phase timestamp hints (verify visually): $poseHint")
            if (focusNote.isNotBlank()) {
                appendLine("- Player goal/issue: $focusNote")
            }
        }

        val footerText = buildString {
            phases.telemetry?.let { telemetry ->
                appendLine(telemetry.toPromptSummary())
                appendLine()
            }
            if (existingActiveDrillTitles.isNotEmpty()) {
                appendLine("- Currently active drills in player's plan (do NOT duplicate or closely rephrase): ${existingActiveDrillTitles.joinToString("; ")}")
            }
            appendLine("Score all 10 checkpoints objectively and consistently. Return exact phaseTimestampsSeconds, all 10 checkpoints, anchorComparisonNote, 2–3 concrete strengths, 2–3 priority fixes, and 3 clearly distinct personalized drills.")
        }

        val framesOnlyContent = content {
            if (referenceAnchor != null && anchorText != null) {
                text(anchorText)
                inlineData(referenceAnchor.stripJpegBytes, "image/jpeg")
                text("--- NOW INSPECT THE NEW SWING BELOW ---")
            }
            text(headerText)
            preparedVideo.keyFrames.forEach { frame ->
                text(String.format(Locale.US, "Frame #%d (%.2fs):", frame.index, frame.timeSec))
                inlineData(frame.jpegBytes, "image/jpeg")
            }
            text(footerText)
        }

        val primaryContent = if (hasTrimmedVideo) {
            val clipBytes = preparedVideo.trimmedVideoClipBytes!!
            content {
                if (referenceAnchor != null && anchorText != null) {
                    text(anchorText)
                    inlineData(referenceAnchor.stripJpegBytes, "image/jpeg")
                    text("--- NOW INSPECT THE NEW SWING BELOW ---")
                }
                text(headerText)
                text("Active-swing MP4 clip of the NEW swing:")
                inlineData(clipBytes, "video/mp4")
                text("High-resolution freeze-frames of the NEW swing with exact original video timestamps:")
                preparedVideo.keyFrames.forEach { frame ->
                    text(String.format(Locale.US, "Frame #%d (%.2fs):", frame.index, frame.timeSec))
                    inlineData(frame.jpegBytes, "image/jpeg")
                }
                text(footerText)
            }
        } else {
            framesOnlyContent
        }

        val totalFramesKb = preparedVideo.keyFrames.sumOf { it.jpegBytes.size } / 1024
        val clipKb = (preparedVideo.trimmedVideoClipBytes?.size ?: 0) / 1024
        val anchorKb = (referenceAnchor?.stripJpegBytes?.size ?: 0) / 1024
        Log.d(
            TAG,
            "Starting 2-pass deterministic consensus analysis (${preparedVideo.keyFrames.size} frames=$totalFramesKb KB, " +
                "trimmed MP4=$clipKb KB, anchorStrip=$anchorKb KB, window=$windowSummary)"
        )

        val isServeHint = phases.detectedServeLike || requestedStroke.contains("serve", ignoreCase = true)

        return try {
            val passes = withContext(Dispatchers.IO) {
                runConsensusPasses(
                    primaryContent = primaryContent,
                    framesOnlyContent = framesOnlyContent,
                    hasInlineVideo = hasTrimmedVideo
                )
            }
            buildConsensusReport(
                passes = passes,
                isServeHint = isServeHint,
                hasReferenceAnchor = referenceAnchor != null
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Swing analysis timed out", e)
            throw IllegalStateException("Swing analysis timed out. Please check your internet connection and try again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detailedMessage = extractActionableMessage(e)
            Log.e(TAG, "Swing analysis failed: ${buildCauseChain(e)}", e)
            throw IllegalStateException(detailedMessage, e)
        }
    }

    /**
     * Runs 2 parallel deterministic passes on gemini-4-hydrogen (ThinkingLevel.MEDIUM, temperature=0.0):
     * - Pass 1: Continuous MP4 video + 14 freeze-frames (+ Baseline strip when pinned)
     * - Pass 2: Crisp 14 freeze-frames only (+ Baseline strip when pinned) for cross-modal consensus
     * Gracefully degrades to 1 pass if either fails/times out, and falls back to flash-lite only if both fail transiently.
     */
    private suspend fun runConsensusPasses(
        primaryContent: Content,
        framesOnlyContent: Content,
        hasInlineVideo: Boolean
    ): List<ParsedCoachPass> = coroutineScope {
        val pass1Deferred = async {
            runCatching {
                val json = withTimeout(PRIMARY_TIMEOUT_MS) {
                    streamModelResponse(primaryModel, primaryContent)
                }
                parseSinglePass(json)
            }
        }
        val pass2Deferred = async {
            runCatching {
                val json = withTimeout(PRIMARY_TIMEOUT_MS) {
                    streamModelResponse(primaryModel, framesOnlyContent)
                }
                parseSinglePass(json)
            }
        }

        val r1 = pass1Deferred.await()
        val r2 = pass2Deferred.await()

        // Propagate coroutine cancellation immediately
        r1.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        r2.exceptionOrNull()?.let { if (it is CancellationException) throw it }

        val successes = listOfNotNull(r1.getOrNull(), r2.getOrNull())
        if (successes.isNotEmpty()) {
            Log.d(TAG, "Consensus completed with ${successes.size}/2 primary passes")
            return@coroutineScope successes
        }

        // Both primary passes failed — check whether fallback is appropriate
        val firstErr = (r1.exceptionOrNull() ?: r2.exceptionOrNull()) as? Exception
            ?: IllegalStateException("Swing analysis failed.")
        val msg = firstErr.message.orEmpty().lowercase()
        val isVideoPayloadIssue = hasInlineVideo &&
            ("413" in msg || "payload" in msg || "video" in msg || "unsupported" in msg) &&
            "app check" !in msg &&
            "403" !in msg

        if (firstErr !is TimeoutCancellationException && !isTransientAiFailure(firstErr) && !isVideoPayloadIssue) {
            throw firstErr
        }

        currentCoroutineContext().ensureActive()
        Log.w(TAG, "Both primary passes failed (${buildCauseChain(firstErr)}); falling back to gemini-3.5-flash-lite", firstErr)
        val fallbackJson = withTimeout(FALLBACK_TIMEOUT_MS) {
            streamModelResponse(fastFallbackModel, framesOnlyContent)
        }
        listOf(parseSinglePass(fallbackJson))
    }

    private suspend fun streamModelResponse(
        model: GenerativeModel,
        requestContent: Content
    ): String {
        val buffer = StringBuilder()
        model.generateContentStream(requestContent).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
            }
        }
        val text = buffer.toString().trim()
        if (text.isBlank()) {
            throw IllegalStateException("AI coach returned an empty response. Please try again.")
        }
        return text
    }

    private fun buildCauseChain(t: Throwable): String {
        return generateSequence(t) { it.cause }
            .map { "${it::class.java.simpleName}: ${it.message ?: "(no message)"}" }
            .joinToString(" -> ")
    }

    private fun extractActionableMessage(t: Throwable): String {
        val chain = generateSequence(t) { it.cause }.toList()
        val meaningful = chain.lastOrNull {
            val msg = it.message
            !msg.isNullOrBlank() && msg != "Something unexpected happened."
        }
        val rawMsg = meaningful?.message ?: t.localizedMessage ?: "Swing analysis failed."
        return when {
            rawMsg.contains("Something unexpected happened", ignoreCase = true) ->
                "Unable to reach the AI coach service (${meaningful?.javaClass?.simpleName ?: "network/attestation error"}). Check your internet connection and try again."
            rawMsg.contains("403", ignoreCase = true) || rawMsg.contains("app check", ignoreCase = true) ->
                "App Check attestation failed ($rawMsg). Please update or reopen the app and try again."
            else -> rawMsg
        }
    }

    internal fun parseSinglePass(jsonText: String): ParsedCoachPass {
        val root = JSONObject(jsonText)

        fun parseSubMetric(key: String, label: String): SubMetric {
            val obj = root.optJSONObject(key)
            return SubMetric(
                name = label,
                score = (obj?.optInt("score", 68) ?: 68).coerceIn(0, 100),
                observation = obj?.optString("observation").orEmpty()
                    .ifBlank { "Observe balance and rhythm through this phase." }
            )
        }

        val isValidSwing = root.optBoolean("isValidSwing", true)

        val phaseObj = root.optJSONObject("phaseTimestampsSeconds")
        val aiPhaseSec = if (phaseObj != null &&
            phaseObj.has("readySec") &&
            phaseObj.has("coilSec") &&
            phaseObj.has("lagSec") &&
            phaseObj.has("contactSec") &&
            phaseObj.has("finishSec")
        ) {
            listOf(
                phaseObj.optDouble("readySec", -1.0),
                phaseObj.optDouble("coilSec", -1.0),
                phaseObj.optDouble("lagSec", -1.0),
                phaseObj.optDouble("contactSec", -1.0),
                phaseObj.optDouble("finishSec", -1.0)
            ).takeIf { list -> list.all { it >= 0.0 && !it.isNaN() && !it.isInfinite() } }
                ?: emptyList()
        } else {
            emptyList()
        }

        val parsedCheckpointsById = mutableMapOf<String, SwingCheckpoint>()
        val cpArr = root.optJSONArray("checkpoints")
        if (cpArr != null) {
            for (idx in 0 until cpArr.length()) {
                val obj = cpArr.optJSONObject(idx) ?: continue
                val id = obj.optString("id").trim()
                val spec = CHECKPOINT_SPEC_MAP[id] ?: continue
                val rating = parseCheckpointRating(obj.optString("rating"))
                val label = obj.optString("label").trim().ifBlank { spec.defaultLabel }
                val note = obj.optString("note").trim()
                parsedCheckpointsById[id] = SwingCheckpoint(
                    id = id,
                    pillar = spec.pillar,
                    label = label,
                    rating = rating,
                    note = note
                )
            }
        }
        val orderedCheckpoints = CHECKPOINT_SPECS.map { spec ->
            parsedCheckpointsById[spec.id] ?: SwingCheckpoint(
                id = spec.id,
                pillar = spec.pillar,
                label = spec.defaultLabel,
                rating = if (isValidSwing) 1 else 0,
                note = ""
            )
        }

        val strengthsArr = root.optJSONArray("strengths")
        val strengths = if (strengthsArr != null) {
            (0 until strengthsArr.length()).mapNotNull { idx ->
                strengthsArr.optString(idx).takeIf { it.isNotBlank() }
            }
        } else {
            emptyList()
        }

        val improvementsArr = root.optJSONArray("improvements")
        val improvements = if (improvementsArr != null) {
            (0 until improvementsArr.length()).map { idx ->
                val obj = improvementsArr.getJSONObject(idx)
                ImprovementSuggestion(
                    title = obj.optString("title", "Refine Swing Timing"),
                    priority = obj.optString("priority", "Medium"),
                    issue = obj.optString("issue", ""),
                    coachingCue = obj.optString("coachingCue", ""),
                    targetMetric = obj.optString("targetMetric", "Contact Point")
                )
            }
        } else {
            emptyList()
        }

        val drillsArr = root.optJSONArray("personalizedDrills")
        val drills = if (drillsArr != null) {
            (0 until drillsArr.length()).map { idx ->
                val obj = drillsArr.getJSONObject(idx)
                val stepsArr = obj.optJSONArray("steps")
                val steps = if (stepsArr != null) {
                    (0 until stepsArr.length()).mapNotNull { sIdx ->
                        stepsArr.optString(sIdx).takeIf { it.isNotBlank() }
                    }
                } else {
                    emptyList()
                }
                GeneratedDrill(
                    title = obj.optString("title", "Shadow Swing Tempo Drill"),
                    focusArea = obj.optString("focusArea", "Swing Path"),
                    durationMinutes = obj.optInt("durationMinutes", 10).coerceIn(3, 45),
                    repsOrSets = obj.optString("repsOrSets", "3 sets x 12 swings"),
                    difficulty = obj.optString("difficulty", "Intermediate"),
                    equipment = obj.optString("equipment", "Racket & court space"),
                    steps = steps,
                    successCriteria = obj.optString("successCriteria", "Smooth acceleration through contact.")
                )
            }
        } else {
            emptyList()
        }

        return ParsedCoachPass(
            isValidSwing = isValidSwing,
            detectedStroke = root.optString("detectedStroke", "Tennis Swing"),
            summary = root.optString("summary", ""),
            anchorComparisonNote = root.optString("anchorComparisonNote", "").trim(),
            rawStance = parseSubMetric("stanceAndBalance", PILLAR_STANCE),
            rawUnitTurn = parseSubMetric("unitTurnAndCoil", PILLAR_COIL),
            rawSwingPath = parseSubMetric("swingPathAndLag", PILLAR_LAG),
            rawContact = parseSubMetric("contactPoint", PILLAR_CONTACT),
            rawFollowThrough = parseSubMetric("followThroughAndRecovery", PILLAR_FINISH),
            checkpoints = orderedCheckpoints,
            strengths = strengths,
            improvements = improvements,
            personalizedDrills = drills,
            phaseTimestampsSeconds = aiPhaseSec
        )
    }

    companion object {
        const val PILLAR_STANCE = "Stance & Balance"
        const val PILLAR_COIL = "Unit Turn & Coil"
        const val PILLAR_LAG = "Swing Path & Lag"
        const val PILLAR_CONTACT = "Contact Point"
        const val PILLAR_FINISH = "Follow-Through"

        internal data class CheckpointSpec(
            val id: String,
            val pillar: String,
            val defaultLabel: String
        )

        internal val CHECKPOINT_SPECS = listOf(
            CheckpointSpec("stance_load", PILLAR_STANCE, "Athletic Base & Load"),
            CheckpointSpec("kinetic_drive", PILLAR_STANCE, "Upward Leg Drive"),
            CheckpointSpec("prep_poise", PILLAR_COIL, "Toss & Trophy Poise"),
            CheckpointSpec("coil_shape", PILLAR_COIL, "Trophy Arm & Coil"),
            CheckpointSpec("racket_drop", PILLAR_LAG, "Racket Drop Depth"),
            CheckpointSpec("whip_path", PILLAR_LAG, "Upward Whip & Path"),
            CheckpointSpec("contact_reach", PILLAR_CONTACT, "Contact Extension"),
            CheckpointSpec("contact_balance", PILLAR_CONTACT, "Contact Balance"),
            CheckpointSpec("finish_wrap", PILLAR_FINISH, "Cross-Body Wrap"),
            CheckpointSpec("landing_recovery", PILLAR_FINISH, "Landing & Recovery")
        )

        private val CHECKPOINT_SPEC_MAP = CHECKPOINT_SPECS.associateBy { it.id }

        fun parseCheckpointRating(raw: String?): Int = when (raw?.trim()?.lowercase()) {
            "strong" -> 3
            "solid" -> 2
            "developing" -> 1
            "needswork", "needs_work", "needs work", "flawed" -> 0
            else -> 1
        }

        /**
         * Smooth, cliff-free pillar scoring derived directly from its 2 checkpoints' consensus rating sum (0.0..6.0).
         * On the 4-tier anti-inflation scale (0=NeedsWork, 1=Developing, 2=Solid, 3=Strong):
         * - Sum 0 (0+0) -> ~40 (36..44)   - Sum 1 (0+1) -> ~49 (44..53)
         * - Sum 2 (1+1) -> ~57 (53..62)   - Sum 3 (1+2) -> ~66 (61..71)
         * - Sum 4 (2+2) -> ~75 (70..79)   - Sum 5 (2+3) -> ~83 (79..88)
         * - Sum 6 (3+3) -> ~92 (87..96)
         * Every 1-step change on one checkpoint shifts that pillar by ~8.7 pts (~1.7 pts overall), eliminating cliffs.
         */
        fun scorePillarFromCheckpoints(
            checkpointSum: Double,
            rawModelScore: Double,
            isValidSwing: Boolean
        ): Int {
            if (!isValidSwing) {
                return rawModelScore.roundToInt().coerceIn(0, 38)
            }
            val clampedSum = checkpointSum.coerceIn(0.0, 6.0)
            val center = 40.0 + (clampedSum / 6.0) * 52.0
            val minBand = (center - 4.5).roundToInt().coerceAtLeast(36)
            val maxBand = (center + 4.5).roundToInt().coerceAtMost(96)
            return rawModelScore.roundToInt().coerceIn(minBand, maxBand)
        }

        /**
         * Merges 1 or more deterministic AI passes into a single consensus AiSwingReport:
         * - Averages each checkpoint's rating across passes to eliminate single-run flip-flop jitter
         * - Derives every pillar score smoothly from its consensus checkpoints + averaged model score
         * - Preserves the primary (video+frames) pass's narrative, phase timestamps, improvements, and drills
         */
        internal fun buildConsensusReport(
            passes: List<ParsedCoachPass>,
            isServeHint: Boolean,
            hasReferenceAnchor: Boolean
        ): AiSwingReport {
            val primary = passes.first()
            val isValidSwing = passes.any { it.isValidSwing }
            val isServe = isServeHint || primary.detectedStroke.contains("serve", ignoreCase = true)

            // Compute continuous consensus rating (0.0..3.0) for each of the 10 checkpoints
            val avgRatingsById = CHECKPOINT_SPECS.associate { spec ->
                val ratings = passes.mapNotNull { p -> p.checkpoints.firstOrNull { it.id == spec.id }?.rating }
                val avg = if (ratings.isNotEmpty()) ratings.average() else if (isValidSwing) 1.0 else 0.0
                spec.id to avg
            }

            val consensusCheckpoints = CHECKPOINT_SPECS.map { spec ->
                val primaryCp = primary.checkpoints.firstOrNull { it.id == spec.id }
                val avgRating = avgRatingsById[spec.id] ?: 1.0
                val displayRating = avgRating.roundToInt().coerceIn(0, 3)
                SwingCheckpoint(
                    id = spec.id,
                    pillar = spec.pillar,
                    label = primaryCp?.label?.ifBlank { spec.defaultLabel } ?: spec.defaultLabel,
                    rating = displayRating,
                    note = primaryCp?.note.orEmpty()
                )
            }

            fun pillarConsensusScore(
                cpId1: String,
                cpId2: String,
                selector: (ParsedCoachPass) -> SubMetric
            ): Int {
                val cpSum = (avgRatingsById[cpId1] ?: 1.0) + (avgRatingsById[cpId2] ?: 1.0)
                val avgRaw = passes.map { selector(it).score.toDouble() }.average()
                return scorePillarFromCheckpoints(
                    checkpointSum = cpSum,
                    rawModelScore = avgRaw,
                    isValidSwing = isValidSwing
                )
            }

            val stance = primary.rawStance.copy(
                score = pillarConsensusScore("stance_load", "kinetic_drive") { it.rawStance }
            )
            val unitTurn = primary.rawUnitTurn.copy(
                score = pillarConsensusScore("prep_poise", "coil_shape") { it.rawUnitTurn }
            )
            val swingPath = primary.rawSwingPath.copy(
                score = pillarConsensusScore("racket_drop", "whip_path") { it.rawSwingPath }
            )
            val contact = primary.rawContact.copy(
                score = pillarConsensusScore("contact_reach", "contact_balance") { it.rawContact }
            )
            val followThrough = primary.rawFollowThrough.copy(
                score = pillarConsensusScore("finish_wrap", "landing_recovery") { it.rawFollowThrough }
            )

            val computedOverall = computeCalibratedOverallScore(
                stanceScore = stance.score,
                unitTurnScore = unitTurn.score,
                swingPathScore = swingPath.score,
                contactScore = contact.score,
                followThroughScore = followThrough.score,
                isServe = isServe
            )

            val anchorNote = if (hasReferenceAnchor) {
                primary.anchorComparisonNote.ifBlank {
                    passes.firstOrNull { it.anchorComparisonNote.isNotBlank() }?.anchorComparisonNote.orEmpty()
                }
            } else {
                ""
            }

            return AiSwingReport(
                detectedStroke = primary.detectedStroke,
                overallScore = computedOverall,
                scoreTier = SwingGradeTier.fromScore(computedOverall).label,
                summary = primary.summary,
                stanceAndBalance = stance,
                unitTurnAndCoil = unitTurn,
                swingPathAndLag = swingPath,
                contactPoint = contact,
                followThroughAndRecovery = followThrough,
                strengths = primary.strengths,
                improvements = primary.improvements,
                personalizedDrills = primary.personalizedDrills,
                phaseTimestampsSeconds = primary.phaseTimestampsSeconds,
                checkpoints = consensusCheckpoints,
                anchorComparisonNote = anchorNote
            )
        }

        /**
         * Computes the overall score deterministically from the 5 biomechanics pillars so the
         * headline number always matches the visible checkpoints and pillars.
         */
        fun computeCalibratedOverallScore(
            stanceScore: Int,
            unitTurnScore: Int,
            swingPathScore: Int,
            contactScore: Int,
            followThroughScore: Int,
            isServe: Boolean
        ): Int {
            val weighted = if (isServe) {
                stanceScore * 0.18 +
                    unitTurnScore * 0.22 +
                    swingPathScore * 0.22 +
                    contactScore * 0.20 +
                    followThroughScore * 0.18
            } else {
                (stanceScore + unitTurnScore + swingPathScore + contactScore + followThroughScore) / 5.0
            }
            return weighted.roundToInt().coerceIn(0, 100)
        }
    }
}
