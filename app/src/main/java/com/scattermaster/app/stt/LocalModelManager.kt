package com.scattermaster.app.stt

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed class ModelInstallState {
    data object NotInstalled : ModelInstallState()
    data class Downloading(val progressFraction: Float, val statusText: String) : ModelInstallState()
    data object Installed : ModelInstallState()
    data class Failed(val message: String) : ModelInstallState()
}

/**
 * Atomic on-demand downloader & `.tar.bz2` archive extractor for Sherpa-ONNX local STT models.
 * Zero model weights are ever bundled into the APK; files are staged only when the user requests them.
 */
class LocalModelManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val activeJobs = mutableMapOf<String, Job>()

    private val _states = MutableStateFlow<Map<String, ModelInstallState>>(emptyMap())
    val states: StateFlow<Map<String, ModelInstallState>> = _states.asStateFlow()

    fun refreshInstalledStates(models: List<LocalModelSpec>) {
        _states.update { current ->
            val next = current.toMutableMap()
            models.forEach { spec ->
                if (next[spec.id] !is ModelInstallState.Downloading) {
                    next[spec.id] = if (isInstalled(spec)) ModelInstallState.Installed else ModelInstallState.NotInstalled
                }
            }
            next
        }
    }

    fun modelsRoot(): File = File(context.filesDir, LocalModelCatalog.MODELS_SUBDIR).apply { mkdirs() }

    fun modelDir(modelId: String): File = File(modelsRoot(), modelId)

    fun isInstalled(spec: LocalModelSpec): Boolean {
        if (spec.kind == LocalModelKind.NATIVE_SPEECH_RECOGNIZER) return true
        val dir = modelDir(spec.id)
        if (!dir.exists()) return false
        return when {
            spec.kind == LocalModelKind.PICOVOICE_CHEETAH ->
                File(dir, LocalModelCatalog.CHEETAH_MODEL).exists()
            spec.files.isNotEmpty() -> spec.files
                .filter { it.destName != LocalModelCatalog.VAD }
                .all { File(dir, it.destName).exists() }
            spec.kind == LocalModelKind.MOONSHINE ->
                File(dir, LocalModelCatalog.TOKENS).exists() &&
                    File(dir, LocalModelCatalog.ENCODER).exists() &&
                    (File(dir, LocalModelCatalog.MERGED_DECODER).exists() || File(dir, LocalModelCatalog.UNCACHED_DECODER).exists())
            spec.kind == LocalModelKind.STREAMING_PARAFORMER ->
                File(dir, LocalModelCatalog.ENCODER).exists() &&
                    File(dir, LocalModelCatalog.DECODER).exists() &&
                    File(dir, LocalModelCatalog.TOKENS).exists()
            spec.kind == LocalModelKind.STREAMING_TRANSDUCER || spec.kind == LocalModelKind.NEMO_TRANSDUCER ->
                File(dir, LocalModelCatalog.ENCODER).exists() &&
                    File(dir, LocalModelCatalog.DECODER).exists() &&
                    File(dir, LocalModelCatalog.JOINER).exists() &&
                    File(dir, LocalModelCatalog.TOKENS).exists()
            spec.kind == LocalModelKind.SENSE_VOICE ||
                spec.kind == LocalModelKind.DOLPHIN ||
                spec.kind == LocalModelKind.NEMO_CTC ||
                spec.kind == LocalModelKind.PARAFORMER ->
                File(dir, LocalModelCatalog.MODEL).exists() &&
                    File(dir, LocalModelCatalog.TOKENS).exists()
            else ->
                File(dir, LocalModelCatalog.ENCODER).exists() &&
                    File(dir, LocalModelCatalog.DECODER).exists() &&
                    File(dir, LocalModelCatalog.TOKENS).exists()
        }
    }

    fun startDownload(spec: LocalModelSpec, onComplete: (Boolean) -> Unit = {}) {
        if (activeJobs[spec.id]?.isActive == true) return
        val job = scope.launch {
            _states.update { it + (spec.id to ModelInstallState.Downloading(0f, "Starting download...")) }
            val result = runCatching {
                val targetDir = modelDir(spec.id)
                val stagingDir = File(modelsRoot(), ".staging_${spec.id}").apply {
                    deleteRecursively()
                    mkdirs()
                }
                try {
                    if (spec.files.isNotEmpty()) {
                        downloadFileList(spec, stagingDir)
                    } else if (!spec.archiveUrl.isNullOrBlank()) {
                        downloadAndExtractArchive(spec, stagingDir)
                    } else {
                        error("Model has no downloadable artifacts configured")
                    }
                    if (targetDir.exists()) targetDir.deleteRecursively()
                    if (!stagingDir.renameTo(targetDir)) {
                        stagingDir.copyRecursively(targetDir, overwrite = true)
                        stagingDir.deleteRecursively()
                    }
                } catch (t: Throwable) {
                    stagingDir.deleteRecursively()
                    throw t
                }
            }

            result.onSuccess {
                _states.update { it + (spec.id to ModelInstallState.Installed) }
                onComplete(true)
            }.onFailure { err ->
                if (err is CancellationException) {
                    _states.update { it + (spec.id to ModelInstallState.NotInstalled) }
                } else {
                    _states.update {
                        it + (spec.id to ModelInstallState.Failed(err.message ?: "Download failed"))
                    }
                }
                onComplete(false)
            }
        }
        activeJobs[spec.id] = job
    }

    fun cancelDownload(modelId: String) {
        activeJobs.remove(modelId)?.cancel()
        File(modelsRoot(), ".staging_$modelId").deleteRecursively()
        _states.update { it + (modelId to ModelInstallState.NotInstalled) }
    }

    fun uninstall(spec: LocalModelSpec) {
        cancelDownload(spec.id)
        LocalSpeechEngine.unloadCached()
        modelDir(spec.id).deleteRecursively()
        _states.update { it + (spec.id to ModelInstallState.NotInstalled) }
    }

    private fun downloadFileList(spec: LocalModelSpec, stagingDir: File) {
        val totalBytes = spec.files.sumOf { it.sizeBytes.coerceAtLeast(1L) }.coerceAtLeast(1L)
        var downloadedSoFar = 0L

        spec.files.forEachIndexed { idx, fileSpec ->
            val outFile = File(stagingDir, fileSpec.destName)
            downloadUrlToFile(fileSpec.url, outFile) { fileRead, _ ->
                val overall = ((downloadedSoFar + fileRead).toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                _states.update {
                    it + (
                        spec.id to ModelInstallState.Downloading(
                            progressFraction = overall,
                            statusText = "Downloading ${fileSpec.destName} (${idx + 1}/${spec.files.size})",
                        )
                        )
                }
            }
            if (fileSpec.sha256.isNotBlank()) {
                val actual = sha256Hex(outFile)
                if (!actual.equals(fileSpec.sha256, ignoreCase = true)) {
                    error("SHA-256 verification failed for ${fileSpec.destName}")
                }
            }
            downloadedSoFar += fileSpec.sizeBytes.coerceAtLeast(outFile.length())
        }
    }

    private fun downloadAndExtractArchive(spec: LocalModelSpec, stagingDir: File) {
        val archiveUrl = spec.archiveUrl ?: error("Archive URL missing")
        val tmpArchive = File(stagingDir, "bundle.tar.bz2")
        val rawExtract = File(stagingDir, "_extracted").apply { mkdirs() }

        downloadUrlToFile(archiveUrl, tmpArchive) { read, total ->
            val denom = if (total > 0L) total else spec.sizeBytes.coerceAtLeast(1L)
            val frac = (read.toFloat() / denom.toFloat()).coerceIn(0f, 0.85f)
            _states.update {
                it + (
                    spec.id to ModelInstallState.Downloading(
                        progressFraction = frac,
                        statusText = "Downloading ${(read / 1_000_000L)} / ${(denom / 1_000_000L)} MB",
                    )
                    )
            }
        }

        _states.update {
            it + (spec.id to ModelInstallState.Downloading(0.88f, "Extracting ONNX archive..."))
        }

        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(tmpArchive))),
        ).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val leafName = File(entry.name).name
                    if (leafName.endsWith(".onnx") || leafName == "tokens.txt") {
                        val dest = File(rawExtract, leafName)
                        FileOutputStream(dest).use { out -> tar.copyTo(out) }
                    }
                }
                entry = tar.nextEntry
            }
        }
        tmpArchive.delete()

        val files = rawExtract.listFiles()?.toList().orEmpty()
        fun pickBest(matcher: (String) -> Boolean): File? {
            val matched = files.filter { f -> matcher(f.name.lowercase()) }
            return matched.firstOrNull { it.name.lowercase().contains(".int8.") } ?: matched.firstOrNull()
        }

        files.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) }
            ?.copyTo(File(stagingDir, LocalModelCatalog.TOKENS), overwrite = true)

        if (spec.kind == LocalModelKind.MOONSHINE) {
            pickBest { it.contains("preprocess") }?.copyTo(File(stagingDir, LocalModelCatalog.PREPROCESSOR), overwrite = true)
            pickBest { it.contains("encode") }?.copyTo(File(stagingDir, LocalModelCatalog.ENCODER), overwrite = true)
            pickBest { it.contains("uncached_decode") || it.contains("uncached-decode") }
                ?.copyTo(File(stagingDir, LocalModelCatalog.UNCACHED_DECODER), overwrite = true)
            pickBest { it.contains("cached_decode") || it.contains("cached-decode") }
                ?.copyTo(File(stagingDir, LocalModelCatalog.CACHED_DECODER), overwrite = true)
            pickBest { it.contains("merged_decode") || it.contains("merged-decode") }
                ?.copyTo(File(stagingDir, LocalModelCatalog.MERGED_DECODER), overwrite = true)
        } else if (spec.kind == LocalModelKind.SENSE_VOICE ||
            spec.kind == LocalModelKind.DOLPHIN ||
            spec.kind == LocalModelKind.NEMO_CTC ||
            spec.kind == LocalModelKind.PARAFORMER
        ) {
            pickBest { it.startsWith("model") && it.endsWith(".onnx") }
                ?.copyTo(File(stagingDir, LocalModelCatalog.MODEL), overwrite = true)
        } else {
            pickBest { it.contains("encoder") && it.endsWith(".onnx") }
                ?.copyTo(File(stagingDir, LocalModelCatalog.ENCODER), overwrite = true)
            pickBest { it.contains("decoder") && it.endsWith(".onnx") }
                ?.copyTo(File(stagingDir, LocalModelCatalog.DECODER), overwrite = true)
            pickBest { it.contains("joiner") && it.endsWith(".onnx") }
                ?.copyTo(File(stagingDir, LocalModelCatalog.JOINER), overwrite = true)
        }

        // Include lightweight Silero VAD for non-streaming models so long recordings segment cleanly
        if (!spec.trueStreaming) {
            runCatching {
                downloadUrlToFile(LocalModelCatalog.VAD_FILE.url, File(stagingDir, LocalModelCatalog.VAD)) { _, _ -> }
            }
        }
        rawExtract.deleteRecursively()
        _states.update { it + (spec.id to ModelInstallState.Downloading(0.98f, "Finalizing model...")) }
    }

    private fun downloadUrlToFile(
        url: String,
        dest: File,
        onProgress: (Long, Long) -> Unit,
    ) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "ScatterMaster-Android/1.4.0")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("HTTP ${resp.code} while downloading ${dest.name}")
            }
            val body = resp.body
            val total = body.contentLength()
            body.byteStream().use { input ->
                FileOutputStream(dest).use { output ->
                    val buf = ByteArray(64 * 1024)
                    var readTotal = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        readTotal += n
                        onProgress(readTotal, total)
                    }
                }
            }
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
