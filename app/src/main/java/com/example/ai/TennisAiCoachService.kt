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
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SerializationException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

private const val TAG = "TennisAiCoachService"
private const val PRIMARY_VIDEO_TIMEOUT_MS = 26_000L
private const val PRIMARY_FRAMES_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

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
 * High-res side-by-side comparison pairs + saved scores from the player's pinned Baseline Anchor session.
 * IMPORTANT: Saved baseline scores are NEVER shown to the AI prompt (eliminating anchoring/copying bias);
 * instead Gemini compares LEFT (Baseline) vs RIGHT (New Swing) blindly and outputs structured phase deltas,
 * which are calibrated deterministically against the baseline's saved scores in code.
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
    val comparisonPairs: List<PhaseComparisonPair>
)

/**
 * Blind side-by-side visual comparison deltas (-2=MuchWorse, -1=Worse, 0=Similar, +1=Better, +2=MuchBetter)
 * observed directly from the 4 high-res LEFT (Baseline) vs RIGHT (New Swing) phase images.
 */
internal data class BaselinePhaseDeltas(
    val stanceDelta: Int,
    val coilDelta: Int,
    val lagDelta: Int,
    val contactDelta: Int,
    val finishDelta: Int,
    val coilDiff: String = "",
    val lagDiff: String = "",
    val contactDiff: String = "",
    val finishDiff: String = ""
)

internal data class ParsedCoachPass(
    val isValidSwing: Boolean,
    val detectedStroke: String,
    val summary: String,
    val anchorComparisonNote: String,
    val baselineDeltas: BaselinePhaseDeltas? = null,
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
            "title" to Schema.string(description = "Short actionable fix title grounded in a specific mechanic visible in THIS single clip"),
            "priority" to Schema.string(description = "Priority: High, Medium, or Low"),
            "issue" to Schema.string(description = "Specific body/racket position actually observed in THIS single swing (NEVER mention variance across multiple repetitions)"),
            "coachingCue" to Schema.string(description = "Short, concrete physical cue to improve the observed position (never instruct something the player is already visibly doing well)"),
            "targetMetric" to Schema.string(description = "Exact matching biomechanics pillar (Stance & Balance, Unit Turn & Coil, Swing Path & Lag, Contact Point, or Follow-Through)")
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

    private val deltaValues = listOf("MuchWorse", "Worse", "Similar", "Better", "MuchBetter")

    private val baselineComparisonSchema = Schema.obj(
        properties = mapOf(
            "stanceDelta" to Schema.enumeration(
                values = deltaValues,
                description = "How RIGHT (New Swing) stance width, knee bend, and upward leg drive compare to LEFT (Baseline)"
            ),
            "coilDelta" to Schema.enumeration(
                values = deltaValues,
                description = "How RIGHT (New Swing) Trophy pose / hitting-elbow bend angle compares to LEFT (Baseline)"
            ),
            "lagDelta" to Schema.enumeration(
                values = deltaValues,
                description = "How RIGHT (New Swing) behind-the-back racket drop depth compares to LEFT (Baseline)"
            ),
            "contactDelta" to Schema.enumeration(
                values = deltaValues,
                description = "How RIGHT (New Swing) contact height, arm extension, and balance compare to LEFT (Baseline)"
            ),
            "finishDelta" to Schema.enumeration(
                values = deltaValues,
                description = "How RIGHT (New Swing) cross-body wrap and athletic forward landing compare to LEFT (Baseline)"
            ),
            "visualDiffSummary" to Schema.string(
                description = "1-2 concise user-facing sentences comparing this swing vs your baseline in Trophy elbow bend, racket drop depth, and finish (do NOT say 'on the left' or 'on the right')"
            )
        )
    )

    private val swingReportSchema = Schema.obj(
        properties = mapOf(
            "isValidSwing" to Schema.boolean(description = "True if a real tennis swing is clearly visible; false if only camera setup, walking, or cropped non-swing footage"),
            "detectedStroke" to Schema.string(description = "Detected tennis stroke, e.g. Serve, Topspin Forehand, Backhand"),
            "phaseTimestampsSeconds" to phaseTimestampsSchema,
            "baselineComparison" to baselineComparisonSchema,
            "checkpoints" to Schema.array(
                items = checkpointSchema,
                description = "All 10 concrete biomechanical checkpoints (2 per pillar, one for each checkpoint id)"
            ),
            "anchorComparisonNote" to Schema.string(description = "If side-by-side Baseline comparison pairs were provided, 1-2 factual user-facing sentences comparing 'this swing' vs 'your baseline' without saying 'on the left/right'; otherwise empty string"),
            "overallScore" to Schema.integer(description = "Overall biomechanics score from 0 to 100"),
            "scoreTier" to Schema.string(description = "Skill grade: Novice (0-39), Recreational (40-54), Intermediate (55-64), Intermediate Club (65-72), Competitive Club (73-79), Advanced Competitive (80-86), Tournament (87-93), or Pro Form (94-100)"),
            "summary" to Schema.string(description = "Concise 2-sentence overall coaching assessment matching the actual score tier (never call a 65-79 club serve 'tournament-level' or 'pro-level')"),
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
                description = "2 to 3 concrete improvements tied strictly to the lowest-rated checkpoints visible in THIS single clip"
            ),
            "personalizedDrills" to Schema.array(
                items = drillSchema,
                description = "3 mechanically DISTINCT personalized drills, each targeting a different biomechanics pillar"
            )
        ),
        optionalProperties = listOf("phaseTimestampsSeconds", "baselineComparison", "anchorComparisonNote")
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
            - lagSec: deepest Racket Drop / Lag slot (on serves: 0.10s–0.35s BEFORE contact, when hitting elbow is high and racket head hangs vertically downward behind the back—NEVER the same timestamp as contactSec!).
            - contactSec: true Ball Contact / peak overhead or forward extension (tossing arm already pulled down on serves).
            - finishSec: full cross-body Follow-Through & landing recovery after contact.

            STEP 2 — BLIND SIDE-BY-SIDE BASELINE COMPARISON (HIGHEST PRIORITY WHEN PROVIDED):
            If 4 side-by-side comparison images (LEFT = BASELINE, RIGHT = NEW SWING) are attached:
            - CRITICAL ANTI-BIAS RULE: Both sides show the SAME player on a similar court. NEVER assume they look the same! Inspect the actual joint geometry on LEFT vs RIGHT pixel-by-pixel!
            - COIL / TROPHY pair: Inspect the hitting arm on BOTH sides AND check BOTH Early Trophy and Peak Trophy freeze-frames of the new swing. A true bent-elbow Trophy holds the hitting elbow out to the side near shoulder height (~90°–115° L-shape). A straight-arm "flagpole" lift shoots the hitting hand and elbow high overhead with a nearly straight arm during the toss—NEVER call a straight-arm flagpole lift a "90-degree Trophy L-shape" and NEVER be fooled by the elbow folding right before the racket drop! Only rate coilDelta Better/MuchBetter when the new swing genuinely bends the hitting elbow cleaner during the core Trophy hold than baseline; if BOTH show a straight/high flagpole arm, coilDelta is Similar (or Worse if stiffer).
            - RACKET DROP / LAG pair: Inspect BOTH the LAG comparison card AND all chronological frames right before contact (fast, confident serves often hit their deepest vertical back-drop ~0.10s–0.15s before contact!). Judge drop depth from the DEEPEST vertical drop visible across ALL frames.
            - CONTACT pair: Compare overhead extension height, straightness of hitting arm, and upward body drive on LEFT vs RIGHT.
            - FINISH pair: If LEFT finishes standing straight upright flat-footed while RIGHT leans forward athletically onto the front leg with a cross-body arm wrap, RIGHT is MuchBetter!
            - Fill baselineComparison FIRST with specific visual evidence before scoring the 10 checkpoints, and summarize the real visual differences in anchorComparisonNote (if no comparison pairs were provided, return "").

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
            - NeedsWork (0): Missing or clearly flawed mechanic (e.g., straight/stiff hitting arm held straight up in Trophy without an athletic elbow bend; no behind-the-back racket drop / horizontal frying-pan push; low cramped bent-elbow contact; standing straight upright flat-footed with feet together or stopping on the hitting side).
            - Developing (1): Basic recreational attempt with clear mechanical leaks (e.g., rushed Trophy, shallow behind-the-head drop, stiff narrow stance with zero forward transfer, slightly cramped/off-balance contact, partial upright follow-through). This is the honest rating for developing/recreational mechanics!
            - Solid (2): Clean, repeatable club-level mechanics (balanced grounded stance & smooth forward transfer, genuine bent-elbow Trophy hold, real vertical behind-the-back drop, tall contact reach, clear cross-body wrap).
            - Strong (3): Athletic, patient, deeply sequenced competitive mechanics (deep leg load & upward drive, patient ~90°–120° L-shaped bent-elbow Trophy with shoulder tilt, deep vertical back-scratch racket drop, tall extended overhead contact, full cross-body wrap landing balanced on the front leg).

            Return EXACTLY ONE entry for each of the 10 IDs:
            1. stance_load (Stance & Balance): Athletic base & knee/hip load during preparation (a wide, confident, balanced grounded stance earns Solid even without a jump!).
            2. kinetic_drive (Stance & Balance): Smooth ground-up leg drive & forward weight transfer into the hit (a confident grounded serve with clean forward transfer earns Solid; a small jump/upward launch only separates Strong from Solid—do NOT heavily penalize a confident grounded coached serve just for keeping feet planted!).
            3. prep_poise (Unit Turn & Coil): Controlled toss height, confident rhythm, and unhurried Trophy hold (serve) or early shoulder turn (groundstroke).
            4. coil_shape (Unit Turn & Coil): Athletic bent-elbow Trophy L-shape & shoulder tilt inspected across BOTH Early Trophy and Peak Trophy frames (if the hitting arm shoots nearly straight up overhead like a flagpole during Trophy lift—even if the elbow later folds right before the drop—rate NeedsWork or Developing, NEVER Solid/Strong! Conversely, a clean ~90°–115° bent elbow held out to the side near shoulder height IS Solid or Strong!).
            5. racket_drop (Swing Path & Lag): Deepest behind-the-back racket drop visible across ALL pre-contact frames (if ANY frame right before contact shows the elbow high with the racket head hanging vertically straight down behind the back, rate Solid or Strong!).
            6. whip_path (Swing Path & Lag): Smooth elbow-led upward whip / low-to-high acceleration vs stiff pushing motion.
            7. contact_reach (Contact Point): Tall overhead reach / clean out-in-front contact extension (low cramped contact is NeedsWork/Developing!).
            8. contact_balance (Contact Point): Head stability, upward alignment, and athletic balance at contact.
            9. finish_wrap (Follow-Through): Complete cross-body / over-shoulder racket wrap across the opposite side (standing upright or stopping early is NeedsWork/Developing!).
            10. landing_recovery (Follow-Through): Controlled forward landing on front leg and athletic recovery vs flat-footed upright finish.

            Keep each pillar's score aligned with its two checkpoints (sum 0..6):
            - Sum 0 (0+0): 36–44 | Sum 1 (0+1): 44–53 | Sum 2 (1+1): 53–62 | Sum 3 (1+2): 61–71 | Sum 4 (2+2): 70–79 | Sum 5 (2+3): 79–88 | Sum 6 (3+3): 87–96.

            STEP 5 — STRICT SINGLE-CLIP IMPROVEMENT & COPY RULES:
            - This video shows ONE single swing—NEVER mention "variance across repetitions", "inconsistency across serves", or anything impossible to see in a single clip!
            - Tie every improvement suggestion directly to the player's lowest-rated checkpoints or a specific visible opportunity in THIS clip (e.g., adding upward leg drive off the court if grounded, deepening shoulder tilt, reaching higher at contact, or stepping further into the court on landing).
            - Never give a coaching cue telling the player to do something they are ALREADY visibly doing well in the frames (e.g., do not tell them to straighten their tossing arm if their tossing arm is already straight!).
            - Match targetMetric accurately to the pillar of that fix (e.g., toss/trophy fixes -> "Unit Turn & Coil"; leg drive -> "Stance & Balance"; racket drop -> "Swing Path & Lag").
            - In anchorComparisonNote and visualDiffSummary, speak naturally to the player using "this swing" vs "your baseline"—NEVER write "on the left" or "on the right".
            - Keep the summary honest to the actual score tier (never call a 65–79 club serve "tournament-level").
            - Write all coaching notes and cues in plain, visual everyday language. Always return 3 mechanically distinct drills targeting 3 different pillars.
            """.trimIndent()
        )
    }

    private val primaryModel by lazy {
        buildModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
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
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = coachSystemInstruction
        )
    }

    private fun isStreamOrDecodeFailure(t: Throwable): Boolean {
        return generateSequence(t) { it.cause }.any { cause ->
            if (cause is SerializationException || cause is ResponseStoppedException || cause is org.json.JSONException) {
                return@any true
            }
            val name = cause::class.java.simpleName.lowercase()
            val msg = cause.message.orEmpty().lowercase()
            "serialization" in name ||
                "jsondecoding" in name ||
                "expected end of" in msg ||
                "json input:" in msg ||
                "had 'eof'" in msg ||
                "end of input" in msg ||
                "unexpected end" in msg ||
                "connection reset" in msg
        }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException || isStreamOrDecodeFailure(e)) {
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

        val hasComparisonPairs = referenceAnchor != null && referenceAnchor.comparisonPairs.isNotEmpty()
        // Keep total image count compact (~13 images max) while ALWAYS preserving BOTH Early & Peak Trophy frames
        // (indices 1 & 2, so straight-arm flagpole lifts are never hidden), dense pre-contact racket-drop frames
        // (indices 3, 4, 5 cover -320ms, -220ms, -130ms before contact), and full cross-body finish (index 10).
        val selectedKeyFrames = if (hasComparisonPairs && preparedVideo.keyFrames.size > 9) {
            val frames = preparedVideo.keyFrames
            val targetIndices = listOf(0, 1, 2, 3, 4, 5, 7, 10, frames.lastIndex).distinct().filter { it in frames.indices }
            targetIndices.map { frames[it] }
        } else {
            preparedVideo.keyFrames
        }

        val hasTrimmedVideo = preparedVideo.trimmedVideoClipBytes != null &&
            preparedVideo.trimmedVideoClipBytes.isNotEmpty()
        val videoSpanNote = if (hasTrimmedVideo && preparedVideo.trimmedClipStartSec != null && preparedVideo.trimmedClipEndSec != null) {
            String.format(
                Locale.US,
                "Attached active-swing video clip covers %.2fs to %.2fs of the original video (use the original video timestamps shown on the frame badges when filling phaseTimestampsSeconds).",
                preparedVideo.trimmedClipStartSec,
                preparedVideo.trimmedClipEndSec
            )
        } else {
            null
        }

        // BLIND side-by-side prompt: deliberately omits baseline scores/checkpoints to eliminate LLM anchoring bias!
        val comparisonIntroText = if (hasComparisonPairs) {
            buildString {
                appendLine("BLIND SIDE-BY-SIDE VISUAL COMPARISON (LEFT = BASELINE, RIGHT = NEW SWING):")
                appendLine("- Below are ${referenceAnchor!!.comparisonPairs.size} high-resolution side-by-side comparison cards for the same player.")
                appendLine("- Do NOT assume LEFT and RIGHT are similar! Inspect elbow bend in COIL, racket depth in LAG, extension in CONTACT, and lean/wrap in FINISH.")
                appendLine("- Fill baselineComparison honestly based ONLY on the visual body-geometry differences you see between LEFT and RIGHT.")
            }
        } else {
            null
        }

        val headerText = buildString {
            if (hasTrimmedVideo) {
                appendLine("Analyze the NEW swing using the attached active-swing MP4 clip AND these ${selectedKeyFrames.size} chronological full-body freeze-frames covering active swing window $windowSummary:")
                videoSpanNote?.let { appendLine("- $it") }
            } else {
                appendLine("Analyze the NEW swing using these ${selectedKeyFrames.size} chronological full-body freeze-frames covering active swing window $windowSummary:")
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
            appendLine("Evaluate every phase objectively. Return exact phaseTimestampsSeconds, baselineComparison (when comparison cards are shown), all 10 checkpoints, anchorComparisonNote, 2–3 concrete strengths, 2–3 priority fixes, and 3 clearly distinct personalized drills.")
        }

        val framesOnlyContent = content {
            if (hasComparisonPairs && comparisonIntroText != null) {
                text(comparisonIntroText)
                referenceAnchor!!.comparisonPairs.forEach { pair ->
                    text("SIDE-BY-SIDE ${pair.phaseTitle} (LEFT = BASELINE | RIGHT = NEW SWING):")
                    inlineData(pair.jpegBytes, "image/jpeg")
                }
                text("--- CHRONOLOGICAL FREEZE-FRAMES OF THE NEW SWING ---")
            }
            text(headerText)
            selectedKeyFrames.forEach { frame ->
                text(String.format(Locale.US, "Frame #%d (%.2fs):", frame.index, frame.timeSec))
                inlineData(frame.jpegBytes, "image/jpeg")
            }
            text(footerText)
        }

        val primaryContent = if (hasTrimmedVideo) {
            val clipBytes = preparedVideo.trimmedVideoClipBytes!!
            content {
                if (hasComparisonPairs && comparisonIntroText != null) {
                    text(comparisonIntroText)
                    referenceAnchor!!.comparisonPairs.forEach { pair ->
                        text("SIDE-BY-SIDE ${pair.phaseTitle} (LEFT = BASELINE | RIGHT = NEW SWING):")
                        inlineData(pair.jpegBytes, "image/jpeg")
                    }
                    text("--- FULL MOTION & FRAMES OF THE NEW SWING ---")
                }
                text(headerText)
                text("Active-swing MP4 clip of the NEW swing:")
                inlineData(clipBytes, "video/mp4")
                text("Chronological freeze-frames of the NEW swing with exact original video timestamps:")
                selectedKeyFrames.forEach { frame ->
                    text(String.format(Locale.US, "Frame #%d (%.2fs):", frame.index, frame.timeSec))
                    inlineData(frame.jpegBytes, "image/jpeg")
                }
                text(footerText)
            }
        } else {
            framesOnlyContent
        }

        val totalFramesKb = selectedKeyFrames.sumOf { it.jpegBytes.size } / 1024
        val clipKb = (preparedVideo.trimmedVideoClipBytes?.size ?: 0) / 1024
        val pairsKb = (referenceAnchor?.comparisonPairs?.sumOf { it.jpegBytes.size } ?: 0) / 1024
        Log.d(
            TAG,
            "Starting deterministic swing analysis (${selectedKeyFrames.size} frames=$totalFramesKb KB, " +
                "trimmed MP4=$clipKb KB, comparisonPairs=${referenceAnchor?.comparisonPairs?.size ?: 0} ($pairsKb KB), window=$windowSummary)"
        )

        val isServeHint = phases.detectedServeLike || requestedStroke.contains("serve", ignoreCase = true)

        return try {
            val pass = withContext(Dispatchers.IO) {
                executeAnalysisWithFailover(
                    primaryContent = primaryContent,
                    framesOnlyContent = framesOnlyContent,
                    hasInlineVideo = hasTrimmedVideo
                )
            }
            buildConsensusReport(
                passes = listOf(pass),
                isServeHint = isServeHint,
                referenceAnchor = referenceAnchor,
                hasVerifiedFlagpoleTrophy = phases.telemetry?.hasVerifiedFlagpoleTrophy == true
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
     * Executes deterministic inference on gemini-4-hydrogen (ThinkingLevel.LOW, temperature=0.0) without
     * firing redundant concurrent uploads that congest mobile uplinks:
     * 1. If a compact MP4 clip is attached, try MP4 + key frames (26s budget). If upload/video times out
     *    or hits a payload issue, immediately retry gemini-4-hydrogen with lightweight key frames only (25s).
     * 2. On transient overload, quota, or timeout on primary, fail over to gemini-3.5-flash-lite (35s).
     */
    private suspend fun executeAnalysisWithFailover(
        primaryContent: Content,
        framesOnlyContent: Content,
        hasInlineVideo: Boolean
    ): ParsedCoachPass {
        var lastError: Exception? = null
        var sawStreamDecodeError = false

        if (hasInlineVideo) {
            try {
                val json = withTimeout(PRIMARY_VIDEO_TIMEOUT_MS) {
                    streamModelResponse(primaryModel, primaryContent)
                }
                return parseSinglePass(json)
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                Log.w(TAG, "Primary MP4+frames call timed out after ${PRIMARY_VIDEO_TIMEOUT_MS}ms; retrying lightweight frames-only")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message.orEmpty().lowercase()
                val isVideoPayloadIssue = ("413" in msg || "payload" in msg || "video" in msg || "unsupported" in msg) &&
                    "app check" !in msg &&
                    "403" !in msg
                val isDecodeErr = isStreamOrDecodeFailure(e)
                if (isDecodeErr) sawStreamDecodeError = true
                if (!isTransientAiFailure(e) && !isVideoPayloadIssue) {
                    throw e
                }
                lastError = e
                Log.w(TAG, "Primary MP4+frames call failed (${buildCauseChain(e)}); continuing with fallback", e)
                if (!isVideoPayloadIssue && !isDecodeErr) {
                    // Transient model/quota error on primary: skip retrying primary and go straight to flash-lite fallback
                    currentCoroutineContext().ensureActive()
                    val fallbackJson = withTimeout(FALLBACK_TIMEOUT_MS) {
                        streamModelResponse(fastFallbackModel, framesOnlyContent)
                    }
                    return parseSinglePass(fallbackJson)
                }
            }
        }

        // Try lightweight frames-only (~350-450 KB) on primary gemini-4-hydrogen (ThinkingLevel.LOW).
        // If streaming previously hit an SSE chunk-cut/SerializationException, use unary generateContent() directly
        // so the full response arrives in one clean HTTP JSON body without SSE chunk framing issues.
        try {
            currentCoroutineContext().ensureActive()
            val json = withTimeout(PRIMARY_FRAMES_TIMEOUT_MS) {
                if (sawStreamDecodeError) {
                    generateUnaryResponse(primaryModel, framesOnlyContent)
                } else {
                    streamModelResponse(primaryModel, framesOnlyContent)
                }
            }
            return parseSinglePass(json)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            lastError = e
            Log.w(TAG, "Primary frames-only call timed out after ${PRIMARY_FRAMES_TIMEOUT_MS}ms; failing over to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val isDecodeErr = isStreamOrDecodeFailure(e)
            if (!isTransientAiFailure(e)) {
                throw e
            }
            lastError = e
            if (isDecodeErr && !sawStreamDecodeError) {
                // Retry primary once via unary generateContent() to bypass SSE stream chunk-splitting
                sawStreamDecodeError = true
                Log.w(TAG, "Primary stream hit SSE/JSON decode error (${buildCauseChain(e)}); retrying primary via unary generateContent")
                try {
                    currentCoroutineContext().ensureActive()
                    val unaryJson = withTimeout(PRIMARY_FRAMES_TIMEOUT_MS) {
                        generateUnaryResponse(primaryModel, framesOnlyContent)
                    }
                    return parseSinglePass(unaryJson)
                } catch (retryErr: CancellationException) {
                    if (retryErr is TimeoutCancellationException) {
                        currentCoroutineContext().ensureActive()
                        lastError = retryErr
                        Log.w(TAG, "Primary unary retry timed out; failing over to gemini-3.5-flash-lite", retryErr)
                    } else {
                        throw retryErr
                    }
                } catch (retryErr: Exception) {
                    if (!isTransientAiFailure(retryErr)) throw retryErr
                    lastError = retryErr
                    Log.w(TAG, "Primary unary retry failed (${buildCauseChain(retryErr)}); failing over to gemini-3.5-flash-lite", retryErr)
                }
            } else {
                Log.w(TAG, "Primary frames-only call hit transient failure (${buildCauseChain(e)}); failing over to gemini-3.5-flash-lite", e)
            }
        }

        currentCoroutineContext().ensureActive()
        Log.d(TAG, "Running fast fallback gemini-3.5-flash-lite after: ${lastError?.let { buildCauseChain(it) } ?: "timeout"}")
        val fallbackJson = withTimeout(FALLBACK_TIMEOUT_MS) {
            if (sawStreamDecodeError) {
                generateUnaryResponse(fastFallbackModel, framesOnlyContent)
            } else {
                streamModelResponse(fastFallbackModel, framesOnlyContent)
            }
        }
        return parseSinglePass(fallbackJson)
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

    private suspend fun generateUnaryResponse(
        model: GenerativeModel,
        requestContent: Content
    ): String {
        val text = model.generateContent(requestContent).text.orEmpty().trim()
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
        if (isStreamOrDecodeFailure(t)) {
            return "The AI response was cut short over the network. Please tap Re-analyze to try again."
        }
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

        val compObj = root.optJSONObject("baselineComparison")
        val baselineDeltas = if (compObj != null &&
            (compObj.has("coilDelta") || compObj.has("lagDelta") || compObj.has("finishDelta"))
        ) {
            val diffSummary = compObj.optString("visualDiffSummary", "").trim()
            BaselinePhaseDeltas(
                stanceDelta = parseComparisonDelta(compObj.optString("stanceDelta")),
                coilDelta = parseComparisonDelta(compObj.optString("coilDelta")),
                lagDelta = parseComparisonDelta(compObj.optString("lagDelta")),
                contactDelta = parseComparisonDelta(compObj.optString("contactDelta")),
                finishDelta = parseComparisonDelta(compObj.optString("finishDelta")),
                coilDiff = compObj.optString("coilDiff", "").trim().ifBlank { diffSummary },
                lagDiff = compObj.optString("lagDiff", "").trim(),
                contactDiff = compObj.optString("contactDiff", "").trim(),
                finishDiff = compObj.optString("finishDiff", "").trim()
            )
        } else {
            null
        }

        return ParsedCoachPass(
            isValidSwing = isValidSwing,
            detectedStroke = root.optString("detectedStroke", "Tennis Swing"),
            summary = root.optString("summary", ""),
            anchorComparisonNote = root.optString("anchorComparisonNote", "").trim(),
            baselineDeltas = baselineDeltas,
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

        fun parseComparisonDelta(raw: String?): Int = when (raw?.trim()?.lowercase()?.replace("_", "")?.replace(" ", "")) {
            "muchbetter" -> 2
            "better" -> 1
            "similar", "same" -> 0
            "worse" -> -1
            "muchworse" -> -2
            else -> 0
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
         * Smoothly calibrates a standalone pillar score against the pinned Baseline's saved pillar score using
         * the blind side-by-side visual delta (-2..+2), guaranteeing directional consistency WITHOUT harsh
         * ceiling cliffs when a borderline Similar vs Better call occurs.
         */
        fun calibratePillarAgainstBaseline(
            standaloneScore: Int,
            baselineScore: Int,
            delta: Int,
            isValidSwing: Boolean
        ): Int {
            if (!isValidSwing) return standaloneScore.coerceIn(0, 38)
            val clampedDelta = delta.coerceIn(-2, 2)
            val anchoredTarget = when (clampedDelta) {
                2 -> (baselineScore + 16).coerceIn(48, 95)
                1 -> (baselineScore + 8).coerceIn(44, 93)
                0 -> baselineScore.coerceIn(38, 94)
                -1 -> (baselineScore - 8).coerceIn(36, 90)
                else -> (baselineScore - 16).coerceIn(36, 86)
            }
            val anchorWeight = if (clampedDelta == 2 || clampedDelta == -2) 0.50 else 0.45
            val blended = (anchoredTarget * anchorWeight + standaloneScore * (1.0 - anchorWeight)).roundToInt()
            return when (clampedDelta) {
                2 -> blended.coerceIn((baselineScore + 10).coerceAtMost(95), 96)
                1 -> blended.coerceIn((baselineScore + 4).coerceAtMost(93), 95)
                0 -> blended.coerceIn(36, 96)
                -1 -> blended.coerceIn(36, (baselineScore - 4).coerceAtLeast(36))
                else -> blended.coerceIn(36, (baselineScore - 10).coerceAtLeast(36))
            }
        }

        /**
         * Merges 1 or more deterministic AI passes into a single calibrated AiSwingReport:
         * - Averages each checkpoint's rating across passes
         * - Derives every pillar score smoothly from its checkpoints + model score
         * - When a Baseline Anchor + blind side-by-side deltas are present, calibrates every pillar cleanly
         *   relative to the Baseline so visual improvements always register clearly without anchoring bias
         */
        internal fun buildConsensusReport(
            passes: List<ParsedCoachPass>,
            isServeHint: Boolean,
            referenceAnchor: ReferenceAnchorContext? = null,
            hasVerifiedFlagpoleTrophy: Boolean = false
        ): AiSwingReport {
            val primary = passes.first()
            val isValidSwing = passes.any { it.isValidSwing }
            val isServe = isServeHint || primary.detectedStroke.contains("serve", ignoreCase = true)
            val deltas = primary.baselineDeltas ?: passes.firstNotNullOfOrNull { it.baselineDeltas }
            val enforceFlagpoleCap = isServe && isValidSwing && hasVerifiedFlagpoleTrophy

            // Compute continuous consensus rating (0.0..3.0) for each of the 10 checkpoints
            val avgRatingsById = CHECKPOINT_SPECS.associate { spec ->
                val ratings = passes.mapNotNull { p -> p.checkpoints.firstOrNull { it.id == spec.id }?.rating }
                val rawAvg = if (ratings.isNotEmpty()) ratings.average() else if (isValidSwing) 1.0 else 0.0
                val cappedAvg = if (enforceFlagpoleCap && spec.id == "coil_shape") {
                    rawAvg.coerceAtMost(1.0)
                } else {
                    rawAvg
                }
                spec.id to cappedAvg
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
                baselinePillarScore: Int?,
                delta: Int?,
                selector: (ParsedCoachPass) -> SubMetric
            ): Int {
                val cpSum = (avgRatingsById[cpId1] ?: 1.0) + (avgRatingsById[cpId2] ?: 1.0)
                val avgRaw = passes.map { selector(it).score.toDouble() }.average()
                val standalone = scorePillarFromCheckpoints(
                    checkpointSum = cpSum,
                    rawModelScore = avgRaw,
                    isValidSwing = isValidSwing
                )
                return if (baselinePillarScore != null && delta != null) {
                    calibratePillarAgainstBaseline(
                        standaloneScore = standalone,
                        baselineScore = baselinePillarScore,
                        delta = delta,
                        isValidSwing = isValidSwing
                    )
                } else {
                    standalone
                }
            }

            val effectiveCoilDelta = if (enforceFlagpoleCap) {
                deltas?.coilDelta?.coerceAtMost(0)
            } else {
                deltas?.coilDelta
            }

            val stance = primary.rawStance.copy(
                score = pillarConsensusScore(
                    "stance_load",
                    "kinetic_drive",
                    referenceAnchor?.stanceScore,
                    deltas?.stanceDelta
                ) { it.rawStance }
            )
            val unitTurn = primary.rawUnitTurn.copy(
                score = pillarConsensusScore(
                    "prep_poise",
                    "coil_shape",
                    referenceAnchor?.unitTurnScore,
                    effectiveCoilDelta
                ) { it.rawUnitTurn }
            )
            val swingPath = primary.rawSwingPath.copy(
                score = pillarConsensusScore(
                    "racket_drop",
                    "whip_path",
                    referenceAnchor?.swingPathScore,
                    deltas?.lagDelta
                ) { it.rawSwingPath }
            )
            val contact = primary.rawContact.copy(
                score = pillarConsensusScore(
                    "contact_reach",
                    "contact_balance",
                    referenceAnchor?.contactScore,
                    deltas?.contactDelta
                ) { it.rawContact }
            )
            val followThrough = primary.rawFollowThrough.copy(
                score = pillarConsensusScore(
                    "finish_wrap",
                    "landing_recovery",
                    referenceAnchor?.followThroughScore,
                    deltas?.finishDelta
                ) { it.rawFollowThrough }
            )

            val computedOverall = computeCalibratedOverallScore(
                stanceScore = stance.score,
                unitTurnScore = unitTurn.score,
                swingPathScore = swingPath.score,
                contactScore = contact.score,
                followThroughScore = followThrough.score,
                isServe = isServe
            )

            val anchorNote = if (referenceAnchor != null) {
                primary.anchorComparisonNote.ifBlank {
                    passes.firstOrNull { it.anchorComparisonNote.isNotBlank() }?.anchorComparisonNote
                        ?: listOfNotNull(
                            deltas?.coilDiff?.takeIf { it.isNotBlank() },
                            deltas?.lagDiff?.takeIf { it.isNotBlank() },
                            deltas?.finishDiff?.takeIf { it.isNotBlank() }
                        ).take(2).joinToString(" ")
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
