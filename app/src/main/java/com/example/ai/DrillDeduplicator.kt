package com.example.ai

import com.example.data.GeneratedDrill
import com.example.data.TrainingDrill
import com.example.ui.components.DrillMotionNuance
import com.example.ui.components.IdealFormTopic
import com.example.ui.components.resolveIdealFormSpecForDrill

data class DrillReconciliationResult(
    val newDrillsToInsert: List<GeneratedDrill>,
    val masteredDrillsToReactivate: List<Pair<TrainingDrill, GeneratedDrill>>
)

/**
 * Reconciles newly generated drills against drills already in the player's list:
 * - Matching an ACTIVE drill -> skipped (keeps current progress, never adds a duplicate).
 * - Matching a MASTERED drill -> reactivated & reset to Active (instead of duplicating or dropping it).
 * - Distinct new drill / distinct mechanical nuance -> inserted as a new Active drill.
 */
object DrillDeduplicator {

    private val FILLER_WORDS = setOf(
        "drill", "drills", "work", "flow", "exercise", "practice", "routine",
        "session", "training", "tennis", "stroke", "swing", "the", "and", "for",
        "with", "into", "from", "your", "of", "to", "in", "on", "a", "an", "rep", "reps"
    )

    private data class DrillSignature(
        val canonicalTitle: String,
        val topic: IdealFormTopic,
        val nuance: DrillMotionNuance,
        val isServe: Boolean,
        val titleTokens: Set<String>,
        val combinedTokens: Set<String>,
        val instructionTokens: Set<String>
    )

    fun reconcileWithExistingDrills(
        candidates: List<GeneratedDrill>,
        existingDrills: List<TrainingDrill>
    ): DrillReconciliationResult {
        val activeSignatures = existingDrills
            .filter { !it.isMastered }
            .map { signatureFor(it) }
            .toMutableList()

        val remainingMastered = existingDrills
            .filter { it.isMastered }
            .map { it to signatureFor(it) }
            .toMutableList()

        val newToInsert = mutableListOf<GeneratedDrill>()
        val masteredToReactivate = mutableListOf<Pair<TrainingDrill, GeneratedDrill>>()

        for (candidate in candidates) {
            val sig = signatureFor(candidate)

            // 1. Already active (or already accepted/reactivated in this batch) -> skip duplicate
            if (activeSignatures.any { existing -> isIdenticalOrDuplicate(sig, existing) }) {
                continue
            }

            // 2. Previously mastered, but latest evaluation says it still needs work -> reactivate & reset
            val masteredIdx = remainingMastered.indexOfFirst { (_, masteredSig) ->
                isIdenticalOrDuplicate(sig, masteredSig)
            }
            if (masteredIdx >= 0) {
                val (masteredDrill, masteredSig) = remainingMastered.removeAt(masteredIdx)
                masteredToReactivate += masteredDrill to candidate
                activeSignatures += masteredSig
                activeSignatures += sig
                continue
            }

            // 3. Brand-new distinct drill -> insert
            newToInsert += candidate
            activeSignatures += sig
        }

        return DrillReconciliationResult(
            newDrillsToInsert = newToInsert,
            masteredDrillsToReactivate = masteredToReactivate
        )
    }

    fun filterDistinctNewDrills(
        candidates: List<GeneratedDrill>,
        existingDrills: List<TrainingDrill>
    ): List<GeneratedDrill> = reconcileWithExistingDrills(candidates, existingDrills).newDrillsToInsert

    internal fun areNearDuplicates(a: GeneratedDrill, b: TrainingDrill): Boolean =
        isIdenticalOrDuplicate(signatureFor(a), signatureFor(b))

    private fun signatureFor(drill: GeneratedDrill): DrillSignature {
        val tempDomain = TrainingDrill(
            id = 0L,
            analysisId = 0L,
            title = drill.title,
            focusArea = drill.focusArea,
            durationMinutes = drill.durationMinutes,
            repsOrSets = drill.repsOrSets,
            difficulty = drill.difficulty,
            equipment = drill.equipment,
            steps = drill.steps,
            successCriteria = drill.successCriteria,
            completedSessions = 0,
            targetSessions = 3,
            isMastered = false,
            createdAtMillis = 0L
        )
        return signatureFor(tempDomain)
    }

    private fun signatureFor(drill: TrainingDrill): DrillSignature {
        val titleLower = drill.title.lowercase().trim()
        val combinedText = "$titleLower ${drill.focusArea.lowercase()}"
        val instructionText = "${drill.steps.joinToString(" ")} ${drill.successCriteria}"
        val spec = resolveIdealFormSpecForDrill(drill)
        val isServe = combinedText.contains("serve") ||
            combinedText.contains("toss") ||
            spec.topic == IdealFormTopic.SERVE_TROPHY ||
            spec.topic == IdealFormTopic.SERVE_FOLLOW_THROUGH

        val canonicalWords = tokenizeRaw(titleLower).filterNot {
            it == "drill" || it == "drills" || it == "exercise" || it == "routine"
        }

        return DrillSignature(
            canonicalTitle = canonicalWords.joinToString(" "),
            topic = spec.topic,
            nuance = spec.nuance,
            isServe = isServe,
            titleTokens = meaningfulTokens(titleLower),
            combinedTokens = meaningfulTokens(combinedText),
            instructionTokens = meaningfulTokens(instructionText)
        )
    }

    private fun isIdenticalOrDuplicate(a: DrillSignature, b: DrillSignature): Boolean {
        // 1. Exact canonical title match (regardless of punctuation or trailing "Drill")
        if (a.canonicalTitle.isNotEmpty() && a.canonicalTitle == b.canonicalTitle) return true

        // 2. Different stroke category or base biomechanical topic -> distinct
        if (a.topic != b.topic || a.isServe != b.isServe) return false

        // 3. Same dedicated mechanical nuance on the same stroke & topic -> duplicate!
        //    (e.g., two Target Box Ball Toss drills, two Kneeling Toss & Catch drills,
        //    two Trophy Pose Hold drills, or two Continuous Serve Release drills)
        if (a.nuance != DrillMotionNuance.NONE && a.nuance == b.nuance) return true

        // 4. Two genuinely different explicit nuances (e.g., Target Box Toss vs Kneeling Toss & Catch,
        //    or Trophy Pose Hold vs Step-In Leg Drive, or Mirror Check vs Continuous Release)
        //    remain distinct unless their steps/instructions are basically identical.
        val instructionsIdentical = a.instructionTokens.size >= 4 &&
            b.instructionTokens.size >= 4 &&
            jaccard(a.instructionTokens, b.instructionTokens) >= 0.55f
        if (instructionsIdentical) return true

        if (a.nuance != DrillMotionNuance.NONE && b.nuance != DrillMotionNuance.NONE && a.nuance != b.nuance) {
            return false
        }

        // 5. Fallback token overlap for generic (NONE) nuance drills on the same topic & stroke
        val titleSimilarity = jaccard(a.titleTokens, b.titleTokens)
        if (titleSimilarity >= 0.50f) return true

        val combinedSimilarity = jaccard(a.combinedTokens, b.combinedTokens)
        return combinedSimilarity >= 0.45f
    }

    private fun tokenizeRaw(text: String): List<String> =
        text.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }

    private fun meaningfulTokens(text: String): Set<String> =
        tokenizeRaw(text)
            .filter { it.length >= 2 && it !in FILLER_WORDS }
            .toSet()

    private fun jaccard(a: Set<String>, b: Set<String>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val intersection = a.intersect(b).size
        val union = a.union(b).size
        return if (union == 0) 0f else intersection.toFloat() / union.toFloat()
    }
}
