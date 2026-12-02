package com.scattermaster.app.ingest

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.scattermaster.app.ai.CloudAudioTranscriber
import com.scattermaster.app.data.model.CaptureSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

data class IngestedMediaResult(
    val extractedText: String,
    val source: CaptureSource,
    val mediaSummary: String,
    val engineLabel: String,
)

/**
 * Cloud-first multimodal media ingestion:
 * - Photos & Videos: uses Google Gemini (`generateContent` inline <= 14 MB, and **Gemini Files API**
 *   resumable upload up to 2 GB free tier for larger clips),
 * - Groq Hybrid Fallback: extracts 3 spaced keyframe JPEGs for Groq Vision (`qwen/qwen3.8-27b`)
 *   paired with audio transcription when no Gemini key is active,
 * - Offline Fallback: On-device ML Kit OCR / frame text extraction.
 */
class MediaIngestionHelper(private val context: Context) {

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    @Serializable
    private data class GeminiVisionRequest(
        val contents: List<VisionContent>,
    )

    @Serializable
    private data class VisionContent(
        val parts: List<VisionPart>,
    )

    @Serializable
    private data class VisionPart(
        val text: String? = null,
        val inlineData: InlineData? = null,
        val fileData: FileData? = null,
    )

    @Serializable
    private data class InlineData(
        val mimeType: String,
        val data: String,
    )

    @Serializable
    private data class FileData(
        val mimeType: String,
        val fileUri: String,
    )

    @Serializable
    private data class GeminiVisionResponse(
        val candidates: List<VisionCandidate> = emptyList(),
    )

    @Serializable
    private data class VisionCandidate(
        val content: VisionContent? = null,
    )

    @Serializable
    private data class GroqVisionMessage(
        val role: String,
        val content: List<GroqVisionPart>,
    )

    @Serializable
    private data class GroqVisionPart(
        val type: String,
        val text: String? = null,
        val image_url: GroqImageUrl? = null,
    )

    @Serializable
    private data class GroqImageUrl(
        val url: String,
    )

    @Serializable
    private data class GroqVisionReq(
        val model: String,
        val messages: List<GroqVisionMessage>,
        val temperature: Double = 0.2,
    )

    private val audioTranscriber by lazy { CloudAudioTranscriber() }

    suspend fun extractFromImageUri(
        uri: Uri,
        geminiApiKey: String = "",
        geminiModel: String = DEFAULT_GEMINI_MODEL,
        groqApiKey: String = "",
        allKeys: List<String> = emptyList(),
    ): IngestedMediaResult = withContext(Dispatchers.IO) {
        val cleanModel = geminiModel.trim().removePrefix("models/").ifBlank { DEFAULT_GEMINI_MODEL }
        val mergedKeys = (listOf(geminiApiKey, groqApiKey) + allKeys)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val geminiKeys = mergedKeys.filter { it.startsWith("AIza") }
        val groqKeys = mergedKeys.filter { it.startsWith("gsk_") }
        val openRouterKeys = mergedKeys.filter { it.startsWith("sk-or-") }
        val openAiKeys = mergedKeys.filter { it.startsWith("sk-") && !it.startsWith("sk-or-") }
        var lastCloudError: String? = null

        for (gKey in geminiKeys) {
            val attempt = runCatching { extractHandwritingWithGemini(uri, gKey, cleanModel) }
            val geminiText = attempt.getOrNull()?.takeIf { it.isNotBlank() }
            if (geminiText != null) {
                return@withContext IngestedMediaResult(
                    extractedText = geminiText,
                    source = CaptureSource.PHOTO_OCR,
                    mediaSummary = "Gemini Vision (${geminiText.length} chars)",
                    engineLabel = "Gemini ($cleanModel)",
                )
            }
            lastCloudError = attempt.exceptionOrNull()?.message ?: lastCloudError
        }

        val compatibleConfigs = buildList {
            groqKeys.forEach { add(Triple("https://api.groq.com/openai/v1/chat/completions", DEFAULT_GROQ_VISION_MODEL, it) to "Groq Vision") }
            openRouterKeys.forEach { add(Triple("https://openrouter.ai/api/v1/chat/completions", DEFAULT_OPENROUTER_VISION_MODEL, it) to "OpenRouter Vision") }
            openAiKeys.forEach { add(Triple("https://api.openai.com/v1/chat/completions", DEFAULT_OPENAI_VISION_MODEL, it) to "OpenAI Vision") }
        }
        if (compatibleConfigs.isNotEmpty()) {
            val frameB64 = runCatching { encodeUriImageAsBase64(uri) }.getOrNull()
            if (frameB64 != null) {
                val prompt = "Transcribe all handwritten or printed notes from this photo accurately. " +
                    "Output each distinct bullet, task, habit, idea, or reward on its own clean line preserving dates."
                for ((cfg, label) in compatibleConfigs) {
                    val (endpoint, modelName, apiKey) = cfg
                    val attempt = runCatching {
                        analyzeFramesOpenAiCompatible(
                            framesBase64 = listOf(frameB64),
                            endpointUrl = endpoint,
                            model = modelName,
                            apiKey = apiKey,
                            prompt = prompt,
                        )
                    }
                    val text = attempt.getOrNull()?.takeIf { it.isNotBlank() }
                    if (text != null) {
                        return@withContext IngestedMediaResult(
                            extractedText = text,
                            source = CaptureSource.PHOTO_OCR,
                            mediaSummary = "$label (${text.length} chars)",
                            engineLabel = "$label ($modelName)",
                        )
                    }
                    lastCloudError = attempt.exceptionOrNull()?.message ?: lastCloudError
                }
            }
        }

        val inputImage = InputImage.fromFilePath(context, uri)
        val mlKitText = runCatching {
            textRecognizer.process(inputImage).await().text.trim()
        }.getOrDefault("")

        val errHint = lastCloudError?.let { " · Engine 3: $it" }
            ?: if (mergedKeys.isEmpty()) " · Add Engine 2/3 Vision key for handwriting accuracy" else ""
        val resolvedText = mlKitText.ifBlank {
            "Photo uploaded — no legible text detected offline$errHint. Type or paste notes below."
        }
        IngestedMediaResult(
            extractedText = resolvedText,
            source = CaptureSource.PHOTO_OCR,
            mediaSummary = "Offline ML Kit OCR (${resolvedText.length} chars)$errHint",
            engineLabel = "On-Device ML Kit Fallback",
        )
    }

    suspend fun extractFromVideoUri(
        uri: Uri,
        geminiApiKey: String = "",
        geminiModel: String = DEFAULT_GEMINI_MODEL,
        groqApiKey: String = "",
        allKeys: List<String> = emptyList(),
        transcriptionKeys: List<String> = emptyList(),
    ): IngestedMediaResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var dateTag: String? = null
        var frameOcrText = ""
        var lastCloudError: String? = null

        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            dateTag = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.take(10)

            val seconds = (durationMs / 1000L).coerceAtLeast(1L)
            val durationLabel = "%02d:%02d".format(seconds / 60, seconds % 60)

            val cleanModel = geminiModel.trim().removePrefix("models/").ifBlank { DEFAULT_GEMINI_MODEL }
            val mergedKeys = (listOf(geminiApiKey, groqApiKey) + allKeys)
                .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val geminiKeys = mergedKeys.filter { it.startsWith("AIza") }
            val groqKeys = mergedKeys.filter { it.startsWith("gsk_") }
            val openRouterKeys = mergedKeys.filter { it.startsWith("sk-or-") }
            val openAiKeys = mergedKeys.filter { it.startsWith("sk-") && !it.startsWith("sk-or-") }

            if (geminiKeys.isNotEmpty()) {
                val sizeBytes = queryFileSize(uri)
                for (gKey in geminiKeys) {
                    val attempt = runCatching {
                        if (sizeBytes in 1L..MAX_INLINE_VIDEO_BYTES.toLong()) {
                            analyzeSmallVideoInlineWithGemini(uri, gKey, cleanModel, dateTag)
                        } else {
                            analyzeLargeVideoViaGeminiFilesApi(uri, sizeBytes, gKey, cleanModel, dateTag)
                        }
                    }
                    val cloudAnalysis = attempt.getOrNull()?.takeIf { it.isNotBlank() }
                    if (cloudAnalysis != null) {
                        val viaLabel = if (sizeBytes > MAX_INLINE_VIDEO_BYTES) "Gemini Files API" else "Gemini Inline"
                        return@withContext IngestedMediaResult(
                            extractedText = cloudAnalysis,
                            source = CaptureSource.VIDEO_NOTE,
                            mediaSummary = "$viaLabel $durationLabel${dateTag?.let { " · $it" } ?: ""}",
                            engineLabel = "Gemini Video ($cleanModel)",
                        )
                    }
                    lastCloudError = attempt.exceptionOrNull()?.message ?: lastCloudError
                }
            }

            // Hybrid pipeline for Groq / OpenRouter / OpenAI / audio track keys:
            // Extract spoken audio track -> transcribe, and sample 4 keyframes -> Vision analysis.
            val audioKeys = (transcriptionKeys + mergedKeys).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val extractedAudio = extractAudioTrackToCacheM4a(uri)
            val spokenTranscript = try {
                if (extractedAudio != null && audioKeys.isNotEmpty()) {
                    audioTranscriber.transcribeWithFailover(
                        wavFile = extractedAudio,
                        keys = audioKeys,
                    ).getOrNull()?.text?.trim()?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            } finally {
                extractedAudio?.delete()
            }

            val compatibleConfigs = buildList {
                groqKeys.forEach { add(Triple("https://api.groq.com/openai/v1/chat/completions", DEFAULT_GROQ_VISION_MODEL, it) to "Groq Vision") }
                openRouterKeys.forEach { add(Triple("https://openrouter.ai/api/v1/chat/completions", DEFAULT_OPENROUTER_VISION_MODEL, it) to "OpenRouter Vision") }
                openAiKeys.forEach { add(Triple("https://api.openai.com/v1/chat/completions", DEFAULT_OPENAI_VISION_MODEL, it) to "OpenAI Vision") }
            }

            var visualSummary: String? = null
            var usedVisionEngine = ""
            if (compatibleConfigs.isNotEmpty()) {
                val sampledFrames = extractRepresentativeFramesBase64(retriever, durationMs, count = 4)
                if (sampledFrames.isNotEmpty()) {
                    val dateHint = dateTag?.let { " (recorded $it)" }.orEmpty()
                    val prompt = "These ${sampledFrames.size} sequential frames come from a $durationLabel video clip$dateHint. " +
                        "Extract any handwritten, whiteboard, or on-screen text and summarize key insights concisely."
                    for ((cfg, label) in compatibleConfigs) {
                        val (endpoint, modelName, apiKey) = cfg
                        val attempt = runCatching {
                            analyzeFramesOpenAiCompatible(
                                framesBase64 = sampledFrames,
                                endpointUrl = endpoint,
                                model = modelName,
                                apiKey = apiKey,
                                prompt = prompt,
                            )
                        }
                        val analysis = attempt.getOrNull()?.takeIf { it.isNotBlank() }
                        if (analysis != null) {
                            visualSummary = analysis
                            usedVisionEngine = "$label ($modelName)"
                            break
                        }
                        lastCloudError = attempt.exceptionOrNull()?.message ?: lastCloudError
                    }
                }
            }

            val combinedHybrid = when {
                !spokenTranscript.isNullOrBlank() && !visualSummary.isNullOrBlank() ->
                    "Spoken audio:\n$spokenTranscript\n\nVisual frames:\n$visualSummary"
                !spokenTranscript.isNullOrBlank() -> spokenTranscript
                !visualSummary.isNullOrBlank() -> visualSummary
                else -> null
            }
            if (combinedHybrid != null) {
                val engineTitle = listOfNotNull(
                    if (!spokenTranscript.isNullOrBlank()) "Audio STT" else null,
                    usedVisionEngine.takeIf { it.isNotBlank() },
                ).joinToString(" + ")
                return@withContext IngestedMediaResult(
                    extractedText = combinedHybrid,
                    source = CaptureSource.VIDEO_NOTE,
                    mediaSummary = "Hybrid Video Analysis · $durationLabel",
                    engineLabel = engineTitle,
                )
            }

            val keyFrame = retriever.getFrameAtTime(durationMs * 500L / 2L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
            if (keyFrame != null) {
                val inputImage = InputImage.fromBitmap(keyFrame, 0)
                frameOcrText = runCatching {
                    textRecognizer.process(inputImage).await().text.trim()
                }.getOrDefault("")
                keyFrame.recycle()
            }
        } finally {
            runCatching { retriever.release() }
        }

        val seconds = (durationMs / 1000L).coerceAtLeast(1L)
        val durationLabel = "%02d:%02d".format(seconds / 60, seconds % 60)
        val datePrefix = dateTag?.let { "Recorded $it: " }.orEmpty()
        val errHint = lastCloudError?.let { " (Engine 3 error: $it)" }
            ?: " (Add an Engine 3 Gemini/Groq/OpenAI/OpenRouter key in Settings)"
        val body = if (frameOcrText.isNotBlank()) {
            "${datePrefix}Video note ($durationLabel) — extracted frame text: $frameOcrText"
        } else {
            "${datePrefix}Video note ($durationLabel) — no cloud Engine 3 analysis$errHint. Add or edit notes below."
        }

        IngestedMediaResult(
            extractedText = body,
            source = CaptureSource.VIDEO_NOTE,
            mediaSummary = "Video $durationLabel${lastCloudError?.let { " · $it" } ?: ""}",
            engineLabel = if (frameOcrText.isNotBlank()) "Offline Frame OCR Fallback" else "Offline Metadata ($errHint)",
        )
    }

    private fun analyzeSmallVideoInlineWithGemini(
        uri: Uri,
        apiKey: String,
        model: String,
        dateTag: String?,
    ): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            val buf = ByteArrayOutputStream()
            val tmp = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(tmp)
                if (read <= 0) break
                total += read
                if (total > MAX_INLINE_VIDEO_BYTES) error("Exceeds 14 MB inline threshold")
                buf.write(tmp, 0, read)
            }
            buf.toByteArray()
        } ?: error("Could not read video")

        val mimeType = context.contentResolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val payload = json.encodeToString(
            GeminiVisionRequest(
                contents = listOf(
                    VisionContent(
                        parts = listOf(
                            VisionPart(text = videoPrompt(dateTag)),
                            VisionPart(inlineData = InlineData(mimeType = mimeType, data = b64)),
                        ),
                    ),
                ),
            ),
        )
        return callGeminiGenerate(apiKey, model, payload)
    }

    /**
     * Uses Gemini Files API (`upload/v1beta/files`) resumable upload supporting videos up to 2 GB
     * on the free tier, waits until `state == "ACTIVE"`, runs analysis, and cleans up the remote file.
     */
    private suspend fun analyzeLargeVideoViaGeminiFilesApi(
        uri: Uri,
        knownSizeBytes: Long,
        apiKey: String,
        model: String,
        dateTag: String?,
    ): String {
        val mimeType = context.contentResolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
        val actualBytes = if (knownSizeBytes > 0L) knownSizeBytes else measureUriBytes(uri)
        require(actualBytes in 1L..MAX_FILES_API_BYTES) { "Video exceeds 2 GB Gemini Files API limit" }

        val initMeta = """{"file":{"display_name":"scattermaster_clip"}}"""
        val startReq = Request.Builder()
            .url("https://generativelanguage.googleapis.com/upload/v1beta/files")
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("X-Goog-Upload-Protocol", "resumable")
            .addHeader("X-Goog-Upload-Command", "start")
            .addHeader("X-Goog-Upload-Header-Content-Length", actualBytes.toString())
            .addHeader("X-Goog-Upload-Header-Content-Type", mimeType)
            .post(initMeta.toRequestBody("application/json".toMediaType()))
            .build()

        val uploadUrl = httpClient.newCall(startReq).execute().use { resp ->
            if (!resp.isSuccessful) error("Gemini Files start HTTP ${resp.code}")
            resp.header("X-Goog-Upload-URL") ?: error("Missing X-Goog-Upload-URL header")
        }

        val streamingBody = object : RequestBody() {
            override fun contentType() = mimeType.toMediaType()
            override fun contentLength(): Long = actualBytes
            override fun writeTo(sink: BufferedSink) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    sink.writeAll(input.source())
                } ?: error("Unable to stream video URI")
            }
        }

        val uploadReq = Request.Builder()
            .url(uploadUrl)
            .addHeader("X-Goog-Upload-Offset", "0")
            .addHeader("X-Goog-Upload-Command", "upload, finalize")
            .put(streamingBody)
            .build()

        val uploadedObj = httpClient.newCall(uploadReq).execute().use { resp ->
            if (!resp.isSuccessful) error("Gemini Files upload HTTP ${resp.code}")
            json.parseToJsonElement(resp.body.string()).jsonObject["file"]?.jsonObject
                ?: error("Missing file object after upload")
        }
        val fileName = uploadedObj["name"]?.jsonPrimitive?.content.orEmpty()
        var fileUri = uploadedObj["uri"]?.jsonPrimitive?.content.orEmpty()
        var fileState = uploadedObj["state"]?.jsonPrimitive?.content ?: "ACTIVE"

        return try {
            var pollAttempts = 0
            while (fileState == "PROCESSING" && pollAttempts < 30) {
                delay(2000L)
                pollAttempts++
                val pollReq = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/$fileName")
                    .addHeader("x-goog-api-key", apiKey)
                    .get()
                    .build()
                httpClient.newCall(pollReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = json.parseToJsonElement(resp.body.string()).jsonObject
                        fileState = obj["state"]?.jsonPrimitive?.content ?: fileState
                        fileUri = obj["uri"]?.jsonPrimitive?.content ?: fileUri
                    }
                }
            }
            require(fileState == "ACTIVE" && fileUri.isNotBlank()) { "Video processing timed out ($fileState)" }

            val payload = json.encodeToString(
                GeminiVisionRequest(
                    contents = listOf(
                        VisionContent(
                            parts = listOf(
                                VisionPart(text = videoPrompt(dateTag)),
                                VisionPart(fileData = FileData(mimeType = mimeType, fileUri = fileUri)),
                            ),
                        ),
                    ),
                ),
            )
            callGeminiGenerate(apiKey, model, payload)
        } finally {
            if (fileName.isNotBlank()) {
                runCatching {
                    val delReq = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/$fileName")
                        .addHeader("x-goog-api-key", apiKey)
                        .delete()
                        .build()
                    httpClient.newCall(delReq).execute().close()
                }
            }
        }
    }

    private fun callGeminiGenerate(apiKey: String, model: String, payload: String): String {
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Gemini HTTP ${response.code}")
            val parsed = json.decodeFromString<GeminiVisionResponse>(response.body.string())
            parsed.candidates.firstOrNull()?.content?.parts.orEmpty()
                .mapNotNull { it.text }
                .joinToString("")
                .trim()
        }
    }

    private fun analyzeFramesOpenAiCompatible(
        framesBase64: List<String>,
        endpointUrl: String,
        model: String,
        apiKey: String,
        prompt: String,
    ): String {
        val parts = buildList {
            add(GroqVisionPart(type = "text", text = prompt))
            framesBase64.take(4).forEach { b64 ->
                add(GroqVisionPart(type = "image_url", image_url = GroqImageUrl(url = "data:image/jpeg;base64,$b64")))
            }
        }
        val payload = json.encodeToString(
            GroqVisionReq(
                model = model,
                messages = listOf(GroqVisionMessage(role = "user", content = parts)),
            ),
        )
        val req = Request.Builder()
            .url(endpointUrl)
            .addHeader("Authorization", "Bearer $apiKey")
            .apply {
                if (endpointUrl.contains("openrouter.ai")) {
                    addHeader("HTTP-Referer", "https://scattermaster.app")
                    addHeader("X-Title", "ScatterMaster")
                }
            }
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("$model HTTP ${resp.code}")
            val root = json.parseToJsonElement(resp.body.string()).jsonObject
            root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.content
                ?.trim()
                .orEmpty()
        }
    }

    private fun extractAudioTrackToCacheM4a(uri: Uri): File? {
        val outFile = File(context.cacheDir, "video_audio_${System.currentTimeMillis()}.m4a")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) return null
            extractor.selectTrack(audioTrackIndex)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val bufferSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024)
            } else {
                256 * 1024
            }
            val buffer = ByteBuffer.allocate(bufferSize)
            val info = MediaCodec.BufferInfo()
            while (true) {
                info.offset = 0
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) {
                    info.size = 0
                    break
                }
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(dstTrack, buffer, info)
                extractor.advance()
            }
            outFile.takeIf { it.exists() && it.length() > 128L }
        } catch (_: Throwable) {
            outFile.delete()
            null
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun extractRepresentativeFramesBase64(
        retriever: MediaMetadataRetriever,
        durationMs: Long,
        count: Int,
    ): List<String> {
        val safeDuration = durationMs.coerceAtLeast(1000L)
        return (1..count).mapNotNull { i ->
            val timeUs = (safeDuration * 1000L * i) / (count + 1)
            val bmp = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@mapNotNull null
            try {
                val scaled = scaleDownIfNeeded(bmp, 960)
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
                if (scaled != bmp) scaled.recycle()
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } finally {
                bmp.recycle()
            }
        }
    }

    private fun extractHandwritingWithGemini(
        uri: Uri,
        apiKey: String,
        model: String,
    ): String {
        val b64 = encodeUriImageAsBase64(uri)
        val prompt = """
            Transcribe all handwritten or printed notes from this photo accurately.
            Preserve any dates, times, bullet points, daily habits, or reward ideas verbatim.
            Return only the clean extracted text without extra commentary.
        """.trimIndent()

        val payload = json.encodeToString(
            GeminiVisionRequest(
                contents = listOf(
                    VisionContent(
                        parts = listOf(
                            VisionPart(text = prompt),
                            VisionPart(inlineData = InlineData(mimeType = "image/jpeg", data = b64)),
                        ),
                    ),
                ),
            ),
        )
        return callGeminiGenerate(apiKey, model, payload)
    }

    private fun encodeUriImageAsBase64(uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Could not read image")
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Invalid image")
        val scaled = scaleDownIfNeeded(bitmap, maxDim = 1280)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (scaled != bitmap) scaled.recycle()
        bitmap.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun videoPrompt(dateTag: String?): String {
        val dateHint = dateTag?.let { " (recorded $it)" }.orEmpty()
        return """
            Analyze this uploaded video clip$dateHint.
            Transcribe any spoken thoughts verbatim, extract any handwritten or on-screen text, and preserve any dates, daily rituals, or milestone reward ideas mentioned.
            Return clean, concise plain text ready to enter a personal scatterfocus thought stream.
        """.trimIndent()
    }

    private fun queryFileSize(uri: Uri): Long {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && c.moveToFirst()) return c.getLong(idx)
            }
        }
        return -1L
    }

    private fun measureUriBytes(uri: Uri): Long {
        var total = 0L
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                total += n
            }
        }
        return total
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
        const val DEFAULT_GROQ_VISION_MODEL = "meta-llama/llama-4-scout-17b-16e-instruct"
        const val DEFAULT_OPENAI_VISION_MODEL = "gpt-4o-mini"
        const val DEFAULT_OPENROUTER_VISION_MODEL = "google/gemini-2.0-flash-001"
        private const val MAX_INLINE_VIDEO_BYTES = 14 * 1024 * 1024
        private const val MAX_FILES_API_BYTES = 2L * 1024L * 1024L * 1024L

        /**
         * Splits extracted physical notebook page text or video notes into clean individual items
         * when bullet markers or distinct non-empty lines exist.
         */
        fun splitNotebookItems(extracted: String): List<String> {
            val rawLines = extracted.lines()
                .map { line ->
                    line.trim()
                        .replace(Regex("^[-*•]+\\s+"), "")
                        .replace(Regex("^\\d+[.)]\\s+"), "")
                        .trim()
                }
                .filter { it.length >= 4 }
            return if (rawLines.size >= 2) rawLines else listOf(extracted.trim()).filter { it.isNotEmpty() }
        }
    }
}
