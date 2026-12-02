package com.scattermaster.app.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

data class CloudTranscriptionResult(
    val text: String,
    val engine: String,
    val model: String,
    val latencyMs: Long,
)

/**
 * Cloud-first audio transcription client adapted from DictateKeyboard's Gemini native
 * (`generateContent` inline_data WAV + `interactions` dedicated STT) and OpenAI-compatible
 * multipart `/audio/transcriptions` patterns.
 */
class CloudAudioTranscriber {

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
    private data class GeminiGenerateReq(
        val contents: List<GeminiContent>,
        val generationConfig: GeminiGenConfig,
    )

    @Serializable
    private data class GeminiContent(
        val parts: List<GeminiPart>,
    )

    @Serializable
    private data class GeminiPart(
        val text: String? = null,
        val inlineData: GeminiInlineData? = null,
    )

    @Serializable
    private data class GeminiInlineData(
        val mimeType: String,
        val data: String,
    )

    @Serializable
    private data class GeminiGenConfig(
        val temperature: Double = 0.0,
        val thinkingConfig: GeminiThinkingConfig? = null,
    )

    @Serializable
    private data class GeminiThinkingConfig(
        val thinkingLevel: String,
    )

    @Serializable
    private data class GeminiGenerateResp(
        val candidates: List<GeminiRespCandidate> = emptyList(),
    )

    @Serializable
    private data class GeminiRespCandidate(
        val content: GeminiRespContent? = null,
    )

    @Serializable
    private data class GeminiRespContent(
        val parts: List<GeminiRespPart> = emptyList(),
    )

    @Serializable
    private data class GeminiRespPart(
        val text: String? = null,
    )

    @Serializable
    private data class GeminiInteractionReq(
        val model: String,
        val input: List<GeminiInteractionInput>,
        val generation_config: GeminiInteractionGenConfig,
    )

    @Serializable
    private data class GeminiInteractionInput(
        val type: String = "audio",
        val data: String,
        val mime_type: String = "audio/wav",
    )

    @Serializable
    private data class GeminiInteractionGenConfig(
        val transcription_config: GeminiTranscriptionConfig = GeminiTranscriptionConfig(),
    )

    @Serializable
    private data class GeminiTranscriptionConfig(
        val mode: GeminiTranscriptionMode = GeminiTranscriptionMode(),
    )

    @Serializable
    private data class GeminiTranscriptionMode(
        val type: String = "smart",
    )

    @Serializable
    private data class GeminiInteractionResp(
        val output_text: String? = null,
        val steps: List<GeminiInteractionStep> = emptyList(),
    )

    @Serializable
    private data class GeminiInteractionStep(
        val type: String? = null,
        val content: List<GeminiRespPart> = emptyList(),
    )

    @Serializable
    private data class OpenAiSttResp(
        val text: String = "",
    )

    suspend fun transcribeWav(
        wavFile: File,
        geminiApiKey: String,
        geminiSttModel: String,
        geminiFallbackModel: String,
        openAiBaseUrl: String = "",
        openAiApiKey: String = "",
        openAiModel: String = "whisper-large-v3-turbo",
    ): Result<CloudTranscriptionResult> = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        if (!wavFile.exists() || wavFile.length() <= 44L) {
            return@withContext Result.failure(IllegalArgumentException("Recorded WAV file is empty"))
        }

        val cleanGeminiKey = geminiApiKey.trim()
        if (cleanGeminiKey.isNotEmpty()) {
            val cleanModel = geminiSttModel.trim().removePrefix("models/").ifBlank { DEFAULT_GEMINI_STT_MODEL }
            val result = if (cleanModel.contains("transcribe", ignoreCase = true)) {
                runCatching {
                    transcribeGeminiInteractions(wavFile, cleanGeminiKey, cleanModel)
                }.recoverCatching {
                    val chatModel = geminiFallbackModel.trim().removePrefix("models/").ifBlank { DEFAULT_GEMINI_MODEL }
                    transcribeGeminiGenerateContent(wavFile, cleanGeminiKey, chatModel)
                }
            } else {
                runCatching {
                    transcribeGeminiGenerateContent(wavFile, cleanGeminiKey, cleanModel)
                }
            }
            if (result.isSuccess) {
                val (text, usedModel) = result.getOrThrow()
                val elapsed = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                return@withContext Result.success(
                    CloudTranscriptionResult(
                        text = text,
                        engine = "Gemini 3 Cloud STT",
                        model = usedModel,
                        latencyMs = elapsed,
                    ),
                )
            }
        }

        val cleanOaiKey = openAiApiKey.trim()
        val cleanBase = openAiBaseUrl.trim().trimEnd('/')
        if (cleanOaiKey.isNotEmpty() && cleanBase.isNotEmpty()) {
            val oaiResult = runCatching {
                transcribeOpenAiCompatible(wavFile, cleanBase, cleanOaiKey, openAiModel)
            }
            if (oaiResult.isSuccess) {
                val elapsed = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                return@withContext Result.success(
                    CloudTranscriptionResult(
                        text = oaiResult.getOrThrow(),
                        engine = "Cloud OpenAI-Compatible STT",
                        model = openAiModel,
                        latencyMs = elapsed,
                    ),
                )
            }
        }

        Result.failure(IllegalStateException("Cloud transcription key not configured or network unavailable"))
    }

    /**
     * Checks a short ambient speech burst for the wake phrase when local SpeechRecognizer struggles
     * (e.g., background music or distant microphone).
     */
    suspend fun checkWakePhraseInWav(
        wavFile: File,
        wakePhrase: String,
        geminiApiKey: String,
        geminiModel: String,
    ): String? = withContext(Dispatchers.IO) {
        val key = geminiApiKey.trim()
        if (key.isEmpty() || !wavFile.exists() || wavFile.length() <= 44L) return@withContext null
        val model = geminiModel.trim().removePrefix("models/").ifBlank { DEFAULT_GEMINI_MODEL }
        val base64 = Base64.encodeToString(wavFile.readBytes(), Base64.NO_WRAP)
        val prompt = """
            Listen to this short audio clip. Transcribe any spoken words verbatim, especially if the speaker says "$wakePhrase".
            If there is only music or noise and no human speech, output an empty string.
            Output only the raw spoken text.
        """.trimIndent()

        runCatching {
            callGeminiGenerateAudio(base64, prompt, key, model, useNoneThinking = true)
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun transcribeGeminiInteractions(
        wavFile: File,
        apiKey: String,
        model: String,
    ): Pair<String, String> {
        val base64 = Base64.encodeToString(wavFile.readBytes(), Base64.NO_WRAP)
        val payload = json.encodeToString(
            GeminiInteractionReq(
                model = model,
                input = listOf(GeminiInteractionInput(data = base64, mime_type = "audio/wav")),
                generation_config = GeminiInteractionGenConfig(),
            ),
        )
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/interactions")
            .addHeader("x-goog-api-key", apiKey)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Gemini Interactions HTTP ${response.code}")
            val body = response.body.string()
            val decoded = json.decodeFromString<GeminiInteractionResp>(body)
            val fromSteps = decoded.steps
                .filter { it.type != "user_input" }
                .lastOrNull { step -> step.content.any { !it.text.isNullOrBlank() } }
                ?.content.orEmpty()
                .mapNotNull { it.text }
                .joinToString("")
            val text = fromSteps.ifBlank { decoded.output_text.orEmpty() }.trim()
            if (text.isEmpty()) error("Empty Gemini Interactions transcript")
            return text to model
        }
    }

    private fun transcribeGeminiGenerateContent(
        wavFile: File,
        apiKey: String,
        model: String,
    ): Pair<String, String> {
        val base64 = Base64.encodeToString(wavFile.readBytes(), Base64.NO_WRAP)
        val instruction = "Transcribe the speech in the audio exactly as spoken, with correct punctuation and capitalization. Output only the transcription text. Do not add any preamble, commentary, or formatting. If there is no intelligible speech, output nothing at all."
        val text = runCatching {
            callGeminiGenerateAudio(base64, instruction, apiKey, model, useNoneThinking = true)
        }.recoverCatching {
            callGeminiGenerateAudio(base64, instruction, apiKey, model, useNoneThinking = false)
        }.getOrThrow()

        if (text.isBlank()) error("Empty Gemini transcript")
        return text.trim() to model
    }

    private fun callGeminiGenerateAudio(
        base64Wav: String,
        instruction: String,
        apiKey: String,
        model: String,
        useNoneThinking: Boolean,
    ): String {
        val payload = json.encodeToString(
            GeminiGenerateReq(
                contents = listOf(
                    GeminiContent(
                        parts = listOf(
                            GeminiPart(text = instruction),
                            GeminiPart(inlineData = GeminiInlineData(mimeType = "audio/wav", data = base64Wav)),
                        ),
                    ),
                ),
                generationConfig = GeminiGenConfig(
                    temperature = 0.0,
                    thinkingConfig = if (useNoneThinking) GeminiThinkingConfig("none") else null,
                ),
            ),
        )
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Gemini HTTP ${response.code}")
            val parsed = json.decodeFromString<GeminiGenerateResp>(response.body.string())
            return parsed.candidates.firstOrNull()?.content?.parts.orEmpty()
                .mapNotNull { it.text }
                .joinToString("")
                .trim()
        }
    }

    private fun transcribeOpenAiCompatible(
        wavFile: File,
        baseUrl: String,
        apiKey: String,
        model: String,
    ): String {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart(
                "file",
                wavFile.name,
                wavFile.asRequestBody("audio/wav".toMediaType()),
            )
            .build()

        val request = Request.Builder()
            .url("$baseUrl/audio/transcriptions")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Cloud STT HTTP ${response.code}")
            val decoded = json.decodeFromString<OpenAiSttResp>(response.body.string())
            if (decoded.text.isBlank()) error("Empty cloud STT transcript")
            return decoded.text.trim()
        }
    }

    companion object {
        const val DEFAULT_GEMINI_STT_MODEL = "gemini-3.5-transcribe"
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash"
    }
}
