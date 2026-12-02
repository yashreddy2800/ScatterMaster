package com.scattermaster.app.capture

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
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
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import com.scattermaster.app.MainActivity
import com.scattermaster.app.R
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.ai.CloudAudioTranscriber
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.model.WakeListenMode
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.stt.KwsCrashGuard
import com.scattermaster.app.stt.LocalModelCatalog
import com.scattermaster.app.stt.LocalModelKind
import com.scattermaster.app.stt.LocalModelManager
import com.scattermaster.app.stt.LocalSpeechEngine
import com.scattermaster.app.stt.SherpaKwsCatalog
import com.scattermaster.app.stt.SherpaKwsInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class VoiceWakeMode {
    STOPPED,
    LISTENING_FOR_WAKE,
    CAPTURING_THOUGHT,
    PAUSED_WAITING_BT_OR_SCREEN,
    UNAVAILABLE,
}

data class VoiceWakeUiState(
    val mode: VoiceWakeMode = VoiceWakeMode.STOPPED,
    val activeAudioRoute: String = "Phone Mic",
    val isExternalHeadset: Boolean = false,
    val lastHeardSnippet: String = "",
    val lastSavedSummary: String = "",
    val statusMessage: String = "Hands-free voice wake is off",
    val timedSessionMinutesLeft: Int = 0,
    val kwsModelReady: Boolean = false,
)

object VoiceWakeStateBus {
    private val _state = MutableStateFlow(VoiceWakeUiState())
    val state: StateFlow<VoiceWakeUiState> = _state.asStateFlow()

    fun update(transform: (VoiceWakeUiState) -> VoiceWakeUiState) {
        _state.value = transform(_state.value)
    }
}

/**
 * Battery-safe hands-free wake service supporting lock-screen `"Hey Notepad"` / `"Hey Notebook"`
 * via Sherpa-ONNX offline KeywordSpotter (`TIMED_SESSION`, `BLUETOOTH_CONNECTED`, `ALWAYS_ARMED`,
 * or `SCREEN_ON_ONLY`), headless locked-screen WAV capture -> STT -> AI Rewording -> Cross-Ref AI Save,
 * and automatic music pause/resume.
 */
class VoiceWakeService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var audioRouting: AudioRoutingHelper
    private lateinit var musicFocus: MusicFocusController
    private lateinit var wavRecorder: AudioWavRecorder
    private lateinit var kwsInstaller: SherpaKwsInstaller
    private val cloudTranscriber = CloudAudioTranscriber()

    private var speechRecognizer: SpeechRecognizer? = null
    private var kwsEngine: SherpaKwsWakeEngine? = null
    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioManager: AudioManager? = null

    private var isServiceRunning = false
    private var isCapturingDictation = false
    private var isListeningCycleActive = false

    private val app: ScatterMasterApp
        get() = application as ScatterMasterApp

    private val timedTickRunnable = object : Runnable {
        override fun run() {
            if (!isServiceRunning) return
            val s = app.settingsStore.settings.value
            if (s.wakeListenMode == WakeListenMode.TIMED_SESSION && s.timedWakeEndsAtEpochMs > 0L) {
                val remainingMs = s.timedWakeEndsAtEpochMs - System.currentTimeMillis()
                if (remainingMs <= 0L) {
                    app.settingsStore.update { it.copy(timedWakeEndsAtEpochMs = 0L) }
                    stopSelfCompletely()
                    return
                }
                val minsLeft = ((remainingMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
                VoiceWakeStateBus.update { it.copy(timedSessionMinutesLeft = minsLeft) }
                updateServiceNotificationForState()
                mainHandler.postDelayed(this, 30_000L)
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!isServiceRunning) return
            val mode = app.settingsStore.settings.value.wakeListenMode
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (mode == WakeListenMode.SCREEN_ON_ONLY && !isCapturingDictation) {
                        stopWakeDetectors()
                        VoiceWakeStateBus.update {
                            it.copy(
                                mode = VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN,
                                statusMessage = "Paused while screen off (Screen-On mode)",
                            )
                        }
                    }
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    if (!isCapturingDictation && !isListeningCycleActive && kwsEngine == null) {
                        scheduleWakeRestart(220L)
                    }
                }
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            if (isServiceRunning && app.settingsStore.settings.value.wakeListenMode == WakeListenMode.BLUETOOTH_CONNECTED) {
                scheduleWakeRestart(300L)
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (isServiceRunning && app.settingsStore.settings.value.wakeListenMode == WakeListenMode.BLUETOOTH_CONNECTED) {
                val route = audioRouting.detectPreferredInput(true)
                if (!route.isExternalHeadset && !isCapturingDictation) {
                    stopWakeDetectors()
                    VoiceWakeStateBus.update {
                        it.copy(
                            mode = VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN,
                            activeAudioRoute = route.deviceName,
                            isExternalHeadset = false,
                            statusMessage = "Waiting for Bluetooth earbuds to connect (0% mic drain)",
                        )
                    }
                    updateServiceNotificationForState()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioRouting = AudioRoutingHelper(this)
        musicFocus = MusicFocusController(this)
        wavRecorder = AudioWavRecorder(this)
        kwsInstaller = SherpaKwsInstaller(this)
        kwsInstaller.cleanupLegacyIncompatibleDirs()
        KwsCrashGuard.recoverUncleanAbortIfAny(this)
        audioManager = getSystemService(AudioManager::class.java)
        setupMediaSession()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, filter)
        audioManager?.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelfCompletely()
                return START_NOT_STICKY
            }
            ACTION_TRIGGER_CAPTURE_NOW -> {
                isServiceRunning = true
                _isRunning.value = true
                ensureForeground()
                triggerDictationWindow(fromEarbudButton = false)
                return START_STICKY
            }
            ACTION_START_TIMED -> {
                val minutes = intent.getIntExtra(
                    EXTRA_DURATION_MINUTES,
                    app.settingsStore.settings.value.timedWakeDurationMinutes,
                ).coerceIn(10, 180)
                val endsAt = System.currentTimeMillis() + minutes * 60_000L
                app.settingsStore.update {
                    it.copy(
                        voiceWakeEnabled = true,
                        wakeListenMode = WakeListenMode.TIMED_SESSION,
                        timedWakeDurationMinutes = minutes,
                        timedWakeEndsAtEpochMs = endsAt,
                    )
                }
            }
        }

        val abortedModel = KwsCrashGuard.recoverUncleanAbortIfAny(this)
        if (abortedModel != null) {
            Log.e("VoiceWakeService", "Recovered from native KWS abort on $abortedModel; isolating model.")
        }
        val kwsBlocked = KwsCrashGuard.isBlocked(this, SherpaKwsCatalog.MODEL_ID)

        isServiceRunning = true
        _isRunning.value = true
        ensureForeground()
        refreshWakeLock()
        mainHandler.removeCallbacks(timedTickRunnable)
        mainHandler.post(timedTickRunnable)

        serviceScope.launch {
            if (kwsBlocked) {
                VoiceWakeStateBus.update {
                    it.copy(
                        kwsModelReady = false,
                        statusMessage = "Offline lock-screen KWS incompatible on this runtime; using Screen-On wake",
                    )
                }
            } else {
                if (!kwsInstaller.isInstalled()) {
                    VoiceWakeStateBus.update {
                        it.copy(
                            kwsModelReady = false,
                            statusMessage = "Downloading ${SherpaKwsCatalog.ARCHIVE_MB_LABEL} lock-screen KWS wake model...",
                        )
                    }
                    kwsInstaller.installIfNeeded()
                }
                val kwsOk = kwsInstaller.isInstalled() && !KwsCrashGuard.isBlocked(this@VoiceWakeService, SherpaKwsCatalog.MODEL_ID)
                VoiceWakeStateBus.update { it.copy(kwsModelReady = kwsOk) }
            }
            mainHandler.post { startWakeListeningLoop() }
        }
        return if (kwsBlocked || abortedModel != null) START_NOT_STICKY else START_STICKY
    }

    private fun ensureForeground() {
        startForeground(NOTIFICATION_ID, buildCurrentNotification())
    }

    private fun buildCurrentNotification(): Notification {
        val s = app.settingsStore.settings.value
        val subtitle = when (s.wakeListenMode) {
            WakeListenMode.TIMED_SESSION -> {
                val mins = if (s.timedWakeEndsAtEpochMs > System.currentTimeMillis()) {
                    ((s.timedWakeEndsAtEpochMs - System.currentTimeMillis() + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
                } else {
                    s.timedWakeDurationMinutes
                }
                "Timed lock-screen session · ~${mins}m left"
            }
            WakeListenMode.BLUETOOTH_CONNECTED -> "Auto-arms on Bluetooth earbuds · 0% idle drain"
            WakeListenMode.ALWAYS_ARMED -> "24/7 lock-screen KWS active · Auto-resumes music"
            WakeListenMode.SCREEN_ON_ONLY -> "Screen-on only · Pauses when locked"
        }
        return buildServiceNotification(
            title = "Say \"Hey Notepad\" or \"Hey Notebook\"",
            subtitle = subtitle,
        )
    }

    private fun updateServiceNotificationForState() {
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildCurrentNotification())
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
        val s = app.settingsStore.settings.value
        val needsLockScreenWake = when (s.wakeListenMode) {
            WakeListenMode.TIMED_SESSION -> true
            WakeListenMode.ALWAYS_ARMED -> true
            WakeListenMode.BLUETOOTH_CONNECTED -> audioRouting.detectPreferredInput(true).isExternalHeadset
            WakeListenMode.SCREEN_ON_ONLY -> s.keepCpuAwakeForVoice
        }

        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null

        if (needsLockScreenWake) {
            val pm = getSystemService(PowerManager::class.java)
            val holdMs = if (s.wakeListenMode == WakeListenMode.TIMED_SESSION) {
                ((s.timedWakeDurationMinutes + 5) * 60_000L).coerceAtMost(4 * 60 * 60_000L)
            } else {
                6 * 60 * 60_000L
            }
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScatterMaster::LockScreenWake")?.apply {
                acquire(holdMs)
            }
        }
    }

    private fun startWakeListeningLoop() {
        if (!isServiceRunning || isCapturingDictation || isListeningCycleActive || kwsEngine?.isRunning() == true) return

        val settings = app.settingsStore.settings.value
        val pm = getSystemService(PowerManager::class.java)
        val route = audioRouting.detectPreferredInput(settings.preferEarbudsMic)

        when (settings.wakeListenMode) {
            WakeListenMode.SCREEN_ON_ONLY -> {
                if (pm != null && !pm.isInteractive) {
                    VoiceWakeStateBus.update {
                        it.copy(
                            mode = VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN,
                            statusMessage = "Paused while screen off (Screen-On Only mode)",
                        )
                    }
                    return
                }
            }
            WakeListenMode.BLUETOOTH_CONNECTED -> {
                if (!route.isExternalHeadset) {
                    VoiceWakeStateBus.update {
                        it.copy(
                            mode = VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN,
                            activeAudioRoute = route.deviceName,
                            isExternalHeadset = false,
                            statusMessage = "Waiting for Bluetooth earbuds to connect (0% idle drain)",
                        )
                    }
                    updateServiceNotificationForState()
                    return
                }
            }
            WakeListenMode.TIMED_SESSION -> {
                if (settings.timedWakeEndsAtEpochMs in 1..System.currentTimeMillis()) {
                    app.settingsStore.update { it.copy(timedWakeEndsAtEpochMs = 0L) }
                    stopSelfCompletely()
                    return
                }
            }
            WakeListenMode.ALWAYS_ARMED -> Unit
        }

        val kwsBlocked = KwsCrashGuard.isBlocked(this, SherpaKwsCatalog.MODEL_ID)
        val kwsAllowed = !kwsBlocked && kwsInstaller.isInstalled()
        if (kwsAllowed) {
            launchKwsEngine(settings, route)
        } else if (pm == null || pm.isInteractive) {
            mainHandler.post { launchFallbackWakeRecognizer(settings, route) }
        } else {
            VoiceWakeStateBus.update {
                it.copy(
                    mode = VoiceWakeMode.UNAVAILABLE,
                    kwsModelReady = false,
                    statusMessage = if (kwsBlocked) {
                        "Offline KWS incompatible on this ONNX runtime; Screen-On wake still active."
                    } else {
                        "Install the ${SherpaKwsCatalog.ARCHIVE_MB_LABEL} KWS model in Wake Settings to listen on lock screen."
                    },
                )
            }
        }
    }

    private fun launchKwsEngine(settings: AppSettings, route: AudioInputRoute) {
        if (KwsCrashGuard.isBlocked(this, SherpaKwsCatalog.MODEL_ID)) {
            val pm = getSystemService(PowerManager::class.java)
            if (pm == null || pm.isInteractive) {
                mainHandler.post { launchFallbackWakeRecognizer(settings, route) }
            } else {
                VoiceWakeStateBus.update {
                    it.copy(
                        mode = VoiceWakeMode.UNAVAILABLE,
                        kwsModelReady = false,
                        statusMessage = "Offline KWS incompatible on this ONNX runtime; Screen-On wake still active.",
                    )
                }
            }
            return
        }
        stopWakeDetectors()
        refreshWakeLock()
        val phrases = listOf(settings.wakePhrase, "hey notepad", "hey notebook").distinct()
        VoiceWakeStateBus.update {
            it.copy(
                mode = VoiceWakeMode.LISTENING_FOR_WAKE,
                activeAudioRoute = route.deviceName,
                isExternalHeadset = route.isExternalHeadset,
                kwsModelReady = true,
                statusMessage = "Lock-screen KWS listening for \"Hey Notepad\" / \"Hey Notebook\" via ${route.deviceName}",
            )
        }
        val engine = SherpaKwsWakeEngine(
            modelDir = kwsInstaller.modelDir(),
            phrases = phrases,
            onBeforeNativeInit = { KwsCrashGuard.markPendingDecode(this, SherpaKwsCatalog.MODEL_ID) },
            onDecodeHealthy = { KwsCrashGuard.markVerified(this, SherpaKwsCatalog.MODEL_ID) },
            onCleanShutdown = { KwsCrashGuard.clearPending(this) },
            onWakeDetected = { matched ->
                VoiceWakeStateBus.update { it.copy(lastHeardSnippet = matched) }
                triggerDictationWindow(fromEarbudButton = false)
            },
            onEngineError = { err ->
                VoiceWakeStateBus.update {
                    it.copy(mode = VoiceWakeMode.UNAVAILABLE, statusMessage = "KWS error: $err")
                }
                scheduleWakeRestart(2000L)
            },
        )
        kwsEngine = engine
        engine.start()
    }

    private fun launchFallbackWakeRecognizer(settings: AppSettings, route: AudioInputRoute) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        speechRecognizer?.destroy()
        val recognizer = createBestSpeechRecognizer()
        speechRecognizer = recognizer
        isListeningCycleActive = true

        VoiceWakeStateBus.update {
            it.copy(
                mode = VoiceWakeMode.LISTENING_FOR_WAKE,
                activeAudioRoute = route.deviceName,
                isExternalHeadset = route.isExternalHeadset,
                statusMessage = "Screen-on listening for \"${settings.wakePhrase}\" (${route.deviceName})",
            )
        }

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
                val match = WakePhraseMatcher.match(partial, settings.wakePhrase)
                if (match.matched && match.trailingThought.isBlank()) {
                    triggerDictationWindow(fromEarbudButton = false)
                }
            }

            override fun onResults(results: Bundle?) {
                isListeningCycleActive = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (spoken.isNotEmpty()) VoiceWakeStateBus.update { it.copy(lastHeardSnippet = spoken) }
                val match = WakePhraseMatcher.match(spoken, settings.wakePhrase)
                if (match.matched) {
                    if (match.trailingThought.isNotBlank()) {
                        playConfirmationFeedback()
                        openQuickCaptureOverlay(fromEarbudButton = false, prefill = match.trailingThought)
                    } else {
                        triggerDictationWindow(fromEarbudButton = false)
                    }
                } else {
                    scheduleWakeRestart(220L)
                }
            }

            override fun onError(error: Int) {
                isListeningCycleActive = false
                val backoff = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1100L else 400L
                scheduleWakeRestart(backoff)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        runCatching { recognizer.startListening(intent) }.onFailure {
            isListeningCycleActive = false
            scheduleWakeRestart(1500L)
        }
    }

    private fun triggerDictationWindow(fromEarbudButton: Boolean) {
        mainHandler.post {
            if (!isServiceRunning) isServiceRunning = true
            stopWakeDetectors()
            playConfirmationFeedback()

            val km = getSystemService(KeyguardManager::class.java)
            val pm = getSystemService(PowerManager::class.java)
            val lockedOrDark = km?.isKeyguardLocked == true || pm?.isInteractive == false

            if (lockedOrDark) {
                // Screen is locked (shower/dishes): record headlessly inside the service without waiting for unlock!
                startHeadlessLockedScreenDictation(fromEarbudButton)
            } else {
                openQuickCaptureOverlay(fromEarbudButton)
            }
        }
    }

    private fun startHeadlessLockedScreenDictation(fromEarbudButton: Boolean) {
        if (isCapturingDictation) return
        isCapturingDictation = true
        val settings = app.settingsStore.settings.value

        serviceScope.launch {
            if (settings.pauseMusicOnCapture) {
                musicFocus.pauseMusicForCapture()
            }
            val preferEarbuds = settings.preferEarbudsMic && settings.cloudEarbudRoutingPrimary
            val route = audioRouting.activateVoiceRouteAsync(preferEarbuds)

            VoiceWakeStateBus.update {
                it.copy(
                    mode = VoiceWakeMode.CAPTURING_THOUGHT,
                    activeAudioRoute = route.deviceName,
                    isExternalHeadset = route.isExternalHeadset,
                    statusMessage = "Lock-screen recording via ${route.deviceName} — speak freely...",
                )
            }
            updateNotification(
                title = "Recording thought on lock screen...",
                subtitle = "Stops automatically on silence after speech",
            )

            val source = AudioWavRecorder.resolveAudioSource(route.isBluetoothRouted)
            runCatching {
                wavRecorder.start(
                    audioSource = source,
                    autoStopOnSilence = true,
                    maxDurationMs = 90_000L,
                    onAutoStopped = { savedWav ->
                        finishHeadlessLockCapture(savedWav, route, fromEarbudButton)
                    },
                )
            }.onFailure {
                releaseAfterCapture()
                isCapturingDictation = false
                scheduleWakeRestart(1000L)
            }
        }
    }

    private fun finishHeadlessLockCapture(
        wavFile: File?,
        route: AudioInputRoute,
        fromEarbudButton: Boolean,
    ) {
        releaseAfterCapture()
        val settings = app.settingsStore.settings.value
        if (wavFile == null || wavFile.length() <= 16_000L) {
            wavFile?.delete()
            isCapturingDictation = false
            updateServiceNotificationForState()
            scheduleWakeRestart(500L)
            return
        }

        serviceScope.launch {
            var rawText = ""
            var sttLabel = "Raw WAV Saved"

            val localSpec = LocalModelCatalog.CURATED_MODELS
                .plus(com.scattermaster.app.stt.DynamicModelCatalogFetcher.loadCached(this@VoiceWakeService))
                .firstOrNull { it.id == settings.selectedLocalSttModelId }
            val localMgr = LocalModelManager(this@VoiceWakeService)

            if (settings.transcriptionMode == TranscriptionMode.LOCAL_SHERPA &&
                localSpec != null &&
                localSpec.kind != LocalModelKind.NATIVE_SPEECH_RECOGNIZER &&
                localMgr.isInstalled(localSpec)
            ) {
                val res = runCatching {
                    LocalSpeechEngine.transcribeWav(
                        spec = localSpec,
                        modelDir = localMgr.modelDir(localSpec.id),
                        wavFile = wavFile,
                        context = this@VoiceWakeService,
                        picovoiceAccessKey = settings.picovoiceAccessKey,
                    )
                }.getOrDefault("")
                if (res.isNotBlank()) {
                    rawText = WakePhraseMatcher.stripTrailingStopPhrase(res, settings.stopPhrase)
                    sttLabel = "${localSpec.name} (Lock-Screen)"
                }
            } else if (settings.transcriptionApiKey.isNotBlank()) {
                val res = cloudTranscriber.transcribeWithSingleKey(
                    wavFile = wavFile,
                    apiKey = settings.transcriptionApiKey,
                    verifiedProvider = settings.transcriptionDetectedProvider,
                    verifiedModel = settings.transcriptionDetectedModel,
                )
                res.onSuccess { cloud ->
                    rawText = WakePhraseMatcher.stripTrailingStopPhrase(cloud.text, settings.stopPhrase)
                    sttLabel = "${cloud.engine} (${cloud.model})"
                }
            }

            if (rawText.isBlank()) {
                saveCapturedThought(
                    text = "Lock-screen voice note (${wavFile.name}) — tap to transcribe or play WAV",
                    triggeredByEarbud = fromEarbudButton,
                    route = route,
                    audioFilePath = wavFile.absolutePath,
                    transcriptionEngine = "Raw WAV Saved (Cloud Retry Needed)",
                )
            } else {
                val polished = app.rewordingEngine.polish(
                    context = this@VoiceWakeService,
                    rawText = rawText,
                    settings = settings,
                )
                saveCapturedThought(
                    text = polished.polishedText,
                    triggeredByEarbud = fromEarbudButton,
                    route = route,
                    audioFilePath = wavFile.absolutePath,
                    transcriptionEngine = sttLabel,
                )
            }
            isCapturingDictation = false
            updateServiceNotificationForState()
            scheduleWakeRestart(550L)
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

    private fun stopWakeDetectors() {
        kwsEngine?.stop()
        kwsEngine = null
        speechRecognizer?.destroy()
        speechRecognizer = null
        isListeningCycleActive = false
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
        val source = if (triggeredByEarbud || route.isExternalHeadset) CaptureSource.EARBUD else CaptureSource.VOICE_WAKE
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
        }
    }

    private fun openQuickCaptureOverlay(fromEarbudButton: Boolean, prefill: String? = null) {
        val source = if (fromEarbudButton) CaptureSource.EARBUD else CaptureSource.VOICE_WAKE
        val intent = QuickCaptureActivity.createIntent(
            context = this,
            source = source,
            startVoiceImmediately = prefill.isNullOrBlank(),
            prefillText = prefill,
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(intent)
        scheduleWakeRestart(delayMs = 8000L)
    }

    private fun playConfirmationFeedback() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 58)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 150)
            mainHandler.postDelayed({ tone.release() }, 280L)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
                    ?.vibrate(VibrationEffect.createOneShot(50L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
                    ?.vibrate(VibrationEffect.createOneShot(50L, VibrationEffect.DEFAULT_AMPLITUDE))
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
            .addAction(0, "Stop Early", stopIntent)
            .build()
    }

    private fun updateNotification(title: String, subtitle: String) {
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, buildServiceNotification(title, subtitle))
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
            .setContentTitle("Saved on Lock Screen -> $bucketName")
            .setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        manager.notify(CONFIRM_NOTIFICATION_ID, notification)
    }

    private fun stopSelfCompletely() {
        isServiceRunning = false
        _isRunning.value = false
        isCapturingDictation = false
        mainHandler.removeCallbacksAndMessages(null)
        stopWakeDetectors()
        if (wavRecorder.isRecording) wavRecorder.cancel()
        releaseAfterCapture()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        app.settingsStore.update { it.copy(voiceWakeEnabled = false, timedWakeEndsAtEpochMs = 0L) }
        VoiceWakeStateBus.update {
            it.copy(
                mode = VoiceWakeMode.STOPPED,
                timedSessionMinutesLeft = 0,
                statusMessage = "Hands-free voice wake is off",
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        _isRunning.value = false
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
        mainHandler.removeCallbacksAndMessages(null)
        stopWakeDetectors()
        if (wavRecorder.isRecording) wavRecorder.cancel()
        mediaSession?.release()
        releaseAfterCapture()
        wakeLock?.let { if (it.isHeld) it.release() }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.scattermaster.app.action.START_VOICE_WAKE"
        const val ACTION_START_TIMED = "com.scattermaster.app.action.START_TIMED_WAKE"
        const val ACTION_STOP = "com.scattermaster.app.action.STOP_VOICE_WAKE"
        const val ACTION_TRIGGER_CAPTURE_NOW = "com.scattermaster.app.action.TRIGGER_CAPTURE_NOW"
        const val EXTRA_DURATION_MINUTES = "extra_duration_minutes"
        private const val NOTIFICATION_ID = 4101
        private const val CONFIRM_NOTIFICATION_ID = 4102

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, VoiceWakeService::class.java).apply { action = ACTION_START }
            context.startForegroundService(intent)
        }

        fun startTimedSession(context: Context, durationMinutes: Int) {
            val intent = Intent(context, VoiceWakeService::class.java).apply {
                action = ACTION_START_TIMED
                putExtra(EXTRA_DURATION_MINUTES, durationMinutes)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, VoiceWakeService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }
}
