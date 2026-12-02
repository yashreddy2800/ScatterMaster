package com.scattermaster.app.ai

import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.MilestoneReward
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class ClassificationOutcome(
    val bucket: BucketType,
    val confidence: Float,
    val ritualScore: Float,
    val rewardScore: Float,
    val matchedSignals: List<String>,
    val reasoningSummary: String,
    val engine: String,
    val modelVersion: String,
    val suggestedTags: List<String>,
    val latencyMs: Long,
)

private data class SignalRule(
    val pattern: Regex,
    val weight: Float,
    val label: String,
)

class OnDeviceHeuristicClassifier {

    private val ritualRules = listOf(
        SignalRule(Regex("\\b(every (day|morning|evening|night)|daily|each (morning|day|night)|nightly|weekly)\\b"), 0.34f, "recurring cadence"),
        SignalRule(Regex("\\b(1%|one percent|micro[- ]habit|small habit|daily ritual|ritual|routine|practice)\\b"), 0.32f, "1% ritual framing"),
        SignalRule(Regex("\\b(before (bed|sleep|work|laptop|opening|checking)|after waking|right after)\\b"), 0.25f, "daily habit anchor"),
        SignalRule(Regex("\\b(walk|stretch|meditate|breathe|journal|write|read|hydrate|drink water|sunlight|review|declutter|floss|reflect)\\b"), 0.22f, "actionable practice verb"),
        SignalRule(Regex("\\b(\\d+[- ]?(min|minute|minutes|pages|sentences|breaths))\\b"), 0.18f, "bounded micro-scope"),
        SignalRule(Regex("\\b(without (phone|screens|headphones)|no screens)\\b"), 0.18f, "attention boundary"),
    )

    private val rewardRules = listOf(
        SignalRule(Regex("\\b(reward|treat myself|celebrate|indulge|splurge|gift myself|earned)\\b"), 0.38f, "explicit reward intent"),
        SignalRule(Regex("\\b(after (finishing|shipping|completing|launching|submitting)|once i (hit|finish|ship|complete|reach)|when i (finish|complete|hit|unlock)|streak)\\b"), 0.34f, "milestone completion gate"),
        SignalRule(Regex("\\b(milestone|unlock|goal met|target reached|demo|release|launch)\\b"), 0.24f, "milestone marker"),
        SignalRule(Regex("\\b(coffee|pour[- ]over|espresso|ramen|dinner|dessert|gelato|movie|concert|game|bookshop|vinyl|massage|spa|day off|weekend trip|buy|order|pick up)\\b"), 0.26f, "tangible treat or acquisition"),
        SignalRule(Regex("\\b(fountain pen|ink|headphones|gadget|shoes|jacket|camera)\\b"), 0.22f, "desired object reward"),
    )

    private val tagKeywords = mapOf(
        "walk" to "walk",
        "morning" to "morning",
        "evening" to "evening",
        "night" to "evening",
        "notebook" to "notebook",
        "journal" to "notebook",
        "coffee" to "coffee",
        "pour-over" to "coffee",
        "read" to "reading",
        "stretch" to "movement",
        "breathe" to "breathwork",
        "focus" to "focus",
        "milestone" to "milestone",
        "streak" to "streak",
    )

    fun classify(rawText: String): ClassificationOutcome {
        val startNs = System.nanoTime()
        val normalized = rawText.trim().lowercase()

        var ritualRaw = 0.12f
        var rewardRaw = 0.10f
        val ritualHits = mutableListOf<String>()
        val rewardHits = mutableListOf<String>()

        for (rule in ritualRules) {
            val match = rule.pattern.find(normalized)
            if (match != null) {
                ritualRaw += rule.weight
                ritualHits += "${rule.label}: '${match.value}'"
            }
        }
        for (rule in rewardRules) {
            val match = rule.pattern.find(normalized)
            if (match != null) {
                rewardRaw += rule.weight
                rewardHits += "${rule.label}: '${match.value}'"
            }
        }

        val total = (ritualRaw + rewardRaw).coerceAtLeast(0.01f)
        val ritualScore = (ritualRaw / total).coerceIn(0.05f, 0.95f)
        val rewardScore = (rewardRaw / total).coerceIn(0.05f, 0.95f)

        val bucket = if (rewardRaw > ritualRaw) {
            BucketType.MILESTONE_REWARD
        } else {
            BucketType.DAILY_RITUAL
        }

        val margin = abs(ritualScore - rewardScore)
        val confidence = (0.54f + margin * 0.48f).coerceIn(0.52f, 0.96f)

        val matchedSignals = when (bucket) {
            BucketType.DAILY_RITUAL -> (ritualHits + rewardHits.take(1)).ifEmpty {
                listOf("default action bias: repeatable personal note")
            }
            BucketType.MILESTONE_REWARD -> (rewardHits + ritualHits.take(1)).ifEmpty {
                listOf("reward phrasing bias")
            }
        }

        val reasoning = when (bucket) {
            BucketType.DAILY_RITUAL -> if (ritualHits.isNotEmpty()) {
                "Classified as a Daily Ritual because it expresses a repeatable micro-practice (${ritualHits.take(2).joinToString(", ")})."
            } else {
                "Classified as a Daily Ritual as a low-friction everyday habit candidate; adjust to Milestone Reward if this is meant as a gated treat."
            }
            BucketType.MILESTONE_REWARD -> if (rewardHits.isNotEmpty()) {
                "Classified as a Milestone Reward because it points to an earned treat or milestone-gated outcome (${rewardHits.take(2).joinToString(", ")})."
            } else {
                "Classified as a Milestone Reward based on reward-oriented phrasing."
            }
        }

        val tags = tagKeywords.entries
            .filter { normalized.contains(it.key) }
            .map { it.value }
            .distinct()
            .take(3)

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        return ClassificationOutcome(
            bucket = bucket,
            confidence = confidence,
            ritualScore = ritualScore,
            rewardScore = rewardScore,
            matchedSignals = matchedSignals,
            reasoningSummary = reasoning,
            engine = "On-Device Scatterfocus Heuristic",
            modelVersion = "rules-v1.2",
            suggestedTags = tags,
            latencyMs = elapsedMs,
        )
    }
}

class GeminiFreeTierClassifier(
    private val heuristicFallback: OnDeviceHeuristicClassifier = OnDeviceHeuristicClassifier(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    @Serializable
    private data class GeminiRequest(
        val contents: List<GeminiContent>,
        val generationConfig: GeminiGenerationConfig,
    )

    @Serializable
    private data class GeminiContent(
        val parts: List<GeminiPart>,
    )

    @Serializable
    private data class GeminiPart(
        val text: String,
    )

    @Serializable
    private data class GeminiGenerationConfig(
        val temperature: Double = 0.15,
        val responseMimeType: String = "application/json",
    )

    @Serializable
    private data class GeminiResponse(
        val candidates: List<GeminiCandidate> = emptyList(),
    )

    @Serializable
    private data class GeminiCandidate(
        val content: GeminiContent? = null,
    )

    @Serializable
    private data class GeminiClassificationJson(
        val bucket: String = "DAILY_RITUAL",
        val confidence: Float = 0.8f,
        val ritualScore: Float = 0.8f,
        val rewardScore: Float = 0.2f,
        val matchedSignals: List<String> = emptyList(),
        val reasoningSummary: String = "",
        val tags: List<String> = emptyList(),
    )

    @Serializable
    private data class GeminiSynthesisJson(
        val headline: String = "",
        val keyThemes: List<String> = emptyList(),
        val timePatternInsight: String = "",
        val suggestedActions: List<String> = emptyList(),
    )

    suspend fun classify(
        rawText: String,
        apiKey: String,
        model: String,
    ): ClassificationOutcome = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext heuristicFallback.classify(rawText)
        }
        val startNs = System.nanoTime()
        val prompt = """
            You classify personal scatterfocus thoughts into one of two buckets:
            1) DAILY_RITUAL: 1% daily habits, micro-routines, attention boundaries, or daily reflection practices.
            2) MILESTONE_REWARD: treats, purchases, restorative breaks, or celebrations earned after completing a milestone or streak.

            Return strict JSON with keys:
            - "bucket": "DAILY_RITUAL" or "MILESTONE_REWARD"
            - "confidence": number 0.0..1.0
            - "ritualScore": number 0.0..1.0
            - "rewardScore": number 0.0..1.0
            - "matchedSignals": array of 2-4 short exact phrases or cues from the thought explaining why
            - "reasoningSummary": 1-2 clear sentences explaining the classification trace without jargon
            - "tags": up to 3 short lowercase topic tags

            Thought: "${rawText.replace("\"", "'")}"
        """.trimIndent()

        val result = runCatching {
            val payload = json.encodeToString(
                GeminiRequest(
                    contents = listOf(GeminiContent(parts = listOf(GeminiPart(prompt)))),
                    generationConfig = GeminiGenerationConfig(),
                ),
            )
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/${model.removePrefix("models/")}:generateContent")
                .addHeader("x-goog-api-key", apiKey)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("Gemini HTTP ${response.code}")
                val body = response.body.string()
                val parsed = json.decodeFromString<GeminiResponse>(body)
                val textPayload = parsed.candidates.firstOrNull()?.content?.parts?.firstOrNull()?.text
                    ?: error("Empty Gemini response")
                json.decodeFromString<GeminiClassificationJson>(textPayload)
            }
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        result.fold(
            onSuccess = { dto ->
                val bucket = if (dto.bucket.equals("MILESTONE_REWARD", ignoreCase = true)) {
                    BucketType.MILESTONE_REWARD
                } else {
                    BucketType.DAILY_RITUAL
                }
                ClassificationOutcome(
                    bucket = bucket,
                    confidence = dto.confidence.coerceIn(0.05f, 0.99f),
                    ritualScore = dto.ritualScore.coerceIn(0f, 1f),
                    rewardScore = dto.rewardScore.coerceIn(0f, 1f),
                    matchedSignals = dto.matchedSignals.ifEmpty { listOf("gemini semantic intent") },
                    reasoningSummary = dto.reasoningSummary.ifBlank {
                        "Classified by $model based on semantic habit vs. reward intent."
                    },
                    engine = "Gemini 3 Cloud",
                    modelVersion = model,
                    suggestedTags = dto.tags.map { it.lowercase() }.take(3),
                    latencyMs = elapsedMs,
                )
            },
            onFailure = {
                heuristicFallback.classify(rawText)
            },
        )
    }

    suspend fun synthesize(
        entries: List<CaptureEntry>,
        rituals: List<DailyRitual>,
        rewards: List<MilestoneReward>,
        apiKey: String,
        model: String,
    ): AiSynthesisReport = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || entries.isEmpty()) {
            return@withContext localSynthesis(entries, rituals, rewards)
        }
        val digest = entries.take(25).joinToString("\n") { entry ->
            "- [${entry.localDate} ${"%02d".format(entry.hourOfDay)}:00 ${entry.timeBlock.label}] (${entry.bucket.displayName}, ${entry.source.displayName}): ${entry.rawText}"
        }
        val prompt = """
            Analyze these scatterfocus captures, daily rituals (${rituals.size}), and milestone rewards (${rewards.size}).
            Return strict JSON with:
            - "headline": crisp 1-sentence synthesis of what the user's wandering mind is gravitating toward
            - "keyThemes": 2-4 concise theme phrases
            - "timePatternInsight": 1 sentence about when insights occur and what kinds of thoughts emerge then
            - "suggestedActions": 2-3 concrete next steps (e.g. promote a recurring thought to a Daily Ritual, tie a reward to a milestone, or reconcile notebook pages)

            Entries:
            $digest
        """.trimIndent()

        val result = runCatching {
            val payload = json.encodeToString(
                GeminiRequest(
                    contents = listOf(GeminiContent(parts = listOf(GeminiPart(prompt)))),
                    generationConfig = GeminiGenerationConfig(temperature = 0.25),
                ),
            )
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/${model.removePrefix("models/")}:generateContent")
                .addHeader("x-goog-api-key", apiKey)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("Gemini HTTP ${response.code}")
                val body = response.body.string()
                val parsed = json.decodeFromString<GeminiResponse>(body)
                val textPayload = parsed.candidates.firstOrNull()?.content?.parts?.firstOrNull()?.text
                    ?: error("Empty Gemini response")
                json.decodeFromString<GeminiSynthesisJson>(textPayload)
            }
        }

        result.fold(
            onSuccess = { dto ->
                AiSynthesisReport(
                    generatedAtEpochMs = System.currentTimeMillis(),
                    engine = "Gemini 3 Cloud ($model)",
                    headline = dto.headline.ifBlank { "Your captures balance steady micro-habits with concrete milestone rewards." },
                    keyThemes = dto.keyThemes.ifEmpty { listOf("Daily grounding", "Earned rest") },
                    timePatternInsight = dto.timePatternInsight.ifBlank { "Most notes cluster around transition blocks." },
                    suggestedActions = dto.suggestedActions.ifEmpty { listOf("Reconcile unsynced notes into your paper notebook.") },
                )
            },
            onFailure = {
                localSynthesis(entries, rituals, rewards)
            },
        )
    }

    fun localSynthesis(
        entries: List<CaptureEntry>,
        rituals: List<DailyRitual>,
        rewards: List<MilestoneReward>,
    ): AiSynthesisReport {
        val now = System.currentTimeMillis()
        if (entries.isEmpty()) {
            return AiSynthesisReport(
                generatedAtEpochMs = now,
                engine = "On-Device Synthesis",
                headline = "Capture your first wandering thought by voice or corner pull to begin surfacing patterns.",
                keyThemes = listOf("Fresh slate"),
                timePatternInsight = "Timestamps will reveal your peak scatterfocus window once a few notes arrive.",
                suggestedActions = listOf("Pull from either bottom corner or enable \"Hey Notepad\" voice wake."),
            )
        }

        val ritualCount = entries.count { it.bucket == BucketType.DAILY_RITUAL }
        val rewardCount = entries.count { it.bucket == BucketType.MILESTONE_REWARD }
        val peakBlock = entries.groupingBy { it.timeBlock }.eachCount().maxByOrNull { it.value }?.key
        val unsyncedCount = entries.count { !it.syncedToNotebook }
        val topTags = entries.flatMap { it.tags }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).map { it.key }
            .ifEmpty { listOf("intentional walks", "habit cues", "earned rewards") }

        val unpromotedRituals = entries.count { it.bucket == BucketType.DAILY_RITUAL && it.promotedRitualId == null }
        val readyRewards = rewards.count { it.status == com.scattermaster.app.data.model.RewardStatus.READY_TO_CLAIM }

        val actions = buildList {
            if (unpromotedRituals > 0) {
                add("Promote $unpromotedRituals Daily Ritual capture(s) into tracked 1% habits.")
            }
            if (readyRewards > 0) {
                add("Claim $readyRewards unlocked Milestone Reward(s) to reinforce your streak.")
            }
            if (unsyncedCount > 0) {
                add("Transcribe $unsyncedCount pending capture(s) into your physical notebook via Notebook Bridge.")
            }
            if (isEmpty()) {
                add("Run tonight's 30-second End-of-Day Ritual check-in to keep streaks current.")
            }
        }

        val peakText = if (peakBlock != null) {
            "Peak capture activity lands in the ${peakBlock.label} (${peakBlock.hoursLabel}) window, with $ritualCount Daily Ritual and $rewardCount Milestone Reward thoughts."
        } else {
            "$ritualCount Daily Ritual and $rewardCount Milestone Reward captures logged so far."
        }

        return AiSynthesisReport(
            generatedAtEpochMs = now,
            engine = "On-Device Synthesis",
            headline = "Across ${entries.size} captures, your scatterfocus leans ${if (ritualCount >= rewardCount) "toward repeatable 1% rituals" else "toward milestone-gated rewards"} (${ritualCount} rituals, $rewardCount rewards).",
            keyThemes = topTags,
            timePatternInsight = peakText,
            suggestedActions = actions,
        )
    }
}
