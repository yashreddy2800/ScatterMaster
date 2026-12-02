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
)

/**
 * Post-stop AI transcript polisher: corrects punctuation, spelling, capitalization, and
 * contextually mistranscribed words BEFORE the 5-second editable user review, using Engine 2.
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
            return RewordingResult(trimmed, trimmed, wasReworded = false, engineUsed = "Disabled")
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

        val candidate = withTimeoutOrNull(9500L) {
            when (settings.aiEngineMode) {
                AiEngineMode.CLOUD_API -> {
                    val key = settings.aiApiKey.trim().ifBlank { settings.geminiApiKey.trim() }
                    if (key.isBlank()) null
                    else {
                        val provider = if (settings.aiDetectedProvider != DetectedApiProvider.UNKNOWN) {
                            settings.aiDetectedProvider
                        } else {
                            DetectedApiProvider.detectForAi(key)
                        }
                        runCatching {
                            cloudAiClient.completeText(
                                apiKey = key,
                                provider = provider,
                                model = settings.aiSelectedModel,
                                systemPrompt = systemPrompt,
                                userPrompt = userPrompt,
                            )
                        }.getOrNull()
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
                    }.getOrNull()
                }
            }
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
                else -> "${settings.aiDetectedProvider.displayName} Rewording"
            },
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
            // Guard against hallucinated bloat or accidental truncation
            if (clean.isBlank() || clean.length > raw.length * 2.5 + 80 || clean.length < raw.length * 0.35) {
                return raw
            }
            return clean
        }
    }
}
