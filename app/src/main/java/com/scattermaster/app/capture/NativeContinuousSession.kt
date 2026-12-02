package com.scattermaster.app.capture

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Wraps Android's built-in SpeechRecognizer (preferring `createOnDeviceSpeechRecognizer` on API 31+)
 * in a continuous auto-restarting loop so brief breathing pauses never terminate capture early.
 * Stops ONLY when [stop] is called or the stop phrase ("Stop Notepad") is spoken.
 */
class NativeContinuousSession(
    private val context: Context,
    private val stopPhrase: String,
    private val onLiveText: (String) -> Unit,
    private val onStopRequestedByVoice: (cleanedTranscript: String) -> Unit,
    private val onStoppedFinal: (finalTranscript: String) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val accumulator = SegmentAccumulator()
    private var recognizer: SpeechRecognizer? = null
    @Volatile private var active = false
    @Volatile private var stopEmitted = false

    fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Built-in SpeechRecognizer unavailable on this device")
            return
        }
        active = true
        stopEmitted = false
        accumulator.reset()
        mainHandler.post { launchRecognizerCycle() }
    }

    fun stop(): String {
        active = false
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            recognizer?.stopListening()
            recognizer?.destroy()
            recognizer = null
        }
        val finalClean = WakePhraseMatcher.stripTrailingStopPhrase(accumulator.fullText(), stopPhrase)
        if (!stopEmitted) {
            stopEmitted = true
            onStoppedFinal(finalClean)
        }
        return finalClean
    }

    fun cancel() {
        active = false
        stopEmitted = true
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
        }
    }

    private fun launchRecognizerCycle() {
        if (!active) return
        recognizer?.destroy()
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer = rec

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 60_000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 15_000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 60_000L)
        }

        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onPartialResults(partialResults: Bundle?) {
                if (!active) return
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (partial.isBlank()) return
                val preview = accumulator.previewWith(partial)
                if (WakePhraseMatcher.containsStopPhrase(preview, stopPhrase)) {
                    val cleaned = WakePhraseMatcher.stripTrailingStopPhrase(preview, stopPhrase)
                    triggerVoiceStop(cleaned)
                } else {
                    onLiveText(preview)
                }
            }

            override fun onResults(results: Bundle?) {
                if (!active) return
                val segment = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                accumulator.commitSegment(segment)
                val full = accumulator.fullText()
                if (WakePhraseMatcher.containsStopPhrase(full, stopPhrase)) {
                    val cleaned = WakePhraseMatcher.stripTrailingStopPhrase(full, stopPhrase)
                    triggerVoiceStop(cleaned)
                } else {
                    onLiveText(full)
                    scheduleCycleRestart(80L)
                }
            }

            override fun onError(error: Int) {
                if (!active) return
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    active = false
                    onError("Microphone permission required")
                    return
                }
                val delayMs = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 600L
                    else -> 120L
                }
                scheduleCycleRestart(delayMs)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        runCatching { rec.startListening(intent) }.onFailure {
            scheduleCycleRestart(400L)
        }
    }

    private fun scheduleCycleRestart(delayMs: Long) {
        if (!active) return
        mainHandler.postDelayed({ launchRecognizerCycle() }, delayMs)
    }

    private fun triggerVoiceStop(cleaned: String) {
        if (stopEmitted) return
        active = false
        stopEmitted = true
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            recognizer?.destroy()
            recognizer = null
        }
        onStopRequestedByVoice(cleaned)
    }

    /** Pure JVM accumulator helper for segment concatenation across auto-restarts. */
    class SegmentAccumulator {
        private val settled = StringBuilder()
        private var currentPartial: String = ""

        fun reset() {
            settled.clear()
            currentPartial = ""
        }

        fun previewWith(partial: String): String {
            currentPartial = partial.trim()
            return join(settled.toString(), currentPartial)
        }

        fun commitSegment(segment: String) {
            val clean = segment.trim()
            if (clean.isNotEmpty()) {
                if (settled.isNotEmpty()) settled.append(' ')
                settled.append(clean)
            }
            currentPartial = ""
        }

        fun fullText(): String = join(settled.toString(), currentPartial)

        private fun join(head: String, tail: String): String {
            val h = head.trim()
            val t = tail.trim()
            if (h.isEmpty()) return t
            if (t.isEmpty()) return h
            return "$h $t"
        }
    }
}
