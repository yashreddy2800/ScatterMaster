package com.scattermaster.app.stt

import android.content.Context
import android.util.Log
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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On-demand Sherpa-ONNX KeywordSpotter catalog & installer for continuous hands-free
 * `"Hey Notepad"` / `"Hey Notebook"` detection on locked or unlocked Android screens.
 */
object SherpaKwsCatalog {
    const val KWS_SUBDIR = "sherpa-kws-models"
    const val MODEL_ID = "kws-zipformer-zh-en-3m-2025-12-20"
    const val ARCHIVE_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2"
    const val ARCHIVE_BYTES = 32_885_699L
    const val ARCHIVE_MB_LABEL = "32 MB"
    const val PREFERRED_CHUNK_TAG = "chunk-16-left-64"

    const val ENCODER = "encoder.onnx"
    const val DECODER = "decoder.onnx"
    const val JOINER = "joiner.onnx"
    const val TOKENS = "tokens.txt"
    const val KEYWORDS = "keywords.txt"
    const val EN_PHONE = "en.phone"

    val DEFAULT_PHRASES = listOf("hey notepad", "hey notebook")
}

/**
 * Synchronous persistent circuit breaker that prevents native C++ ORT/SIGABRT crashes
 * inside Sherpa KeywordSpotter from crash-looping [VoiceWakeService] or killing MainActivity.
 * Uses synchronous `commit()` writes so flags survive immediate process aborts.
 */
object KwsCrashGuard {
    private const val PREFS_NAME = "scattermaster_kws_guard_v2"
    private const val KEY_PENDING_MODEL = "pending_model_id"
    private const val KEY_BLOCKED_MODELS = "blocked_model_ids"
    private const val KEY_VERIFIED_MODELS = "verified_model_ids"
    private const val KEY_LAST_ABORT_REASON = "last_abort_reason"

    private val recoveredForCurrentProcess = AtomicBoolean(false)

    data class GuardTransition(
        val recoveredAbortModelId: String?,
        val blockedModels: Set<String>,
        val verifiedModels: Set<String>,
    )

    fun applyAbortRecovery(
        pendingModelId: String?,
        existingBlocked: Set<String>,
        existingVerified: Set<String>,
    ): GuardTransition {
        val pending = pendingModelId?.trim().orEmpty()
        if (pending.isEmpty()) {
            return GuardTransition(null, existingBlocked, existingVerified)
        }
        return GuardTransition(
            recoveredAbortModelId = pending,
            blockedModels = existingBlocked + pending,
            verifiedModels = existingVerified - pending,
        )
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Checks once per OS process launch whether a previous process was killed mid-native-decode.
     * Subsequent calls within the same live process are no-ops so restarting [VoiceWakeService]
     * while an engine thread is active never triggers a false positive.
     */
    @Synchronized
    fun recoverUncleanAbortIfAny(context: Context): String? {
        if (!recoveredForCurrentProcess.compareAndSet(false, true)) return null
        val p = prefs(context)
        val transition = applyAbortRecovery(
            pendingModelId = p.getString(KEY_PENDING_MODEL, null),
            existingBlocked = p.getStringSet(KEY_BLOCKED_MODELS, emptySet()).orEmpty(),
            existingVerified = p.getStringSet(KEY_VERIFIED_MODELS, emptySet()).orEmpty(),
        )
        val aborted = transition.recoveredAbortModelId ?: return null
        p.edit()
            .remove(KEY_PENDING_MODEL)
            .putStringSet(KEY_BLOCKED_MODELS, transition.blockedModels)
            .putStringSet(KEY_VERIFIED_MODELS, transition.verifiedModels)
            .putString(KEY_LAST_ABORT_REASON, "Native ONNX KWS aborted on $aborted")
            .commit()
        Log.e("KwsCrashGuard", "Recovered unclean native abort for $aborted; model isolated.")
        return aborted
    }

    @Synchronized
    fun isBlocked(context: Context, modelId: String = SherpaKwsCatalog.MODEL_ID): Boolean =
        modelId in prefs(context).getStringSet(KEY_BLOCKED_MODELS, emptySet()).orEmpty()

    @Synchronized
    fun isVerified(context: Context, modelId: String = SherpaKwsCatalog.MODEL_ID): Boolean =
        modelId in prefs(context).getStringSet(KEY_VERIFIED_MODELS, emptySet()).orEmpty()

    @Synchronized
    fun markPendingDecode(context: Context, modelId: String = SherpaKwsCatalog.MODEL_ID) {
        val p = prefs(context)
        val verified = p.getStringSet(KEY_VERIFIED_MODELS, emptySet()).orEmpty()
        if (modelId in verified) return
        p.edit().putString(KEY_PENDING_MODEL, modelId).commit()
    }

    @Synchronized
    fun markVerified(context: Context, modelId: String = SherpaKwsCatalog.MODEL_ID) {
        val p = prefs(context)
        val verified = p.getStringSet(KEY_VERIFIED_MODELS, emptySet()).orEmpty() + modelId
        val blocked = p.getStringSet(KEY_BLOCKED_MODELS, emptySet()).orEmpty() - modelId
        p.edit()
            .remove(KEY_PENDING_MODEL)
            .putStringSet(KEY_VERIFIED_MODELS, verified)
            .putStringSet(KEY_BLOCKED_MODELS, blocked)
            .remove(KEY_LAST_ABORT_REASON)
            .commit()
    }

    @Synchronized
    fun clearPending(context: Context) {
        val p = prefs(context)
        if (p.contains(KEY_PENDING_MODEL)) {
            p.edit().remove(KEY_PENDING_MODEL).commit()
        }
    }

    @Synchronized
    fun clearBlockForModel(context: Context, modelId: String = SherpaKwsCatalog.MODEL_ID) {
        val p = prefs(context)
        val blocked = p.getStringSet(KEY_BLOCKED_MODELS, emptySet()).orEmpty() - modelId
        p.edit()
            .remove(KEY_PENDING_MODEL)
            .putStringSet(KEY_BLOCKED_MODELS, blocked)
            .commit()
    }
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

    /**
     * Removes only deprecated/incompatible KWS subdirs under `files/sherpa-kws-models/`.
     * Never touches `files/sherpa-stt-models/` or any downloaded dictation models.
     */
    fun cleanupLegacyIncompatibleDirs() {
        val kwsRoot = File(context.filesDir, SherpaKwsCatalog.KWS_SUBDIR)
        if (!kwsRoot.exists() || !kwsRoot.isDirectory) return
        kwsRoot.listFiles().orEmpty().forEach { child ->
            if (child.isDirectory && !child.name.startsWith(".") && child.name != SherpaKwsCatalog.MODEL_ID) {
                child.deleteRecursively()
            }
        }
    }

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
        cleanupLegacyIncompatibleDirs()
        if (isInstalled()) {
            _state.value = KwsInstallState.Installed
            return@withContext true
        }
        KwsCrashGuard.clearBlockForModel(context, SherpaKwsCatalog.MODEL_ID)
        val root = File(context.filesDir, SherpaKwsCatalog.KWS_SUBDIR).apply { mkdirs() }
        val staging = File(root, ".staging_${SherpaKwsCatalog.MODEL_ID}").apply {
            deleteRecursively()
            mkdirs()
        }
        val archiveFile = File(staging, "kws_bundle.tar.bz2")
        val targetDir = modelDir()

        try {
            _state.value = KwsInstallState.Downloading(
                0.02f,
                "Downloading ${SherpaKwsCatalog.ARCHIVE_MB_LABEL} wake-word model...",
            )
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
            TarArchiveInputStream(
                BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archiveFile))),
            ).use { tar ->
                var entry = tar.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val leaf = File(entry.name).name
                        if (
                            leaf.endsWith(".onnx") ||
                            leaf == SherpaKwsCatalog.TOKENS ||
                            leaf == SherpaKwsCatalog.KEYWORDS ||
                            leaf == SherpaKwsCatalog.EN_PHONE
                        ) {
                            val dest = File(staging, leaf)
                            FileOutputStream(dest).use { out -> tar.copyTo(out) }
                        }
                    }
                    entry = tar.nextEntry
                }
            }
            archiveFile.delete()

            normalizeExtractedName(staging, "encoder", SherpaKwsCatalog.ENCODER, preferInt8 = false)
            normalizeExtractedName(staging, "decoder", SherpaKwsCatalog.DECODER, preferInt8 = false)
            normalizeExtractedName(staging, "joiner", SherpaKwsCatalog.JOINER, preferInt8 = false)
            // Keep only canonical ONNX triples so disk stays minimal and files stay consistent.
            staging.listFiles().orEmpty().forEach { f ->
                if (
                    f.isFile &&
                    f.name.endsWith(".onnx") &&
                    f.name !in setOf(SherpaKwsCatalog.ENCODER, SherpaKwsCatalog.DECODER, SherpaKwsCatalog.JOINER)
                ) {
                    f.delete()
                }
            }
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
        KwsCrashGuard.clearBlockForModel(context, SherpaKwsCatalog.MODEL_ID)
        _state.value = KwsInstallState.NotInstalled
    }

    private fun normalizeExtractedName(
        dir: File,
        prefix: String,
        canonical: String,
        preferInt8: Boolean = false,
    ) {
        val canonicalFile = File(dir, canonical)
        if (canonicalFile.exists()) return
        val candidates = dir.listFiles().orEmpty().filter {
            it.isFile && it.name.endsWith(".onnx") && it.name.contains(prefix, ignoreCase = true)
        }
        val chunkMatched = candidates.filter { it.name.contains(SherpaKwsCatalog.PREFERRED_CHUNK_TAG, ignoreCase = true) }
        val pool = chunkMatched.ifEmpty { candidates }
        val preferred = if (preferInt8) {
            pool.firstOrNull { it.name.contains("int8", ignoreCase = true) }
        } else {
            pool.firstOrNull { !it.name.contains("int8", ignoreCase = true) }
        } ?: pool.firstOrNull()
            ?: error("Missing ONNX $prefix file in KWS bundle")
        preferred.renameTo(canonicalFile)
    }
}
