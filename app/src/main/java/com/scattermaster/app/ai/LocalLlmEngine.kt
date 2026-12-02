package com.scattermaster.app.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@Serializable
data class LocalLlmModelSpec(
    val id: String,
    val name: String,
    val family: String,
    val speedNote: String,
    val accuracyNote: String,
    val sizeBytes: Long,
    val ramEstimateMb: Int,
    val quantization: String,
    val downloadUrl: String,
    val fileName: String,
    val warningNote: String,
) {
    val displaySizeLabel: String
        get() {
            val mb = (sizeBytes / 1_000_000L).toInt().coerceAtLeast(1)
            return if (mb >= 1000) String.format("%.2f GB", mb / 1000f) else "~$mb MB"
        }
}

sealed class LocalLlmInstallState {
    data object NotInstalled : LocalLlmInstallState()
    data class Downloading(val progress: Float, val status: String) : LocalLlmInstallState()
    data object Installed : LocalLlmInstallState()
    data class Failed(val error: String) : LocalLlmInstallState()
}

data class LocalLlmVerificationResult(
    val verified: Boolean,
    val statusMessage: String,
    val latencyMs: Long = 0L,
)

/**
 * Optional on-demand Local LLM runtime for Android text analysis & classification.
 * Zero weights are pre-bundled; downloads are strictly user-triggered, and `.litertlm`
 * engines open per classification and close immediately afterwards to avoid competing for RAM
 * with Sherpa-ONNX speech-to-text.
 */
object LocalLlmEngine {
    const val SUBDIR = "local-llm-models"

    val CURATED_LLM_CATALOG: List<LocalLlmModelSpec> = listOf(
        LocalLlmModelSpec(
            id = "qwen3-0.6b-int4",
            name = "Qwen 3 0.6B (INT4 Dynamic)",
            family = "LiteRT-LM",
            speedNote = "Fastest local (~2-4s)",
            accuracyNote = "Compact JSON & simple cues",
            sizeBytes = 343_490_560L,
            ramEstimateMb = 750,
            quantization = "INT4 Weights / FP32 Activations",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            fileName = "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            warningNote = "Lightweight fallback. Smaller 0.6B parameter budget has lower nuanced cross-note reasoning than cloud models.",
        ),
        LocalLlmModelSpec(
            id = "qwen3-0.6b-std",
            name = "Qwen 3 0.6B (Standard)",
            family = "LiteRT-LM",
            speedNote = "Fast (~3-6s)",
            accuracyNote = "Slightly sharper 0.6B precision",
            sizeBytes = 613_722_264L,
            ramEstimateMb = 950,
            quantization = "INT8 / Mixed",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
            fileName = "Qwen3-0.6B.litertlm",
            warningNote = "Uses ~1 GB RAM temporarily during classification; closes automatically right after.",
        ),
        LocalLlmModelSpec(
            id = "qwen2.5-1.5b-q8",
            name = "Qwen 2.5 1.5B Instruct (Q8)",
            family = "LiteRT-LM",
            speedNote = "Moderate (~5-12s)",
            accuracyNote = "Strong on-device JSON & reasoning",
            sizeBytes = 1_597_922_856L,
            ramEstimateMb = 2100,
            quantization = "Q8 · 4096 KV Context",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            fileName = "Qwen2.5-1.5B-Instruct_q8_ekv4096.litertlm",
            warningNote = "Requires ~2.1 GB free RAM during classification. Recommended only on 8 GB+ RAM phones.",
        ),
        LocalLlmModelSpec(
            id = "gemma4-e2b-it",
            name = "Gemma 4 E2B IT",
            family = "LiteRT-LM",
            speedNote = "Heavy (~8-18s)",
            accuracyNote = "Best local reasoning quality",
            sizeBytes = 2_588_147_712L,
            ramEstimateMb = 3100,
            quantization = "INT4 / LiteRT-LM",
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            fileName = "gemma-4-E2B-it.litertlm",
            warningNote = "High RAM (~3.1 GB) and battery load; recommended only on flagship 12 GB+ RAM devices.",
        ),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    private val activeJobs = mutableMapOf<String, Job>()
    private val _installStates = MutableStateFlow<Map<String, LocalLlmInstallState>>(emptyMap())
    val installStates: StateFlow<Map<String, LocalLlmInstallState>> = _installStates.asStateFlow()

    fun rootDir(context: Context): File = File(context.filesDir, SUBDIR).apply { mkdirs() }

    fun modelFile(context: Context, spec: LocalLlmModelSpec): File = File(rootDir(context), spec.fileName)

    fun refreshStates(context: Context) {
        _installStates.update { cur ->
            val next = cur.toMutableMap()
            CURATED_LLM_CATALOG.forEach { spec ->
                if (next[spec.id] !is LocalLlmInstallState.Downloading) {
                    next[spec.id] = if (modelFile(context, spec).exists()) {
                        LocalLlmInstallState.Installed
                    } else {
                        LocalLlmInstallState.NotInstalled
                    }
                }
            }
            next
        }
    }

    fun startDownload(context: Context, spec: LocalLlmModelSpec) {
        if (activeJobs[spec.id]?.isActive == true) return
        val job = scope.launch {
            _installStates.update { it + (spec.id to LocalLlmInstallState.Downloading(0f, "Starting download...")) }
            val dest = modelFile(context, spec)
            val tmp = File(rootDir(context), "${spec.fileName}.part").apply { delete() }
            runCatching {
                val req = Request.Builder()
                    .url(spec.downloadUrl)
                    .header("User-Agent", "ScatterMaster-Android/1.4.0")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code} downloading ${spec.name}")
                    val body = resp.body
                    val total = body.contentLength().takeIf { it > 0L } ?: spec.sizeBytes
                    body.byteStream().use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buf = ByteArray(64 * 1024)
                            var read = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                read += n
                                val frac = (read.toFloat() / total.toFloat()).coerceIn(0f, 0.99f)
                                _installStates.update {
                                    it + (
                                        spec.id to LocalLlmInstallState.Downloading(
                                            frac,
                                            "Downloading ${read / 1_000_000L} / ${total / 1_000_000L} MB",
                                        )
                                        )
                                }
                            }
                        }
                    }
                }
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
            }.onSuccess {
                _installStates.update { it + (spec.id to LocalLlmInstallState.Installed) }
            }.onFailure { err ->
                tmp.delete()
                if (err is CancellationException) {
                    _installStates.update { it + (spec.id to LocalLlmInstallState.NotInstalled) }
                } else {
                    _installStates.update { it + (spec.id to LocalLlmInstallState.Failed(err.message ?: "Download failed")) }
                }
            }
        }
        activeJobs[spec.id] = job
    }

    fun cancelDownload(context: Context, modelId: String) {
        activeJobs.remove(modelId)?.cancel()
        CURATED_LLM_CATALOG.firstOrNull { it.id == modelId }?.let { spec ->
            File(rootDir(context), "${spec.fileName}.part").delete()
        }
        _installStates.update { it + (modelId to LocalLlmInstallState.NotInstalled) }
    }

    fun uninstall(context: Context, spec: LocalLlmModelSpec) {
        cancelDownload(context, spec.id)
        modelFile(context, spec).delete()
        _installStates.update { it + (spec.id to LocalLlmInstallState.NotInstalled) }
    }

    suspend fun verifyLocalRuntime(
        context: Context,
        preference: LocalLlmRuntimePreference,
        modelId: String,
    ): LocalLlmVerificationResult = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        return@withContext when (preference) {
            LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO -> {
                runCatching {
                    val gm = Generation.getClient()
                    try {
                        val status = gm.checkStatus()
                        when (status) {
                            FeatureStatus.AVAILABLE -> {
                                val req = generateContentRequest(TextPart("Reply with valid JSON: {\"ok\":true}")) {
                                    temperature = 0.0f
                                    maxOutputTokens = 32
                                }
                                val resp = gm.generateContent(req)
                                val txt = resp.candidates.firstOrNull()?.text.orEmpty()
                                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                                if (txt.isBlank()) error("Empty Gemini Nano response")
                                LocalLlmVerificationResult(
                                    verified = true,
                                    statusMessage = "Verified System Gemini Nano (AICore, ${ms}ms)",
                                    latencyMs = ms,
                                )
                            }
                            FeatureStatus.DOWNLOADABLE -> {
                                var progressMsg = "Downloading AICore Gemini Nano..."
                                gm.download().collect { dl -> progressMsg = dl.toString() }
                                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                                LocalLlmVerificationResult(
                                    verified = true,
                                    statusMessage = "Gemini Nano ready ($progressMsg, ${ms}ms)",
                                    latencyMs = ms,
                                )
                            }
                            else -> LocalLlmVerificationResult(
                                verified = false,
                                statusMessage = "System Gemini Nano is unavailable on this device (status=$status). Download a .litertlm model or use Cloud AI.",
                            )
                        }
                    } finally {
                        gm.close()
                    }
                }.getOrElse { err ->
                    LocalLlmVerificationResult(
                        verified = false,
                        statusMessage = "Gemini Nano unavailable: ${err.message ?: "unsupported AICore"}",
                    )
                }
            }
            LocalLlmRuntimePreference.LITERT_LM_ON_DEMAND -> {
                val spec = CURATED_LLM_CATALOG.firstOrNull { it.id == modelId } ?: CURATED_LLM_CATALOG.first()
                val file = modelFile(context, spec)
                if (!file.exists()) {
                    return@withContext LocalLlmVerificationResult(
                        verified = false,
                        statusMessage = "${spec.name} is not downloaded yet. Tap Download first.",
                    )
                }
                runCatching {
                    val reply = completeWithLiteRtLm(
                        context = context,
                        modelFile = file,
                        systemPrompt = "Return valid JSON only.",
                        userPrompt = "Respond with JSON: {\"ok\":true}",
                    )
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    LocalLlmVerificationResult(
                        verified = reply.isNotBlank(),
                        statusMessage = "Verified ${spec.name} (${ms}ms)",
                        latencyMs = ms,
                    )
                }.getOrElse { err ->
                    LocalLlmVerificationResult(
                        verified = false,
                        statusMessage = "Local LLM test failed: ${err.message}",
                    )
                }
            }
        }
    }

    suspend fun completeRawText(
        context: Context,
        preference: LocalLlmRuntimePreference,
        modelId: String,
        prompt: String,
    ): String = withContext(Dispatchers.IO) {
        when (preference) {
            LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO -> {
                val gm = Generation.getClient()
                try {
                    val status = gm.checkStatus()
                    if (status != FeatureStatus.AVAILABLE) error("Gemini Nano not ready")
                    val req = generateContentRequest(TextPart(prompt)) {
                        temperature = 0.1f
                        maxOutputTokens = 400
                    }
                    val resp = gm.generateContent(req)
                    val text = resp.candidates.firstOrNull()?.text.orEmpty().trim()
                    if (text.isBlank()) error("Empty Gemini Nano response")
                    text
                } finally {
                    gm.close()
                }
            }
            LocalLlmRuntimePreference.LITERT_LM_ON_DEMAND -> {
                val spec = CURATED_LLM_CATALOG.firstOrNull { it.id == modelId } ?: CURATED_LLM_CATALOG.first()
                val file = modelFile(context, spec)
                if (!file.exists()) error("Local LLM ${spec.name} not downloaded")
                completeWithLiteRtLm(
                    context = context,
                    modelFile = file,
                    systemPrompt = "You are a helpful text copy-editor.",
                    userPrompt = prompt,
                ).trim()
            }
        }
    }

    suspend fun completeClassificationJson(
        context: Context,
        preference: LocalLlmRuntimePreference,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        when (preference) {
            LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO -> {
                val gm = Generation.getClient()
                try {
                    val status = gm.checkStatus()
                    if (status != FeatureStatus.AVAILABLE) {
                        error("Gemini Nano not ready (status=$status)")
                    }
                    val req = generateContentRequest(TextPart("$systemPrompt\n\n$userPrompt")) {
                        temperature = 0.1f
                        maxOutputTokens = 400
                    }
                    val resp = gm.generateContent(req)
                    val text = resp.candidates.firstOrNull()?.text.orEmpty()
                    if (text.isBlank()) error("Empty Gemini Nano classification response")
                    extractJsonObject(text) to "gemini-nano-aicore"
                } finally {
                    gm.close()
                }
            }
            LocalLlmRuntimePreference.LITERT_LM_ON_DEMAND -> {
                val spec = CURATED_LLM_CATALOG.firstOrNull { it.id == modelId } ?: CURATED_LLM_CATALOG.first()
                val file = modelFile(context, spec)
                if (!file.exists()) error("Local LLM ${spec.name} not downloaded")
                val raw = completeWithLiteRtLm(context, file, systemPrompt, userPrompt)
                extractJsonObject(raw) to spec.id
            }
        }
    }

    private fun completeWithLiteRtLm(
        context: Context,
        modelFile: File,
        systemPrompt: String,
        userPrompt: String,
    ): String {
        val engineConfig = EngineConfig(
            modelPath = modelFile.absolutePath,
            backend = Backend.CPU(),
            maxNumTokens = 2048,
            cacheDir = context.cacheDir.absolutePath,
        )
        Engine(engineConfig).use { engine ->
            engine.initialize()
            val conversationConfig = ConversationConfig(
                systemInstruction = Contents.of(Content.Text(systemPrompt)),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.1, seed = 42),
            )
            engine.createConversation(conversationConfig).use { conv ->
                val message = conv.sendMessage(userPrompt)
                val text = message.contents.contents
                    .filterIsInstance<Content.Text>()
                    .joinToString("") { it.text }
                    .ifBlank { message.toString() }
                if (text.isBlank()) error("Empty LiteRT-LM response")
                return text
            }
        }
    }

    private fun extractJsonObject(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val s = cleaned.indexOf('{')
        val e = cleaned.lastIndexOf('}')
        return if (s >= 0 && e > s) cleaned.substring(s, e + 1) else cleaned
    }
}
