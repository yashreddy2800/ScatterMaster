package com.scattermaster.app.ai

enum class EngineRecommendationSlot {
    ENGINE_1_SPEECH,
    ENGINE_2_AI_PRIMARY,
    ENGINE_2_AI_SECONDARY,
    ENGINE_3_VISION_PRIMARY,
    ENGINE_3_VISION_FALLBACK,
}

data class FreeProviderTip(
    val slot: EngineRecommendationSlot,
    val badge: String,
    val providerName: String,
    val bestFor: String,
    val freeLimit: String,
    val keyPrefixHint: String,
    val apiKeyUrl: String,
    val steps: List<String>,
)

/**
 * Concise, free-tier-only API recommendations rendered directly inside Engines 1, 2, and 3 cards.
 * Paid / metered providers (OpenAI Whisper, OpenRouter paid credits, Picovoice) are excluded.
 */
object CloudProviderCatalog {
    val RECOMMENDATIONS: List<FreeProviderTip> = listOf(
        FreeProviderTip(
            slot = EngineRecommendationSlot.ENGINE_1_SPEECH,
            badge = "Recommended · Free Tier",
            providerName = "Groq Whisper (whisper-large-v3-turbo)",
            bestFor = "Fastest free cloud speech transcription with multilingual & accent accuracy.",
            freeLimit = "Free tier: 20 RPM · 2,000 req/day · ~8 hrs audio/day (25 MB/clip).",
            keyPrefixHint = "Key starts with gsk_...",
            apiKeyUrl = "https://console.groq.com/keys",
            steps = listOf(
                "Tap Get Key -> Sign in to Groq Console.",
                "Create API Key & copy gsk_...",
                "Paste above (tap + to add backup keys).",
            ),
        ),
        FreeProviderTip(
            slot = EngineRecommendationSlot.ENGINE_2_AI_PRIMARY,
            badge = "Recommended #1 · Free Tier",
            providerName = "Groq (llama-3.3-70b / gpt-oss-120b)",
            bestFor = "Ultra-fast rewording & 4-bucket classification; reuses your Groq key.",
            freeLimit = "Free tier: 30 RPM · 1,000–14,400 req/day across free Groq models.",
            keyPrefixHint = "Key starts with gsk_...",
            apiKeyUrl = "https://console.groq.com/keys",
            steps = listOf(
                "Open console.groq.com/keys & copy gsk_...",
                "Paste key & tap Verify (tap + for backup keys).",
            ),
        ),
        FreeProviderTip(
            slot = EngineRecommendationSlot.ENGINE_2_AI_SECONDARY,
            badge = "Recommended #2 · Free Tier",
            providerName = "Google Gemini (gemini-2.5-flash)",
            bestFor = "Deep 1M-token cross-note context & multilingual reasoning.",
            freeLimit = "Free tier: daily AI Studio project quota (resets midnight PT).",
            keyPrefixHint = "Key starts with AIza...",
            apiKeyUrl = "https://aistudio.google.com/apikey",
            steps = listOf(
                "Open aistudio.google.com/apikey -> Create API Key.",
                "Paste AIza... as primary or backup key.",
            ),
        ),
        FreeProviderTip(
            slot = EngineRecommendationSlot.ENGINE_3_VISION_PRIMARY,
            badge = "Best for Photo & Video · Free Tier",
            providerName = "Google Gemini Vision + Files API",
            bestFor = "Handwritten physical notebook OCR + full audio/video MP4 analysis up to 2 GB.",
            freeLimit = "Free tier: 2 GB video uploads via Files API (~300 tokens/sec video).",
            keyPrefixHint = "Key starts with AIza...",
            apiKeyUrl = "https://aistudio.google.com/apikey",
            steps = listOf(
                "Open aistudio.google.com/apikey -> Create API Key.",
                "Paste AIza... here (or share your Engine 2 Gemini key automatically).",
            ),
        ),
        FreeProviderTip(
            slot = EngineRecommendationSlot.ENGINE_3_VISION_FALLBACK,
            badge = "Backup Free Tier",
            providerName = "Groq Vision (Llama 4 Scout)",
            bestFor = "Notebook photo OCR & 3-frame video summary using an existing Groq key.",
            freeLimit = "Free tier: up to 5 images/frames per request within Groq free limits.",
            keyPrefixHint = "Key starts with gsk_...",
            apiKeyUrl = "https://console.groq.com/keys",
            steps = listOf(
                "Add gsk_... via + above to run notebook photos & video frames cleanly without Gemini.",
            ),
        ),
    )

    fun forEngine1(): List<FreeProviderTip> =
        RECOMMENDATIONS.filter { it.slot == EngineRecommendationSlot.ENGINE_1_SPEECH }

    fun forEngine2(): List<FreeProviderTip> =
        RECOMMENDATIONS.filter {
            it.slot == EngineRecommendationSlot.ENGINE_2_AI_PRIMARY ||
                it.slot == EngineRecommendationSlot.ENGINE_2_AI_SECONDARY
        }

    fun forEngine3(): List<FreeProviderTip> =
        RECOMMENDATIONS.filter {
            it.slot == EngineRecommendationSlot.ENGINE_3_VISION_PRIMARY ||
                it.slot == EngineRecommendationSlot.ENGINE_3_VISION_FALLBACK
        }
}
