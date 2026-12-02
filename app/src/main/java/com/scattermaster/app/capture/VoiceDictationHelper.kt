package com.scattermaster.app.capture

import android.content.Context
import android.content.Intent
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.ai.CloudAudioTranscriber
import com.scattermaster.app.data.model.DetectedApiProvider
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.stt.ActiveLiveSttSession
import com.scattermaster.app.stt.LiveTranscriptCallbacks
import com.scattermaster.app.stt.LocalModelCatalog
import com.scattermaster.app.stt.LocalModelKind
import com.scattermaster.app.stt.LocalModelManager
import com.scattermaster.app.stt.LocalSpeechEngine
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
 * Single-stream voice capture engine for ScatterMaster's "Hey Notepad" and Floating Bubble pop-up.
 *
 * - Supports Cloud Whisper (Groq/OpenAI/Gemini), Sherpa-ONNX (live & offline), Picovoice Cheetah 4.3.1,
 *   and continuous auto-restarting Android Built-In SpeechRecognizer.
 * - Never auto-stops on breathing pauses (`autoStopOnSilence = false`); stops ONLY when the user
 *   clicks Stop or says `"Stop Notepad"`.
 * - Preserves captured `.wav` audio safely when dismissed early for automatic background Cloud API STT.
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

    private var localLiveSession: ActiveLiveSttSession? = null
    private var cloudLiveSession: CloudAudioTranscriber.CloudChunkedLiveSession? = null
    private var nativeContinuousSession: NativeContinuousSession? = null
    private var fallbackRecognizer: SpeechRecognizer? = null

    private var activeRoute: AudioInputRoute = AudioInputRoute("Phone Mic", false)
    private var activeSettings: AppSettings = AppSettings()
    private val settledSegments = StringBuilder()
    @Volatile private var stopTriggeredByPhrase = false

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
        settledSegments.clear()
        stopTriggeredByPhrase = false

        if (settings.pauseMusicOnCapture) {
            musicFocus.pauseMusicForCapture()
        }

        val app = context.applicationContext as? ScatterMasterApp
        val selectedLocalSpec = LocalModelCatalog.CURATED_MODELS
            .plus(com.scattermaster.app.stt.DynamicModelCatalogFetcher.loadCached(context))
            .firstOrNull { it.id == settings.selectedLocalSttModelId }

        val localInstalled = selectedLocalSpec != null &&
            app != null &&
            LocalModelManager(context).isInstalled(selectedLocalSpec)

        val cloudReady = settings.transcriptionApiKey.isNotBlank()

        when {
            settings.transcriptionMode == TranscriptionMode.LOCAL_SHERPA &&
                selectedLocalSpec?.kind == LocalModelKind.NATIVE_SPEECH_RECOGNIZER -> {
                startNativeContinuousMode(settings)
            }
            settings.transcriptionMode == TranscriptionMode.LOCAL_SHERPA && localInstalled && selectedLocalSpec != null -> {
                startSingleStreamWavWithEngine(
                    settings = settings,
                    engineBadge = "${selectedLocalSpec.name} (${if (selectedLocalSpec.trueStreaming) "True Streaming" else "On-Device WAV"})",
                    localSpec = selectedLocalSpec,
                    useCloud = false,
                )
            }
            cloudReady -> {
                val badge = if (settings.transcriptionVerified && settings.transcriptionDetectedModel.isNotBlank()) {
                    "${settings.transcriptionDetectedProvider.displayName} · ${settings.transcriptionDetectedModel}"
                } else {
                    val p = DetectedApiProvider.detectForTranscription(settings.transcriptionApiKey)
                    if (p != DetectedApiProvider.UNKNOWN) "${p.displayName} Cloud Live" else "Cloud Whisper Live"
                }
                startSingleStreamWavWithEngine(
                    settings = settings,
                    engineBadge = badge,
                    localSpec = null,
                    useCloud = true,
                )
            }
            localInstalled && selectedLocalSpec != null -> {
                if (selectedLocalSpec.kind == LocalModelKind.NATIVE_SPEECH_RECOGNIZER) {
                    startNativeContinuousMode(settings)
                } else {
                    startSingleStreamWavWithEngine(
                        settings = settings,
                        engineBadge = "${selectedLocalSpec.name} (Offline Fallback)",
                        localSpec = selectedLocalSpec,
                        useCloud = false,
                    )
                }
            }
            else -> {
                startNativeContinuousMode(settings)
            }
        }
    }

    fun stopAndTranscribe() {
        localLiveSession?.let { session ->
            session.finish()
            localLiveSession = null
        }
        cloudLiveSession?.close()
        cloudLiveSession = null

        nativeContinuousSession?.let { native ->
            nativeContinuousSession = null
            native.stop()
            cleanupAudioAndMusic()
            return
        }

        if (wavRecorder.isRecording) {
            val wavFile = wavRecorder.stop()
            cleanupAudioAndMusic()
            if (wavFile != null) {
                finalizeSavedWav(wavFile, activeSettings, activeRoute)
            } else {
                _state.value = _state.value.copy(isListening = false, errorMessage = "No audio captured")
            }
            return
        }
        stopDictation(cancelOnly = false)
    }

    /**
     * Stops active recording and returns the preserved `.wav` + route + partial text so
     * early closing / dismissal never discards recorded speech.
     */
    fun stopAndPreserveWavForBackground(): PreservedAudioResult? {
        localLiveSession?.cancel()
        localLiveSession = null
        cloudLiveSession?.close()
        cloudLiveSession = null

        val nativeText = nativeContinuousSession?.let { session ->
            nativeContinuousSession = null
            session.stop()
        }

        val wav = if (wavRecorder.isRecording) wavRecorder.stop() else null
        fallbackRecognizer?.destroy()
        fallbackRecognizer = null
        cleanupAudioAndMusic()
        _state.value = _state.value.copy(isListening = false, isTranscribing = false, amplitude = 0)

        if (wav != null && wav.exists() && wav.length() > 16_000L) {
            val partial = settledSegments.toString().ifBlank { _state.value.partialText }.trim()
            return PreservedAudioResult(
                wavFile = wav,
                route = activeRoute,
                partialFallback = WakePhraseMatcher.stripTrailingStopPhrase(partial, activeSettings.stopPhrase),
            )
        }
        wav?.delete()
        if (!nativeText.isNullOrBlank()) {
            return PreservedAudioResult(wavFile = null, route = activeRoute, partialFallback = nativeText)
        }
        return null
    }

    fun stopDictation(cancelOnly: Boolean = true) {
        localLiveSession?.cancel()
        localLiveSession = null
        cloudLiveSession?.close()
        cloudLiveSession = null
        nativeContinuousSession?.cancel()
        nativeContinuousSession = null
        if (wavRecorder.isRecording) {
            if (cancelOnly) wavRecorder.cancel() else wavRecorder.stop()
        }
        fallbackRecognizer?.destroy()
        fallbackRecognizer = null
        cleanupAudioAndMusic()
        _state.value = _state.value.copy(isListening = false, amplitude = 0)
    }

    private fun startNativeContinuousMode(settings: AppSettings) {
        scope.launch {
            if (settings.pauseMusicOnCapture) delay(120L)
            val route = audioRouting.activateVoiceRoute(settings.preferEarbudsMic)
            activeRoute = route

            val session = NativeContinuousSession(
                context = context,
                stopPhrase = settings.stopPhrase,
                onLiveText = { live ->
                    _state.value = _state.value.copy(partialText = live)
                },
                onStopRequestedByVoice = { cleaned ->
                    cleanupAudioAndMusic()
                    _state.value = _state.value.copy(isListening = false, partialText = "", amplitude = 0)
                    onFinalTranscript(cleaned, route, null, "Android Continuous SpeechRecognizer")
                },
                onStoppedFinal = { finalText ->
                    cleanupAudioAndMusic()
                    _state.value = _state.value.copy(isListening = false, partialText = "", amplitude = 0)
                    onFinalTranscript(finalText, route, null, "Android Continuous SpeechRecognizer")
                },
                onError = { msg ->
                    cleanupAudioAndMusic()
                    _state.value = _state.value.copy(isListening = false, amplitude = 0, errorMessage = msg)
                },
            )
            nativeContinuousSession = session
            _state.value = DictationState(
                isListening = true,
                isTranscribing = false,
                partialText = "",
                activeDeviceName = route.deviceName,
                isExternalHeadset = route.isExternalHeadset,
                engineLabel = "Android SpeechRecognizer (Continuous)",
            )
            session.start()
        }
    }

    private fun startSingleStreamWavWithEngine(
        settings: AppSettings,
        engineBadge: String,
        localSpec: com.scattermaster.app.stt.LocalModelSpec?,
        useCloud: Boolean,
    ) {
        scope.launch {
            if (settings.pauseMusicOnCapture) {
                delay(150L)
            }
            val preferEarbuds = settings.preferEarbudsMic && settings.cloudEarbudRoutingPrimary
            val route = audioRouting.activateVoiceRouteAsync(preferEarbuds)
            activeRoute = route

            var onChunkCallback: ((ByteArray, Int) -> Unit)? = null

            if (localSpec != null && localSpec.trueStreaming) {
                val modelDir = LocalModelManager(context).modelDir(localSpec.id)
                val liveSession = LocalSpeechEngine.startLiveSession(
                    spec = localSpec,
                    modelDir = modelDir,
                    callbacks = object : LiveTranscriptCallbacks {
                        override fun onPartial(text: String) {
                            val combined = joinLiveText(settledSegments.toString(), text)
                            handleLivePreviewUpdate(combined, settings.stopPhrase)
                        }

                        override fun onFinalSegment(text: String) {
                            if (settledSegments.isNotEmpty() && !settledSegments.endsWith(" ")) {
                                settledSegments.append(' ')
                            }
                            settledSegments.append(text.trim())
                            handleLivePreviewUpdate(settledSegments.toString().trim(), settings.stopPhrase)
                        }

                        override fun onError(error: Throwable) {
                            // WAV continues safely; batch fallback runs on stop
                        }

                        override fun onClosed() {}
                    },
                    context = context,
                    picovoiceAccessKey = settings.picovoiceAccessKey,
                )
                localLiveSession = liveSession
                onChunkCallback = { pcm, len -> liveSession.sendPcm16(pcm, len) }
            } else if (useCloud) {
                val provider = if (settings.transcriptionDetectedProvider != DetectedApiProvider.UNKNOWN) {
                    settings.transcriptionDetectedProvider
                } else {
                    DetectedApiProvider.detectForTranscription(settings.transcriptionApiKey)
                }
                val model = settings.transcriptionDetectedModel.ifBlank {
                    cloudTranscriber.defaultModelFor(provider)
                }
                val liveCloud = cloudTranscriber.createChunkedLiveSession(
                    cacheDir = context.cacheDir,
                    apiKey = settings.transcriptionApiKey,
                    provider = provider,
                    model = model,
                    onLiveText = { combined ->
                        handleLivePreviewUpdate(combined, settings.stopPhrase)
                    },
                    onStopPhraseDetected = { cleaned ->
                        if (!stopTriggeredByPhrase) {
                            stopTriggeredByPhrase = true
                            scope.launch {
                                _state.value = _state.value.copy(partialText = cleaned)
                                stopAndTranscribe()
                            }
                        }
                    },
                )
                cloudLiveSession = liveCloud
                onChunkCallback = { pcm, len -> liveCloud.acceptPcm16(pcm, len) }
            }

            val source = AudioWavRecorder.resolveAudioSource(route.isBluetoothRouted)
            runCatching {
                wavRecorder.start(
                    audioSource = source,
                    autoStopOnSilence = false, // Stops ONLY on Stop click or "Stop Notepad"
                    maxDurationMs = 300_000L,
                    onAmplitude = { amp, _ ->
                        _state.value = _state.value.copy(amplitude = amp)
                    },
                    onAutoStopped = { savedFile ->
                        scope.launch {
                            cleanupAudioAndMusic()
                            if (savedFile != null) {
                                finalizeSavedWav(savedFile, settings, route)
                            }
                        }
                    },
                    onPcmChunk = onChunkCallback,
                )
            }.onSuccess {
                _state.value = DictationState(
                    isListening = true,
                    isTranscribing = false,
                    partialText = "",
                    activeDeviceName = route.deviceName,
                    isExternalHeadset = route.isExternalHeadset,
                    engineLabel = engineBadge,
                )
            }.onFailure {
                cleanupAudioAndMusic()
                startNativeContinuousMode(settings)
            }
        }
    }

    private fun handleLivePreviewUpdate(liveText: String, stopPhrase: String) {
        if (stopTriggeredByPhrase) return
        if (WakePhraseMatcher.containsStopPhrase(liveText, stopPhrase)) {
            stopTriggeredByPhrase = true
            val cleaned = WakePhraseMatcher.stripTrailingStopPhrase(liveText, stopPhrase)
            scope.launch {
                _state.value = _state.value.copy(partialText = cleaned)
                stopAndTranscribe()
            }
        } else {
            scope.launch {
                _state.value = _state.value.copy(partialText = liveText)
            }
        }
    }

    private fun finalizeSavedWav(
        wavFile: File,
        settings: AppSettings,
        route: AudioInputRoute,
    ) {
        scope.launch {
            _state.value = _state.value.copy(
                isListening = false,
                isTranscribing = true,
                errorMessage = null,
            )

            val selectedLocalSpec = LocalModelCatalog.CURATED_MODELS
                .plus(com.scattermaster.app.stt.DynamicModelCatalogFetcher.loadCached(context))
                .firstOrNull { it.id == settings.selectedLocalSttModelId }
            val localMgr = LocalModelManager(context)
            val localInstalled = selectedLocalSpec != null && localMgr.isInstalled(selectedLocalSpec)

            if (settings.transcriptionMode == TranscriptionMode.LOCAL_SHERPA && localInstalled && selectedLocalSpec != null) {
                val modelDir = localMgr.modelDir(selectedLocalSpec.id)
                val liveCandidate = settledSegments.toString().ifBlank { _state.value.partialText }.trim()
                val rawTranscript = if (selectedLocalSpec.trueStreaming && liveCandidate.isNotBlank()) {
                    liveCandidate
                } else {
                    runCatching {
                        LocalSpeechEngine.transcribeWav(
                            spec = selectedLocalSpec,
                            modelDir = modelDir,
                            wavFile = wavFile,
                            context = context,
                            picovoiceAccessKey = settings.picovoiceAccessKey,
                        )
                    }.getOrElse { liveCandidate }
                }
                val finalClean = WakePhraseMatcher.stripTrailingStopPhrase(rawTranscript, settings.stopPhrase)
                _state.value = _state.value.copy(isTranscribing = false, partialText = "")
                if (finalClean.isNotBlank()) {
                    onFinalTranscript(finalClean, route, wavFile.absolutePath, "${selectedLocalSpec.name} (On-Device)")
                } else {
                    onFinalTranscript("", route, wavFile.absolutePath, "${selectedLocalSpec.name} (Audio Saved)")
                }
                return@launch
            }

            if (settings.transcriptionApiKey.isNotBlank()) {
                val res = cloudTranscriber.transcribeWithSingleKey(
                    wavFile = wavFile,
                    apiKey = settings.transcriptionApiKey,
                    verifiedProvider = settings.transcriptionDetectedProvider,
                    verifiedModel = settings.transcriptionDetectedModel,
                )
                _state.value = _state.value.copy(isTranscribing = false, partialText = "")
                res.fold(
                    onSuccess = { cloud ->
                        val cleaned = WakePhraseMatcher.stripTrailingStopPhrase(cloud.text, settings.stopPhrase)
                        onFinalTranscript(
                            cleaned,
                            route,
                            wavFile.absolutePath,
                            "${cloud.engine} (${cloud.model})",
                        )
                    },
                    onFailure = { err ->
                        val fallbackLive = WakePhraseMatcher.stripTrailingStopPhrase(_state.value.partialText, settings.stopPhrase)
                        _state.value = _state.value.copy(errorMessage = err.message ?: "Cloud transcription failed")
                        onFinalTranscript(
                            fallbackLive,
                            route,
                            wavFile.absolutePath,
                            "Raw WAV Saved (Cloud Retry Needed)",
                        )
                    },
                )
                return@launch
            }

            _state.value = _state.value.copy(isTranscribing = false, errorMessage = "No transcription engine configured")
            onFinalTranscript("", route, wavFile.absolutePath, "Raw WAV Saved (Configure Engine 1)")
        }
    }

    private fun joinLiveText(settled: String, current: String): String {
        val s = settled.trim()
        val c = current.trim()
        if (s.isEmpty()) return c
        if (c.isEmpty()) return s
        return "$s $c"
    }

    private fun cleanupAudioAndMusic() {
        audioRouting.releaseVoiceRoute()
        if (activeSettings.pauseMusicOnCapture) {
            musicFocus.releaseAndResumeIfNeeded(activeSettings.autoResumeMusicAfterCapture)
        }
    }

    data class PreservedAudioResult(
        val wavFile: File?,
        val route: AudioInputRoute,
        val partialFallback: String,
    )
}
