package com.scattermaster.app.ingest

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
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

    suspend fun extractFromImageUri(
        uri: Uri,
        geminiApiKey: String,
        geminiModel: String,
        groqApiKey: String = "",
    ): IngestedMediaResult = withContext(Dispatchers.IO) {
        val cleanModel = geminiModel.trim().removePrefix("models/").ifBlank { DEFAULT_GEMINI_MODEL }
        if (geminiApiKey.isNotBlank()) {
            val geminiText = runCatching {
                extractHandwritingWithGemini(uri, geminiApiKey.trim(), cleanModel)
            }.getOrNull()?.takeIf { it.isNotBlank() }

            if (geminiText != null) {
                return@withContext IngestedMediaResult(
                    extractedText = geminiText,
                    source = CaptureSource.PHOTO_OCR,
                    mediaSummary = "Gemini Photo Analysis (${geminiText.length} chars)",
                    engineLabel = "Gemini ($cleanModel)",
                )
            }
        }

        if (groqApiKey.isNotBlank()) {
            val groqText = runCatching {
                val frameB64 = encodeUriImageAsBase64(uri)
                analyzeFramesWithGroq(
                    framesBase64 = listOf(frameB64),
                    groqApiKey = groqApiKey.trim(),
                    prompt = "Transcribe all handwritten or printed notes from this photo accurately. Preserve dates, times, daily rituals, or milestone reward ideas.",
                )
            }.getOrNull()?.takeIf { it.isNotBlank() }

            if (groqText != null) {
                return@withContext IngestedMediaResult(
                    extractedText = groqText,
                    source = CaptureSource.PHOTO_OCR,
                    mediaSummary = "Groq Vision Photo (${groqText.length} chars)",
                    engineLabel = "Groq Vision ($DEFAULT_GROQ_VISION_MODEL)",
                )
            }
        }

        val inputImage = InputImage.fromFilePath(context, uri)
        val mlKitText = runCatching {
            textRecognizer.process(inputImage).await().text.trim()
        }.getOrDefault("")

        val resolvedText = mlKitText.ifBlank {
            "Notebook photo uploaded — no legible text auto-detected; add a quick summary here."
        }
        IngestedMediaResult(
            extractedText = resolvedText,
            source = CaptureSource.PHOTO_OCR,
            mediaSummary = "Offline ML Kit OCR (${resolvedText.length} chars)",
            engineLabel = "On-Device ML Kit Fallback",
        )
    }

    suspend fun extractFromVideoUri(
        uri: Uri,
        geminiApiKey: String = "",
        geminiModel: String = DEFAULT_GEMINI_MODEL,
        groqApiKey: String = "",
    ): IngestedMediaResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var dateTag: String? = null
        var frameOcrText = ""

        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            dateTag = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.take(10)

            val seconds = (durationMs / 1000L).coerceAtLeast(1L)
            val durationLabel = "%02d:%02d".format(seconds / 60, seconds % 60)

            val cleanModel = geminiModel.trim().removePrefix("models/").ifBlank { DEFAULT_GEMINI_MODEL }
            if (geminiApiKey.isNotBlank()) {
                val sizeBytes = queryFileSize(uri)
                val cloudAnalysis = runCatching {
                    if (sizeBytes in 1L..MAX_INLINE_VIDEO_BYTES.toLong()) {
                        analyzeSmallVideoInlineWithGemini(uri, geminiApiKey.trim(), cleanModel, dateTag)
                    } else {
                        analyzeLargeVideoViaGeminiFilesApi(uri, sizeBytes, geminiApiKey.trim(), cleanModel, dateTag)
                    }
                }.getOrNull()?.takeIf { it.isNotBlank() }

                if (cloudAnalysis != null) {
                    val viaLabel = if (sizeBytes > MAX_INLINE_VIDEO_BYTES) "Gemini Files API" else "Gemini Inline"
                    return@withContext IngestedMediaResult(
                        extractedText = cloudAnalysis,
                        source = CaptureSource.VIDEO_NOTE,
                        mediaSummary = "$viaLabel $durationLabel${dateTag?.let { " · $it" } ?: ""}",
                        engineLabel = "Gemini Video ($cleanModel)",
                    )
                }
            }

            // Groq Hybrid Video Fallback (sampled keyframes -> Groq Vision qwen/qwen3.8-27b)
            if (groqApiKey.isNotBlank()) {
                val sampledFrames = extractRepresentativeFramesBase64(retriever, durationMs, count = 3)
                if (sampledFrames.isNotEmpty()) {
                    val dateHint = dateTag?.let { " (recorded $it)" }.orEmpty()
                    val groqVideo = runCatching {
                        analyzeFramesWithGroq(
                            framesBase64 = sampledFrames,
                            groqApiKey = groqApiKey.trim(),
                            prompt = "These ${sampledFrames.size} sequential frames come from a $durationLabel video clip$dateHint. " +
                                "Extract all visible handwritten/printed notes, summarize context, and preserve any dates, daily habits, or milestone rewards.",
                        )
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                    if (groqVideo != null) {
                        return@withContext IngestedMediaResult(
                            extractedText = groqVideo,
                            source = CaptureSource.VIDEO_NOTE,
                            mediaSummary = "Groq Frame Analysis (${sampledFrames.size} frames · $durationLabel)",
                            engineLabel = "Groq Vision Hybrid ($DEFAULT_GROQ_VISION_MODEL)",
                        )
                    }
                }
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
        val body = if (frameOcrText.isNotBlank()) {
            "${datePrefix}Video note ($durationLabel) — extracted frame text: $frameOcrText"
        } else {
            "${datePrefix}Video scatterfocus note ($durationLabel) — add spoken key takeaway"
        }

        IngestedMediaResult(
            extractedText = body,
            source = CaptureSource.VIDEO_NOTE,
            mediaSummary = "Video $durationLabel${dateTag?.let { " · $it" } ?: ""}",
            engineLabel = if (frameOcrText.isNotBlank()) "Offline Metadata + Frame OCR Fallback" else "Offline Video Metadata Fallback",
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

    private fun analyzeFramesWithGroq(
        framesBase64: List<String>,
        groqApiKey: String,
        prompt: String,
    ): String {
        val parts = buildList {
            add(GroqVisionPart(type = "text", text = prompt))
            framesBase64.take(3).forEach { b64 ->
                add(GroqVisionPart(type = "image_url", image_url = GroqImageUrl(url = "data:image/jpeg;base64,$b64")))
            }
        }
        val payload = json.encodeToString(
            GroqVisionReq(
                model = DEFAULT_GROQ_VISION_MODEL,
                messages = listOf(GroqVisionMessage(role = "user", content = parts)),
            ),
        )
        val req = Request.Builder()
            .url("https://api.groq.com/openai/v1/chat/completions")
            .addHeader("Authorization", "Bearer $groqApiKey")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Groq Vision HTTP ${resp.code}")
            val root = json.parseToJsonElement(resp.body.string()).jsonObject
            root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.content
                ?.trim()
                .orEmpty()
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
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash-lite"
        const val DEFAULT_GROQ_VISION_MODEL = "qwen/qwen3.8-27b"
        private const val MAX_INLINE_VIDEO_BYTES = 14 * 1024 * 1024
        private const val MAX_FILES_API_BYTES = 2L * 1024L * 1024L * 1024L
    }
}
