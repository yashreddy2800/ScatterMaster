package com.scattermaster.app.capture

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.scattermaster.app.stt.SherpaKwsCatalog
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Low-overhead offline Sherpa-ONNX KeywordSpotter listener for `"Hey Notepad"` / `"Hey Notebook"`.
 * Operates continuously on screen-off/locked states during Timed Sessions, Earbuds Auto-Arm,
 * or 24/7 mode, then cleanly releases AudioRecord before dictation begins.
 */
class SherpaKwsWakeEngine(
    private val modelDir: File,
    private val phrases: List<String> = SherpaKwsCatalog.DEFAULT_PHRASES,
    private val onWakeDetected: (matchedKeyword: String) -> Unit,
    private val onEngineError: (String) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    fun isRunning(): Boolean = running.get()

    @SuppressLint("MissingPermission")
    fun start() {
        if (running.getAndSet(true)) return

        thread = Thread({
            var audioRecord: AudioRecord? = null
            var kws: KeywordSpotter? = null
            try {
                val keywordsFile = buildKeywordsFile(modelDir, phrases)
                val config = KeywordSpotterConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = OnlineModelConfig(
                        transducer = OnlineTransducerModelConfig(
                            encoder = File(modelDir, SherpaKwsCatalog.ENCODER).absolutePath,
                            decoder = File(modelDir, SherpaKwsCatalog.DECODER).absolutePath,
                            joiner = File(modelDir, SherpaKwsCatalog.JOINER).absolutePath,
                        ),
                        tokens = File(modelDir, SherpaKwsCatalog.TOKENS).absolutePath,
                        numThreads = 1,
                        modelType = "zipformer2",
                    ),
                    maxActivePaths = 4,
                    keywordsFile = keywordsFile.absolutePath,
                    keywordsScore = 1.6f,
                    keywordsThreshold = 0.25f,
                    numTrailingBlanks = 1,
                )
                kws = KeywordSpotter(assetManager = null, config = config)
                val stream = kws.createStream()

                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(3200)

                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                )
                audioRecord = rec
                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    error("AudioRecord failed to initialize for KWS")
                }

                rec.startRecording()
                val shortBuf = ShortArray(CHUNK_SAMPLES)
                val floatBuf = FloatArray(CHUNK_SAMPLES)

                while (running.get()) {
                    val read = rec.read(shortBuf, 0, shortBuf.size)
                    if (read <= 0) continue
                    for (i in 0 until read) {
                        floatBuf[i] = shortBuf[i] / 32768f
                    }
                    val slice = if (read == floatBuf.size) floatBuf else floatBuf.copyOf(read)
                    stream.acceptWaveform(slice, SAMPLE_RATE)
                    while (kws.isReady(stream)) {
                        kws.decode(stream)
                    }
                    val keyword = kws.getResult(stream).keyword.trim()
                    if (keyword.isNotEmpty()) {
                        kws.reset(stream)
                        running.set(false)
                        runCatching { rec.stop() }
                        runCatching { rec.release() }
                        audioRecord = null
                        onWakeDetected(keyword)
                        break
                    }
                }
                runCatching { stream.release() }
            } catch (t: Throwable) {
                if (running.get()) {
                    running.set(false)
                    onEngineError(t.message ?: "KWS listener error")
                }
            } finally {
                running.set(false)
                runCatching { audioRecord?.stop() }
                runCatching { audioRecord?.release() }
                runCatching { kws?.release() }
            }
        }, "ScatterKwsEngine").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        runCatching { thread?.join(350L) }
        thread = null
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_SAMPLES = 1600 // 100 ms

        /**
         * Encodes configured wake phrases into SentencePiece BPE token space from `tokens.txt`
         * so Sherpa KeywordSpotter recognizes `"hey notepad"` and `"hey notebook"`.
         */
        fun buildKeywordsFile(modelDir: File, phrases: List<String>): File {
            val tokensFile = File(modelDir, SherpaKwsCatalog.TOKENS)
            val tokenSet = tokensFile.readLines()
                .mapNotNull { line -> line.substringBefore(' ').trim().takeIf { it.isNotEmpty() } }
                .toHashSet()
            val maxLen = tokenSet.maxOfOrNull { it.length } ?: 12

            val normalized = phrases
                .map { it.trim().lowercase() }
                .plus(listOf("hey notepad", "hey notebook"))
                .distinct()

            val lines = normalized.mapNotNull { phrase ->
                val encoded = encodeBpePhrase(phrase, tokenSet, maxLen)
                if (encoded != null) "$encoded @$phrase" else null
            }

            val outFile = File(modelDir, "scatter_keywords.txt")
            if (lines.isNotEmpty()) {
                outFile.writeText(lines.joinToString("\n"))
                return outFile
            }
            val defaultKeywords = File(modelDir, SherpaKwsCatalog.KEYWORDS)
            return if (defaultKeywords.exists()) defaultKeywords else outFile.apply { writeText("") }
        }

        private fun encodeBpePhrase(phrase: String, vocab: Set<String>, maxTokenLen: Int): String? {
            if (vocab.isEmpty()) return null
            val words = phrase.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (words.isEmpty()) return null
            val resultTokens = mutableListOf<String>()

            for (rawWord in words) {
                val target = "\u2581" + rawWord.uppercase()
                var idx = 0
                while (idx < target.length) {
                    val endMax = minOf(target.length, idx + maxTokenLen)
                    var matched: String? = null
                    for (end in endMax downTo idx + 1) {
                        val sub = target.substring(idx, end)
                        if (sub in vocab) {
                            matched = sub
                            break
                        }
                    }
                    if (matched == null) {
                        // Try lowercase variant in case vocab is lowercase
                        val lowerTarget = target.lowercase()
                        for (end in endMax downTo idx + 1) {
                            val sub = lowerTarget.substring(idx, end)
                            if (sub in vocab) {
                                matched = sub
                                break
                            }
                        }
                    }
                    if (matched == null) return null
                    resultTokens += matched
                    idx += matched.length
                }
            }
            return resultTokens.joinToString(" ")
        }
    }
}
