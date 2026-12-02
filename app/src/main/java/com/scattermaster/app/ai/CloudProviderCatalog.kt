package com.scattermaster.app.ai

data class CloudProviderDirectoryEntry(
    val id: String,
    val name: String,
    val roleLabel: String,
    val keyPrefixHint: String,
    val apiKeyUrl: String,
    val rateLimitUrl: String,
    val freeTierSummary: String,
    val videoNote: String,
    val setupSteps: List<String>,
    val isRecommended: Boolean = false,
)

/**
 * Curated cloud & hybrid provider directory surfaced directly inside the first-run Setup Wizard
 * and Cloud Engine Settings so users have verified links, instructions, and free-tier quotas.
 */
object CloudProviderCatalog {
    val PROVIDERS: List<CloudProviderDirectoryEntry> = listOf(
        CloudProviderDirectoryEntry(
            id = "groq",
            name = "Groq (Best Single-Key All-in-One)",
            roleLabel = "Speech STT + AI Rewording + AI Judgment",
            keyPrefixHint = "Starts with gsk_...",
            apiKeyUrl = "https://console.groq.com/keys",
            rateLimitUrl = "https://console.groq.com/docs/rate-limits",
            freeTierSummary = "Speech (whisper-large-v3-turbo): 20 RPM, 2,000 RPD, 2 hrs audio/hr, 8 hrs audio/day (25 MB/file). Chat (openai/gpt-oss-120b, openai/gpt-oss-20b, qwen/qwen3.8-27b): 30 RPM, 1,000 RPD, 8,000 TPM, 200,000 TPD.",
            videoNote = "Supports image/frame vision (qwen/qwen3.8-27b max 3 images, Llama 4 max 5 images) + audio transcription; no native raw MP4 stream.",
            setupSteps = listOf(
                "Open console.groq.com/keys and sign in with Google/GitHub.",
                "Click 'Create API Key', copy the gsk_... secret.",
                "Paste into Speech Engine (and optionally reuse the same gsk_... key in AI Engine 2).",
            ),
            isRecommended = true,
        ),
        CloudProviderDirectoryEntry(
            id = "gemini",
            name = "Google Gemini (AI Studio)",
            roleLabel = "Best for Notebook Photos, Videos & Huge Cross-Note Context",
            keyPrefixHint = "Starts with AIza...",
            apiKeyUrl = "https://aistudio.google.com/",
            rateLimitUrl = "https://ai.google.dev/gemini-api/docs/rate-limits",
            freeTierSummary = "Free project quotas reset midnight PT (gemini-2.5-flash-lite active; exact RPM/TPM/RPD visible in AI Studio Console). Supports up to 2 GB video files via Gemini Files API (~300 tokens/sec).",
            videoNote = "True native audio+video understanding (~1 hr max on 1M context, constrained by project TPM).",
            setupSteps = listOf(
                "Open aistudio.google.com -> 'Get API key' -> 'Create API key'.",
                "Copy the AIza... key and paste into AI Engine 2 (and Video/Photo analysis).",
                "Tap 'Test Key & Detect Models' to fetch your available Gemini models.",
            ),
            isRecommended = true,
        ),
        CloudProviderDirectoryEntry(
            id = "openrouter",
            name = "OpenRouter",
            roleLabel = "Rewording & Cross-Note AI Judgment (Text Only)",
            keyPrefixHint = "Starts with sk-or-...",
            apiKeyUrl = "https://openrouter.ai/keys",
            rateLimitUrl = "https://openrouter.ai/docs/api-reference/limits",
            freeTierSummary = ":free models: 20 RPM, 50 RPD (< \$10 lifetime purchases) or 1,000 RPD (\$10+ lifetime credits).",
            videoNote = "No Whisper audio transcription endpoint; pair with Groq or Local STT for voice.",
            setupSteps = listOf(
                "Open openrouter.ai/keys and create a free key (sk-or-...).",
                "Paste into AI Engine 2 and pick a ':free' model from the dropdown.",
            ),
        ),
        CloudProviderDirectoryEntry(
            id = "openai",
            name = "OpenAI",
            roleLabel = "Speech STT + AI Rewording & Judgment (Metered Tier)",
            keyPrefixHint = "Starts with sk-...",
            apiKeyUrl = "https://platform.openai.com/api-keys",
            rateLimitUrl = "https://platform.openai.com/docs/guides/rate-limits",
            freeTierSummary = "Metered usage tiers (requires eligible promo credits or \$5+ prepaid Build Tier; no ongoing blanket free quota).",
            videoNote = "Audio transcription via gpt-4o-mini-transcribe; frame-based vision only.",
            setupSteps = listOf(
                "Open platform.openai.com/api-keys and generate a project key.",
                "Ensure billing credits are active, then test directly in Engine 1 or Engine 2.",
            ),
        ),
        CloudProviderDirectoryEntry(
            id = "picovoice",
            name = "Picovoice Cheetah (On-Device Streaming STT)",
            roleLabel = "Local .pv Ultra-Low-Latency Dictation",
            keyPrefixHint = "AccessKey from Console",
            apiKeyUrl = "https://console.picovoice.ai/",
            rateLimitUrl = "https://picovoice.ai/docs/cheetah/",
            freeTierSummary = "Free tier personal AccessKey with 100% local offline audio processing (requires periodic online license check).",
            videoNote = "Speech-to-text audio only.",
            setupSteps = listOf(
                "Open console.picovoice.ai, sign in, and copy your AccessKey.",
                "Paste it into Picovoice Settings and download any Cheetah .pv language model (~35 MB).",
            ),
        ),
    )
}
