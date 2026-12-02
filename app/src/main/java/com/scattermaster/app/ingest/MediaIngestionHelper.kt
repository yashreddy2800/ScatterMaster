package com.scattermaster.app.ingest

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.scattermaster.app.data.model.CaptureSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class IngestedMediaResult(
    val extractedText: String,
    val source: CaptureSource,
    val mediaSummary: String,
    val engineLabel: String,
)

/**
 * Cloud-first multimodal media ingestion using Gemini 3 tier (`gemini-3.5-flash` primary)
 * for uploaded photos, videos, and external inputs, retaining on-device ML Kit OCR / metadata
 * as offline fallback.
 */
class MediaIngestionHelper(private val context: Context) {

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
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
    )

    @Serializable
    private data class InlineData(
        val mimeType: String,
        val data: String,
    )

    @Serializable
    private data class GeminiVisionResponse(
        val candidates: List<VisionCandidate> = emptyList(),
    )

    @Serializable
    private data class VisionCandidate(
        val content: VisionContent? = null,
    )

    suspend fun extractFromImageUri(
        uri: Uri,
        geminiApiKey: String,
        geminiModel: String,
    ): IngestedMediaResult = withContext(Dispatchers.IO) {
        val cleanModel = geminiModel.trim().removePrefix("models/").ifBlank { DEFAULT_GEMINI_3_MODEL }
        if (geminiApiKey.isNotBlank()) {
            val geminiText = runCatching {
                extractHandwritingWithGemini(uri, geminiApiKey.trim(), cleanModel)
            }.getOrNull()?.takeIf { it.isNotBlank() }

            if (geminiText != null) {
                return@withContext IngestedMediaResult(
                    extractedText = geminiText,
                    source = CaptureSource.PHOTO_OCR,
                    mediaSummary = "Gemini 3 Photo Analysis (${geminiText.length} chars)",
                    engineLabel = "Gemini 3 Primary ($cleanModel)",
                )
            }
        }

        // Offline / no-key fallback: On-device ML Kit OCR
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
        geminiModel: String = DEFAULT_GEMINI_3_MODEL,
    ): IngestedMediaResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var dateTag: String? = null
        var frameOcrText = ""

        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            dateTag = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.take(10)

            val cleanModel = geminiModel.trim().removePrefix("models/").ifBlank { DEFAULT_GEMINI_3_MODEL }
            if (geminiApiKey.isNotBlank()) {
                val cloudAnalysis = runCatching {
                    analyzeVideoWithGemini(uri, geminiApiKey.trim(), cleanModel, dateTag)
                }.getOrNull()?.takeIf { it.isNotBlank() }

                if (cloudAnalysis != null) {
                    val seconds = (durationMs / 1000L).coerceAtLeast(1L)
                    val durationLabel = "%02d:%02d".format(seconds / 60, seconds % 60)
                    return@withContext IngestedMediaResult(
                        extractedText = cloudAnalysis,
                        source = CaptureSource.VIDEO_NOTE,
                        mediaSummary = "Gemini 3 Video $durationLabel${dateTag?.let { " · $it" } ?: ""}",
                        engineLabel = "Gemini 3 Primary ($cleanModel)",
                    )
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

    private fun analyzeVideoWithGemini(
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
                if (total > MAX_INLINE_VIDEO_BYTES) error("Video exceeds 14 MB inline limit")
                buf.write(tmp, 0, read)
            }
            buf.toByteArray()
        } ?: error("Could not read video")

        val mimeType = context.contentResolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val dateHint = dateTag?.let { " (recorded $it)" }.orEmpty()
        val prompt = """
            Analyze this uploaded video clip$dateHint.
            Transcribe any spoken thoughts verbatim, extract any handwritten or on-screen text, and preserve any dates, daily rituals, or milestone reward ideas mentioned.
            Return clean, concise plain text ready to enter a personal scatterfocus thought stream.
        """.trimIndent()

        val payload = json.encodeToString(
            GeminiVisionRequest(
                contents = listOf(
                    VisionContent(
                        parts = listOf(
                            VisionPart(text = prompt),
                            VisionPart(inlineData = InlineData(mimeType = mimeType, data = b64)),
                        ),
                    ),
                ),
            ),
        )

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Gemini 3 Video HTTP ${response.code}")
            val parsed = json.decodeFromString<GeminiVisionResponse>(response.body.string())
            parsed.candidates.firstOrNull()?.content?.parts.orEmpty()
                .mapNotNull { it.text }
                .joinToString("")
                .trim()
        }
    }

    private fun extractHandwritingWithGemini(
        uri: Uri,
        apiKey: String,
        model: String,
    ): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Could not read image")
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Invalid image")
        val scaled = scaleDownIfNeeded(bitmap, maxDim = 1280)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (scaled != bitmap) scaled.recycle()
        bitmap.recycle()

        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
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

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Gemini 3 Vision HTTP ${response.code}")
            val body = response.body.string()
            val parsed = json.decodeFromString<GeminiVisionResponse>(body)
            parsed.candidates.firstOrNull()?.content?.parts.orEmpty()
                .mapNotNull { it.text }
                .joinToString("")
                .trim()
        }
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
        const val DEFAULT_GEMINI_3_MODEL = "gemini-3.5-flash"
        private const val MAX_INLINE_VIDEO_BYTES = 14 * 1024 * 1024
    }
}
