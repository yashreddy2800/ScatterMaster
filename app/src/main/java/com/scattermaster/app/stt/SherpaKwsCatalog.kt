package com.scattermaster.app.stt

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * On-demand Sherpa-ONNX KeywordSpotter catalog & installer for continuous hands-free
 * `"Hey Notepad"` / `"Hey Notebook"` detection on locked or unlocked Android screens.
 */
object SherpaKwsCatalog {
    const val KWS_SUBDIR = "sherpa-kws-models"
    const val MODEL_ID = "kws-zipformer-gigaspeech-3.3m"
    const val ARCHIVE_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile.tar.bz2"
    const val ARCHIVE_BYTES = 15_667_804L

    const val ENCODER = "encoder.onnx"
    const val DECODER = "decoder.onnx"
    const val JOINER = "joiner.onnx"
    const val TOKENS = "tokens.txt"
    const val KEYWORDS = "keywords.txt"

    /**
     * Built-in phoneme / BPE token mapping matching Gigaspeech KWS tokens.txt fallback.
     * On first initialization we match tokens dynamically from `tokens.txt` when BPE tokens are present,
     * falling back to clean uppercase phrase lines so KeywordSpotter never crashes on phrase formatting.
     */
    val DEFAULT_PHRASES = listOf("hey notepad", "hey notebook")
}

sealed class KwsInstallState {
    data object NotInstalled : KwsInstallState()
    data class Downloading(val progressFraction: Float, val status: String) : KwsInstallState()
    data object Installed : KwsInstallState()
    data class Failed(val message: String) : KwsInstallState()
}

class SherpaKwsInstaller(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow<KwsInstallState>(
        if (isInstalled()) KwsInstallState.Installed else KwsInstallState.NotInstalled,
    )
    val state: StateFlow<KwsInstallState> = _state.asStateFlow()

    fun modelDir(): File = File(File(context.filesDir, SherpaKwsCatalog.KWS_SUBDIR), SherpaKwsCatalog.MODEL_ID)

    fun refreshState() {
        if (_state.value !is KwsInstallState.Downloading) {
            _state.value = if (isInstalled()) KwsInstallState.Installed else KwsInstallState.NotInstalled
        }
    }

    fun isInstalled(): Boolean {
        val dir = modelDir()
        return File(dir, SherpaKwsCatalog.ENCODER).exists() &&
            File(dir, SherpaKwsCatalog.DECODER).exists() &&
            File(dir, SherpaKwsCatalog.JOINER).exists() &&
            File(dir, SherpaKwsCatalog.TOKENS).exists()
    }

    suspend fun installIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        if (isInstalled()) {
            _state.value = KwsInstallState.Installed
            return@withContext true
        }
        val root = File(context.filesDir, SherpaKwsCatalog.KWS_SUBDIR).apply { mkdirs() }
        val staging = File(root, ".staging_${SherpaKwsCatalog.MODEL_ID}").apply {
            deleteRecursively()
            mkdirs()
        }
        val archiveFile = File(staging, "kws_bundle.tar.bz2")
        val targetDir = modelDir()

        try {
            _state.value = KwsInstallState.Downloading(0.02f, "Downloading 15 MB wake-word model...")
            val request = Request.Builder().url(SherpaKwsCatalog.ARCHIVE_URL).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code} downloading KWS model")
                val body = response.body
                val total = body.contentLength().takeIf { it > 0L } ?: SherpaKwsCatalog.ARCHIVE_BYTES
                body.byteStream().use { input ->
                    FileOutputStream(archiveFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            val frac = (copied.toFloat() / total.toFloat()).coerceIn(0f, 0.85f)
                            _state.value = KwsInstallState.Downloading(
                                frac,
                                "Downloading KWS (${copied / 1_000_000L} / ${total / 1_000_000L} MB)",
                            )
                        }
                    }
                }
            }

            _state.value = KwsInstallState.Downloading(0.90f, "Extracting KWS weights...")
            val extractedFiles = mutableListOf<File>()
            TarArchiveInputStream(
                BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archiveFile))),
            ).use { tar ->
                var entry = tar.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val leaf = File(entry.name).name
                        if (leaf.endsWith(".onnx") || leaf == "tokens.txt" || leaf == "keywords.txt") {
                            val dest = File(staging, leaf)
                            FileOutputStream(dest).use { out -> tar.copyTo(out) }
                            extractedFiles += dest
                        }
                    }
                    entry = tar.nextEntry
                }
            }
            archiveFile.delete()

            normalizeExtractedName(staging, "encoder", SherpaKwsCatalog.ENCODER)
            normalizeExtractedName(staging, "decoder", SherpaKwsCatalog.DECODER)
            normalizeExtractedName(staging, "joiner", SherpaKwsCatalog.JOINER)
            if (!File(staging, SherpaKwsCatalog.TOKENS).exists()) {
                error("tokens.txt missing inside extracted KWS archive")
            }

            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!staging.renameTo(targetDir)) {
                staging.copyRecursively(targetDir, overwrite = true)
                staging.deleteRecursively()
            }
            _state.value = KwsInstallState.Installed
            true
        } catch (t: Throwable) {
            staging.deleteRecursively()
            _state.value = KwsInstallState.Failed(t.message ?: "KWS install failed")
            false
        }
    }

    fun uninstall() {
        modelDir().deleteRecursively()
        _state.value = KwsInstallState.NotInstalled
    }

    private fun normalizeExtractedName(dir: File, prefix: String, canonical: String) {
        val canonicalFile = File(dir, canonical)
        if (canonicalFile.exists()) return
        val candidates = dir.listFiles().orEmpty().filter {
            it.isFile && it.name.endsWith(".onnx") && it.name.contains(prefix, ignoreCase = true)
        }
        val preferred = candidates.firstOrNull { it.name.contains("int8", ignoreCase = true) }
            ?: candidates.firstOrNull()
            ?: error("Missing ONNX $prefix file in KWS bundle")
        preferred.renameTo(canonicalFile)
    }
}
