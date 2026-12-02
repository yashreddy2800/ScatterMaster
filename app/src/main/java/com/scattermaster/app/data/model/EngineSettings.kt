package com.scattermaster.app.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class TranscriptionMode(val label: String) {
    LOCAL_SHERPA("Local On-Device Models (Sherpa-ONNX)"),
    CLOUD_API("Cloud Transcription (API Key)"),
}

@Serializable
enum class AiEngineMode(val label: String) {
    CLOUD_API("Cloud AI Engine (Recommended)"),
    LOCAL_LLM("Local On-Device LLM (Optional / High RAM)"),
}

@Serializable
enum class LocalLlmRuntimePreference(val label: String) {
    SYSTEM_GEMINI_NANO("System Gemini Nano (Android AICore)"),
    LITERT_LM_ON_DEMAND("On-Demand .litertlm Model (LiteRT-LM)"),
}

@Serializable
enum class DetectedApiProvider(val displayName: String, val baseUrl: String) {
    GROQ("Groq", "https://api.groq.com/openai/v1"),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta"),
    OPENAI("OpenAI", "https://api.openai.com/v1"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1"),
    UNKNOWN("Not detected", "");

    companion object {
        fun detectForTranscription(apiKey: String): DetectedApiProvider {
            val k = apiKey.trim()
            return when {
                k.startsWith("gsk_") -> GROQ
                k.startsWith("AIza") -> GEMINI
                k.startsWith("sk-or-") -> UNKNOWN
                k.startsWith("sk-") -> OPENAI
                else -> UNKNOWN
            }
        }

        fun detectForAi(apiKey: String): DetectedApiProvider {
            val k = apiKey.trim()
            return when {
                k.startsWith("gsk_") -> GROQ
                k.startsWith("AIza") -> GEMINI
                k.startsWith("sk-or-") -> OPENROUTER
                k.startsWith("sk-") -> OPENAI
                else -> UNKNOWN
            }
        }
    }
}
