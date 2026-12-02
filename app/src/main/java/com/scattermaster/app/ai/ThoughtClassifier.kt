package com.scattermaster.app.ai

import android.content.Context
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.DetectedApiProvider
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.RewardStatus
import com.scattermaster.app.data.prefs.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
    val crossReferencedEntryIds: List<String> = emptyList(),
    val crossReferenceSummary: String? = null,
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

    fun classify(rawText: String, pendingAiReason: String? = null): ClassificationOutcome {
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

        val bucket = if (rewardRaw > ritualRaw) BucketType.MILESTONE_REWARD else BucketType.DAILY_RITUAL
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
        val engineLabel = if (pendingAiReason.isNullOrBlank()) {
            "On-Device Scatterfocus Heuristic"
        } else {
            "Pending AI Judgment ($pendingAiReason)"
        }

        return ClassificationOutcome(
            bucket = bucket,
            confidence = confidence,
            ritualScore = ritualScore,
            rewardScore = rewardScore,
            matchedSignals = matchedSignals,
            reasoningSummary = reasoning,
            engine = engineLabel,
            modelVersion = "heuristic-fallback",
            suggestedTags = tags,
            latencyMs = elapsedMs,
        )
    }
}

/**
 * Multi-node cross-referencing AI classifier supporting:
 * 1. Separate Cloud AI Engine API key (Groq, Gemini, OpenAI, OpenRouter) + user-selected model, OR
 * 2. Optional On-Device Local LLM (System Gemini Nano / LiteRT-LM),
 * falling back cleanly to `Pending AI Judgment` heuristic when offline/unconfigured.
 */
class ScatterAiClassifier(
    private val cloudAiClient: CloudAiClient = CloudAiClient(),
    private val heuristicFallback: OnDeviceHeuristicClassifier = OnDeviceHeuristicClassifier(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class AiClassificationJson(
        val bucket: String = "DAILY_RITUAL",
        val confidence: Float = 0.85f,
        val ritualScore: Float = 0.8f,
        val rewardScore: Float = 0.2f,
        val matchedSignals: List<String> = emptyList(),
        val reasoningSummary: String = "",
        val crossReferencedEntryIds: List<String> = emptyList(),
        val crossReferenceSummary: String = "",
        val tags: List<String> = emptyList(),
    )

    @Serializable
    private data class AiSynthesisJson(
        val headline: String = "",
        val keyThemes: List<String> = emptyList(),
        val timePatternInsight: String = "",
        val suggestedActions: List<String> = emptyList(),
    )

    suspend fun classify(
        rawText: String,
        crossContext: CrossReferenceContext,
        settings: AppSettings,
        appContext: Context? = null,
    ): ClassificationOutcome = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val systemPrompt = """
            You are ScatterMaster's cross-referencing judgment engine. Classify a captured thought into EXACTLY one bucket:
            - "DAILY_RITUAL": a recurring 1% habit, practice, routine cue, or attention boundary to cultivate repeatedly.
            - "MILESTONE_REWARD": a milestone-gated treat, celebration, purchase, milestone marker, or earned rest.

            IMPORTANT: Do NOT judge the note in isolation. Cross-reference the timeline notes (previous notes, forward/adjacent notes, topically matching notes), existing Daily Rituals, and existing Milestone Rewards provided below to detect whether this thought continues an existing ritual, extends a milestone thread, or celebrates completing a streak.

            Return strict JSON with keys:
            - "bucket": "DAILY_RITUAL" or "MILESTONE_REWARD"
            - "confidence": number 0.0..1.0
            - "ritualScore": number 0.0..1.0
            - "rewardScore": number 0.0..1.0
            - "matchedSignals": array of 2-4 concise signal cues from the thought
            - "reasoningSummary": 1-2 sentences explaining WHY it belongs in that bucket
            - "crossReferencedEntryIds": array of exact entry IDs from the provided timeline notes that influenced or relate to your judgment (empty array if none apply)
            - "crossReferenceSummary": 1 sentence explaining how neighboring notes, rituals, or milestones informed this classification
            - "tags": up to 3 short lowercase tags
        """.trimIndent()

        val userPrompt = """
            Target Thought:
            "${rawText.replace("\"", "'")}"

            ${crossContext.promptContextBlock}
        """.trimIndent()

        val validCandidateIds = crossContext.referencedCandidates.map { it.id }.toSet()

        val attempt: Result<Pair<AiClassificationJson, Pair<String, String>>> = when (settings.aiEngineMode) {
            AiEngineMode.CLOUD_API -> {
                val cleanKey = settings.aiApiKey.ifBlank { settings.geminiApiKey }.trim()
                if (cleanKey.isBlank()) {
                    return@withContext heuristicFallback.classify(rawText, "No AI Key Configured")
                }
                val provider = if (settings.aiDetectedProvider != DetectedApiProvider.UNKNOWN) {
                    settings.aiDetectedProvider
                } else {
                    DetectedApiProvider.detectForAi(cleanKey)
                }
                val model = settings.aiSelectedModel.ifBlank { settings.geminiModel }
                runCatching {
                    val rawJson = cloudAiClient.completeJson(
                        apiKey = cleanKey,
                        provider = provider,
                        model = model,
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt,
                    )
                    val dto = json.decodeFromString<AiClassificationJson>(rawJson)
                    dto to ("${provider.displayName} Cross-Ref AI" to model)
                }
            }
            AiEngineMode.LOCAL_LLM -> {
                if (appContext == null) {
                    return@withContext heuristicFallback.classify(rawText, "Local LLM Context Unavailable")
                }
                runCatching {
                    val (rawJson, usedLocalModel) = LocalLlmEngine.completeClassificationJson(
                        context = appContext,
                        preference = settings.localLlmPreference,
                        modelId = settings.selectedLocalLlmModelId,
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt,
                    )
                    val dto = json.decodeFromString<AiClassificationJson>(rawJson)
                    dto to ("On-Device Local LLM" to usedLocalModel)
                }
            }
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        attempt.fold(
            onSuccess = { (dto, enginePair) ->
                val (engineName, modelName) = enginePair
                val bucket = if (dto.bucket.equals("MILESTONE_REWARD", ignoreCase = true)) {
                    BucketType.MILESTONE_REWARD
                } else {
                    BucketType.DAILY_RITUAL
                }
                val verifiedIds = dto.crossReferencedEntryIds.filter { it in validCandidateIds }.distinct()
                ClassificationOutcome(
                    bucket = bucket,
                    confidence = dto.confidence.coerceIn(0.1f, 0.99f),
                    ritualScore = dto.ritualScore.coerceIn(0f, 1f),
                    rewardScore = dto.rewardScore.coerceIn(0f, 1f),
                    matchedSignals = dto.matchedSignals.ifEmpty { listOf("semantic cross-reference judgment") },
                    reasoningSummary = dto.reasoningSummary.ifBlank {
                        "Classified as ${bucket.displayName} by $modelName with cross-note context."
                    },
                    engine = engineName,
                    modelVersion = modelName,
                    suggestedTags = dto.tags.map { it.lowercase() }.take(3),
                    latencyMs = elapsedMs,
                    crossReferencedEntryIds = verifiedIds,
                    crossReferenceSummary = dto.crossReferenceSummary.takeIf { it.isNotBlank() }
                        ?: if (verifiedIds.isNotEmpty()) "Cross-referenced ${verifiedIds.size} neighboring note(s)." else null,
                )
            },
            onFailure = { err ->
                heuristicFallback.classify(
                    rawText,
                    pendingAiReason = err.message?.take(42) ?: "Offline Fallback",
                )
            },
        )
    }

    suspend fun synthesize(
        entries: List<CaptureEntry>,
        rituals: List<DailyRitual>,
        rewards: List<MilestoneReward>,
        settings: AppSettings,
        appContext: Context? = null,
    ): AiSynthesisReport = withContext(Dispatchers.IO) {
        if (entries.isEmpty()) {
            return@withContext localSynthesis(entries, rituals, rewards)
        }
        val digest = entries.take(30).joinToString("\n") { entry ->
            "- [${entry.localDate} ${"%02d".format(entry.hourOfDay)}:00 ${entry.timeBlock.label}] (${entry.bucket.displayName}, ${entry.source.displayName}): ${entry.rawText}"
        }
        val sysPrompt = "You analyze personal habits, milestone rewards, and timeline patterns. Return valid JSON only."
        val userPrompt = """
            Analyze these scatterfocus captures, daily rituals (${rituals.size}), and milestone rewards (${rewards.size}).
            Return strict JSON with:
            - "headline": crisp 1-sentence synthesis of what the user's wandering mind is gravitating toward
            - "keyThemes": 2-4 concise theme phrases
            - "timePatternInsight": 1 sentence about when insights occur and what kinds of thoughts emerge then
            - "suggestedActions": 2-3 concrete next steps (promote recurring thought, link reward, reconcile notebook)

            Entries:
            $digest
        """.trimIndent()

        val result: Result<Pair<AiSynthesisJson, String>> = when (settings.aiEngineMode) {
            AiEngineMode.CLOUD_API -> {
                val key = settings.aiApiKey.ifBlank { settings.geminiApiKey }.trim()
                if (key.isBlank()) {
                    return@withContext localSynthesis(entries, rituals, rewards)
                }
                val provider = if (settings.aiDetectedProvider != DetectedApiProvider.UNKNOWN) {
                    settings.aiDetectedProvider
                } else {
                    DetectedApiProvider.detectForAi(key)
                }
                val model = settings.aiSelectedModel.ifBlank { settings.geminiModel }
                runCatching {
                    val raw = cloudAiClient.completeJson(key, provider, model, sysPrompt, userPrompt)
                    json.decodeFromString<AiSynthesisJson>(raw) to "${provider.displayName} ($model)"
                }
            }
            AiEngineMode.LOCAL_LLM -> {
                if (appContext == null) return@withContext localSynthesis(entries, rituals, rewards)
                runCatching {
                    val (raw, used) = LocalLlmEngine.completeClassificationJson(
                        context = appContext,
                        preference = settings.localLlmPreference,
                        modelId = settings.selectedLocalLlmModelId,
                        systemPrompt = sysPrompt,
                        userPrompt = userPrompt,
                    )
                    json.decodeFromString<AiSynthesisJson>(raw) to "Local LLM ($used)"
                }
            }
        }

        result.fold(
            onSuccess = { (dto, engineLabel) ->
                AiSynthesisReport(
                    generatedAtEpochMs = System.currentTimeMillis(),
                    engine = engineLabel,
                    headline = dto.headline.ifBlank { "Your captures balance steady micro-habits with concrete milestone rewards." },
                    keyThemes = dto.keyThemes.ifEmpty { listOf("Daily grounding", "Earned rest") },
                    timePatternInsight = dto.timePatternInsight.ifBlank { "Most notes cluster around transition blocks." },
                    suggestedActions = dto.suggestedActions.ifEmpty { listOf("Reconcile unsynced notes into your paper notebook.") },
                )
            },
            onFailure = { localSynthesis(entries, rituals, rewards) },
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
                engine = "On-Device Summary",
                headline = "No thoughts captured yet. Say \"Hey Notepad\" or tap the floating bubble to record your first thought.",
                keyThemes = listOf("Ready for capture"),
                timePatternInsight = "Your time-of-day clarity curve will populate automatically as real captures arrive.",
                suggestedActions = listOf("Configure Transcription & AI keys in Setup, then capture your first real note."),
            )
        }

        val ritualCount = entries.count { it.bucket == BucketType.DAILY_RITUAL }
        val rewardCount = entries.count { it.bucket == BucketType.MILESTONE_REWARD }
        val peakBlock = entries.groupingBy { it.timeBlock }.eachCount().maxByOrNull { it.value }?.key
        val unsyncedCount = entries.count { !it.syncedToNotebook }
        val topTags = entries.flatMap { it.tags }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).map { it.key }
            .ifEmpty { listOf("daily clarity", "rituals", "rewards") }

        val unpromotedRituals = entries.count { it.bucket == BucketType.DAILY_RITUAL && it.promotedRitualId == null }
        val readyRewards = rewards.count { it.status == RewardStatus.READY_TO_CLAIM }

        val actions = buildList {
            if (unpromotedRituals > 0) add("Promote $unpromotedRituals Daily Ritual capture(s) into tracked 1% habits.")
            if (readyRewards > 0) add("Claim $readyRewards unlocked Milestone Reward(s) to reinforce your streak.")
            if (unsyncedCount > 0) add("Transcribe $unsyncedCount pending capture(s) into your physical notebook via Notebook Bridge.")
            if (isEmpty()) add("Run tonight's 30-second End-of-Day Ritual check-in to keep streaks current.")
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
