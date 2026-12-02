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
enum class FloatingBubbleStyle(val label: String, val subtitle: String) {
    ORB_HALO("Orb Halo", "Breathing ambient halo around glyph core"),
    MINIMAL_RING("Minimal Ring", "Thin translucent precision stroke"),
    EDITORIAL_PILL("Editorial Pill", "Compact pill badge + live dot"),
    LIQUID_SQUIRCLE("Liquid Squircle", "Material 3 Expressive rounded tile"),
    STEALTH_DOT("Stealth Dot", "Frosted micro-dot that expands on touch"),
}

@Serializable
enum class DesignPreset(val label: String, val subtitle: String) {
    MATERIAL_YOU("Material You", "Dynamic wallpaper palette (Android 12+)"),
    EDITORIAL_IVORY("Editorial Ink & Ivory", "Calm journal surfaces & serif headers"),
    BOTANICAL_SAGE("Botanical Sage & Teal", "Soft organic tonal green containers"),
    MIDNIGHT_SLATE("Midnight Slate Expressive", "Deep slate indigo high-contrast containers"),
    COMPACT_DENSE("Compact Ultra-Dense", "Tighter 4-8dp rows & maximum density"),
}

@Serializable
enum class WakeListenMode(val label: String, val subtitle: String) {
    TIMED_SESSION("Timed Session (30/45/60m)", "Recommended for shower/dishes (<2% total battery, works locked)"),
    BLUETOOTH_CONNECTED("Earbuds Auto-Arm", "Listens only while Bluetooth earbuds are connected"),
    ALWAYS_ARMED("24/7 Always-Armed (Lock Screen)", "~1.5-3%/hr continuous KWS on 10,000 mAh"),
    SCREEN_ON_ONLY("Screen-On Only", "No screen-off background listening"),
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
