package com.scattermaster.app.ai

import android.content.Context
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.BucketWordSpan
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

data class ClassificationOutcome(
    val bucket: BucketType,
    val confidence: Float,
    val ritualScore: Float,
    val rewardScore: Float,
    val ideaScore: Float = 0f,
    val gratitudeScore: Float = 0f,
    val assignedBuckets: List<BucketType> = listOf(bucket),
    val bucketSpans: List<BucketWordSpan> = emptyList(),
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

/**
 * Resolves phrase quotes into non-overlapping valid `[startIndex, endIndex)` spans inside `rawText`.
 */
internal fun resolveWordSpans(
    rawText: String,
    candidates: List<Triple<BucketType, String, String>>,
): List<BucketWordSpan> {
    if (rawText.isBlank() || candidates.isEmpty()) return emptyList()
    val resolved = mutableListOf<BucketWordSpan>()
    candidates.forEach { (bucket, phrase, reason) ->
        if (bucket == BucketType.OTHERS) return@forEach
        val clean = phrase.trim()
        if (clean.length < 2) return@forEach
        var searchFrom = 0
        while (searchFrom < rawText.length) {
            val idx = rawText.indexOf(clean, startIndex = searchFrom, ignoreCase = true)
            if (idx < 0) break
            val end = (idx + clean.length).coerceAtMost(rawText.length)
            val overlapsExisting = resolved.any { existing ->
                idx < existing.endIndex && end > existing.startIndex
            }
            if (!overlapsExisting) {
                resolved += BucketWordSpan(
                    bucket = bucket,
                    phrase = rawText.substring(idx, end),
                    startIndex = idx,
                    endIndex = end,
                    reason = reason,
                )
                break
            }
            searchFrom = end
        }
    }
    return resolved.sortedBy { it.startIndex }
}

internal fun parseBucketString(raw: String): BucketType = when (raw.trim().uppercase()) {
    "DAILY_RITUAL", "RITUAL", "RITUALS" -> BucketType.DAILY_RITUAL
    "MILESTONE_REWARD", "REWARD", "REWARDS" -> BucketType.MILESTONE_REWARD
    "HIGH_VALUE_IDEAS", "HIGH_VALUE_IDEA", "IDEA", "IDEAS" -> BucketType.HIGH_VALUE_IDEAS
    "GRATITUDE", "APPRECIATION", "THANKFULNESS" -> BucketType.GRATITUDE
    else -> BucketType.OTHERS
}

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

    private val ideaRules = listOf(
        SignalRule(Regex("\\b(idea|concept|insight|breakthrough|realization|hypothesis|thesis|principle|mental model|framework)\\b"), 0.36f, "conceptual insight"),
        SignalRule(Regex("\\b(leverage|architecture|design|workflow|system|strategy|product|feature|business|startup|build|automate)\\b"), 0.26f, "high-leverage build/strategy"),
        SignalRule(Regex("\\b(what if|could we|instead of|better way|root cause|optimize|experiment)\\b"), 0.24f, "exploratory synthesis"),
    )

    private val gratitudeRules = listOf(
        SignalRule(Regex("\\b(grateful|thankful|gratitude|appreciate|appreciated|appreciation|blessed|fortunate)\\b"), 0.40f, "explicit gratitude"),
        SignalRule(Regex("\\b(thank you|thanks to|shoutout to|glad (i|we|that)|proud of|cherish|means a lot|helped me)\\b"), 0.34f, "appreciation cue"),
        SignalRule(Regex("\\b(lucky to have|savor|warmth|kindness|supportive|wonderful day|peaceful moment)\\b"), 0.25f, "savoring positive moment"),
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
        "idea" to "idea",
        "system" to "system",
        "grateful" to "gratitude",
        "thankful" to "gratitude",
        "appreciate" to "gratitude",
    )

    fun classify(
        rawText: String,
        settings: AppSettings = AppSettings(),
        pendingAiReason: String? = null,
    ): ClassificationOutcome {
        val startNs = System.nanoTime()
        val trimmed = rawText.trim()
        val normalized = trimmed.lowercase()

        data class BucketAcc(
            val bucket: BucketType,
            var score: Float = 0f,
            val hits: MutableList<String> = mutableListOf(),
            val spanCandidates: MutableList<Pair<String, String>> = mutableListOf(),
        )

        fun evalRules(
            bucket: BucketType,
            rules: List<SignalRule>,
        ): BucketAcc {
            val acc = BucketAcc(bucket)
            for (rule in rules) {
                rule.pattern.findAll(normalized).forEach { match ->
                    acc.score += rule.weight
                    acc.hits += "${rule.label}: '${match.value}'"
                    val snippet = trimmed.substring(
                        match.range.first.coerceIn(0, trimmed.length),
                        (match.range.last + 1).coerceIn(0, trimmed.length),
                    )
                    val expanded = expandToClauseFragment(trimmed, match.range.first, match.range.last + 1, snippet)
                    acc.spanCandidates += expanded to rule.label
                    if (expanded != snippet) {
                        acc.spanCandidates += snippet to rule.label
                    }
                }
            }
            // Incorporate user-defined custom bucket definition terms so edited meanings take immediate effect
            DecisionPromptConfig.customTermsForBucket(bucket, settings).forEach { customTerm ->
                val regex = Regex("\\b${Regex.escape(customTerm)}\\b", RegexOption.IGNORE_CASE)
                regex.findAll(trimmed).forEach { match ->
                    acc.score += 0.30f
                    acc.hits += "custom definition: '${match.value}'"
                    val expanded = expandToClauseFragment(trimmed, match.range.first, match.range.last + 1, match.value)
                    acc.spanCandidates += expanded to "custom rule"
                    if (expanded != match.value) {
                        acc.spanCandidates += match.value to "custom rule"
                    }
                }
            }
            return acc
        }

        val ritualAcc = evalRules(BucketType.DAILY_RITUAL, ritualRules)
        val rewardAcc = evalRules(BucketType.MILESTONE_REWARD, rewardRules)
        val ideaAcc = evalRules(BucketType.HIGH_VALUE_IDEAS, ideaRules)
        val gratitudeAcc = evalRules(BucketType.GRATITUDE, gratitudeRules)

        val candidates = listOf(ritualAcc, rewardAcc, ideaAcc, gratitudeAcc)
        val total = candidates.sumOf { it.score.toDouble() }.toFloat().coerceAtLeast(0.01f)
        val ritualScore = if (ritualAcc.score > 0f) (ritualAcc.score / total).coerceIn(0.05f, 0.95f) else 0f
        val rewardScore = if (rewardAcc.score > 0f) (rewardAcc.score / total).coerceIn(0.05f, 0.95f) else 0f
        val ideaScore = if (ideaAcc.score > 0f) (ideaAcc.score / total).coerceIn(0.05f, 0.95f) else 0f
        val gratitudeScore = if (gratitudeAcc.score > 0f) (gratitudeAcc.score / total).coerceIn(0.05f, 0.95f) else 0f

        val qualifying = candidates
            .filter { it.score >= 0.22f }
            .sortedByDescending { it.score }

        val assignedBuckets = if (qualifying.isEmpty()) {
            listOf(BucketType.OTHERS)
        } else {
            qualifying.map { it.bucket }
        }
        val primaryBucket = assignedBuckets.first()
        val maxRaw = qualifying.firstOrNull()?.score ?: 0f

        // Take at most 1 span per match so each qualifying bucket contributes cleanly without duplicate overlapping highlights
        val expandedBucketsSeen = mutableSetOf<Pair<BucketType, String>>()
        val dedupedTriples = qualifying.flatMap { acc ->
            acc.spanCandidates.mapNotNull { (phrase, reason) ->
                if (expandedBucketsSeen.add(acc.bucket to reason) || phrase.length <= 24) {
                    Triple(acc.bucket, phrase, reason)
                } else {
                    null
                }
            }
        }
        val spans = resolveWordSpans(trimmed, dedupedTriples)

        val confidence = if (primaryBucket == BucketType.OTHERS) {
            0.62f
        } else {
            (0.58f + maxRaw * 0.30f).coerceIn(0.55f, 0.96f)
        }

        val matchedSignals = if (qualifying.isEmpty()) {
            listOf("neutral memo (not forced into Ritual/Reward/Idea/Gratitude)")
        } else {
            qualifying.flatMap { it.hits }.distinct().take(4)
        }

        val reasoning = if (qualifying.isEmpty()) {
            "Placed in Others because it does not strongly match Ritual, Reward, High-Value Ideas, or Gratitude."
        } else {
            "Tagged ${assignedBuckets.joinToString(" + ") { it.displayName }} from ${matchedSignals.take(2).joinToString(", ")}."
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
            bucket = primaryBucket,
            confidence = confidence,
            ritualScore = ritualScore,
            rewardScore = rewardScore,
            ideaScore = ideaScore,
            gratitudeScore = gratitudeScore,
            assignedBuckets = assignedBuckets,
            bucketSpans = spans,
            matchedSignals = matchedSignals,
            reasoningSummary = reasoning,
            engine = engineLabel,
            modelVersion = "heuristic-5bucket-multispan",
            suggestedTags = tags,
            latencyMs = elapsedMs,
        )
    }

    private fun expandToClauseFragment(
        fullText: String,
        matchStart: Int,
        matchEnd: Int,
        fallback: String,
    ): String {
        val len = fullText.length
        if (len == 0) return fallback
        // Expand conservatively by at most 1 neighboring word on each side while stopping at punctuation
        var s = matchStart.coerceIn(0, len)
        var wordsLeft = 0
        while (s > 0 && wordsLeft < 1) {
            val ch = fullText[s - 1]
            if (ch in charArrayOf('.', ',', ';', '!', '?', '\n')) break
            if (ch == ' ' && s < matchStart) wordsLeft++
            s--
        }
        var e = matchEnd.coerceIn(0, len)
        var wordsRight = 0
        while (e < len && wordsRight < 1) {
            val ch = fullText[e]
            if (ch in charArrayOf('.', ',', ';', '!', '?', '\n')) break
            if (ch == ' ' && e > matchEnd) wordsRight++
            e++
        }
        return fullText.substring(s, e).trim().ifBlank { fallback }
    }
}

/**
 * Multi-node cross-referencing AI classifier supporting:
 * 1. Viewable & editable Decision Model Prompt + personal category meanings (`DecisionPromptConfig`).
 * 2. Multi-category tagging with verbatim word-span highlights (`assignedBuckets` + `bucketSpans`).
 * 3. Cloud AI Key failover pool OR Optional On-Device Local LLM, with custom-aware offline heuristic fallback.
 */
class ScatterAiClassifier(
    private val cloudAiClient: CloudAiClient = CloudAiClient(),
    private val heuristicFallback: OnDeviceHeuristicClassifier = OnDeviceHeuristicClassifier(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class AiSpanJson(
        val bucket: String = "OTHERS",
        val phrase: String = "",
        val reason: String = "",
    )

    @Serializable
    private data class AiClassificationJson(
        val bucket: String = "OTHERS",
        val buckets: List<String> = emptyList(),
        val spans: List<AiSpanJson> = emptyList(),
        val confidence: Float = 0.85f,
        val ritualScore: Float = 0.0f,
        val rewardScore: Float = 0.0f,
        val ideaScore: Float = 0.0f,
        val gratitudeScore: Float = 0.0f,
        val matchedSignals: List<String> = emptyList(),
        val reasoningSummary: String = "",
        val crossReferencedEntryIds: List<String> = emptyList(),
        val crossReferenceSummary: String? = null,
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
        val systemPrompt = DecisionPromptConfig.buildSystemPrompt(settings)

        val userPrompt = """
            Target Thought:
            "${rawText.replace("\"", "'")}"

            ${crossContext.promptContextBlock}
        """.trimIndent()

        val validCandidateIds = crossContext.referencedCandidates.map { it.id }.toSet()

        val attempt: Result<Pair<AiClassificationJson, Pair<String, String>>> = when (settings.aiEngineMode) {
            AiEngineMode.CLOUD_API -> {
                val keys = settings.effectiveAiKeys()
                if (keys.isEmpty()) {
                    return@withContext heuristicFallback.classify(rawText, settings, "No AI Key Configured")
                }
                ApiKeyFailoverExecutor.execute(
                    keys = keys,
                    verifiedPrimaryProvider = settings.aiDetectedProvider,
                    detectProvider = DetectedApiProvider::detectForAi,
                ) { cleanKey, provider, _ ->
                    val model = if (provider == settings.aiDetectedProvider && settings.aiSelectedModel.isNotBlank()) {
                        settings.aiSelectedModel
                    } else if (provider == DetectedApiProvider.GEMINI) {
                        settings.geminiModel.ifBlank { "gemini-2.5-flash" }
                    } else {
                        "llama-3.3-70b-versatile"
                    }
                    val rawJson = cloudAiClient.completeJson(
                        apiKey = cleanKey,
                        provider = provider,
                        model = model,
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt,
                    )
                    val dto = json.decodeFromString<AiClassificationJson>(rawJson)
                    dto to ("${provider.displayName} Cross-Ref AI" to model)
                }.map { it.value }
            }
            AiEngineMode.LOCAL_LLM -> {
                if (appContext == null) {
                    return@withContext heuristicFallback.classify(rawText, settings, "Local LLM Context Unavailable")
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
                val primaryBucket = parseBucketString(dto.bucket)
                val resolvedSpans = resolveWordSpans(
                    rawText = rawText,
                    candidates = dto.spans.map { sp ->
                        Triple(parseBucketString(sp.bucket), sp.phrase, sp.reason)
                    },
                )
                val combinedBuckets = buildList {
                    if (primaryBucket != BucketType.OTHERS) add(primaryBucket)
                    dto.buckets.map(::parseBucketString).filter { it != BucketType.OTHERS }.forEach { add(it) }
                    resolvedSpans.map { it.bucket }.filter { it != BucketType.OTHERS }.forEach { add(it) }
                }.distinct().ifEmpty { listOf(primaryBucket) }

                val finalPrimary = if (primaryBucket != BucketType.OTHERS) primaryBucket else combinedBuckets.first()
                val verifiedIds = dto.crossReferencedEntryIds.filter { it in validCandidateIds }.distinct()

                ClassificationOutcome(
                    bucket = finalPrimary,
                    confidence = dto.confidence.coerceIn(0.1f, 0.99f),
                    ritualScore = dto.ritualScore.coerceIn(0f, 1f),
                    rewardScore = dto.rewardScore.coerceIn(0f, 1f),
                    ideaScore = dto.ideaScore.coerceIn(0f, 1f),
                    gratitudeScore = dto.gratitudeScore.coerceIn(0f, 1f),
                    assignedBuckets = combinedBuckets,
                    bucketSpans = resolvedSpans,
                    matchedSignals = dto.matchedSignals.ifEmpty {
                        listOf("semantic ${combinedBuckets.joinToString("+") { it.displayName }}")
                    },
                    reasoningSummary = dto.reasoningSummary.ifBlank {
                        "Tagged ${combinedBuckets.joinToString(", ") { it.displayName }} by $modelName."
                    },
                    engine = engineName,
                    modelVersion = modelName,
                    suggestedTags = dto.tags.map { it.lowercase() }.take(3),
                    latencyMs = elapsedMs,
                    crossReferencedEntryIds = verifiedIds,
                    crossReferenceSummary = dto.crossReferenceSummary?.takeIf { it.isNotBlank() }
                        ?: if (verifiedIds.isNotEmpty()) "Cross-referenced ${verifiedIds.size} neighboring note(s)." else null,
                )
            },
            onFailure = { err ->
                heuristicFallback.classify(
                    rawText = rawText,
                    settings = settings,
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
        val sysPrompt = "You analyze personal habits, milestone rewards, high-value ideas, gratitude, and timeline patterns. Return valid JSON only."
        val userPrompt = """
            Analyze these scatterfocus captures, daily rituals (${rituals.size}), and milestone rewards (${rewards.size}).
            Return strict JSON with:
            - "headline": crisp 1-sentence synthesis of what the user's wandering mind is gravitating toward
            - "keyThemes": 2-4 concise theme phrases
            - "timePatternInsight": 1 sentence about when insights occur and what kinds of thoughts emerge then
            - "suggestedActions": 2-3 concrete next steps (promote recurring thought, link reward, savor gratitude)

            Entries:
            $digest
        """.trimIndent()

        val result: Result<Pair<AiSynthesisJson, String>> = when (settings.aiEngineMode) {
            AiEngineMode.CLOUD_API -> {
                val keys = settings.effectiveAiKeys()
                if (keys.isEmpty()) {
                    return@withContext localSynthesis(entries, rituals, rewards)
                }
                ApiKeyFailoverExecutor.execute(
                    keys = keys,
                    verifiedPrimaryProvider = settings.aiDetectedProvider,
                    detectProvider = DetectedApiProvider::detectForAi,
                ) { cleanKey, provider, _ ->
                    val model = if (provider == settings.aiDetectedProvider && settings.aiSelectedModel.isNotBlank()) {
                        settings.aiSelectedModel
                    } else if (provider == DetectedApiProvider.GEMINI) {
                        settings.geminiModel.ifBlank { "gemini-2.5-flash" }
                    } else {
                        "llama-3.3-70b-versatile"
                    }
                    val raw = cloudAiClient.completeJson(cleanKey, provider, model, sysPrompt, userPrompt)
                    json.decodeFromString<AiSynthesisJson>(raw) to "${provider.displayName} ($model)"
                }.map { it.value }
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
                    headline = dto.headline.ifBlank { "Your captures balance daily rituals, ideas, gratitude, and milestone rewards." },
                    keyThemes = dto.keyThemes.ifEmpty { listOf("Daily grounding", "Gratitude", "Earned rest") },
                    timePatternInsight = dto.timePatternInsight.ifBlank { "Most notes cluster around transition blocks." },
                    suggestedActions = dto.suggestedActions.ifEmpty { listOf("Review high-value ideas and rituals in Notebook.") },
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
                suggestedActions = listOf("Configure Speech & AI keys in Settings, then capture your first real note."),
            )
        }

        val ritualCount = entries.count { it.bucket == BucketType.DAILY_RITUAL }
        val rewardCount = entries.count { it.bucket == BucketType.MILESTONE_REWARD }
        val ideaCount = entries.count { it.bucket == BucketType.HIGH_VALUE_IDEAS }
        val gratitudeCount = entries.count { it.bucket == BucketType.GRATITUDE }
        val peakBlock = entries.groupingBy { it.timeBlock }.eachCount().maxByOrNull { it.value }?.key
        val topTags = entries.flatMap { it.tags }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).map { it.key }
            .ifEmpty { listOf("daily clarity", "ideas", "gratitude") }

        val unpromotedRituals = entries.count { it.bucket == BucketType.DAILY_RITUAL && it.promotedRitualId == null }
        val readyRewards = rewards.count { it.status == RewardStatus.READY_TO_CLAIM }

        val actions = buildList {
            if (unpromotedRituals > 0) add("Promote $unpromotedRituals Daily Ritual capture(s) into tracked 1% habits.")
            if (readyRewards > 0) add("Claim $readyRewards unlocked Milestone Reward(s) to reinforce your streak.")
            if (ideaCount > 0) add("Review $ideaCount captured High-Value Idea(s) in your Notebook.")
            if (isEmpty()) add("Run tonight's 30-second End-of-Day Ritual check-in to keep streaks current.")
        }

        val peakText = if (peakBlock != null) {
            "Peak activity lands in ${peakBlock.label} (${peakBlock.hoursLabel}): $ritualCount rituals, $rewardCount rewards, $ideaCount ideas, $gratitudeCount gratitude notes."
        } else {
            "$ritualCount rituals, $rewardCount rewards, $ideaCount ideas, and $gratitudeCount gratitude captures logged."
        }

        return AiSynthesisReport(
            generatedAtEpochMs = now,
            engine = "On-Device Synthesis",
            headline = "Across ${entries.size} captures ($ritualCount rituals · $ideaCount ideas · $gratitudeCount gratitude · $rewardCount rewards).",
            keyThemes = topTags,
            timePatternInsight = peakText,
            suggestedActions = actions,
        )
    }
}
