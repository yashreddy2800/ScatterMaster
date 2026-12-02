package com.scattermaster.app.capture

import android.app.ActivityOptions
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
import android.os.BatteryManager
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

enum class VoiceWakeMode {
    STOPPED,
    LISTENING_FOR_WAKE,
    CAPTURING_THOUGHT,
    PAUSED_WAITING_BT_OR_SCREEN,
    UNAVAILABLE,
}

enum class BatteryStrainLevel(val label: String) {
    REST("Rest (0%)"),
    LOW("Low (<1%/hr)"),
    MODERATE("Moderate (~1-3%/hr)"),
    HIGH("High (>3%/hr)"),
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
    val activeWakeEngineName: String = "None",
    val micLevel: Float = 0f,
    val batteryStrainLevel: BatteryStrainLevel = BatteryStrainLevel.REST,
    val batteryStrainDetail: String = "Microphone idle — 0% listener battery drain",
    val asrDutyCyclePct: Int = 0,
    val batteryCurrentMa: Int? = null,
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
    private var vadAsrEngine: VadStreamingAsrWakeEngine? = null
    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioManager: AudioManager? = null

    private var isServiceRunning = false
    @Volatile private var isCapturingDictation = false
    private var isListeningCycleActive = false
    private val wakeTriggerLatch = AtomicBoolean(false)
    @Volatile private var lastWakeOrCloseEpochMs: Long = 0L
    private var pendingRestartRunnable: Runnable? = null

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
                    if (!isCapturingDictation && !isListeningCycleActive && vadAsrEngine == null) {
                        scheduleWakeRestart(220L)
                    }
                }
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            val s = app.settingsStore.settings.value
            if (isServiceRunning && !isCapturingDictation &&
                (s.wakeListenMode == WakeListenMode.BLUETOOTH_CONNECTED || s.preferEarbudsMic)
            ) {
                stopWakeDetectors()
                scheduleWakeRestart(350L)
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            val s = app.settingsStore.settings.value
            if (isServiceRunning && (s.wakeListenMode == WakeListenMode.BLUETOOTH_CONNECTED || s.autoDisconnectOnBluetoothOff)) {
                val route = audioRouting.detectPreferredInput(true)
                if (!route.isExternalHeadset && !isCapturingDictation) {
                    handleBluetoothDisconnected(route.deviceName)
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
            ACTION_BLUETOOTH_DISCONNECTED -> {
                if (isServiceRunning && !isCapturingDictation) {
                    val route = audioRouting.detectPreferredInput(true)
                    if (!route.isExternalHeadset) {
                        handleBluetoothDisconnected(route.deviceName)
                    }
                }
                return START_STICKY
            }
            ACTION_REAPPLY_SETTINGS -> {
                if (isServiceRunning && !isCapturingDictation) {
                    stopWakeDetectors()
                    refreshWakeLock()
                    updateServiceNotificationForState()
                    scheduleWakeRestart(220L)
                }
                return START_STICKY
            }
            ACTION_START_BLUETOOTH_AUTO -> {
                app.settingsStore.update { s ->
                    s.copy(
                        voiceWakeEnabled = true,
                        wakeListenMode = if (s.wakeListenMode == WakeListenMode.SCREEN_ON_ONLY) {
                            WakeListenMode.BLUETOOTH_CONNECTED
                        } else {
                            s.wakeListenMode
                        },
                    )
                }
            }
            ACTION_RESUME_WAKE_IF_ENABLED -> {
                if (isServiceRunning) {
                    isCapturingDictation = false
                    wakeTriggerLatch.set(false)
                    lastWakeOrCloseEpochMs = System.currentTimeMillis()
                    scheduleWakeRestart(1400L)
                }
                return START_NOT_STICKY
            }
            ACTION_TEST_CUE -> {
                val testStop = intent.getBooleanExtra(EXTRA_TEST_IS_STOP, false)
                val s = app.settingsStore.settings.value
                if (isServiceRunning && !isCapturingDictation) {
                    stopWakeDetectors()
                    serviceScope.launch {
                        delay(85L)
                        HapticFeedbackHelper.playCueAndWait(this@VoiceWakeService, s, isStop = testStop)
                        delay(120L)
                        mainHandler.post { if (isServiceRunning && !isCapturingDictation) scheduleWakeRestart(80L) }
                    }
                } else {
                    serviceScope.launch {
                        HapticFeedbackHelper.playCueAndWait(this@VoiceWakeService, s, isStop = testStop)
                    }
                }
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
        isCapturingDictation = false
        wakeTriggerLatch.set(false)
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

    private fun handleBluetoothDisconnected(fallbackDeviceName: String) {
        stopWakeDetectors()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        VoiceWakeStateBus.update {
            it.copy(
                mode = VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN,
                activeAudioRoute = fallbackDeviceName,
                isExternalHeadset = false,
                activeWakeEngineName = "Paused (Bluetooth Off)",
                micLevel = 0f,
                batteryStrainLevel = BatteryStrainLevel.REST,
                batteryStrainDetail = "Bluetooth disconnected — mic released (0% drain)",
                asrDutyCyclePct = 0,
                statusMessage = "Bluetooth turned off — wake paused cleanly to save battery",
            )
        }
        updateServiceNotificationForState()
    }

    private fun startWakeListeningLoop() {
        if (
            !isServiceRunning ||
            isCapturingDictation ||
            isListeningCycleActive ||
            vadAsrEngine?.isRunning() == true
        ) return

        val settings = app.settingsStore.settings.value
        val pm = getSystemService(PowerManager::class.java)
        val route = audioRouting.detectPreferredInput(settings.preferEarbudsMic)

        when (settings.wakeListenMode) {
            WakeListenMode.SCREEN_ON_ONLY -> {
                if (pm != null && !pm.isInteractive) {
                    VoiceWakeStateBus.update {
                        it.copy(
                            mode = VoiceWakeMode.PAUSED_WAITING_BT_OR_SCREEN,
                            activeWakeEngineName = "Paused (Screen Off)",
                            micLevel = 0f,
                            batteryStrainLevel = BatteryStrainLevel.REST,
                            batteryStrainDetail = "Screen off — mic paused (0% drain)",
                            statusMessage = "Paused while screen off (Screen-On Only mode)",
                        )
                    }
                    return
                }
            }
            WakeListenMode.BLUETOOTH_CONNECTED -> {
                if (!route.isExternalHeadset) {
                    handleBluetoothDisconnected(route.deviceName)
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

        val streamingSpec = findInstalledStreamingSpec(settings)
        if (streamingSpec != null) {
            launchVadStreamingAsrEngine(settings, route, streamingSpec)
        } else {
            VoiceWakeStateBus.update {
                it.copy(
                    mode = VoiceWakeMode.UNAVAILABLE,
                    kwsModelReady = false,
                    activeWakeEngineName = "Needs Local Streaming Model",
                    micLevel = 0f,
                    batteryStrainLevel = BatteryStrainLevel.REST,
                    batteryStrainDetail = "Install Kroko EN streaming model in Engines to arm voice wake",
                    statusMessage = "Install Kroko EN (Local On-Device STT) in Engines tab to enable wake",
                )
            }
        }
    }

    private fun findInstalledStreamingSpec(settings: AppSettings): com.scattermaster.app.stt.LocalModelSpec? {
        val mgr = LocalModelManager(this)
        val cached = com.scattermaster.app.stt.DynamicModelCatalogFetcher.loadCached(this)
        val candidates = LocalModelCatalog.CURATED_MODELS + cached
        val preferred = candidates.firstOrNull {
            it.id == settings.selectedLocalSttModelId && it.trueStreaming && mgr.isInstalled(it)
        }
        if (preferred != null) return preferred
        return candidates.firstOrNull {
            it.trueStreaming &&
                it.kind != LocalModelKind.NATIVE_SPEECH_RECOGNIZER &&
                mgr.isInstalled(it)
        }
    }

    private fun launchVadStreamingAsrEngine(
        settings: AppSettings,
        route: AudioInputRoute,
        spec: com.scattermaster.app.stt.LocalModelSpec,
    ) {
        stopWakeDetectors()
        refreshWakeLock()
        val mgr = LocalModelManager(this)
        updateBatteryStrainMetrics(dutyCycleRatio = 0f, route = route, scoActive = settings.useBluetoothScoForWakeMic)
        VoiceWakeStateBus.update {
            it.copy(
                mode = VoiceWakeMode.LISTENING_FOR_WAKE,
                activeAudioRoute = route.deviceName,
                isExternalHeadset = route.isExternalHeadset,
                kwsModelReady = true,
                activeWakeEngineName = "VAD + ${spec.name}",
                statusMessage = "Listening for \"${settings.wakePhrase}\" via ${route.deviceName}",
            )
        }
        val engine = VadStreamingAsrWakeEngine(
            modelSpec = spec,
            modelDir = mgr.modelDir(spec.id),
            wakePhrase = settings.wakePhrase,
            sensitivity = settings.vadSensitivityLevel,
            audioRouting = audioRouting,
            preferEarbudsMic = settings.preferEarbudsMic,
            useBluetoothScoForWake = settings.useBluetoothScoForWakeMic,
            onPcmLevel = { level ->
                VoiceWakeStateBus.update { it.copy(micLevel = level) }
            },
            onDutyCycleUpdate = { ratio, _ ->
                updateBatteryStrainMetrics(
                    dutyCycleRatio = ratio,
                    route = route,
                    scoActive = settings.useBluetoothScoForWakeMic && route.isBluetoothRouted,
                )
            },
            onPartialHeard = { snippet ->
                VoiceWakeStateBus.update { it.copy(lastHeardSnippet = snippet) }
            },
            onWakeDetected = { _ ->
                val now = System.currentTimeMillis()
                if (isCapturingDictation || (now - lastWakeOrCloseEpochMs) < 2200L) return@VadStreamingAsrWakeEngine
                if (!wakeTriggerLatch.compareAndSet(false, true)) return@VadStreamingAsrWakeEngine
                lastWakeOrCloseEpochMs = now
                isCapturingDictation = true
                triggerDictationWindow(fromEarbudButton = route.isExternalHeadset)
            },
            onEngineError = { err ->
                VoiceWakeStateBus.update {
                    it.copy(
                        mode = VoiceWakeMode.UNAVAILABLE,
                        micLevel = 0f,
                        batteryStrainLevel = BatteryStrainLevel.REST,
                        statusMessage = "VAD ASR error: $err",
                    )
                }
                scheduleWakeRestart(1500L)
            },
        )
        vadAsrEngine = engine
        engine.start()
    }

    private fun updateBatteryStrainMetrics(
        dutyCycleRatio: Float,
        route: AudioInputRoute,
        scoActive: Boolean,
    ) {
        val dutyPct = (dutyCycleRatio * 100f).toInt().coerceIn(0, 100)
        val bm = getSystemService(BatteryManager::class.java)
        val rawMicroAmps = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa = rawMicroAmps?.let { v ->
            if (v == Int.MIN_VALUE || v == 0) null else kotlin.math.abs(v / 1000)
        }
        val level = when {
            dutyPct >= 35 || (scoActive && dutyPct >= 18) -> BatteryStrainLevel.HIGH
            dutyPct >= 8 || scoActive -> BatteryStrainLevel.MODERATE
            else -> BatteryStrainLevel.LOW
        }
        val routeTag = if (scoActive) "${route.deviceName} (SCO)" else route.deviceName
        val maNote = currentMa?.let { " · ~${it}mA draw" } ?: ""
        val detail = "ASR decode duty: $dutyPct% on $routeTag$maNote"
        VoiceWakeStateBus.update {
            it.copy(
                batteryStrainLevel = level,
                batteryStrainDetail = detail,
                asrDutyCyclePct = dutyPct,
                batteryCurrentMa = currentMa,
            )
        }
    }

    private fun triggerDictationWindow(fromEarbudButton: Boolean) {
        mainHandler.post {
            if (!isServiceRunning) isServiceRunning = true
            isCapturingDictation = true
            stopWakeDetectors()
            val settings = app.settingsStore.settings.value
            val km = getSystemService(KeyguardManager::class.java)
            val pm = getSystemService(PowerManager::class.java)
            val lockedOrDark = km?.isKeyguardLocked == true || pm?.isInteractive == false

            serviceScope.launch {
                // Give Android AudioRecord / Bluetooth SCO time to tear down back to A2DP stereo before chime.
                delay(160L)
                HapticFeedbackHelper.playCueAndWait(this@VoiceWakeService, settings, isStop = false)
                mainHandler.post {
                    openQuickCaptureOverlay(
                        fromEarbudButton = fromEarbudButton,
                        lockScreenWake = lockedOrDark,
                        startCueAlreadyPlayed = true,
                    )
                }
            }
        }
    }

    private fun startHeadlessLockedScreenDictation(fromEarbudButton: Boolean) {
        if (isCapturingDictation) return
        isCapturingDictation = true
        stopWakeDetectors()
        val settings = app.settingsStore.settings.value

        serviceScope.launch {
            delay(85L)
            HapticFeedbackHelper.playCueAndWait(this@VoiceWakeService, settings, isStop = false)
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
        serviceScope.launch {
            delay(75L)
            HapticFeedbackHelper.playCueAndWait(this@VoiceWakeService, settings, isStop = true)
        }
        if (wavFile == null || wavFile.length() <= 16_000L) {
            wavFile?.delete()
            isCapturingDictation = false
            updateServiceNotificationForState()
            scheduleWakeRestart(600L)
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
                    )
                }.getOrDefault("")
                if (res.isNotBlank()) {
                    rawText = WakePhraseMatcher.stripTrailingStopPhrase(res, settings.stopPhrase)
                    sttLabel = "${localSpec.name} (Lock-Screen)"
                }
            } else if (settings.effectiveTranscriptionKeys().isNotEmpty()) {
                val res = cloudTranscriber.transcribeWithFailover(
                    wavFile = wavFile,
                    keys = settings.effectiveTranscriptionKeys(),
                    verifiedProvider = settings.transcriptionDetectedProvider,
                    verifiedModel = settings.transcriptionDetectedModel,
                )
                res.onSuccess { cloud ->
                    rawText = WakePhraseMatcher.stripTrailingStopPhrase(cloud.text, settings.stopPhrase)
                    sttLabel = "${cloud.engine} (${cloud.model})"
                }
            }

            if (rawText.isBlank()) {
                wavFile.delete()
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
                    rewordPending = !polished.rewordSucceeded,
                    rawUnrewordedText = if (polished.rewordSucceeded) null else rawText,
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
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
        vadAsrEngine?.stop()
        vadAsrEngine = null
        speechRecognizer?.destroy()
        speechRecognizer = null
        isListeningCycleActive = false
        audioRouting.releaseVoiceRoute()
        VoiceWakeStateBus.update { it.copy(micLevel = 0f) }
    }

    private fun scheduleWakeRestart(delayMs: Long) {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
        if (!isServiceRunning || isCapturingDictation) return
        val runnable = Runnable {
            pendingRestartRunnable = null
            startWakeListeningLoop()
        }
        pendingRestartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun saveCapturedThought(
        text: String,
        triggeredByEarbud: Boolean,
        route: AudioInputRoute,
        audioFilePath: String?,
        transcriptionEngine: String?,
        rewordPending: Boolean = false,
        rawUnrewordedText: String? = null,
    ) {
        val source = if (triggeredByEarbud || route.isExternalHeadset) CaptureSource.EARBUD else CaptureSource.VOICE_WAKE
        serviceScope.launch {
            val saved = app.repository.captureThought(
                rawText = text,
                source = source,
                audioDeviceName = route.deviceName,
                audioFilePath = audioFilePath,
                transcriptionEngine = transcriptionEngine,
                rewordPending = rewordPending,
                rawUnrewordedText = rawUnrewordedText,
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

    private fun openQuickCaptureOverlay(
        fromEarbudButton: Boolean,
        prefill: String? = null,
        lockScreenWake: Boolean = false,
        startCueAlreadyPlayed: Boolean = false,
    ) {
        val source = if (fromEarbudButton) CaptureSource.EARBUD else CaptureSource.VOICE_WAKE
        val intent = QuickCaptureActivity.createIntent(
            context = this,
            source = source,
            startVoiceImmediately = prefill.isNullOrBlank(),
            prefillText = prefill,
            startCueAlreadyPlayed = startCueAlreadyPlayed,
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        if (lockScreenWake) {
            runCatching {
                @Suppress("DEPRECATION")
                val wl = getSystemService(PowerManager::class.java)?.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                    "ScatterMaster::WakePopupScreen",
                )
                wl?.acquire(8_000L)
            }
        }

        val fullScreenPending = PendingIntent.getActivity(
            this,
            9201,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        if (lockScreenWake) {
            val popupNotification = NotificationCompat.Builder(this, ScatterMasterApp.CHANNEL_WAKE_POPUP)
                .setSmallIcon(R.drawable.ic_quick_capture_tile)
                .setContentTitle("ScatterMaster Listening")
                .setContentText("Say your thought, then tap Stop or say \"Stop Notepad\".")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setFullScreenIntent(fullScreenPending, true)
                .setAutoCancel(true)
                .setTimeoutAfter(8_000L)
                .build()
            getSystemService(NotificationManager::class.java)?.notify(WAKE_POPUP_NOTIFICATION_ID, popupNotification)
        }

        val launchedViaAccessibility = ScatterAccessibilityService.instance?.launchCaptureFromService(intent) == true
        val launchedDirectly = launchedViaAccessibility || runCatching {
            startActivity(intent)
            true
        }.getOrDefault(false)

        if (!launchedDirectly) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val sendOpts = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
                        .toBundle()
                    fullScreenPending.send(this, 0, null, null, null, null, sendOpts)
                } else {
                    fullScreenPending.send()
                }
            }
        }
    }

    private fun playConfirmationFeedback(withVibration: Boolean = true) {
        val settings = app.settingsStore.settings.value
        HapticFeedbackHelper.playWakeTone(settings.wakeTonePreset, isStop = false)
        if (withVibration) {
            HapticFeedbackHelper.vibrateStart(this, settings)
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
                activeWakeEngineName = "Idle / Rest",
                micLevel = 0f,
                batteryStrainLevel = BatteryStrainLevel.REST,
                batteryStrainDetail = "Microphone idle — 0% listener battery drain",
                asrDutyCyclePct = 0,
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
        const val ACTION_START_BLUETOOTH_AUTO = "com.scattermaster.app.action.START_BLUETOOTH_AUTO"
        const val ACTION_BLUETOOTH_DISCONNECTED = "com.scattermaster.app.action.BLUETOOTH_DISCONNECTED"
        const val ACTION_REAPPLY_SETTINGS = "com.scattermaster.app.action.REAPPLY_WAKE_SETTINGS"
        const val ACTION_STOP = "com.scattermaster.app.action.STOP_VOICE_WAKE"
        const val ACTION_TRIGGER_CAPTURE_NOW = "com.scattermaster.app.action.TRIGGER_CAPTURE_NOW"
        const val ACTION_RESUME_WAKE_IF_ENABLED = "com.scattermaster.app.action.RESUME_WAKE_IF_ENABLED"
        const val ACTION_TEST_CUE = "com.scattermaster.app.action.TEST_WAKE_CUE"
        const val EXTRA_DURATION_MINUTES = "extra_duration_minutes"
        const val EXTRA_TEST_IS_STOP = "extra_test_is_stop"
        private const val NOTIFICATION_ID = 4101
        private const val CONFIRM_NOTIFICATION_ID = 4102
        private const val WAKE_POPUP_NOTIFICATION_ID = 4103

        fun testCuePauseAware(context: Context, settings: AppSettings, isStop: Boolean) {
            if (_isRunning.value) {
                val intent = Intent(context, VoiceWakeService::class.java).apply {
                    action = ACTION_TEST_CUE
                    putExtra(EXTRA_TEST_IS_STOP, isStop)
                }
                runCatching { context.startService(intent) }
            } else {
                CoroutineScope(Dispatchers.Default).launch {
                    HapticFeedbackHelper.playCueAndWait(context, settings, isStop = isStop)
                }
            }
        }

        fun resumeIfArmed(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceWakeService::class.java).apply {
                action = ACTION_RESUME_WAKE_IF_ENABLED
            }
            runCatching { context.startService(intent) }
        }

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, VoiceWakeService::class.java).apply { action = ACTION_START }
            context.startForegroundService(intent)
        }

        fun startFromBluetoothConnect(context: Context) {
            val intent = Intent(context, VoiceWakeService::class.java).apply { action = ACTION_START_BLUETOOTH_AUTO }
            runCatching { context.startForegroundService(intent) }
        }

        fun pauseOnBluetoothDisconnect(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceWakeService::class.java).apply { action = ACTION_BLUETOOTH_DISCONNECTED }
            runCatching { context.startService(intent) }
        }

        fun reapplySettings(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceWakeService::class.java).apply { action = ACTION_REAPPLY_SETTINGS }
            runCatching { context.startService(intent) }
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
