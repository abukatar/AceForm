package com.example.data

import org.json.JSONArray
import org.json.JSONObject

data class SubMetric(
    val name: String,
    val score: Int,
    val observation: String
)

data class ImprovementSuggestion(
    val title: String,
    val priority: String,
    val issue: String,
    val coachingCue: String,
    val targetMetric: String
)

data class GeneratedDrill(
    val title: String,
    val focusArea: String,
    val durationMinutes: Int,
    val repsOrSets: String,
    val difficulty: String,
    val equipment: String,
    val steps: List<String>,
    val successCriteria: String
)

/**
 * Single transparent biomechanical checkpoint evaluated on a smooth 4-tier scale:
 * 0 = Needs Work, 1 = Developing, 2 = Solid, 3 = Strong.
 */
data class SwingCheckpoint(
    val id: String,
    val pillar: String,
    val label: String,
    val rating: Int,
    val note: String
) {
    val ratingLabel: String
        get() = when (rating.coerceIn(0, 3)) {
            3 -> "Strong"
            2 -> "Solid"
            1 -> "Developing"
            else -> "Needs Work"
        }
}

data class AiSwingReport(
    val detectedStroke: String,
    val overallScore: Int,
    val scoreTier: String,
    val summary: String,
    val stanceAndBalance: SubMetric,
    val unitTurnAndCoil: SubMetric,
    val swingPathAndLag: SubMetric,
    val contactPoint: SubMetric,
    val followThroughAndRecovery: SubMetric,
    val strengths: List<String>,
    val improvements: List<ImprovementSuggestion>,
    val personalizedDrills: List<GeneratedDrill>,
    val phaseTimestampsSeconds: List<Double> = emptyList(),
    val checkpoints: List<SwingCheckpoint> = emptyList(),
    val anchorComparisonNote: String = ""
)

enum class SwingGradeTier(
    val rank: Int,
    val label: String,
    val minScore: Int,
    val maxScore: Int,
    val description: String
) {
    NOVICE(
        rank = 1,
        label = "Novice",
        minScore = 0,
        maxScore = 39,
        description = "Building core grip, balance, and clean ball contact."
    ),
    RECREATIONAL(
        rank = 2,
        label = "Recreational",
        minScore = 40,
        maxScore = 54,
        description = "Developing rally rhythm and basic swing path consistency."
    ),
    INTERMEDIATE(
        rank = 3,
        label = "Intermediate",
        minScore = 55,
        maxScore = 64,
        description = "Steady rallies; refining knee bend, unit turn, and contact zone."
    ),
    INTERMEDIATE_CLUB(
        rank = 4,
        label = "Intermediate Club",
        minScore = 65,
        maxScore = 72,
        description = "Dependable club strokes; building torso coil, timing, and depth."
    ),
    COMPETITIVE_CLUB(
        rank = 5,
        label = "Competitive Club",
        minScore = 73,
        maxScore = 79,
        description = "Strong kinetic chain with purposeful pace, spin, and control."
    ),
    ADVANCED_COMPETITIVE(
        rank = 6,
        label = "Advanced Competitive",
        minScore = 80,
        maxScore = 86,
        description = "Explosive leg drive, clean racket lag, and aggressive recovery."
    ),
    TOURNAMENT(
        rank = 7,
        label = "Tournament",
        minScore = 87,
        maxScore = 93,
        description = "Match-hardened biomechanics with repeatable power and precision."
    ),
    PRO_FORM(
        rank = 8,
        label = "Pro Form",
        minScore = 94,
        maxScore = 100,
        description = "Tour-caliber sequencing, balance, and effortless acceleration."
    );

    val rangeText: String
        get() = "$minScore–$maxScore"

    val nextTier: SwingGradeTier?
        get() = entries.firstOrNull { it.rank == rank + 1 }

    companion object {
        fun fromScore(score: Int): SwingGradeTier {
            val clamped = score.coerceIn(0, 100)
            return entries.firstOrNull { clamped in it.minScore..it.maxScore } ?: INTERMEDIATE
        }
    }
}

data class SwingAnalysis(
    val id: Long,
    val createdAtMillis: Long,
    val strokeType: String,
    val handedness: String,
    val overallScore: Int,
    val scoreTier: String,
    val summary: String,
    val stanceScore: Int,
    val stanceNote: String,
    val unitTurnScore: Int,
    val unitTurnNote: String,
    val swingPathScore: Int,
    val swingPathNote: String,
    val contactScore: Int,
    val contactNote: String,
    val followThroughScore: Int,
    val followThroughNote: String,
    val strengths: List<String>,
    val improvements: List<ImprovementSuggestion>,
    val videoPath: String?,
    val videoDurationMs: Long,
    val phaseTimestampsMs: List<Long> = emptyList(),
    val isBaselineAnchor: Boolean = false,
    val checkpoints: List<SwingCheckpoint> = emptyList(),
    val anchorComparisonNote: String = ""
) {
    val gradeTier: SwingGradeTier
        get() = SwingGradeTier.fromScore(overallScore)

    val strokeFamily: String
        get() = normalizeStrokeFamily(strokeType)

    val subMetrics: List<SubMetric>
        get() = listOf(
            SubMetric("Stance & Balance", stanceScore, stanceNote),
            SubMetric("Unit Turn & Coil", unitTurnScore, unitTurnNote),
            SubMetric("Swing Path & Lag", swingPathScore, swingPathNote),
            SubMetric("Contact Point", contactScore, contactNote),
            SubMetric("Follow-Through", followThroughScore, followThroughNote)
        )
}

fun normalizeStrokeFamily(strokeType: String): String {
    val lower = strokeType.lowercase()
    return when {
        "serve" in lower || "overhead" in lower -> "Serve"
        "forehand" in lower -> "Forehand"
        "backhand" in lower -> "Backhand"
        "volley" in lower -> "Volley"
        else -> "General"
    }
}

data class TrainingDrill(
    val id: Long,
    val analysisId: Long,
    val title: String,
    val focusArea: String,
    val durationMinutes: Int,
    val repsOrSets: String,
    val difficulty: String,
    val equipment: String,
    val steps: List<String>,
    val successCriteria: String,
    val completedSessions: Int,
    val targetSessions: Int,
    val isMastered: Boolean,
    val createdAtMillis: Long
)

fun TrainingDrill.effectiveTargetSets(): Int {
    val prescribed = com.example.ai.DrillSetTargetParser.parsePrescribedSets(repsOrSets)
    return if (targetSessions == 5 && prescribed != 5) {
        prescribed.coerceAtLeast(1)
    } else {
        targetSessions.coerceAtLeast(1)
    }
}

object SwingJsonCodec {
    fun encodeStringList(items: List<String>): String {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        return arr.toString()
    }

    fun decodeStringList(json: String): List<String> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrDefault(emptyList())
    }

    fun encodeLongList(items: List<Long>): String {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        return arr.toString()
    }

    fun decodeLongList(json: String): List<Long> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { arr.getLong(it) }
        }.getOrDefault(emptyList())
    }

    fun encodeImprovements(items: List<ImprovementSuggestion>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("title", item.title)
                    put("priority", item.priority)
                    put("issue", item.issue)
                    put("coachingCue", item.coachingCue)
                    put("targetMetric", item.targetMetric)
                }
            )
        }
        return arr.toString()
    }

    fun decodeImprovements(json: String): List<ImprovementSuggestion> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                ImprovementSuggestion(
                    title = obj.optString("title"),
                    priority = obj.optString("priority", "Medium"),
                    issue = obj.optString("issue"),
                    coachingCue = obj.optString("coachingCue"),
                    targetMetric = obj.optString("targetMetric")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun encodeCheckpoints(items: List<SwingCheckpoint>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("pillar", item.pillar)
                    put("label", item.label)
                    put("rating", item.rating.coerceIn(0, 3))
                    put("note", item.note)
                }
            )
        }
        return arr.toString()
    }

    fun decodeCheckpoints(json: String): List<SwingCheckpoint> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                SwingCheckpoint(
                    id = obj.optString("id"),
                    pillar = obj.optString("pillar"),
                    label = obj.optString("label"),
                    rating = obj.optInt("rating", 1).coerceIn(0, 3),
                    note = obj.optString("note")
                )
            }
        }.getOrDefault(emptyList())
    }
}
