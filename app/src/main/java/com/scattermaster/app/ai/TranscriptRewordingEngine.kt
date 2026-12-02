package com.scattermaster.app.ai

import android.content.Context
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.DetectedApiProvider
import com.scattermaster.app.data.prefs.AppSettings
import kotlinx.coroutines.withTimeoutOrNull

data class RewordingResult(
    val polishedText: String,
    val rawText: String,
    val wasReworded: Boolean,
    val engineUsed: String,
    val rewordSucceeded: Boolean = true,
    val failureReason: String? = null,
)

/**
 * Post-stop AI transcript polisher with multi-key failover rotation.
 * If cloud rewording fails or times out, returns `rewordSucceeded = false` so callers can
 * preserve the raw spoken transcript cleanly and queue background retry via WorkManager.
 */
class TranscriptRewordingEngine(
    private val cloudAiClient: CloudAiClient = CloudAiClient(),
) {
    suspend fun polish(
        context: Context,
        rawText: String,
        settings: AppSettings,
        recentNotesHint: String = "",
    ): RewordingResult {
        val trimmed = rawText.trim()
        if (!settings.rewordingEnabled || trimmed.length < 4) {
            return RewordingResult(trimmed, trimmed, wasReworded = false, engineUsed = "Disabled", rewordSucceeded = true)
        }

        val customHint = settings.rewordingCustomPrompt.trim()
        val systemPrompt = buildString {
            append(
                "You are a concise voice dictation copy-editor. Fix punctuation, capitalization, spelling, " +
                    "and obviously mistranscribed homophones or clipped words based on surrounding context. " +
                    "Preserve the speaker's exact intent, tone, and personal wording. Never add new ideas, " +
                    "explanations, titles, or surrounding quotes. Output ONLY the cleaned transcript text.",
            )
            if (customHint.isNotEmpty()) {
                append(" User style instruction: ")
                append(customHint)
            }
        }
        val userPrompt = buildString {
            if (recentNotesHint.isNotBlank()) {
                append("Context hints (user terminology/names):\n")
                append(recentNotesHint.take(400))
                append("\n\n")
            }
            append("Raw transcript:\n")
            append(trimmed)
        }

        var errorMsg: String? = null
        var usedProvider = settings.aiDetectedProvider

        val candidate: String? = withTimeoutOrNull(9500L) {
            when (settings.aiEngineMode) {
                AiEngineMode.CLOUD_API -> {
                    val keys = settings.effectiveAiKeys()
                    if (keys.isEmpty()) {
                        errorMsg = "No AI API key configured"
                        null
                    } else {
                        val failover = ApiKeyFailoverExecutor.execute(
                            keys = keys,
                            verifiedPrimaryProvider = settings.aiDetectedProvider,
                            detectProvider = DetectedApiProvider::detectForAi,
                        ) { key, provider, _ ->
                            val modelForKey = if (provider == settings.aiDetectedProvider && settings.aiSelectedModel.isNotBlank()) {
                                settings.aiSelectedModel
                            } else if (provider == DetectedApiProvider.GEMINI) {
                                settings.geminiModel.ifBlank { "gemini-2.5-flash" }
                            } else {
                                "llama-3.3-70b-versatile"
                            }
                            cloudAiClient.completeText(
                                apiKey = key,
                                provider = provider,
                                model = modelForKey,
                                systemPrompt = systemPrompt,
                                userPrompt = userPrompt,
                            )
                        }
                        failover.fold(
                            onSuccess = {
                                usedProvider = it.provider
                                it.value
                            },
                            onFailure = { err ->
                                errorMsg = err.message ?: "Cloud rewording failed"
                                null
                            },
                        )
                    }
                }
                AiEngineMode.LOCAL_LLM -> {
                    runCatching {
                        LocalLlmEngine.completeRawText(
                            context = context,
                            preference = settings.localLlmPreference,
                            modelId = settings.selectedLocalLlmModelId,
                            prompt = "$systemPrompt\n\n$userPrompt",
                        )
                    }.getOrElse { err ->
                        errorMsg = err.message ?: "Local LLM rewording failed"
                        null
                    }
                }
            }
        } ?: run {
            if (errorMsg == null) errorMsg = "Rewording request timed out"
            null
        }

        if (candidate == null && errorMsg != null) {
            return RewordingResult(
                polishedText = trimmed,
                rawText = trimmed,
                wasReworded = false,
                engineUsed = "Pending Reword (${errorMsg!!.take(40)})",
                rewordSucceeded = false,
                failureReason = errorMsg,
            )
        }

        val sanitized = sanitizeOutput(candidate, trimmed)
        val changed = sanitized.isNotBlank() && sanitized != trimmed
        return RewordingResult(
            polishedText = if (sanitized.isNotBlank()) sanitized else trimmed,
            rawText = trimmed,
            wasReworded = changed,
            engineUsed = when {
                !changed -> "Raw preserved"
                settings.aiEngineMode == AiEngineMode.LOCAL_LLM -> "Local LLM Rewording"
                else -> "${usedProvider.displayName} Rewording"
            },
            rewordSucceeded = true,
        )
    }

    companion object {
        internal fun sanitizeOutput(candidate: String?, raw: String): String {
            if (candidate.isNullOrBlank()) return raw
            var clean = candidate.trim()
            if ((clean.startsWith("\"") && clean.endsWith("\"")) ||
                (clean.startsWith("'") && clean.endsWith("'"))
            ) {
                clean = clean.substring(1, clean.length - 1).trim()
            }
            clean = clean.removePrefix("Cleaned transcript:").removePrefix("Transcript:").trim()
            if (clean.isBlank() || clean.length > raw.length * 2.5 + 80 || clean.length < raw.length * 0.35) {
                return raw
            }
            return clean
        }
    }
}
