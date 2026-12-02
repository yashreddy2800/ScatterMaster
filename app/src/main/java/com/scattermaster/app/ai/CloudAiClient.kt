package com.scattermaster.app.ai

import com.scattermaster.app.data.model.DetectedApiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class AiKeyVerificationResult(
    val verified: Boolean,
    val detectedProvider: DetectedApiProvider,
    val selectedModel: String,
    val availableModels: List<String>,
    val statusMessage: String,
    val latencyMs: Long = 0L,
)

/**
 * Separate Cloud AI Client for AI Classification (with multi-note cross-referencing),
 * live `/models` listing, and Timeline Synthesis. Never shares credentials with Voice Transcription.
 */
class CloudAiClient {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .build()

    @Serializable
    private data class OpenAiChatMessage(
        val role: String,
        val content: String,
    )

    @Serializable
    private data class OpenAiChatReq(
        val model: String,
        val messages: List<OpenAiChatMessage>,
        val temperature: Double = 0.1,
    )

    @Serializable
    private data class GeminiGenReq(
        val contents: List<GeminiContent>,
        val generationConfig: GeminiGenConfig,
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
    private data class GeminiGenConfig(
        val temperature: Double = 0.1,
        val responseMimeType: String = "application/json",
    )

    suspend fun verifyAndFetchModels(
        apiKey: String,
        preferredModel: String = "",
    ): AiKeyVerificationResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext AiKeyVerificationResult(
                verified = false,
                detectedProvider = DetectedApiProvider.UNKNOWN,
                selectedModel = "",
                availableModels = emptyList(),
                statusMessage = "Not detected (paste a Groq, Gemini, OpenAI, or OpenRouter AI key)",
            )
        }

        val candidates = when (val initial = DetectedApiProvider.detectForAi(cleanKey)) {
            DetectedApiProvider.UNKNOWN -> listOf(
                DetectedApiProvider.GROQ,
                DetectedApiProvider.GEMINI,
                DetectedApiProvider.OPENAI,
                DetectedApiProvider.OPENROUTER,
            )
            else -> listOf(initial)
        }

        val startNs = System.nanoTime()
        var lastError: String? = null

        for (provider in candidates) {
            val attempt = runCatching {
                val models = fetchModels(cleanKey, provider)
                val pickedModel = preferredModel.trim()
                    .takeIf { it.isNotBlank() && (models.isEmpty() || it in models) }
                    ?: pickDefaultModel(provider, models)
                // Verify real structured JSON inference works using this key + pickedModel
                val testReply = completeJson(
                    apiKey = cleanKey,
                    provider = provider,
                    model = pickedModel,
                    systemPrompt = "Return valid JSON only.",
                    userPrompt = "Respond with exact JSON: {\"ok\":true,\"bucket\":\"DAILY_RITUAL\"}",
                )
                if (!testReply.contains("{")) error("Unexpected non-JSON AI response")
                models to pickedModel
            }
            if (attempt.isSuccess) {
                val (models, picked) = attempt.getOrThrow()
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                return@withContext AiKeyVerificationResult(
                    verified = true,
                    detectedProvider = provider,
                    selectedModel = picked,
                    availableModels = models,
                    statusMessage = "Verified ${provider.displayName} · $picked (${models.size} models, ${ms}ms)",
                    latencyMs = ms,
                )
            } else {
                lastError = attempt.exceptionOrNull()?.message
            }
        }

        AiKeyVerificationResult(
            verified = false,
            detectedProvider = DetectedApiProvider.UNKNOWN,
            selectedModel = "",
            availableModels = emptyList(),
            statusMessage = "Not detected${lastError?.let { " ($it)" } ?: ""}",
        )
    }

    fun fetchModels(apiKey: String, provider: DetectedApiProvider): List<String> {
        val requestBuilder = Request.Builder().get()
        when (provider) {
            DetectedApiProvider.GEMINI -> requestBuilder
                .url("${provider.baseUrl}/models")
                .addHeader("x-goog-api-key", apiKey)
            DetectedApiProvider.GROQ, DetectedApiProvider.OPENAI, DetectedApiProvider.OPENROUTER -> requestBuilder
                .url("${provider.baseUrl}/models")
                .addHeader("Authorization", "Bearer $apiKey")
            else -> error("Unknown provider")
        }

        client.newCall(requestBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} listing ${provider.displayName} models")
            val body = resp.body.string()
            val root = json.parseToJsonElement(body).jsonObject

            val rawIds = when (provider) {
                DetectedApiProvider.GEMINI -> {
                    root["models"]?.jsonArray.orEmpty().mapNotNull { el ->
                        val obj = el.jsonObject
                        val name = obj["name"]?.jsonPrimitive?.content?.removePrefix("models/") ?: return@mapNotNull null
                        val methods = obj["supportedGenerationMethods"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }.orEmpty()
                        if ("generateContent" in methods || methods.isEmpty()) name else null
                    }
                }
                else -> {
                    root["data"]?.jsonArray.orEmpty().mapNotNull { el ->
                        el.jsonObject["id"]?.jsonPrimitive?.content
                    }
                }
            }

            return rawIds
                .filterNot { id ->
                    val l = id.lowercase()
                    l.contains("whisper") ||
                        l.contains("transcribe") ||
                        l.contains("tts") ||
                        l.contains("embedding") ||
                        l.contains("moderation") ||
                        l.contains("dall-e") ||
                        l.contains("sora") ||
                        l.contains("orpheus") ||
                        l.contains("guard") ||
                        l.contains("imagen") ||
                        l.contains("veo")
                }
                .distinct()
                .sorted()
        }
    }

    suspend fun completeText(
        apiKey: String,
        provider: DetectedApiProvider,
        model: String,
        systemPrompt: String,
        userPrompt: String,
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "AI API key missing" }
        val resolvedProvider = if (provider != DetectedApiProvider.UNKNOWN) provider else DetectedApiProvider.detectForAi(cleanKey)
        val cleanModel = model.trim().removePrefix("models/").ifBlank { pickDefaultModel(resolvedProvider, emptyList()) }

        when (resolvedProvider) {
            DetectedApiProvider.GEMINI -> callGeminiResponse(cleanKey, cleanModel, systemPrompt, userPrompt, jsonOnly = false)
            DetectedApiProvider.GROQ, DetectedApiProvider.OPENAI, DetectedApiProvider.OPENROUTER ->
                callOpenAiCompatibleResponse(resolvedProvider.baseUrl, cleanKey, cleanModel, systemPrompt, userPrompt, stripJson = false)
            else -> error("Unsupported AI provider")
        }
    }

    suspend fun completeJson(
        apiKey: String,
        provider: DetectedApiProvider,
        model: String,
        systemPrompt: String,
        userPrompt: String,
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "AI API key missing" }
        val resolvedProvider = if (provider != DetectedApiProvider.UNKNOWN) provider else DetectedApiProvider.detectForAi(cleanKey)
        val cleanModel = model.trim().removePrefix("models/").ifBlank { pickDefaultModel(resolvedProvider, emptyList()) }

        when (resolvedProvider) {
            DetectedApiProvider.GEMINI -> callGeminiResponse(cleanKey, cleanModel, systemPrompt, userPrompt, jsonOnly = true)
            DetectedApiProvider.GROQ, DetectedApiProvider.OPENAI, DetectedApiProvider.OPENROUTER ->
                callOpenAiCompatibleResponse(resolvedProvider.baseUrl, cleanKey, cleanModel, systemPrompt, userPrompt, stripJson = true)
            else -> error("Unsupported AI provider")
        }
    }

    private fun callGeminiResponse(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        jsonOnly: Boolean,
    ): String {
        val combined = "$systemPrompt\n\n$userPrompt"
        val payload = json.encodeToString(
            GeminiGenReq(
                contents = listOf(GeminiContent(parts = listOf(GeminiPart(text = combined)))),
                generationConfig = GeminiGenConfig(
                    temperature = 0.1,
                    responseMimeType = if (jsonOnly) "application/json" else "text/plain",
                ),
            ),
        )
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("Gemini HTTP ${resp.code}")
            val root = json.parseToJsonElement(resp.body.string()).jsonObject
            val candidates = root["candidates"]?.jsonArray.orEmpty()
            val text = candidates.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray.orEmpty()
                .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }
                .joinToString("")
            if (text.isBlank()) error("Empty Gemini response")
            return if (jsonOnly) stripMarkdownJsonFences(text) else text.trim()
        }
    }

    private fun callOpenAiCompatibleResponse(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        stripJson: Boolean,
    ): String {
        val payload = json.encodeToString(
            OpenAiChatReq(
                model = model,
                messages = listOf(
                    OpenAiChatMessage(role = "system", content = systemPrompt),
                    OpenAiChatMessage(role = "user", content = userPrompt),
                ),
                temperature = 0.1,
            ),
        )
        val request = Request.Builder()
            .url("$baseUrl/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("AI HTTP ${resp.code}")
            val root: JsonObject = json.parseToJsonElement(resp.body.string()).jsonObject
            val content = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.content
                ?.trim()
                .orEmpty()
            if (content.isBlank()) error("Empty AI response")
            return if (stripJson) stripMarkdownJsonFences(content) else content.trim()
        }
    }

    private fun pickDefaultModel(provider: DetectedApiProvider, available: List<String>): String {
        val preferred = when (provider) {
            DetectedApiProvider.GROQ -> listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b", "qwen/qwen3.8-27b")
            DetectedApiProvider.GEMINI -> listOf("gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-3.5-flash")
            DetectedApiProvider.OPENAI -> listOf("gpt-4.1-mini", "gpt-4o-mini")
            DetectedApiProvider.OPENROUTER -> listOf("meta-llama/llama-3.3-70b-instruct:free", "google/gemini-2.0-flash-exp:free")
            DetectedApiProvider.UNKNOWN -> emptyList()
        }
        return preferred.firstOrNull { p -> available.any { it.equals(p, ignoreCase = true) } }
            ?: available.firstOrNull()
            ?: preferred.firstOrNull().orEmpty()
    }

    private fun stripMarkdownJsonFences(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("```")) {
            return trimmed
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }
}
