package com.scattermaster.app.capture

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.scattermaster.app.ai.CloudAudioTranscriber
import com.scattermaster.app.data.prefs.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class DictationState(
    val isListening: Boolean = false,
    val isTranscribing: Boolean = false,
    val partialText: String = "",
    val activeDeviceName: String = "Phone Mic",
    val isExternalHeadset: Boolean = false,
    val amplitude: Int = 0,
    val engineLabel: String = "",
    val errorMessage: String? = null,
)

/**
 * Cloud-first voice capture helper:
 * 1. Pauses playing music cleanly via MusicFocusController.
 * 2. Routes connected earbuds via AudioRoutingHelper (cloud-first primary when configured).
 * 3. Records raw 16 kHz mono WAV audio via AudioWavRecorder and saves it to persistent storage.
 * 4. Transcribes saved WAV via API-key-backed CloudAudioTranscriber (Gemini 3 / OpenAI-compat),
 *    retaining Android's native SpeechRecognizer only as fallback when offline/no-key.
 */
class VoiceDictationHelper(
    private val context: Context,
    private val onFinalTranscript: (
        transcript: String,
        route: AudioInputRoute,
        audioFilePath: String?,
        transcriptionEngine: String,
    ) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioRouting = AudioRoutingHelper(context)
    private val musicFocus = MusicFocusController(context)
    private val wavRecorder = AudioWavRecorder(context)
    private val cloudTranscriber = CloudAudioTranscriber()

    private var fallbackRecognizer: SpeechRecognizer? = null
    private var activeRoute: AudioInputRoute = AudioInputRoute("Phone Mic", false)
    private var activeSettings: AppSettings = AppSettings()

    private val _state = MutableStateFlow(DictationState())
    val state: StateFlow<DictationState> = _state.asStateFlow()

    fun refreshAudioRoute(preferEarbuds: Boolean): AudioInputRoute {
        val route = audioRouting.detectPreferredInput(preferEarbuds)
        activeRoute = route
        _state.value = _state.value.copy(
            activeDeviceName = route.deviceName,
            isExternalHeadset = route.isExternalHeadset,
        )
        return route
    }

    fun startDictation(settings: AppSettings) {
        activeSettings = settings
        stopDictation(cancelOnly = true)

        val hasCloudKey = settings.geminiApiKey.isNotBlank() ||
            (settings.openAiSttApiKey.isNotBlank() && settings.openAiSttBaseUrl.isNotBlank())
        val preferCloud = settings.cloudTranscriptionPrimary && hasCloudKey

        if (settings.pauseMusicOnCapture) {
            musicFocus.pauseMusicForCapture()
        }

        if (preferCloud) {
            startCloudWavRecording(settings)
        } else {
            startNativeFallbackRecognizer(settings)
        }
    }

    fun stopAndTranscribe() {
        if (wavRecorder.isRecording) {
            val wavFile = wavRecorder.stop()
            cleanupAudioAndMusic()
            if (wavFile != null) {
                transcribeSavedWav(wavFile, activeSettings, activeRoute)
            } else {
                _state.value = _state.value.copy(isListening = false, errorMessage = "No audio captured")
            }
            return
        }
        stopDictation(cancelOnly = false)
    }

    fun stopDictation(cancelOnly: Boolean = true) {
        if (wavRecorder.isRecording) {
            if (cancelOnly) wavRecorder.cancel() else wavRecorder.stop()
        }
        fallbackRecognizer?.destroy()
        fallbackRecognizer = null
        cleanupAudioAndMusic()
        _state.value = _state.value.copy(isListening = false, amplitude = 0)
    }

    private fun startCloudWavRecording(settings: AppSettings) {
        scope.launch {
            if (settings.pauseMusicOnCapture) {
                delay(160L)
            }
            val preferEarbuds = settings.preferEarbudsMic && settings.cloudEarbudRoutingPrimary
            val route = audioRouting.activateVoiceRouteAsync(preferEarbuds)
            activeRoute = route

            val source = AudioWavRecorder.resolveAudioSource(route.isBluetoothRouted)
            runCatching {
                wavRecorder.start(
                    audioSource = source,
                    autoStopOnSilence = true,
                    maxDurationMs = 90_000L,
                    onAmplitude = { amp, _ ->
                        _state.value = _state.value.copy(amplitude = amp)
                    },
                    onAutoStopped = { savedFile ->
                        scope.launch {
                            cleanupAudioAndMusic()
                            if (savedFile != null) {
                                transcribeSavedWav(savedFile, settings, route)
                            } else {
                                _state.value = _state.value.copy(
                                    isListening = false,
                                    errorMessage = "No speech detected",
                                )
                            }
                        }
                    },
                )
            }.onSuccess {
                _state.value = DictationState(
                    isListening = true,
                    partialText = "Recording raw WAV audio... tap stop or pause speaking when done",
                    activeDeviceName = route.deviceName,
                    isExternalHeadset = route.isExternalHeadset,
                    engineLabel = "Cloud STT Primary (${settings.geminiSttModel})",
                )
            }.onFailure {
                cleanupAudioAndMusic()
                startNativeFallbackRecognizer(settings)
            }
        }
    }

    private fun transcribeSavedWav(
        wavFile: File,
        settings: AppSettings,
        route: AudioInputRoute,
    ) {
        _state.value = _state.value.copy(
            isListening = false,
            isTranscribing = true,
            partialText = "Transcribing saved audio via cloud...",
            amplitude = 0,
        )
        scope.launch {
            val cloudRes = cloudTranscriber.transcribeWav(
                wavFile = wavFile,
                geminiApiKey = settings.geminiApiKey,
                geminiSttModel = settings.geminiSttModel,
                geminiFallbackModel = settings.geminiModel,
                openAiBaseUrl = settings.openAiSttBaseUrl,
                openAiApiKey = settings.openAiSttApiKey,
                openAiModel = settings.openAiSttModel,
            )
            cloudRes.fold(
                onSuccess = { res ->
                    _state.value = _state.value.copy(
                        isTranscribing = false,
                        partialText = "",
                        engineLabel = "${res.engine} (${res.model})",
                        errorMessage = null,
                    )
                    onFinalTranscript(res.text, route, wavFile.absolutePath, "${res.engine} (${res.model})")
                },
                onFailure = { err ->
                    _state.value = _state.value.copy(
                        isTranscribing = false,
                        partialText = "",
                        errorMessage = "Audio saved (${wavFile.name}); cloud transcription unavailable (${err.message}). Using native fallback or edit text.",
                    )
                    onFinalTranscript(
                        "Voice note recorded (${wavFile.name}) — tap mic for native speech fallback or type notes",
                        route,
                        wavFile.absolutePath,
                        "Raw WAV Saved (Cloud Retry Needed)",
                    )
                },
            )
        }
    }

    private fun startNativeFallbackRecognizer(settings: AppSettings) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            val route = refreshAudioRoute(settings.preferEarbudsMic)
            cleanupAudioAndMusic()
            _state.value = _state.value.copy(
                isListening = false,
                activeDeviceName = route.deviceName,
                isExternalHeadset = route.isExternalHeadset,
                errorMessage = "Configure a Gemini API key for cloud transcription or enable device Speech Services.",
            )
            return
        }

        val route = audioRouting.activateVoiceRoute(settings.preferEarbudsMic)
        activeRoute = route
        val sr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        fallbackRecognizer = sr

        _state.value = DictationState(
            isListening = true,
            partialText = "",
            activeDeviceName = route.deviceName,
            isExternalHeadset = route.isExternalHeadset,
            engineLabel = "Android SpeechRecognizer Fallback",
        )

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (partial.isNotBlank()) {
                    _state.value = _state.value.copy(partialText = partial)
                }
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                _state.value = _state.value.copy(isListening = false, partialText = "")
                cleanupAudioAndMusic()
                if (text.isNotBlank()) {
                    onFinalTranscript(text, route, null, "Android SpeechRecognizer Fallback")
                }
            }

            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission needed"
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard — tap mic to retry"
                    else -> "Fallback speech recognition interrupted ($error)"
                }
                _state.value = _state.value.copy(isListening = false, errorMessage = msg)
                cleanupAudioAndMusic()
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        sr.startListening(intent)
    }

    private fun cleanupAudioAndMusic() {
        audioRouting.releaseVoiceRoute()
        if (activeSettings.pauseMusicOnCapture) {
            musicFocus.releaseAndResumeIfNeeded(activeSettings.autoResumeMusicAfterCapture)
        }
    }
}
