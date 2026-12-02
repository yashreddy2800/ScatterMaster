package com.scattermaster.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.scattermaster.app.data.ScatterRepository
import com.scattermaster.app.data.local.ScatterDatabase
import com.scattermaster.app.data.prefs.AppSettingsStore
import com.scattermaster.app.ingest.MediaIngestionHelper
import com.scattermaster.app.sync.GoogleOAuthDriveSync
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

    override fun onCreate() {
        super.onCreate()
        settingsStore = AppSettingsStore(this)
        database = ScatterDatabase.getInstance(this)
        repository = ScatterRepository(database.scatterDao(), settingsStore, appContext = this)
        mediaIngestionHelper = MediaIngestionHelper(this)
        googleSync = GoogleOAuthDriveSync(this, settingsStore)
        createNotificationChannels()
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
            description = "Persistent control for wake-phrase listening and lock-screen quick capture."
        }
        val captureChannel = NotificationChannel(
            CHANNEL_CAPTURE_FEEDBACK,
            "Captured Thought Confirmations",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Quiet confirmations when a voice thought is saved and classified."
        }
        manager.createNotificationChannel(voiceChannel)
        manager.createNotificationChannel(captureChannel)
    }

    companion object {
        const val CHANNEL_VOICE_WAKE = "scatter_voice_wake"
        const val CHANNEL_CAPTURE_FEEDBACK = "scatter_capture_feedback"
    }
}
