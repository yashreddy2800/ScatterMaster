package com.scattermaster.app.capture

import android.annotation.SuppressLint
import android.media.AudioRecord
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.scattermaster.app.stt.SherpaKwsCatalog
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Low-overhead offline Sherpa-ONNX KeywordSpotter listener for `"Hey Notepad"` / `"Hey Notebook"`.
 * Operates continuously on screen-off/locked states during Timed Sessions, Earbuds Auto-Arm,
 * or 24/7 mode, routing audio to the preferred microphone and releasing AudioRecord before dictation.
 */
class SherpaKwsWakeEngine(
    private val modelDir: File,
    private val phrases: List<String> = SherpaKwsCatalog.DEFAULT_PHRASES,
    private val audioRouting: AudioRoutingHelper,
    private val preferEarbudsMic: Boolean = true,
    private val useBluetoothScoForWake: Boolean = false,
    private val onBeforeNativeInit: () -> Unit = {},
    private val onDecodeHealthy: () -> Unit = {},
    private val onCleanShutdown: () -> Unit = {},
    private val onPcmLevel: (Float) -> Unit = {},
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
            var decodedChunks = 0
            var reportedHealthy = false
            try {
                val keywordsFile = buildKeywordsFile(modelDir, phrases)
                require(keywordsFile.exists() && keywordsFile.readText().isNotBlank()) {
                    "No valid KWS keyword tokens encoded from tokens.txt"
                }
                val encoderFile = File(modelDir, SherpaKwsCatalog.ENCODER)
                Log.i("SherpaKwsEngine", "Initializing KWS with ${encoderFile.name} (${encoderFile.length()} bytes)")
                onBeforeNativeInit()

                val config = KeywordSpotterConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = OnlineModelConfig(
                        transducer = OnlineTransducerModelConfig(
                            encoder = encoderFile.absolutePath,
                            decoder = File(modelDir, SherpaKwsCatalog.DECODER).absolutePath,
                            joiner = File(modelDir, SherpaKwsCatalog.JOINER).absolutePath,
                        ),
                        tokens = File(modelDir, SherpaKwsCatalog.TOKENS).absolutePath,
                        numThreads = 1,
                        modelType = "",
                    ),
                    maxActivePaths = 8,
                    keywordsFile = keywordsFile.absolutePath,
                    keywordsScore = 2.8f,
                    keywordsThreshold = 0.015f,
                    numTrailingBlanks = 1,
                )
                kws = KeywordSpotter(assetManager = null, config = config)
                val stream = kws.createStream()

                val (rec, route) = audioRouting.openRoutedWakeRecorder(
                    preferEarbudsMic = preferEarbudsMic,
                    useBluetoothScoForWake = useBluetoothScoForWake,
                    sampleRate = SAMPLE_RATE,
                    chunkSamples = CHUNK_SAMPLES,
                )
                audioRecord = rec

                rec.startRecording()
                val shortBuf = ShortArray(CHUNK_SAMPLES)
                val floatBuf = FloatArray(CHUNK_SAMPLES)
                var peakPcmObserved = 0
                var loggedMicSignal = false

                while (running.get()) {
                    val read = rec.read(shortBuf, 0, shortBuf.size)
                    if (read <= 0) continue
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = shortBuf[i].toInt()
                        sumSq += s * s
                        val absSample = if (s < 0) -s else s
                        if (absSample > peakPcmObserved) peakPcmObserved = absSample
                        floatBuf[i] = shortBuf[i] / 32768f
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    onPcmLevel((rms / 3500f).coerceIn(0f, 1f))
                    val slice = if (read == floatBuf.size) floatBuf else floatBuf.copyOf(read)
                    stream.acceptWaveform(slice, SAMPLE_RATE)
                    while (kws.isReady(stream)) {
                        kws.decode(stream)
                        decodedChunks++
                        if (!reportedHealthy && decodedChunks >= HEALTHY_DECODE_THRESHOLD) {
                            reportedHealthy = true
                            Log.i("SherpaKwsEngine", "KWS decode healthy ($decodedChunks chunks) on ${route.deviceName}")
                            onDecodeHealthy()
                        }
                    }
                    if (!loggedMicSignal && decodedChunks >= 10) {
                        loggedMicSignal = true
                        Log.i("SherpaKwsEngine", "Mic stream active: peakPcm=$peakPcmObserved on ${route.deviceName}")
                    }
                    val keyword = kws.getResult(stream).keyword.trim()
                    if (keyword.isNotEmpty()) {
                        Log.i("SherpaKwsEngine", "Wake keyword matched: $keyword")
                        kws.reset(stream)
                        running.set(false)
                        onCleanShutdown()
                        runCatching { rec.stop() }
                        runCatching { rec.release() }
                        audioRecord = null
                        onWakeDetected(keyword)
                        break
                    }
                }
                runCatching { stream.release() }
            } catch (t: Throwable) {
                Log.e("SherpaKwsEngine", "KWS engine error", t)
                if (running.get()) {
                    running.set(false)
                    onEngineError(t.message ?: "KWS listener error")
                }
            } finally {
                running.set(false)
                onCleanShutdown()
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
        private const val HEALTHY_DECODE_THRESHOLD = 3

        /**
         * Encodes configured wake phrases using `en.phone` ARPAbet pronunciation lexicon when
         * present (e.g., `zh-en-3M-2025-12-20`), or falls back to SentencePiece BPE token space
         * from `tokens.txt` so Sherpa KeywordSpotter recognizes `"hey notepad"` and `"hey notebook"`.
         */
        fun buildKeywordsFile(modelDir: File, phrases: List<String>): File {
            val tokensFile = File(modelDir, SherpaKwsCatalog.TOKENS)
            val tokenSet = tokensFile.readLines()
                .mapNotNull { line -> line.substringBefore(' ').trim().takeIf { it.isNotEmpty() } }
                .toHashSet()
            val maxLen = tokenSet.maxOfOrNull { it.length } ?: 12

            val normalized = phrases
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .plus(listOf("hey notepad", "hey notebook", "hi notepad", "hi notebook"))
                .distinct()

            val phoneFile = File(modelDir, SherpaKwsCatalog.EN_PHONE)
            val lines = if (phoneFile.exists()) {
                val lexicon = loadPhoneLexicon(phoneFile)
                normalized.flatMap { phrase ->
                    encodePhonePhraseVariants(phrase, lexicon, tokenSet)
                }.distinct()
            } else {
                normalized.mapNotNull { phrase ->
                    val encoded = encodeBpePhrase(phrase, tokenSet, maxLen)
                    if (encoded != null && encoded.split(' ').all { it in tokenSet }) encoded else null
                }
            }

            val outFile = File(modelDir, "scatter_keywords.txt")
            if (lines.isNotEmpty()) {
                outFile.writeText(lines.joinToString("\n"))
                return outFile
            }
            val defaultKeywords = File(modelDir, SherpaKwsCatalog.KEYWORDS)
            return if (defaultKeywords.exists()) defaultKeywords else outFile.apply { writeText("") }
        }

        private fun loadPhoneLexicon(phoneFile: File): Map<String, List<String>> {
            val map = HashMap<String, List<String>>(4096)
            phoneFile.forEachLine { raw ->
                val line = raw.trim()
                if (line.isEmpty()) return@forEachLine
                val parts = line.split(Regex("\\s+"))
                if (parts.size >= 2) {
                    val word = parts[0].uppercase()
                    // Keep primary pronunciation only if multiple entries aren't present
                    if (!word.contains("(")) {
                        map.putIfAbsent(word, parts.drop(1))
                    }
                }
            }
            return map
        }

        private fun encodePhonePhraseVariants(
            phrase: String,
            lexicon: Map<String, List<String>>,
            tokenSet: Set<String>,
        ): List<String> {
            val base = encodePhonePhrase(phrase, lexicon, tokenSet) ?: return emptyList()
            val out = mutableListOf(base)
            val tag = phrase.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_')
            // Add secondary stress / T-elision / UW-vowel pronunciation variants for reliable live recall
            when (phrase) {
                "hey notebook" -> {
                    listOf(
                        "HH EY1 N OW1 T B UH2 K @$tag",
                        "HH EY1 N OW1 T B UH1 K @$tag",
                        "HH EY1 N OW1 B UH1 K @$tag",
                        "HH EY1 N OW1 T B UW1 K @$tag",
                        "HH EY1 N OW1 T B UW2 K @$tag",
                        "HH EY1 N OW1 B UW1 K @$tag",
                        "EY1 N OW1 T B UH2 K @$tag",
                        "EY1 N OW1 T B UH1 K @$tag",
                    ).forEach { cand ->
                        val phonesPart = cand.substringBefore(" @").split(' ')
                        if (phonesPart.all { it in tokenSet }) out += cand
                    }
                }
                "hey notepad", "hi notepad" -> {
                    listOf(
                        "HH EY1 N OW1 T P AE2 D @$tag",
                        "HH EY1 N OW1 T P AE1 D @$tag",
                        "HH EY1 N OW1 P AE1 D @$tag",
                        "HH EY1 N OW1 T P EH1 D @$tag",
                        "HH AY1 N OW1 T P AE2 D @$tag",
                        "HH AY1 N OW1 T P AE1 D @$tag",
                        "HH AY1 N OW1 P AE1 D @$tag",
                        "EY1 N OW1 T P AE2 D @$tag",
                        "EY1 N OW1 T P AE1 D @$tag",
                    ).forEach { cand ->
                        val phonesPart = cand.substringBefore(" @").split(' ')
                        if (phonesPart.all { it in tokenSet }) out += cand
                    }
                }
                "hi notebook" -> {
                    listOf(
                        "HH AY1 N OW1 T B UH2 K @$tag",
                        "HH AY1 N OW1 T B UH1 K @$tag",
                        "HH AY1 N OW1 B UH1 K @$tag",
                    ).forEach { cand ->
                        val phonesPart = cand.substringBefore(" @").split(' ')
                        if (phonesPart.all { it in tokenSet }) out += cand
                    }
                }
            }
            return out.distinct()
        }

        private fun encodePhonePhrase(
            phrase: String,
            lexicon: Map<String, List<String>>,
            tokenSet: Set<String>,
        ): String? {
            val words = phrase.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (words.isEmpty()) return null
            val phones = mutableListOf<String>()
            for (w in words) {
                val upper = w.uppercase()
                val direct = lexicon[upper]
                if (direct != null) {
                    phones += direct
                } else {
                    // Try two-part compound split (e.g., NOTEPAD -> NOTE + PAD)
                    var splitFound: List<String>? = null
                    for (cut in 2..(upper.length - 2)) {
                        val left = lexicon[upper.substring(0, cut)]
                        val right = lexicon[upper.substring(cut)]
                        if (left != null && right != null) {
                            splitFound = left + right
                            break
                        }
                    }
                    if (splitFound == null) return null
                    phones += splitFound
                }
            }
            if (phones.isEmpty() || !phones.all { it in tokenSet }) return null
            val tag = phrase.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_')
            return if (tag.isNotEmpty()) {
                "${phones.joinToString(" ")} @$tag"
            } else {
                phones.joinToString(" ")
            }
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
