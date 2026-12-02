package com.scattermaster.app.ai

import android.content.Context
import android.util.Base64
import com.scattermaster.app.capture.WakePhraseMatcher
import com.scattermaster.app.data.model.DetectedApiProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin

data class CloudTranscriptionResult(
    val text: String,
    val engine: String,
    val model: String,
    val latencyMs: Long,
)

data class TranscriptionKeyVerificationResult(
    val verified: Boolean,
    val detectedProvider: DetectedApiProvider,
    val detectedModel: String,
    val statusMessage: String,
    val latencyMs: Long = 0L,
)

/**
 * Cloud audio transcription engine supporting single-key auto-detection (Groq recommended,
 * plus Gemini & OpenAI), real 16 kHz `.wav` audio verification tests, and fast chunked live
 * preview sessions for Groq while preserving full raw `.wav` capture.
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

    fun defaultModelFor(provider: DetectedApiProvider): String = when (provider) {
        DetectedApiProvider.GROQ -> DEFAULT_GROQ_STT_MODEL
        DetectedApiProvider.GEMINI -> DEFAULT_GEMINI_MODEL
        DetectedApiProvider.OPENAI -> DEFAULT_OPENAI_STT_MODEL
        else -> ""
    }

    /**
     * Auto-detects the transcription provider from the pasted key and sends a genuine 16 kHz mono WAV
     * audio probe to the audio endpoint. Provider + model are returned as verified ONLY if both key
     * detection and audio request execution succeed.
     */
    suspend fun verifyAndTestAudioKey(
        context: Context,
        apiKey: String,
    ): TranscriptionKeyVerificationResult = withContext(Dispatchers.IO) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) {
            return@withContext TranscriptionKeyVerificationResult(
                verified = false,
                detectedProvider = DetectedApiProvider.UNKNOWN,
                detectedModel = "",
                statusMessage = "Not detected (paste a Groq, Gemini, or OpenAI key)",
            )
        }
        if (clean.startsWith("sk-or-")) {
            return@withContext TranscriptionKeyVerificationResult(
                verified = false,
                detectedProvider = DetectedApiProvider.UNKNOWN,
                detectedModel = "",
                statusMessage = "Not detected (OpenRouter does not provide Whisper STT; use Groq gsk_... or Gemini)",
            )
        }

        val candidates = when (val initial = DetectedApiProvider.detectForTranscription(clean)) {
            DetectedApiProvider.UNKNOWN -> listOf(
                DetectedApiProvider.GROQ,
                DetectedApiProvider.OPENAI,
                DetectedApiProvider.GEMINI,
            )
            else -> listOf(initial)
        }

        val probeWav = File(context.cacheDir, "stt_probe_16k.wav")
        writeProbeWav(probeWav)

        val startNs = System.nanoTime()
        var lastErr: String? = null
        try {
            for (provider in candidates) {
                val attempt = runCatching {
                    when (provider) {
                        DetectedApiProvider.GROQ -> {
                            executeOpenAiCompatibleRaw(probeWav, DetectedApiProvider.GROQ.baseUrl, clean, DEFAULT_GROQ_STT_MODEL)
                            DEFAULT_GROQ_STT_MODEL
                        }
                        DetectedApiProvider.OPENAI -> {
                            executeOpenAiCompatibleRaw(probeWav, DetectedApiProvider.OPENAI.baseUrl, clean, DEFAULT_OPENAI_STT_MODEL)
                            DEFAULT_OPENAI_STT_MODEL
                        }
                        DetectedApiProvider.GEMINI -> {
                            callGeminiGenerateAudio(
                                base64Wav = Base64.encodeToString(probeWav.readBytes(), Base64.NO_WRAP),
                                instruction = "Transcribe speech if present, otherwise return empty string.",
                                apiKey = clean,
                                model = DEFAULT_GEMINI_MODEL,
                                useNoneThinking = true,
                            )
                            DEFAULT_GEMINI_MODEL
                        }
                        else -> error("Unsupported provider")
                    }
                }
                if (attempt.isSuccess) {
                    val modelUsed = attempt.getOrThrow()
                    val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    return@withContext TranscriptionKeyVerificationResult(
                        verified = true,
                        detectedProvider = provider,
                        detectedModel = modelUsed,
                        statusMessage = "Verified ${provider.displayName} · $modelUsed (${elapsedMs}ms)",
                        latencyMs = elapsedMs,
                    )
                } else {
                    lastErr = attempt.exceptionOrNull()?.message
                }
            }
        } finally {
            probeWav.delete()
        }

        TranscriptionKeyVerificationResult(
            verified = false,
            detectedProvider = DetectedApiProvider.UNKNOWN,
            detectedModel = "",
            statusMessage = "Not detected${lastErr?.let { " ($it)" } ?: ""}",
        )
    }

    suspend fun transcribeWithFailover(
        wavFile: File,
        keys: List<String>,
        verifiedProvider: DetectedApiProvider = DetectedApiProvider.UNKNOWN,
        verifiedModel: String = "",
    ): Result<CloudTranscriptionResult> = withContext(Dispatchers.IO) {
        val failover = ApiKeyFailoverExecutor.execute(
            keys = keys,
            verifiedPrimaryProvider = verifiedProvider,
            detectProvider = DetectedApiProvider::detectForTranscription,
        ) { key, provider, index ->
            transcribeWithSingleKey(
                wavFile = wavFile,
                apiKey = key,
                verifiedProvider = provider,
                verifiedModel = if (index == 0) verifiedModel else "",
            ).getOrThrow()
        }
        failover.map { it.value }
    }

    suspend fun transcribeWithSingleKey(
        wavFile: File,
        apiKey: String,
        verifiedProvider: DetectedApiProvider = DetectedApiProvider.UNKNOWN,
        verifiedModel: String = "",
    ): Result<CloudTranscriptionResult> = withContext(Dispatchers.IO) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Transcription API key not configured"))
        }
        val provider = if (verifiedProvider != DetectedApiProvider.UNKNOWN) {
            verifiedProvider
        } else {
            DetectedApiProvider.detectForTranscription(clean)
        }
        return@withContext when (provider) {
            DetectedApiProvider.GROQ -> transcribeWav(
                wavFile = wavFile,
                geminiApiKey = "",
                geminiSttModel = "",
                geminiFallbackModel = "",
                openAiBaseUrl = DetectedApiProvider.GROQ.baseUrl,
                openAiApiKey = clean,
                openAiModel = verifiedModel.ifBlank { DEFAULT_GROQ_STT_MODEL },
            )
            DetectedApiProvider.OPENAI -> transcribeWav(
                wavFile = wavFile,
                geminiApiKey = "",
                geminiSttModel = "",
                geminiFallbackModel = "",
                openAiBaseUrl = DetectedApiProvider.OPENAI.baseUrl,
                openAiApiKey = clean,
                openAiModel = verifiedModel.ifBlank { DEFAULT_OPENAI_STT_MODEL },
            )
            DetectedApiProvider.GEMINI -> transcribeWav(
                wavFile = wavFile,
                geminiApiKey = clean,
                geminiSttModel = verifiedModel.ifBlank { DEFAULT_GEMINI_STT_MODEL },
                geminiFallbackModel = DEFAULT_GEMINI_MODEL,
            )
            else -> transcribeWav(
                wavFile = wavFile,
                geminiApiKey = "",
                geminiSttModel = "",
                geminiFallbackModel = "",
                openAiBaseUrl = DetectedApiProvider.GROQ.baseUrl,
                openAiApiKey = clean,
                openAiModel = DEFAULT_GROQ_STT_MODEL,
            )
        }
    }

    suspend fun transcribeWav(
        wavFile: File,
        geminiApiKey: String,
        geminiSttModel: String,
        geminiFallbackModel: String,
        openAiBaseUrl: String = "",
        openAiApiKey: String = "",
        openAiModel: String = DEFAULT_GROQ_STT_MODEL,
    ): Result<CloudTranscriptionResult> = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        if (!wavFile.exists() || wavFile.length() <= 44L) {
            return@withContext Result.failure(IllegalArgumentException("Recorded audio file is empty"))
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
                        engine = "Google Gemini Cloud STT",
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
                val engineLabel = if (cleanBase.contains("groq", ignoreCase = true)) {
                    "Groq Whisper Cloud STT"
                } else {
                    "OpenAI Cloud STT"
                }
                return@withContext Result.success(
                    CloudTranscriptionResult(
                        text = oaiResult.getOrThrow(),
                        engine = engineLabel,
                        model = openAiModel,
                        latencyMs = elapsed,
                    ),
                )
            }
            return@withContext Result.failure(oaiResult.exceptionOrNull() ?: IllegalStateException("Cloud STT failed"))
        }

        Result.failure(IllegalStateException("Cloud transcription key not configured or network unavailable"))
    }

    /**
     * Near-live chunked streaming wrapper for batch endpoints like Groq `whisper-large-v3-turbo`:
     * receives raw PCM16 chunks from a single `AudioWavRecorder` stream, dispatches ~2.8-second slices
     * asynchronously, appends live words on-screen, and detects the spoken `"Stop Notepad"` command.
     */
    fun createChunkedLiveSession(
        cacheDir: File,
        apiKey: String,
        provider: DetectedApiProvider,
        model: String,
        onLiveText: (String) -> Unit,
        onStopPhraseDetected: (String) -> Unit,
    ): CloudChunkedLiveSession = CloudChunkedLiveSession(
        transcriber = this,
        cacheDir = cacheDir,
        apiKey = apiKey,
        provider = provider,
        model = model,
        onLiveText = onLiveText,
        onStopPhraseDetected = onStopPhraseDetected,
    )

    class CloudChunkedLiveSession(
        private val transcriber: CloudAudioTranscriber,
        private val cacheDir: File,
        private val apiKey: String,
        private val provider: DetectedApiProvider,
        private val model: String,
        private val onLiveText: (String) -> Unit,
        private val onStopPhraseDetected: (String) -> Unit,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val pcmAccumulator = ByteArrayOutputStream()
        private val lock = Any()
        private val assembledText = StringBuilder()
        @Volatile private var closed = false
        @Volatile private var sliceCounter = 0

        // ~2.8 seconds of 16 kHz mono 16-bit audio = 89,600 bytes
        private val sliceThresholdBytes = 89_600

        fun acceptPcm16(pcm16: ByteArray, len: Int) {
            if (closed || len <= 0) return
            val slice: ByteArray? = synchronized(lock) {
                pcmAccumulator.write(pcm16, 0, len)
                if (pcmAccumulator.size() >= sliceThresholdBytes) {
                    pcmAccumulator.toByteArray().also { pcmAccumulator.reset() }
                } else {
                    null
                }
            }
            if (slice != null) {
                dispatchSlice(slice)
            }
        }

        fun close() {
            closed = true
            synchronized(lock) { pcmAccumulator.reset() }
        }

        private fun dispatchSlice(pcmBytes: ByteArray) {
            if (closed) return
            val sliceFile = File(cacheDir, "live_slice_${sliceCounter++}_${System.currentTimeMillis()}.wav")
            scope.launch {
                try {
                    writePcmAsWav(sliceFile, pcmBytes)
                    val res = transcriber.transcribeWithSingleKey(
                        wavFile = sliceFile,
                        apiKey = apiKey,
                        verifiedProvider = provider,
                        verifiedModel = model,
                    )
                    val piece = res.getOrNull()?.text?.trim().orEmpty()
                    if (piece.isNotBlank() && !closed) {
                        val merged = synchronized(lock) {
                            if (assembledText.isNotEmpty() && !assembledText.endsWith(" ")) {
                                assembledText.append(' ')
                            }
                            assembledText.append(piece)
                            assembledText.toString().trim()
                        }
                        if (WakePhraseMatcher.containsStopPhrase(merged)) {
                            onStopPhraseDetected(WakePhraseMatcher.stripTrailingStopPhrase(merged))
                        } else {
                            onLiveText(merged)
                        }
                    }
                } finally {
                    sliceFile.delete()
                }
            }
        }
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
        val audioMime = resolveAudioMimeType(wavFile)
        val instruction = "Transcribe the speech in the audio exactly as spoken, with correct punctuation and capitalization. Output only the transcription text. Do not add any preamble, commentary, or formatting. If there is no intelligible speech, output nothing at all."
        val text = runCatching {
            callGeminiGenerateAudio(base64, audioMime, instruction, apiKey, model, useNoneThinking = true)
        }.recoverCatching {
            callGeminiGenerateAudio(base64, audioMime, instruction, apiKey, model, useNoneThinking = false)
        }.getOrThrow()

        if (text.isBlank()) error("Empty Gemini transcript")
        return text.trim() to model
    }

    private fun callGeminiGenerateAudio(
        base64Wav: String,
        audioMime: String = "audio/wav",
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
                            GeminiPart(inlineData = GeminiInlineData(mimeType = audioMime, data = base64Wav)),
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
        val text = executeOpenAiCompatibleRaw(wavFile, baseUrl, apiKey, model)
        if (text.isBlank()) error("Empty cloud STT transcript")
        return text.trim()
    }

    private fun executeOpenAiCompatibleRaw(
        wavFile: File,
        baseUrl: String,
        apiKey: String,
        model: String,
    ): String {
        val audioMime = resolveAudioMimeType(wavFile)
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("file", wavFile.name, wavFile.asRequestBody(audioMime.toMediaType()))
            .build()

        val request = Request.Builder()
            .url("$baseUrl/audio/transcriptions")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val decoded = json.decodeFromString<OpenAiSttResp>(response.body.string())
            return decoded.text.trim()
        }
    }

    private fun resolveAudioMimeType(file: File): String = when (file.extension.lowercase()) {
        "m4a", "mp4", "aac" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "ogg", "opus" -> "audio/ogg"
        "webm" -> "audio/webm"
        else -> "audio/wav"
    }

    companion object {
        const val DEFAULT_GROQ_STT_MODEL = "whisper-large-v3-turbo"
        const val DEFAULT_OPENAI_STT_MODEL = "gpt-4o-mini-transcribe"
        const val DEFAULT_GEMINI_STT_MODEL = "gemini-3.5-transcribe"
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash"

        private fun writeProbeWav(dest: File) {
            val sampleRate = 16_000
            val samples = sampleRate / 2 // 0.5 s gentle chime probe
            val pcm = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until samples) {
                val env = if (i < 1000) i / 1000.0 else if (i > samples - 1000) (samples - i) / 1000.0 else 1.0
                val sample = (sin(2.0 * PI * 440.0 * i / sampleRate) * 2800.0 * env).toInt().toShort()
                pcm.putShort(sample)
            }
            writePcmAsWav(dest, pcm.array())
        }

        private fun writePcmAsWav(dest: File, pcm16: ByteArray) {
            val sampleRate = 16_000
            val byteRate = sampleRate * 2
            val totalAudioLen = pcm16.size
            val totalDataLen = totalAudioLen + 36
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray())
                putInt(totalDataLen)
                put("WAVEfmt ".toByteArray())
                putInt(16)
                putShort(1)
                putShort(1)
                putInt(sampleRate)
                putInt(byteRate)
                putShort(2)
                putShort(16)
                put("data".toByteArray())
                putInt(totalAudioLen)
            }.array()
            FileOutputStream(dest).use { out ->
                out.write(header)
                out.write(pcm16)
            }
        }
    }
}
