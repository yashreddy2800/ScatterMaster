package com.scattermaster.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.content.IntentFilter
import android.os.Build
import com.scattermaster.app.ai.TranscriptRewordingEngine
import com.scattermaster.app.capture.BluetoothWakeReceiver
import com.scattermaster.app.data.ScatterRepository
import com.scattermaster.app.data.local.ScatterDatabase
import com.scattermaster.app.data.prefs.AppSettingsStore
import com.scattermaster.app.ingest.MediaIngestionHelper
import com.scattermaster.app.stt.KwsCrashGuard
import com.scattermaster.app.stt.SherpaKwsInstaller
import com.scattermaster.app.sync.AutoSyncScheduler
import com.scattermaster.app.sync.GoogleOAuthDriveSync
import com.scattermaster.app.sync.RewordRetryWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ScatterMasterApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var settingsStore: AppSettingsStore
        private set

    lateinit var database: ScatterDatabase
        private set

    lateinit var repository: ScatterRepository
        private set

    lateinit var mediaIngestionHelper: MediaIngestionHelper
        private set

    lateinit var googleSync: GoogleOAuthDriveSync
        private set

    val rewordingEngine: TranscriptRewordingEngine by lazy { TranscriptRewordingEngine() }

    override fun onCreate() {
        super.onCreate()
        settingsStore = AppSettingsStore(this)
        SherpaKwsInstaller(this).cleanupLegacyIncompatibleDirs()
        KwsCrashGuard.recoverUncleanAbortIfAny(this)
        database = ScatterDatabase.getInstance(this)
        repository = ScatterRepository(database.scatterDao(), settingsStore, appContext = this)
        mediaIngestionHelper = MediaIngestionHelper(this)
        googleSync = GoogleOAuthDriveSync(this, settingsStore)
        createNotificationChannels()
        registerBluetoothWakeReceiver()
        AutoSyncScheduler.schedulePeriodic(this, settingsStore.settings.value.periodicSyncEnabled)
        RewordRetryWorker.enqueue(this)
        appScope.launch {
            repository.ensureSeeded()
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val voiceChannel = NotificationChannel(
            CHANNEL_VOICE_WAKE,
            "Hands-Free Voice Capture",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Persistent listener control for Hey Notebook & Bubble capture."
        }
        val captureChannel = NotificationChannel(
            CHANNEL_CAPTURE_FEEDBACK,
            "Captured Thought Confirmations",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Quiet confirmations when a voice thought is saved and classified."
        }
        val wakePopupChannel = NotificationChannel(
            CHANNEL_WAKE_POPUP,
            "Wake Word Lock-Screen Pop-Up",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Full-screen pop-up alert when Hey Notebook wakes your lock screen."
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(voiceChannel)
        manager.createNotificationChannel(captureChannel)
        manager.createNotificationChannel(wakePopupChannel)
    }

    private fun registerBluetoothWakeReceiver() {
        val filter = IntentFilter().apply {
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(BluetoothWakeReceiver(), filter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(BluetoothWakeReceiver(), filter)
        }
    }

    companion object {
        const val CHANNEL_VOICE_WAKE = "scattermaster_voice_wake"
        const val CHANNEL_CAPTURE_FEEDBACK = "scattermaster_capture_feedback"
        const val CHANNEL_WAKE_POPUP = "scattermaster_wake_popup"
    }
}
