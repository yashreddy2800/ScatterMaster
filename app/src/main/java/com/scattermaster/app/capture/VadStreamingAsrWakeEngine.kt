package com.scattermaster.app.capture

import android.annotation.SuppressLint
import android.media.AudioRecord
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import com.scattermaster.app.stt.ActiveLiveSttSession
import com.scattermaster.app.stt.LiveTranscriptCallbacks
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.LocalSpeechEngine
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Verified Voice Wake Engine: Adaptive VAD Energy Gate + Hardware NoiseSuppressor + Pre-Roll Ring Buffer +
 * Sherpa-ONNX Streaming ASR (`LocalSpeechEngine.startLiveSession`).
 *
 * Neural inference sleeps at 0% CPU while ambient noise stays below the adaptive threshold.
 */
class VadStreamingAsrWakeEngine(
    private val modelSpec: LocalModelSpec,
    private val modelDir: File,
    private val wakePhrase: String,
    private val sensitivity: Float = 0.55f,
    private val audioRouting: AudioRoutingHelper,
    private val preferEarbudsMic: Boolean,
    private val useBluetoothScoForWake: Boolean,
    private val onPcmLevel: (Float) -> Unit = {},
    private val onDutyCycleUpdate: (dutyCycleRatio: Float, routeName: String) -> Unit = { _, _ -> },
    private val onPartialHeard: (String) -> Unit = {},
    private val onWakeDetected: (trailingThought: String) -> Unit,
    private val onEngineError: (String) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    @Volatile private var activeLiveSession: ActiveLiveSttSession? = null

    fun isRunning(): Boolean = running.get()

    @SuppressLint("MissingPermission")
    fun start() {
        if (running.getAndSet(true)) return

        thread = Thread({
            var audioRecord: AudioRecord? = null
            var noiseSuppressor: NoiseSuppressor? = null
            val preRoll = ArrayDeque<ByteArray>(PRE_ROLL_CHUNKS)
            var speechActive = false
            var lastVoiceMs = 0L
            var burstStartMs = 0L
            var session: ActiveLiveSttSession? = null

            var windowStartMs = System.currentTimeMillis()
            var activeDecodeMs = 0L

            try {
                val (rec, route) = audioRouting.openRoutedWakeRecorder(
                    preferEarbudsMic = preferEarbudsMic,
                    useBluetoothScoForWake = useBluetoothScoForWake,
                    sampleRate = SAMPLE_RATE,
                )
                audioRecord = rec
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = runCatching {
                        NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
                    }.getOrNull()
                }
                Log.i("VadAsrWake", "Started VAD+StreamingASR on ${route.deviceName} (NS=${noiseSuppressor != null})")
                rec.startRecording()

                val shortBuf = ShortArray(CHUNK_SAMPLES)
                val byteBuf = ByteArray(CHUNK_SAMPLES * 2)
                var noiseFloor = 110f
                // Higher sensitivity -> lower threshold multiplier (1.9x .. 3.4x noise floor)
                val multiplier = (3.4f - sensitivity.coerceIn(0.1f, 0.95f) * 1.55f).coerceIn(1.85f, 3.4f)

                while (running.get()) {
                    val read = rec.read(shortBuf, 0, shortBuf.size)
                    if (read <= 0) continue

                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = shortBuf[i].toInt()
                        sumSq += s * s
                        byteBuf[i * 2] = (s and 0xFF).toByte()
                        byteBuf[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    onPcmLevel((rms / 3200f).coerceIn(0f, 1f))
                    val chunkCopy = byteBuf.copyOf(read * 2)
                    val now = System.currentTimeMillis()
                    val dynamicStartThreshold = (noiseFloor * multiplier).coerceIn(MIN_SPEECH_START, MAX_SPEECH_START)
                    val dynamicContinueThreshold = (noiseFloor * (multiplier * 0.72f)).coerceIn(MIN_SPEECH_CONTINUE, MAX_SPEECH_START * 0.75f)

                    if (!speechActive) {
                        if (rms < dynamicStartThreshold) {
                            noiseFloor = (noiseFloor * 0.92f) + (rms * 0.08f)
                        }
                        if (preRoll.size >= PRE_ROLL_CHUNKS) preRoll.removeFirst()
                        preRoll.addLast(chunkCopy)

                        if (rms >= dynamicStartThreshold) {
                            speechActive = true
                            burstStartMs = now
                            lastVoiceMs = now
                            val triggered = AtomicBoolean(false)
                            val live = LocalSpeechEngine.startLiveSession(
                                spec = modelSpec,
                                modelDir = modelDir,
                                callbacks = object : LiveTranscriptCallbacks {
                                    override fun onPartial(text: String) {
                                        checkMatch(text, triggered)
                                    }

                                    override fun onFinalSegment(text: String) {
                                        checkMatch(text, triggered)
                                    }

                                    override fun onError(error: Throwable) {
                                        Log.w("VadAsrWake", "Streaming ASR segment error: ${error.message}")
                                    }

                                    override fun onClosed() {}
                                },
                                numThreads = 2,
                            )
                            session = live
                            activeLiveSession = live
                            preRoll.forEach { live.sendPcm16(it, it.size) }
                            preRoll.clear()
                        }
                    } else {
                        if (rms >= dynamicContinueThreshold) lastVoiceMs = now
                        session?.sendPcm16(chunkCopy, chunkCopy.size)

                        val silenceElapsed = now - lastVoiceMs
                        val burstElapsed = now - burstStartMs
                        if (silenceElapsed >= SILENCE_CLOSE_MS || burstElapsed >= MAX_BURST_MS) {
                            activeDecodeMs += burstElapsed
                            session?.cancel()
                            session = null
                            activeLiveSession = null
                            speechActive = false
                        }
                    }

                    val windowElapsed = now - windowStartMs
                    if (windowElapsed >= STRAIN_REPORT_INTERVAL_MS) {
                        val extraActive = if (speechActive) (now - burstStartMs) else 0L
                        val ratio = ((activeDecodeMs + extraActive).toFloat() / windowElapsed.toFloat()).coerceIn(0f, 1f)
                        onDutyCycleUpdate(ratio, route.deviceName)
                        if (windowElapsed >= 20_000L) {
                            windowStartMs = now
                            activeDecodeMs = 0L
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.e("VadAsrWake", "VAD Streaming ASR wake error", t)
                if (running.get()) {
                    running.set(false)
                    onEngineError(t.message ?: "VAD Streaming ASR wake error")
                }
            } finally {
                running.set(false)
                session?.cancel()
                activeLiveSession = null
                runCatching { noiseSuppressor?.release() }
                runCatching { audioRecord?.stop() }
                runCatching { audioRecord?.release() }
            }
        }, "ScatterVadAsrWake").apply {
            isDaemon = true
            start()
        }
    }

    private fun checkMatch(text: String, triggered: AtomicBoolean) {
        val clean = text.trim()
        if (clean.isEmpty() || !running.get()) return
        onPartialHeard(clean)
        val match = WakePhraseMatcher.match(clean, wakePhrase)
        if (match.matched && triggered.compareAndSet(false, true)) {
            Log.i("VadAsrWake", "Wake matched via Streaming ASR: '$clean'")
            running.set(false)
            activeLiveSession?.cancel()
            onWakeDetected(match.trailingThought)
        }
    }

    fun stop() {
        running.set(false)
        activeLiveSession?.cancel()
        activeLiveSession = null
        runCatching { thread?.join(350L) }
        thread = null
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_SAMPLES = 1600 // 100 ms
        private const val PRE_ROLL_CHUNKS = 8  // 800 ms pre-roll so wake starter word is never clipped
        private const val MIN_SPEECH_START = 180f
        private const val MAX_SPEECH_START = 850f
        private const val MIN_SPEECH_CONTINUE = 140f
        private const val SILENCE_CLOSE_MS = 1400L
        private const val MAX_BURST_MS = 6000L
        private const val STRAIN_REPORT_INTERVAL_MS = 3_000L
    }
}
