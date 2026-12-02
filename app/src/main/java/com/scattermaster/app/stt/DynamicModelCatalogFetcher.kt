package com.scattermaster.app.stt

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
data class DynamicCatalogRefreshResult(
    val models: List<LocalModelSpec>,
    val remoteAssetCount: Int,
    val refreshedAtEpochMs: Long,
    val fromCache: Boolean,
    val errorMessage: String? = null,
)

/**
 * Queries GitHub `k2-fsa/sherpa-onnx` (`asr-models` release tag) dynamically so every newly
 * published Android-compatible ONNX ASR model archive appears automatically with inferred
 * runtime architecture, quantization, size, streaming support, and language scope.
 */
object DynamicModelCatalogFetcher {
    private const val RELEASES_API_URL = "https://api.github.com/repos/k2-fsa/sherpa-onnx/releases/tags/asr-models"
    private const val CACHE_FILE_NAME = "sherpa_dynamic_catalog_v1.json"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    @Serializable
    private data class CachedCatalog(
        val refreshedAtEpochMs: Long,
        val models: List<LocalModelSpec>,
    )

    fun loadCached(context: Context): List<LocalModelSpec> {
        val file = File(context.filesDir, CACHE_FILE_NAME)
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<CachedCatalog>(file.readText()).models
        }.getOrDefault(emptyList())
    }

    suspend fun refresh(context: Context): DynamicCatalogRefreshResult = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(RELEASES_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ScatterMaster-Android/1.4.0")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("GitHub Releases returned HTTP ${resp.code}")
                }
                val body = resp.body.string()
                val root = json.parseToJsonElement(body).jsonObject
                val assets = root["assets"]?.jsonArray ?: error("Missing assets array")

                val parsed = assets.mapNotNull { el ->
                    val obj = el.jsonObject
                    val assetName = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val downloadUrl = obj["browser_download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val sizeBytes = obj["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    parseArchiveAsset(assetName, downloadUrl, sizeBytes)
                }.sortedWith(
                    compareByDescending<LocalModelSpec> { it.trueStreaming }
                        .thenByDescending { it.accuracyRating }
                        .thenBy { it.sizeBytes },
                )

                val now = System.currentTimeMillis()
                File(context.filesDir, CACHE_FILE_NAME).writeText(
                    json.encodeToString(CachedCatalog(refreshedAtEpochMs = now, models = parsed)),
                )
                DynamicCatalogRefreshResult(
                    models = parsed,
                    remoteAssetCount = parsed.size,
                    refreshedAtEpochMs = now,
                    fromCache = false,
                )
            }
        }.getOrElse { err ->
            val cached = loadCached(context)
            DynamicCatalogRefreshResult(
                models = cached,
                remoteAssetCount = cached.size,
                refreshedAtEpochMs = 0L,
                fromCache = true,
                errorMessage = err.message ?: "Failed to refresh remote model catalog",
            )
        }
    }

    internal fun parseArchiveAsset(
        assetName: String,
        downloadUrl: String,
        sizeBytes: Long,
    ): LocalModelSpec? {
        if (!assetName.endsWith(".tar.bz2")) return null
        val lower = assetName.lowercase()
        // Exclude non-Android ASR helpers (VAD/punctuation/speaker/TTS) that may live alongside ASR releases
        if (lower.contains("punctuation") || lower.contains("tts") || lower.contains("speaker")) {
            return null
        }

        val kind = when {
            lower.contains("streaming-paraformer") -> LocalModelKind.STREAMING_PARAFORMER
            lower.contains("streaming") && (lower.contains("zipformer") || lower.contains("conformer") || lower.contains("transducer")) ->
                LocalModelKind.STREAMING_TRANSDUCER
            lower.contains("moonshine") -> LocalModelKind.MOONSHINE
            lower.contains("sense-voice") -> LocalModelKind.SENSE_VOICE
            lower.contains("parakeet") || lower.contains("gigaam") -> LocalModelKind.NEMO_TRANSDUCER
            lower.contains("nemo-fast-conformer") || lower.contains("fast-conformer") || lower.contains("nemo-ctc") ->
                LocalModelKind.NEMO_CTC
            lower.contains("canary") -> LocalModelKind.CANARY
            lower.contains("dolphin") -> LocalModelKind.DOLPHIN
            lower.contains("whisper") -> LocalModelKind.WHISPER
            lower.contains("paraformer") -> LocalModelKind.PARAFORMER
            lower.contains("zipformer") || lower.contains("transducer") || lower.contains("conformer") ->
                LocalModelKind.NEMO_TRANSDUCER
            else -> return null
        }

        val trueStreaming = kind.supportsTrueStreaming || lower.contains("streaming")
        val isInt8 = lower.contains("int8")
        val quantLabel = when {
            isInt8 -> "${kind.displayEngine} · INT8"
            lower.contains("fp16") -> "${kind.displayEngine} · FP16"
            else -> "${kind.displayEngine} · FP32/ONNX"
        }

        val (multilingual, languagesLabel) = inferLanguages(lower)
        val sizeMb = (sizeBytes / 1_000_000.0).coerceAtLeast(1.0)
        val speedScore = when {
            trueStreaming && sizeMb < 180 -> 9.2f
            trueStreaming -> 8.5f
            sizeMb < 160 -> 8.9f
            sizeMb < 400 -> 8.0f
            else -> 6.8f
        }
        val accuracyScore = when {
            lower.contains("0.6b") || lower.contains("large") || lower.contains("medium") -> 9.4f
            lower.contains("small") || lower.contains("parakeet") || lower.contains("canary") -> 9.0f
            lower.contains("base") || lower.contains("sense-voice") || lower.contains("bilingual") -> 8.6f
            else -> 8.0f
        }

        val cleanName = assetName
            .removeSuffix(".tar.bz2")
            .removePrefix("sherpa-onnx-")
            .replace("-", " ")
            .split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { token ->
                when (token.lowercase()) {
                    "en", "zh", "de", "fr", "es", "ru", "ja", "ko", "it", "pt", "ar", "ctc", "tdt", "int8", "fp16" ->
                        token.uppercase()
                    "bilingual", "trilingual", "multilingual", "streaming", "zipformer", "paraformer", "moonshine", "whisper", "parakeet", "canary", "dolphin" ->
                        token.replaceFirstChar { it.uppercase() }
                    else -> token.replaceFirstChar { it.uppercase() }
                }
            }

        val id = "dyn-" + assetName.removeSuffix(".tar.bz2").lowercase().replace(Regex("[^a-z0-9._-]"), "-")

        return LocalModelSpec(
            id = id,
            name = cleanName,
            engineLabel = "${kind.displayEngine} (Live Catalog)",
            kind = kind,
            speedRating = speedScore,
            speedNote = if (trueStreaming) "Real-time streaming" else "Offline batch (~${sizeMb.toInt()} MB)",
            accuracyRating = accuracyScore,
            accuracyNote = if (sizeMb > 350) "High-capacity ONNX weights" else "Compact on-device ONNX",
            trueStreaming = trueStreaming,
            sizeBytes = sizeBytes,
            multilingual = multilingual,
            languagesLabel = languagesLabel,
            quantizationRuntime = quantLabel,
            recommendedFor = if (trueStreaming) "Dynamic remote true-streaming option" else "Dynamic remote offline option",
            files = emptyList(),
            archiveUrl = downloadUrl,
            isDynamicRemote = true,
        )
    }

    private fun inferLanguages(lower: String): Pair<Boolean, String> {
        return when {
            lower.contains("multilingual") || lower.contains("25") || (lower.contains("whisper") && !lower.contains(".en")) ->
                true to "Multilingual (up to 99 langs)"
            lower.contains("trilingual") -> true to "Chinese, Cantonese, English"
            lower.contains("bilingual") && lower.contains("zh") && lower.contains("en") -> true to "Chinese + English"
            lower.contains("sense-voice") -> true to "Chinese, Cantonese, English, Japanese, Korean"
            lower.contains("-en-") || lower.contains(".en") || lower.endsWith("-en") -> false to "English (en)"
            lower.contains("-zh-") || lower.contains("wenet") -> false to "Chinese (zh)"
            lower.contains("-de-") -> false to "German (de)"
            lower.contains("-fr-") -> false to "French (fr)"
            lower.contains("-es-") -> false to "Spanish (es)"
            lower.contains("-ru-") || lower.contains("gigaam") -> false to "Russian (ru)"
            lower.contains("-ja-") -> false to "Japanese (ja)"
            lower.contains("-ko-") -> false to "Korean (ko)"
            else -> true to "Multilingual / Check model card"
        }
    }
}
