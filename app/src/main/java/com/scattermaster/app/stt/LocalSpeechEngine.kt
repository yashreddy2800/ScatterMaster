package com.scattermaster.app.stt

import android.content.Context
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineDolphinModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

interface LiveTranscriptCallbacks {
    fun onPartial(text: String)
    fun onFinalSegment(text: String)
    fun onError(error: Throwable)
    fun onClosed()
}

interface ActiveLiveSttSession {
    fun sendPcm16(pcm16: ByteArray, len: Int)
    fun finish()
    fun cancel()
}

/**
 * Single-stream on-device speech-to-text engine backed by Sherpa-ONNX 1.13.3 + ONNX Runtime.
 */
object LocalSpeechEngine {
    private const val SAMPLE_RATE = 16_000
    private const val VAD_WINDOW = 512
    private const val TAIL_PAD_SAMPLES = (0.4 * SAMPLE_RATE).toInt()
    private const val MAX_SEGMENT_SAMPLES = 45L * SAMPLE_RATE

    private var offlineCacheKey: String? = null
    private var offlineCache: OfflineRecognizer? = null
    private var onlineCacheKey: String? = null
    private var onlineCache: OnlineRecognizer? = null

    @Synchronized
    fun unloadCached() {
        runCatching { offlineCache?.release() }
        offlineCache = null
        offlineCacheKey = null
        runCatching { onlineCache?.release() }
        onlineCache = null
        onlineCacheKey = null
    }

    suspend fun transcribeWav(
        spec: LocalModelSpec,
        modelDir: File,
        wavFile: File,
        language: String = "en",
        numThreads: Int = 2,
    ): String = withContext(Dispatchers.Default) {
        val samples = decodeWav16kMono(wavFile)
        if (samples.isEmpty()) return@withContext ""
        if (spec.trueStreaming) {
            transcribeOnlineBatch(spec, modelDir, samples, numThreads)
        } else {
            transcribeOffline(spec, modelDir, samples, language, numThreads)
        }
    }

    fun startLiveSession(
        spec: LocalModelSpec,
        modelDir: File,
        callbacks: LiveTranscriptCallbacks,
        numThreads: Int = 2,
    ): ActiveLiveSttSession = LiveStreamingSession(spec, modelDir, callbacks, numThreads)

    class LiveStreamingSession(
        private val spec: LocalModelSpec,
        private val modelDir: File,
        private val callbacks: LiveTranscriptCallbacks,
        private val numThreads: Int = 2,
    ) : ActiveLiveSttSession {
        private val worker = Executors.newSingleThreadExecutor { r ->
            Thread(r, "ScatterLocalLiveStt").apply { isDaemon = true }
        }
        private var recognizer: OnlineRecognizer? = null
        private var stream: OnlineStream? = null
        private var lastPartial = ""
        private var segmentSamples = 0L
        private val pending = AtomicInteger(0)
        @Volatile private var ended = false
        @Volatile private var cancelled = false
        @Volatile private var failed = false

        init {
            worker.execute {
                runCatching {
                    val rec = acquireOnlineRecognizer(spec, modelDir, numThreads)
                    recognizer = rec
                    stream = rec.createStream()
                }.onFailure { err ->
                    failed = true
                    callbacks.onError(err)
                }
            }
        }

        override fun sendPcm16(pcm16: ByteArray, len: Int) {
            if (ended || failed) return
            if (pending.get() >= 60) return
            val samples = pcm16ToFloats(pcm16, len)
            if (samples.isEmpty()) return
            pending.incrementAndGet()
            runCatching {
                worker.execute {
                    pending.decrementAndGet()
                    feed(samples)
                }
            }.onFailure { pending.decrementAndGet() }
        }

        private fun feed(samples: FloatArray) {
            val rec = recognizer ?: return
            val s = stream ?: return
            if (cancelled || failed) return
            runCatching {
                s.acceptWaveform(samples, SAMPLE_RATE)
                segmentSamples += samples.size
                while (rec.isReady(s)) rec.decode(s)
                val text = rec.getResult(s).text
                if (rec.isEndpoint(s) || segmentSamples >= MAX_SEGMENT_SAMPLES) {
                    val settled = rec.getResult(s).text.trim()
                    rec.reset(s)
                    segmentSamples = 0L
                    lastPartial = ""
                    if (settled.isNotBlank()) callbacks.onFinalSegment(settled)
                } else if (text != lastPartial) {
                    lastPartial = text
                    if (text.isNotBlank()) callbacks.onPartial(text.trim())
                }
            }.onFailure { err ->
                failed = true
                callbacks.onError(err)
            }
        }

        override fun finish() {
            if (ended) return
            ended = true
            worker.execute {
                val rec = recognizer
                val s = stream
                if (rec != null && s != null && !failed) {
                    runCatching {
                        s.acceptWaveform(FloatArray(TAIL_PAD_SAMPLES), SAMPLE_RATE)
                        s.inputFinished()
                        while (rec.isReady(s)) rec.decode(s)
                        val settled = rec.getResult(s).text.trim()
                        if (settled.isNotBlank()) callbacks.onFinalSegment(settled)
                    }.onFailure { callbacks.onError(it) }
                }
                runCatching { stream?.release() }
                stream = null
                callbacks.onClosed()
            }
            worker.shutdown()
        }

        override fun cancel() {
            if (ended) return
            ended = true
            cancelled = true
            worker.execute {
                runCatching { stream?.release() }
                stream = null
                callbacks.onClosed()
            }
            worker.shutdown()
        }
    }

    @Synchronized
    private fun acquireOnlineRecognizer(
        spec: LocalModelSpec,
        modelDir: File,
        numThreads: Int,
    ): OnlineRecognizer {
        val key = "${modelDir.absolutePath}|${spec.kind}"
        val existing = onlineCache
        if (existing != null && onlineCacheKey == key) return existing

        runCatching { existing?.release() }
        val encoder = File(modelDir, LocalModelCatalog.ENCODER).absolutePath
        val decoder = File(modelDir, LocalModelCatalog.DECODER).absolutePath
        val joiner = File(modelDir, LocalModelCatalog.JOINER).absolutePath
        val tokens = File(modelDir, LocalModelCatalog.TOKENS).absolutePath

        val modelConfig = when (spec.kind) {
            LocalModelKind.STREAMING_PARAFORMER -> OnlineModelConfig(
                paraformer = OnlineParaformerModelConfig(encoder = encoder, decoder = decoder),
                tokens = tokens,
                numThreads = numThreads,
                modelType = "paraformer",
            )
            else -> OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = encoder,
                    decoder = decoder,
                    joiner = joiner,
                ),
                tokens = tokens,
                numThreads = numThreads,
                modelType = "",
            )
        }

        val config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = modelConfig,
            endpointConfig = EndpointConfig(
                rule1 = EndpointRule(false, 2.4f, 0.0f),
                rule2 = EndpointRule(true, 1.2f, 0.0f),
                rule3 = EndpointRule(false, 0.0f, 300f),
            ),
            enableEndpoint = true,
            decodingMethod = "greedy_search",
        )
        return OnlineRecognizer(config = config).also {
            onlineCache = it
            onlineCacheKey = key
        }
    }

    @Synchronized
    private fun acquireOfflineRecognizer(
        spec: LocalModelSpec,
        modelDir: File,
        language: String,
        numThreads: Int,
    ): OfflineRecognizer {
        val normalizedLang = language.substringBefore('-').lowercase().ifBlank { "en" }
        val key = "${modelDir.absolutePath}|${spec.kind}|$normalizedLang"
        val existing = offlineCache
        if (existing != null && offlineCacheKey == key) return existing

        runCatching { existing?.release() }
        val encoder = File(modelDir, LocalModelCatalog.ENCODER).absolutePath
        val decoder = File(modelDir, LocalModelCatalog.DECODER).absolutePath
        val joiner = File(modelDir, LocalModelCatalog.JOINER).absolutePath
        val tokens = File(modelDir, LocalModelCatalog.TOKENS).absolutePath
        val model = File(modelDir, LocalModelCatalog.MODEL).absolutePath

        val modelConfig = when (spec.kind) {
            LocalModelKind.NEMO_TRANSDUCER -> OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(encoder = encoder, decoder = decoder, joiner = joiner),
                tokens = tokens,
                numThreads = numThreads,
                modelType = "nemo_transducer",
            )
            LocalModelKind.CANARY -> {
                val lang = normalizedLang.takeIf { it in setOf("en", "de", "fr", "es") } ?: "en"
                OfflineModelConfig(
                    canary = OfflineCanaryModelConfig(
                        encoder = encoder,
                        decoder = decoder,
                        srcLang = lang,
                        tgtLang = lang,
                        usePnc = true,
                    ),
                    tokens = tokens,
                    numThreads = numThreads,
                    modelType = "canary",
                )
            }
            LocalModelKind.SENSE_VOICE -> {
                val svLang = when (normalizedLang) {
                    "zh", "en", "ja", "ko", "yue" -> normalizedLang
                    else -> "auto"
                }
                OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = model,
                        language = svLang,
                        useInverseTextNormalization = true,
                    ),
                    tokens = tokens,
                    numThreads = numThreads,
                )
            }
            LocalModelKind.DOLPHIN -> OfflineModelConfig(
                dolphin = OfflineDolphinModelConfig(model = model),
                tokens = tokens,
                numThreads = numThreads,
            )
            LocalModelKind.MOONSHINE -> OfflineModelConfig(
                moonshine = OfflineMoonshineModelConfig(
                    preprocessor = File(modelDir, LocalModelCatalog.PREPROCESSOR).takeIf { it.exists() }?.absolutePath.orEmpty(),
                    encoder = encoder,
                    uncachedDecoder = File(modelDir, LocalModelCatalog.UNCACHED_DECODER).takeIf { it.exists() }?.absolutePath.orEmpty(),
                    cachedDecoder = File(modelDir, LocalModelCatalog.CACHED_DECODER).takeIf { it.exists() }?.absolutePath.orEmpty(),
                    mergedDecoder = File(modelDir, LocalModelCatalog.MERGED_DECODER).takeIf { it.exists() }?.absolutePath.orEmpty(),
                ),
                tokens = tokens,
                numThreads = numThreads,
            )
            LocalModelKind.NEMO_CTC -> OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = model),
                tokens = tokens,
                numThreads = numThreads,
            )
            LocalModelKind.PARAFORMER -> OfflineModelConfig(
                paraformer = OfflineParaformerModelConfig(model = model),
                tokens = tokens,
                numThreads = numThreads,
            )
            else -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = encoder,
                    decoder = decoder,
                    language = normalizedLang,
                    task = "transcribe",
                ),
                tokens = tokens,
                numThreads = numThreads,
                modelType = "whisper",
            )
        }

        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = modelConfig,
        )
        return OfflineRecognizer(config = config).also {
            offlineCache = it
            offlineCacheKey = key
        }
    }

    private fun transcribeOnlineBatch(
        spec: LocalModelSpec,
        modelDir: File,
        samples: FloatArray,
        numThreads: Int,
    ): String {
        val recognizer = acquireOnlineRecognizer(spec, modelDir, numThreads)
        val stream = recognizer.createStream()
        val parts = StringBuilder()
        val chunkSize = SAMPLE_RATE / 10
        return try {
            var offset = 0
            while (offset < samples.size) {
                val end = minOf(offset + chunkSize, samples.size)
                stream.acceptWaveform(samples.copyOfRange(offset, end), SAMPLE_RATE)
                offset = end
                while (recognizer.isReady(stream)) recognizer.decode(stream)
                if (recognizer.isEndpoint(stream)) {
                    appendClean(parts, recognizer.getResult(stream).text)
                    recognizer.reset(stream)
                }
            }
            stream.acceptWaveform(FloatArray(TAIL_PAD_SAMPLES), SAMPLE_RATE)
            stream.inputFinished()
            while (recognizer.isReady(stream)) recognizer.decode(stream)
            appendClean(parts, recognizer.getResult(stream).text)
            parts.toString().trim()
        } finally {
            runCatching { stream.release() }
        }
    }

    private fun transcribeOffline(
        spec: LocalModelSpec,
        modelDir: File,
        samples: FloatArray,
        language: String,
        numThreads: Int,
    ): String {
        val recognizer = acquireOfflineRecognizer(spec, modelDir, language, numThreads)
        val singlePassSamples = spec.maxSegmentSeconds * SAMPLE_RATE
        val vadFile = File(modelDir, LocalModelCatalog.VAD)
        if (!vadFile.exists() || samples.size <= singlePassSamples) {
            return decodeOfflineOnce(recognizer, samples).trim()
        }

        val vad = Vad(
            config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadFile.absolutePath,
                    threshold = 0.5f,
                    minSilenceDuration = 0.25f,
                    minSpeechDuration = 0.25f,
                    windowSize = VAD_WINDOW,
                    maxSpeechDuration = spec.maxSegmentSeconds.toFloat(),
                ),
                sampleRate = SAMPLE_RATE,
                numThreads = 1,
            ),
        )
        val parts = StringBuilder()
        try {
            var idx = 0
            while (idx < samples.size) {
                val end = minOf(idx + VAD_WINDOW, samples.size)
                vad.acceptWaveform(samples.copyOfRange(idx, end))
                idx = end
                while (!vad.empty()) {
                    appendClean(parts, decodeOfflineOnce(recognizer, vad.front().samples))
                    vad.pop()
                }
            }
            vad.flush()
            while (!vad.empty()) {
                appendClean(parts, decodeOfflineOnce(recognizer, vad.front().samples))
                vad.pop()
            }
        } finally {
            vad.release()
        }
        return parts.toString().trim().ifBlank { decodeOfflineOnce(recognizer, samples).trim() }
    }

    private fun decodeOfflineOnce(recognizer: OfflineRecognizer, samples: FloatArray): String {
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream).text
        } finally {
            runCatching { stream.release() }
        }
    }

    private fun appendClean(sb: StringBuilder, text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        if (sb.isNotEmpty() && !sb.endsWith(" ")) sb.append(' ')
        sb.append(cleaned)
    }

    private fun pcm16ToFloats(pcm16: ByteArray, len: Int): FloatArray {
        val count = len.coerceAtMost(pcm16.size) / 2
        val out = FloatArray(count)
        for (i in 0 until count) {
            val lo = pcm16[i * 2].toInt() and 0xFF
            val hi = pcm16[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo) / 32768f
        }
        return out
    }

    fun decodeWav16kMono(wavFile: File): FloatArray {
        val bytes = decodeWav16kPcm16Bytes(wavFile)
        if (bytes.isEmpty()) return FloatArray(0)
        return pcm16ToFloats(bytes, bytes.size)
    }

    fun decodeWav16kPcm16Bytes(wavFile: File): ByteArray {
        if (!wavFile.exists() || wavFile.length() <= 44L) return ByteArray(0)
        return RandomAccessFile(wavFile, "r").use { raf ->
            val headerLen = 44
            val dataLen = (raf.length() - headerLen).toInt().coerceAtLeast(0)
            raf.seek(headerLen.toLong())
            ByteArray(dataLen).also { raf.readFully(it) }
        }
    }
}
