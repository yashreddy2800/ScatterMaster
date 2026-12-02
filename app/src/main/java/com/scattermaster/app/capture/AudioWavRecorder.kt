package com.scattermaster.app.capture

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.SystemClock
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Records 16 kHz mono PCM16 WAV audio to persistent app storage (`filesDir/recordings/`),
 * adapted from DictateKeyboard's RecordingController pattern.
 *
 * Supports:
 * - Far-field / distant-mic friendly `VOICE_RECOGNITION` source on built-in mic
 * - `VOICE_COMMUNICATION` source when routed through Bluetooth earbuds
 * - Adaptive voice-activity / post-speech silence auto-stop for hands-free capture
 */
class AudioWavRecorder(private val context: Context) {

    @Volatile private var record: AudioRecord? = null
    private var captureThread: Thread? = null
    private var raf: RandomAccessFile? = null
    private val fileLock = Any()

    @Volatile private var recording = false
    @Volatile private var pcmBytes = 0L
    @Volatile private var peakAmplitude = 0
    @Volatile private var currentRmsDb = -60f

    var outputFile: File? = null
        private set

    val isRecording: Boolean
        get() = recording

    private var mediaPlayer: MediaPlayer? = null

    @SuppressLint("MissingPermission")
    fun start(
        audioSource: Int,
        autoStopOnSilence: Boolean = false,
        maxDurationMs: Long = 180_000L,
        onAutoStopped: ((File?) -> Unit)? = null,
        onAmplitude: ((Int, Float) -> Unit)? = null,
        onPcmChunk: ((ByteArray, Int) -> Unit)? = null,
    ): File {
        if (recording) stop()

        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        require(minBuf > 0) { "AudioRecord unavailable on this device" }
        val bufferSize = minBuf * 2

        val rec = acquireAudioRecord(audioSource, bufferSize)
            ?: error("Unable to initialize microphone AudioRecord")

        val recordingsDir = File(context.filesDir, "recordings").apply { mkdirs() }
        val file = File(recordingsDir, "thought_${System.currentTimeMillis()}.wav")
        val out = RandomAccessFile(file, "rw").apply {
            setLength(0)
            write(ByteArray(WAV_HEADER_SIZE))
        }

        record = rec
        raf = out
        outputFile = file
        pcmBytes = 0L
        peakAmplitude = 0
        recording = true
        rec.startRecording()

        captureThread = Thread {
            val buf = ByteArray(bufferSize)
            val startElapsed = SystemClock.elapsedRealtime()
            var ambientRms = 220f
            var speechDetected = false
            var lastVoiceAt = startElapsed

            while (recording) {
                val n = runCatching { rec.read(buf, 0, buf.size) }.getOrDefault(-1)
                if (n <= 0) {
                    runCatching { Thread.sleep(15L) }
                    continue
                }

                synchronized(fileLock) {
                    if (recording) {
                        runCatching {
                            out.write(buf, 0, n)
                            pcmBytes += n
                        }
                    }
                }
                if (recording && onPcmChunk != null) {
                    onPcmChunk.invoke(buf.copyOfRange(0, n), n)
                }

                val (framePeak, frameRms) = measureFrame(buf, n)
                peakAmplitude = framePeak
                val db = if (frameRms > 1f) (20f * log10(frameRms / 32767f)) else -60f
                currentRmsDb = db
                onAmplitude?.invoke(framePeak, db)

                val now = SystemClock.elapsedRealtime()
                // Track adaptive ambient baseline so distant speech or mild background noise adapts cleanly
                if (!speechDetected) {
                    ambientRms = ambientRms * 0.92f + frameRms * 0.08f
                }
                val speechThreshold = maxOf(520f, ambientRms * 2.2f)
                if (frameRms > speechThreshold) {
                    speechDetected = true
                    lastVoiceAt = now
                }

                if (autoStopOnSilence) {
                    val elapsed = now - startElapsed
                    val silentFor = now - lastVoiceAt
                    val shouldStop = (speechDetected && silentFor >= POST_SPEECH_SILENCE_MS) ||
                        (!speechDetected && elapsed >= NO_SPEECH_TIMEOUT_MS) ||
                        elapsed >= maxDurationMs
                    if (shouldStop) {
                        val saved = stopInternal(joinThread = false)
                        onAutoStopped?.invoke(saved)
                        break
                    }
                } else if (now - startElapsed >= maxDurationMs) {
                    val saved = stopInternal(joinThread = false)
                    onAutoStopped?.invoke(saved)
                    break
                }
            }
        }.apply {
            name = "ScatterAudioWavRecorder"
            start()
        }

        return file
    }

    fun stop(): File? = stopInternal(joinThread = true)

    fun cancel() {
        val file = stopInternal(joinThread = true)
        file?.delete()
    }

    fun maxAmplitude(): Int {
        val p = peakAmplitude
        peakAmplitude = 0
        return p
    }

    fun playFile(path: String, onCompletion: () -> Unit, onError: (String) -> Unit) {
        stopPlayback()
        val file = File(path)
        if (!file.exists() || file.length() <= WAV_HEADER_SIZE) {
            onError("Audio file missing or empty")
            return
        }
        runCatching {
            val player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopPlayback()
                    onCompletion()
                }
                setOnErrorListener { _, what, _ ->
                    stopPlayback()
                    onError("Playback error ($what)")
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = player
        }.onFailure { err ->
            onError(err.message ?: "Unable to play audio")
        }
    }

    fun stopPlayback() {
        runCatching {
            mediaPlayer?.stop()
        }
        runCatching {
            mediaPlayer?.release()
        }
        mediaPlayer = null
    }

    private fun stopInternal(joinThread: Boolean): File? {
        if (!recording && raf == null) return outputFile
        recording = false
        val rec = record
        record = null
        runCatching { rec?.stop() }
        if (joinThread) {
            runCatching { captureThread?.join(1000L) }
            captureThread = null
        }
        runCatching { rec?.release() }

        return synchronized(fileLock) {
            val out = raf ?: return@synchronized outputFile
            raf = null
            val bytes = pcmBytes
            val file = outputFile
            try {
                out.seek(0)
                out.write(wavHeader(bytes))
                out.close()
                if (bytes > 0L) file else {
                    file?.delete()
                    null
                }
            } catch (_: Throwable) {
                runCatching { out.close() }
                file?.delete()
                null
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun acquireAudioRecord(primarySource: Int, bufferSize: Int): AudioRecord? {
        val candidates = listOf(
            primarySource,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        ).distinct()

        for (source in candidates) {
            repeat(3) {
                val rec = runCatching {
                    AudioRecord(source, SAMPLE_RATE, CHANNEL, ENCODING, bufferSize)
                }.getOrNull()
                if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                    return rec
                }
                runCatching { rec?.release() }
                runCatching { Thread.sleep(80L) }
            }
        }
        return null
    }

    private fun measureFrame(buf: ByteArray, length: Int): Pair<Int, Float> {
        var max = 0
        var sumSq = 0.0
        var count = 0
        var i = 0
        while (i + 1 < length) {
            val sample = (buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)
            val s = sample.toShort().toInt()
            val absVal = abs(s)
            if (absVal > max) max = absVal
            sumSq += s.toDouble() * s.toDouble()
            count++
            i += 2
        }
        val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
        return max.coerceAtMost(32767) to rms
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val CHANNELS = 1
        private const val BITS_PER_SAMPLE = 16
        private const val WAV_HEADER_SIZE = 44
        private const val POST_SPEECH_SILENCE_MS = 1_900L
        private const val NO_SPEECH_TIMEOUT_MS = 7_500L

        /** Builds a standard 44-byte RIFF/WAVE header for 16 kHz mono PCM16 audio. */
        fun wavHeader(pcmDataBytes: Long): ByteArray {
            val totalDataLen = pcmDataBytes + 36L
            val byteRate = SAMPLE_RATE.toLong() * CHANNELS * (BITS_PER_SAMPLE / 8)
            val blockAlign = CHANNELS * (BITS_PER_SAMPLE / 8)
            return ByteArray(44).apply {
                this[0] = 'R'.code.toByte(); this[1] = 'I'.code.toByte()
                this[2] = 'F'.code.toByte(); this[3] = 'F'.code.toByte()
                writeIntLE(4, totalDataLen.toInt())
                this[8] = 'W'.code.toByte(); this[9] = 'A'.code.toByte()
                this[10] = 'V'.code.toByte(); this[11] = 'E'.code.toByte()
                this[12] = 'f'.code.toByte(); this[13] = 'm'.code.toByte()
                this[14] = 't'.code.toByte(); this[15] = ' '.code.toByte()
                writeIntLE(16, 16)
                writeShortLE(20, 1)
                writeShortLE(22, CHANNELS)
                writeIntLE(24, SAMPLE_RATE)
                writeIntLE(28, byteRate.toInt())
                writeShortLE(32, blockAlign)
                writeShortLE(34, BITS_PER_SAMPLE)
                this[36] = 'd'.code.toByte(); this[37] = 'a'.code.toByte()
                this[38] = 't'.code.toByte(); this[39] = 'a'.code.toByte()
                writeIntLE(40, pcmDataBytes.toInt())
            }
        }

        private fun ByteArray.writeIntLE(offset: Int, value: Int) {
            this[offset] = (value and 0xFF).toByte()
            this[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            this[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            this[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }

        private fun ByteArray.writeShortLE(offset: Int, value: Int) {
            this[offset] = (value and 0xFF).toByte()
            this[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        }

        fun resolveAudioSource(isBluetoothRouted: Boolean): Int =
            if (isBluetoothRouted) {
                MediaRecorder.AudioSource.VOICE_COMMUNICATION
            } else {
                MediaRecorder.AudioSource.VOICE_RECOGNITION
            }
    }
}
