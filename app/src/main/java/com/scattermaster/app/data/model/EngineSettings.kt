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
enum class HapticIntensity(val label: String) {
    SUBTLE("Subtle"),
    CRISP("Crisp"),
    STRONG("Strong"),
}

@Serializable
enum class WakeTonePreset(val label: String, val subtitle: String) {
    ASSISTANT_BLOOM("Assistant Bloom", "Warm rising 3-note harmonic chime like Google Assistant"),
    GEMINI_SPARKLE("Gemini Sparkle", "Bright crystalline octave chime D5 → A5 → D6"),
    SIRI_PULSE("Dual Pulse Tone", "Velvet low-to-mid tonal pulse F4 → C5"),
    WARM_MARIMBA("Warm Marimba", "Soft wooden acoustic mallet strike G4 → B4"),
    CRYSTAL_DROPLET("Crystal Droplet", "Clean high glass droplet chime A5 → E6"),
    ZEN_BELL("Soft Zen Bell", "Gentle singing bowl resonance E5 / B4"),
    STUDIO_SLATE("Studio Slate", "Crisp percussive production cue"),
    SOFT_CHIME("Classic Soft Chime", "Warm balanced 2-note chime"),
    CRISP_PING("Crisp Ping", "Short bright high-clarity confirmation ping"),
    DOUBLE_BEEP("Double Beep", "Distinct quick two-beat beep"),
    SILENT("Silent (Haptics Only)", "No sound cue — tactile vibration pulse only"),
}

@Serializable
enum class DesignPreset(val label: String, val subtitle: String) {
    MATERIAL_YOU("Material You", "Dynamic wallpaper palette"),
    EDITORIAL_IVORY("Editorial Ivory", "Calm paper & serif headers"),
    BOTANICAL_SAGE("Botanical Sage", "Soft organic green surfaces"),
    MIDNIGHT_SLATE("Midnight Slate", "Deep indigo high contrast"),
    COMPACT_DENSE("Compact Dense", "Tight 4–8dp high density"),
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
