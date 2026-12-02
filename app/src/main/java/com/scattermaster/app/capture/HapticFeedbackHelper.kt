package com.scattermaster.app.capture

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.scattermaster.app.data.model.HapticIntensity
import com.scattermaster.app.data.model.WakeTonePreset
import com.scattermaster.app.data.prefs.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Provides background-safe tactile haptic feedback and synthesized Google-Assistant-grade
 * PCM acoustic cues over AudioTrack (audible on phone speakers and Bluetooth earbuds).
 */
object HapticFeedbackHelper {
    private const val SAMPLE_RATE = 44_100
    private val cueScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private data class ToneStep(
        val freqHz: Double,
        val harmonicHz: Double? = null,
        val startMs: Double,
        val durationMs: Double,
        val gain: Double = 0.34,
    )

    fun vibrateStart(context: Context, settings: AppSettings) {
        if (!settings.hapticOnDictationStartStop) return
        playStartPulse(context, settings.hapticIntensity)
    }

    fun vibrateStop(context: Context, settings: AppSettings) {
        if (!settings.hapticOnDictationStartStop) return
        playStopPulse(context, settings.hapticIntensity)
    }

    /**
     * Plays both tactile haptic and synthesized PCM cue chime, suspending until audio playback ends
     * so callers can safely keep microphones closed during feedback and re-open right after.
     */
    suspend fun playCueAndWait(
        context: Context,
        settings: AppSettings,
        isStop: Boolean,
    ) {
        if (isStop) vibrateStop(context, settings) else vibrateStart(context, settings)
        playToneSuspending(settings.wakeTonePreset, isStop = isStop)
    }

    fun playWakeTone(preset: WakeTonePreset, isStop: Boolean = false) {
        if (preset == WakeTonePreset.SILENT) return
        cueScope.launch {
            playToneSuspending(preset, isStop = isStop)
        }
    }

    suspend fun playToneSuspending(preset: WakeTonePreset, isStop: Boolean = false) {
        if (preset == WakeTonePreset.SILENT) return
        withContext(Dispatchers.IO) {
            runCatching {
                val pcm = buildPresetPcm(preset, isStop)
                if (pcm.isEmpty()) return@runCatching
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(4096)
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(maxOf(minBuf, pcm.size * 2))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                try {
                    track.setVolume(1.0f)
                    track.play()
                    // Append 40ms of trailing silence so Bluetooth A2DP / HAL flushes cleanly before close.
                    val tailSamples = SAMPLE_RATE / 25
                    val padded = ShortArray(pcm.size + tailSamples)
                    pcm.copyInto(padded)
                    var written = 0
                    while (written < padded.size) {
                        val n = track.write(padded, written, padded.size - written, AudioTrack.WRITE_BLOCKING)
                        if (n <= 0) break
                        written += n
                    }
                    delay(80L)
                } finally {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                }
            }
        }
    }

    fun testPulse(context: Context, intensity: HapticIntensity) {
        playStartPulse(context, intensity)
    }

    private fun playStartPulse(context: Context, intensity: HapticIntensity) {
        val (durationMs, amp) = when (intensity) {
            HapticIntensity.SUBTLE -> 32L to 120
            HapticIntensity.CRISP -> 48L to 200
            HapticIntensity.STRONG -> 72L to 255
        }
        vibrateWaveform(context, longArrayOf(0L, durationMs), intArrayOf(0, amp))
    }

    private fun playStopPulse(context: Context, intensity: HapticIntensity) {
        val (d1, d2, amp) = when (intensity) {
            HapticIntensity.SUBTLE -> Triple(24L, 30L, 120)
            HapticIntensity.CRISP -> Triple(34L, 48L, 200)
            HapticIntensity.STRONG -> Triple(48L, 68L, 255)
        }
        vibrateWaveform(context, longArrayOf(0L, d1, 60L, d2), intArrayOf(0, amp, 0, amp))
    }

    private fun vibrateWaveform(context: Context, timings: LongArray, amplitudes: IntArray) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            } ?: return
            if (!vibrator.hasVibrator()) return
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(timings, amplitudes, -1)
            } else {
                VibrationEffect.createWaveform(timings, -1)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vibrator.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, attrs)
            }
        }
    }

    private fun buildPresetPcm(preset: WakeTonePreset, isStop: Boolean): ShortArray {
        val steps: List<ToneStep> = when (preset) {
            WakeTonePreset.ASSISTANT_BLOOM -> if (!isStop) {
                listOf(
                    ToneStep(523.25, 1046.5, startMs = 0.0, durationMs = 110.0, gain = 0.30),
                    ToneStep(659.25, 1318.5, startMs = 58.0, durationMs = 120.0, gain = 0.32),
                    ToneStep(783.99, 1567.98, startMs = 118.0, durationMs = 165.0, gain = 0.36),
                )
            } else {
                listOf(
                    ToneStep(783.99, 1567.98, startMs = 0.0, durationMs = 105.0, gain = 0.30),
                    ToneStep(659.25, 1318.5, startMs = 55.0, durationMs = 110.0, gain = 0.28),
                    ToneStep(523.25, 1046.5, startMs = 110.0, durationMs = 160.0, gain = 0.32),
                )
            }
            WakeTonePreset.GEMINI_SPARKLE -> if (!isStop) {
                listOf(
                    ToneStep(587.33, 1174.66, startMs = 0.0, durationMs = 115.0, gain = 0.30),
                    ToneStep(880.00, 1760.0, startMs = 60.0, durationMs = 120.0, gain = 0.32),
                    ToneStep(1174.66, 2349.32, startMs = 120.0, durationMs = 175.0, gain = 0.34),
                )
            } else {
                listOf(
                    ToneStep(880.00, 1760.0, startMs = 0.0, durationMs = 115.0, gain = 0.30),
                    ToneStep(587.33, 1174.66, startMs = 70.0, durationMs = 165.0, gain = 0.32),
                )
            }
            WakeTonePreset.SIRI_PULSE -> if (!isStop) {
                listOf(
                    ToneStep(349.23, 698.46, startMs = 0.0, durationMs = 125.0, gain = 0.36),
                    ToneStep(523.25, 1046.50, startMs = 82.0, durationMs = 165.0, gain = 0.36),
                )
            } else {
                listOf(
                    ToneStep(523.25, 1046.50, startMs = 0.0, durationMs = 115.0, gain = 0.34),
                    ToneStep(349.23, 698.46, startMs = 75.0, durationMs = 160.0, gain = 0.34),
                )
            }
            WakeTonePreset.WARM_MARIMBA -> if (!isStop) {
                listOf(
                    ToneStep(392.00, 784.00, startMs = 0.0, durationMs = 95.0, gain = 0.38),
                    ToneStep(493.88, 987.77, startMs = 70.0, durationMs = 135.0, gain = 0.38),
                )
            } else {
                listOf(
                    ToneStep(493.88, 987.77, startMs = 0.0, durationMs = 95.0, gain = 0.36),
                    ToneStep(392.00, 784.00, startMs = 70.0, durationMs = 135.0, gain = 0.36),
                )
            }
            WakeTonePreset.CRYSTAL_DROPLET -> if (!isStop) {
                listOf(
                    ToneStep(880.0, 1760.0, startMs = 0.0, durationMs = 90.0, gain = 0.28),
                    ToneStep(1318.5, 2637.0, startMs = 55.0, durationMs = 155.0, gain = 0.32),
                )
            } else {
                listOf(
                    ToneStep(1318.5, 2637.0, startMs = 0.0, durationMs = 85.0, gain = 0.28),
                    ToneStep(880.0, 1760.0, startMs = 55.0, durationMs = 150.0, gain = 0.30),
                )
            }
            WakeTonePreset.ZEN_BELL -> if (!isStop) {
                listOf(ToneStep(659.25, 1318.5, startMs = 0.0, durationMs = 270.0, gain = 0.35))
            } else {
                listOf(ToneStep(493.88, 987.77, startMs = 0.0, durationMs = 240.0, gain = 0.33))
            }
            WakeTonePreset.STUDIO_SLATE -> if (!isStop) {
                listOf(ToneStep(987.77, 1975.53, startMs = 0.0, durationMs = 85.0, gain = 0.34))
            } else {
                listOf(
                    ToneStep(783.99, null, startMs = 0.0, durationMs = 65.0, gain = 0.32),
                    ToneStep(587.33, null, startMs = 72.0, durationMs = 80.0, gain = 0.30),
                )
            }
            WakeTonePreset.SOFT_CHIME -> if (!isStop) {
                listOf(
                    ToneStep(523.25, 1046.5, startMs = 0.0, durationMs = 110.0, gain = 0.30),
                    ToneStep(659.25, 1318.5, startMs = 70.0, durationMs = 150.0, gain = 0.32),
                )
            } else {
                listOf(
                    ToneStep(659.25, 1318.5, startMs = 0.0, durationMs = 110.0, gain = 0.30),
                    ToneStep(523.25, 1046.5, startMs = 70.0, durationMs = 150.0, gain = 0.30),
                )
            }
            WakeTonePreset.CRISP_PING -> if (!isStop) {
                listOf(ToneStep(1046.50, 2093.0, startMs = 0.0, durationMs = 135.0, gain = 0.32))
            } else {
                listOf(ToneStep(698.46, 1396.91, startMs = 0.0, durationMs = 135.0, gain = 0.32))
            }
            WakeTonePreset.DOUBLE_BEEP -> if (!isStop) {
                listOf(
                    ToneStep(880.0, null, startMs = 0.0, durationMs = 72.0, gain = 0.30),
                    ToneStep(1174.66, null, startMs = 95.0, durationMs = 95.0, gain = 0.32),
                )
            } else {
                listOf(
                    ToneStep(880.0, null, startMs = 0.0, durationMs = 72.0, gain = 0.30),
                    ToneStep(587.33, null, startMs = 95.0, durationMs = 100.0, gain = 0.32),
                )
            }
            WakeTonePreset.SILENT -> emptyList()
        }
        if (steps.isEmpty()) return ShortArray(0)

        val totalEndMs = steps.maxOf { it.startMs + it.durationMs } + 25.0
        val totalSamples = ((totalEndMs / 1000.0) * SAMPLE_RATE).toInt().coerceAtLeast(1)
        val mix = DoubleArray(totalSamples)

        for (step in steps) {
            val startSample = ((step.startMs / 1000.0) * SAMPLE_RATE).toInt().coerceIn(0, totalSamples - 1)
            val durSamples = ((step.durationMs / 1000.0) * SAMPLE_RATE).toInt().coerceAtLeast(1)
            for (i in 0 until durSamples) {
                val idx = startSample + i
                if (idx >= totalSamples) break
                val tSec = i.toDouble() / SAMPLE_RATE
                val progress = i.toDouble() / durSamples
                val attack = if (i < (SAMPLE_RATE * 0.008)) (i / (SAMPLE_RATE * 0.008)) else 1.0
                val decay = exp(-3.4 * progress)
                val env = attack * decay
                var sample = sin(2.0 * PI * step.freqHz * tSec)
                if (step.harmonicHz != null) {
                    sample = 0.78 * sample + 0.22 * sin(2.0 * PI * step.harmonicHz * tSec)
                }
                mix[idx] += sample * env * step.gain
            }
        }

        val pcm = ShortArray(totalSamples)
        for (i in mix.indices) {
            val clamped = (mix[i].coerceIn(-0.92, 0.92) * Short.MAX_VALUE).toInt()
            pcm[i] = clamped.toShort()
        }
        return pcm
    }
}
