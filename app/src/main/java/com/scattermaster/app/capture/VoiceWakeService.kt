package com.scattermaster.app.capture

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import com.scattermaster.app.MainActivity
import com.scattermaster.app.R
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.ai.CloudAudioTranscriber
import com.scattermaster.app.data.model.CaptureSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class VoiceWakeMode {
    STOPPED,
    LISTENING_FOR_WAKE,
    CAPTURING_THOUGHT,
    UNAVAILABLE,
}

data class VoiceWakeUiState(
    val mode: VoiceWakeMode = VoiceWakeMode.STOPPED,
    val activeAudioRoute: String = "Phone Mic",
    val isExternalHeadset: Boolean = false,
    val lastHeardSnippet: String = "",
    val lastSavedSummary: String = "",
    val statusMessage: String = "Hands-free voice wake is off",
)

object VoiceWakeStateBus {
    private val _state = MutableStateFlow(VoiceWakeUiState())
    val state: StateFlow<VoiceWakeUiState> = _state.asStateFlow()

    fun update(transform: (VoiceWakeUiState) -> VoiceWakeUiState) {
        _state.value = transform(_state.value)
    }
}

/**
 * Hands-free wake-phrase and cloud-first capture foreground service:
 * - Resilient "Hey Notepad" wake detection (fuzzy variants + far-field VOICE_RECOGNITION + earbud SCO/BLE)
 * - Automatic music pause on capture start and clean playback resume on completion
 * - Records raw 16 kHz mono WAV audio and sends to CloudAudioTranscriber (Gemini 3 primary),
 *   retaining native Android SpeechRecognizer as offline/no-key fallback
 */
class VoiceWakeService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var audioRouting: AudioRoutingHelper
    private lateinit var musicFocus: MusicFocusController
    private lateinit var wavRecorder: AudioWavRecorder
    private val cloudTranscriber = CloudAudioTranscriber()

    private var speechRecognizer: SpeechRecognizer? = null
    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var isServiceRunning = false
    private var isCapturingDictation = false
    private var isListeningCycleActive = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!isServiceRunning || isCapturingDictation) return
            if (intent?.action == Intent.ACTION_SCREEN_ON || intent?.action == Intent.ACTION_USER_PRESENT) {
                if (!isListeningCycleActive) {
                    scheduleWakeRestart(delayMs = 200L)
                }
            }
        }
    }

    private val app: ScatterMasterApp
        get() = application as ScatterMasterApp

    override fun onCreate() {
        super.onCreate()
        audioRouting = AudioRoutingHelper(this)
        musicFocus = MusicFocusController(this)
        wavRecorder = AudioWavRecorder(this)
        setupMediaSession()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelfCompletely()
                return START_NOT_STICKY
            }
            ACTION_TRIGGER_CAPTURE_NOW -> {
                ensureForeground()
                triggerDictationWindow(fromEarbudButton = false)
                return START_STICKY
            }
        }

        isServiceRunning = true
        ensureForeground()
        refreshWakeLock()

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            VoiceWakeStateBus.update {
                it.copy(
                    mode = VoiceWakeMode.UNAVAILABLE,
                    statusMessage = "Wake SpeechRecognizer unavailable; earbud button and Quick Notepad remain active.",
                )
            }
            return START_STICKY
        }

        startWakeListeningLoop()
        return START_STICKY
    }

    private fun ensureForeground() {
        val notification = buildServiceNotification(
            title = "Listening for \"${app.settingsStore.settings.value.wakePhrase}\"",
            subtitle = "Pauses music automatically and saves raw WAV audio",
        )
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun setupMediaSession() {
        val session = MediaSession(this, "ScatterMasterVoiceTrigger").apply {
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE)
                    .setState(PlaybackState.STATE_PAUSED, 0L, 1f)
                    .build(),
            )
            setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    @Suppress("DEPRECATION")
                    val keyEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (keyEvent?.action == KeyEvent.ACTION_DOWN) {
                        triggerDictationWindow(fromEarbudButton = true)
                        return true
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }

                override fun onPlay() {
                    triggerDictationWindow(fromEarbudButton = true)
                }
            })
            isActive = true
        }
        mediaSession = session
    }

    private fun refreshWakeLock() {
        val keepAwake = app.settingsStore.settings.value.keepCpuAwakeForVoice
        if (keepAwake && wakeLock == null) {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScatterMaster::VoiceWake")?.apply {
                acquire(6 * 60 * 60 * 1000L)
            }
        } else if (!keepAwake) {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
    }

    private fun startWakeListeningLoop() {
        if (!isServiceRunning || isCapturingDictation || isListeningCycleActive) return
        mainHandler.post {
            if (!isServiceRunning || isCapturingDictation) return@post
            val settings = app.settingsStore.settings.value
            val route = audioRouting.detectPreferredInput(settings.preferEarbudsMic)
            VoiceWakeStateBus.update {
                it.copy(
                    mode = VoiceWakeMode.LISTENING_FOR_WAKE,
                    activeAudioRoute = route.deviceName,
                    isExternalHeadset = route.isExternalHeadset,
                    statusMessage = "Listening for \"${settings.wakePhrase}\" via ${route.deviceName}",
                )
            }
            launchWakeRecognizer()
        }
    }

    private fun launchWakeRecognizer() {
        speechRecognizer?.destroy()
        val recognizer = createBestSpeechRecognizer()
        speechRecognizer = recognizer
        isListeningCycleActive = true

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 4500L)
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (partial.isBlank()) return
                VoiceWakeStateBus.update { it.copy(lastHeardSnippet = partial) }

                val wakePhrase = app.settingsStore.settings.value.wakePhrase
                val match = WakePhraseMatcher.match(partial, wakePhrase)
                if (match.matched && match.trailingThought.isBlank()) {
                    triggerDictationWindow(fromEarbudButton = false)
                }
            }

            override fun onResults(results: Bundle?) {
                isListeningCycleActive = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (spoken.isNotEmpty()) {
                    VoiceWakeStateBus.update { it.copy(lastHeardSnippet = spoken) }
                }

                val wakePhrase = app.settingsStore.settings.value.wakePhrase
                val match = WakePhraseMatcher.match(spoken, wakePhrase)
                if (match.matched) {
                    if (match.trailingThought.isNotBlank()) {
                        // Even when trailing words came with the wake phrase, briefly pause music & save cleanly
                        val settings = app.settingsStore.settings.value
                        if (settings.pauseMusicOnCapture) {
                            musicFocus.pauseMusicForCapture()
                        }
                        playConfirmationFeedback()
                        saveCapturedThought(
                            text = match.trailingThought,
                            triggeredByEarbud = false,
                            route = audioRouting.detectPreferredInput(settings.preferEarbudsMic),
                            audioFilePath = null,
                            transcriptionEngine = "Wake Phrase + SpeechRecognizer",
                        )
                        if (settings.pauseMusicOnCapture) {
                            musicFocus.releaseAndResumeIfNeeded(settings.autoResumeMusicAfterCapture)
                        }
                        scheduleWakeRestart(delayMs = 550L)
                    } else {
                        triggerDictationWindow(fromEarbudButton = false)
                    }
                } else {
                    scheduleWakeRestart(delayMs = 220L)
                }
            }

            override fun onError(error: Int) {
                isListeningCycleActive = false
                val backoff = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1100L else 400L
                scheduleWakeRestart(delayMs = backoff)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        runCatching { recognizer.startListening(intent) }.onFailure {
            isListeningCycleActive = false
            scheduleWakeRestart(delayMs = 1500L)
        }
    }

    private fun triggerDictationWindow(fromEarbudButton: Boolean) {
        mainHandler.post {
            if (!isServiceRunning) isServiceRunning = true
            isCapturingDictation = true
            speechRecognizer?.destroy()
            speechRecognizer = null
            isListeningCycleActive = false

            val settings = app.settingsStore.settings.value
            if (settings.pauseMusicOnCapture) {
                musicFocus.pauseMusicForCapture()
            }
            playConfirmationFeedback()

            val hasCloudKey = settings.geminiApiKey.isNotBlank() ||
                (settings.openAiSttApiKey.isNotBlank() && settings.openAiSttBaseUrl.isNotBlank())
            val useCloudPrimary = settings.cloudTranscriptionPrimary && hasCloudKey

            if (useCloudPrimary) {
                serviceScope.launch {
                    if (settings.pauseMusicOnCapture) delay(180L)
                    val route = audioRouting.activateVoiceRouteAsync(
                        settings.preferEarbudsMic && settings.cloudEarbudRoutingPrimary,
                    )
                    audioRouting.registerDeviceDisconnectWatch {
                        val stopped = wavRecorder.stop()
                        finishCloudCapture(stopped, route, fromEarbudButton)
                    }

                    VoiceWakeStateBus.update {
                        it.copy(
                            mode = VoiceWakeMode.CAPTURING_THOUGHT,
                            activeAudioRoute = route.deviceName,
                            isExternalHeadset = route.isExternalHeadset,
                            statusMessage = "Recording raw WAV on ${route.deviceName}...",
                        )
                    }
                    updateNotification(
                        title = "Speak your thought now",
                        subtitle = "Recording raw WAV on ${route.deviceName}",
                    )

                    val audioSource = AudioWavRecorder.resolveAudioSource(route.isBluetoothRouted)
                    runCatching {
                        wavRecorder.start(
                            audioSource = audioSource,
                            autoStopOnSilence = true,
                            maxDurationMs = 60_000L,
                            onAutoStopped = { savedFile ->
                                finishCloudCapture(savedFile, route, fromEarbudButton)
                            },
                        )
                    }.onFailure {
                        releaseAfterCapture()
                        mainHandler.post { launchFallbackDictationRecognizer(fromEarbudButton) }
                    }
                }
            } else {
                launchFallbackDictationRecognizer(fromEarbudButton)
            }
        }
    }

    private fun finishCloudCapture(
        wavFile: File?,
        route: AudioInputRoute,
        fromEarbudButton: Boolean,
    ) {
        releaseAfterCapture()
        val settings = app.settingsStore.settings.value
        if (wavFile == null) {
            isCapturingDictation = false
            scheduleWakeRestart(delayMs = 500L)
            return
        }

        serviceScope.launch {
            val res = cloudTranscriber.transcribeWav(
                wavFile = wavFile,
                geminiApiKey = settings.geminiApiKey,
                geminiSttModel = settings.geminiSttModel,
                geminiFallbackModel = settings.geminiModel,
                openAiBaseUrl = settings.openAiSttBaseUrl,
                openAiApiKey = settings.openAiSttApiKey,
                openAiModel = settings.openAiSttModel,
            )
            res.fold(
                onSuccess = { cloud ->
                    saveCapturedThought(
                        text = cloud.text,
                        triggeredByEarbud = fromEarbudButton,
                        route = route,
                        audioFilePath = wavFile.absolutePath,
                        transcriptionEngine = "${cloud.engine} (${cloud.model})",
                    )
                },
                onFailure = {
                    saveCapturedThought(
                        text = "Voice note recorded (${wavFile.name}) — tap to play raw WAV or edit",
                        triggeredByEarbud = fromEarbudButton,
                        route = route,
                        audioFilePath = wavFile.absolutePath,
                        transcriptionEngine = "Raw WAV Saved (Cloud Retry Needed)",
                    )
                },
            )
            isCapturingDictation = false
            scheduleWakeRestart(delayMs = 500L)
        }
    }

    private fun launchFallbackDictationRecognizer(fromEarbudButton: Boolean) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            releaseAfterCapture()
            isCapturingDictation = false
            openQuickCaptureOverlay(fromEarbudButton)
            return
        }

        val settings = app.settingsStore.settings.value
        val route = audioRouting.activateVoiceRoute(settings.preferEarbudsMic)
        VoiceWakeStateBus.update {
            it.copy(
                mode = VoiceWakeMode.CAPTURING_THOUGHT,
                activeAudioRoute = route.deviceName,
                isExternalHeadset = route.isExternalHeadset,
                statusMessage = "Recording fallback dictation on ${route.deviceName}...",
            )
        }

        speechRecognizer?.destroy()
        val recognizer = createBestSpeechRecognizer()
        speechRecognizer = recognizer
        isListeningCycleActive = true

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {
                val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (p.isNotBlank()) VoiceWakeStateBus.update { it.copy(lastHeardSnippet = p) }
            }

            override fun onResults(results: Bundle?) {
                isListeningCycleActive = false
                isCapturingDictation = false
                releaseAfterCapture()
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (spoken.isNotBlank()) {
                    saveCapturedThought(
                        text = spoken,
                        triggeredByEarbud = fromEarbudButton,
                        route = route,
                        audioFilePath = null,
                        transcriptionEngine = "Android SpeechRecognizer Fallback",
                    )
                }
                scheduleWakeRestart(delayMs = 500L)
            }

            override fun onError(error: Int) {
                isListeningCycleActive = false
                isCapturingDictation = false
                releaseAfterCapture()
                scheduleWakeRestart(delayMs = 700L)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        runCatching { recognizer.startListening(intent) }.onFailure {
            isListeningCycleActive = false
            isCapturingDictation = false
            releaseAfterCapture()
            scheduleWakeRestart(delayMs = 1500L)
        }
    }

    private fun releaseAfterCapture() {
        val settings = app.settingsStore.settings.value
        audioRouting.releaseVoiceRoute()
        if (settings.pauseMusicOnCapture) {
            musicFocus.releaseAndResumeIfNeeded(settings.autoResumeMusicAfterCapture)
        }
    }

    private fun createBestSpeechRecognizer(): SpeechRecognizer {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) {
            return SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        }
        return SpeechRecognizer.createSpeechRecognizer(this)
    }

    private fun scheduleWakeRestart(delayMs: Long) {
        if (!isServiceRunning) return
        mainHandler.postDelayed({ startWakeListeningLoop() }, delayMs)
    }

    private fun saveCapturedThought(
        text: String,
        triggeredByEarbud: Boolean,
        route: AudioInputRoute,
        audioFilePath: String?,
        transcriptionEngine: String?,
    ) {
        val source = if (triggeredByEarbud || route.isExternalHeadset) {
            CaptureSource.EARBUD
        } else {
            CaptureSource.VOICE_WAKE
        }
        serviceScope.launch {
            val saved = app.repository.captureThought(
                rawText = text,
                source = source,
                audioDeviceName = route.deviceName,
                audioFilePath = audioFilePath,
                transcriptionEngine = transcriptionEngine,
            )
            val summary = "${saved.entry.bucket.displayName}: ${saved.entry.rawText.take(64)}"
            VoiceWakeStateBus.update {
                it.copy(
                    lastSavedSummary = summary,
                    statusMessage = "Saved & classified -> ${saved.entry.bucket.displayName}",
                )
            }
            postConfirmationNotification(saved.entry.bucket.displayName, saved.entry.rawText)
            updateNotification(
                title = "Listening for \"${app.settingsStore.settings.value.wakePhrase}\"",
                subtitle = "Last saved: ${saved.entry.bucket.displayName}",
            )
        }
    }

    private fun openQuickCaptureOverlay(fromEarbudButton: Boolean) {
        val source = if (fromEarbudButton) CaptureSource.EARBUD else CaptureSource.VOICE_WAKE
        val intent = QuickCaptureActivity.createIntent(this, source, startVoiceImmediately = true).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun playConfirmationFeedback() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 140)
            mainHandler.postDelayed({ tone.release() }, 250L)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Vibrator::class.java)
                v?.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    private fun buildServiceNotification(title: String, subtitle: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val captureNowIntent = PendingIntent.getActivity(
            this,
            11,
            QuickCaptureActivity.createIntent(this, CaptureSource.VOICE_WAKE, startVoiceImmediately = true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            12,
            Intent(this, VoiceWakeService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, ScatterMasterApp.CHANNEL_VOICE_WAKE)
            .setSmallIcon(R.drawable.ic_quick_capture_tile)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(R.drawable.ic_quick_capture_tile, "Quick Capture", captureNowIntent)
            .addAction(0, "Pause", stopIntent)
            .build()
    }

    private fun updateNotification(title: String, subtitle: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildServiceNotification(title, subtitle))
    }

    private fun postConfirmationNotification(bucketName: String, text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            this,
            20,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, ScatterMasterApp.CHANNEL_CAPTURE_FEEDBACK)
            .setSmallIcon(R.drawable.ic_quick_capture_tile)
            .setContentTitle("Captured -> $bucketName")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        manager.notify(CONFIRM_NOTIFICATION_ID, notification)
    }

    private fun stopSelfCompletely() {
        isServiceRunning = false
        isCapturingDictation = false
        isListeningCycleActive = false
        mainHandler.removeCallbacksAndMessages(null)
        if (wavRecorder.isRecording) wavRecorder.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        releaseAfterCapture()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        app.settingsStore.update { it.copy(voiceWakeEnabled = false) }
        VoiceWakeStateBus.update {
            it.copy(
                mode = VoiceWakeMode.STOPPED,
                statusMessage = "Hands-free voice wake is off",
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        mainHandler.removeCallbacksAndMessages(null)
        if (wavRecorder.isRecording) wavRecorder.cancel()
        speechRecognizer?.destroy()
        mediaSession?.release()
        releaseAfterCapture()
        wakeLock?.let { if (it.isHeld) it.release() }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.scattermaster.app.action.START_VOICE_WAKE"
        const val ACTION_STOP = "com.scattermaster.app.action.STOP_VOICE_WAKE"
        const val ACTION_TRIGGER_CAPTURE_NOW = "com.scattermaster.app.action.TRIGGER_CAPTURE_NOW"
        private const val NOTIFICATION_ID = 4101
        private const val CONFIRM_NOTIFICATION_ID = 4102

        fun start(context: Context) {
            val intent = Intent(context, VoiceWakeService::class.java).apply { action = ACTION_START }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, VoiceWakeService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }
}
