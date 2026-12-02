package com.scattermaster.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.scattermaster.app.ai.CloudAudioTranscriber
import com.scattermaster.app.ai.TranscriptRewordingEngine
import com.scattermaster.app.data.ScatterRepository
import com.scattermaster.app.data.local.ScatterDatabase
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.prefs.AppSettingsStore
import com.scattermaster.app.ingest.MediaIngestionHelper
import com.scattermaster.app.stt.KwsCrashGuard
import com.scattermaster.app.stt.SherpaKwsInstaller
import com.scattermaster.app.sync.AutoSyncScheduler
import com.scattermaster.app.sync.GoogleOAuthDriveSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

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

    val cloudTranscriber: CloudAudioTranscriber by lazy { CloudAudioTranscriber() }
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
        AutoSyncScheduler.schedulePeriodic(this, settingsStore.settings.value.periodicSyncEnabled)
        appScope.launch {
            repository.ensureSeeded()
        }
    }

    /**
     * Ensures early dismissal of an active capture overlay NEVER loses recorded audio:
     * sends the finalized `.wav` through the Cloud Transcription API -> AI Rewording ->
     * Cross-Referenced AI Classification, and preserves the raw WAV even if offline.
     */
    fun submitBackgroundCloudAudioCapture(
        wavFile: File,
        source: CaptureSource,
        audioDeviceName: String?,
        partialFallbackText: String = "",
    ) {
        if (!wavFile.exists() || wavFile.length() <= 16_000L) {
            wavFile.delete()
            return
        }
        appScope.launch {
            val currentSettings = settingsStore.settings.value
            val cloudKey = currentSettings.transcriptionApiKey.trim()
                .ifBlank { currentSettings.geminiApiKey.trim() }

            var transcriptText = ""
            var sttEngine = "Raw WAV Saved (Cloud Retry Needed)"

            if (cloudKey.isNotBlank()) {
                val res = cloudTranscriber.transcribeWithSingleKey(
                    wavFile = wavFile,
                    apiKey = cloudKey,
                    verifiedProvider = currentSettings.transcriptionDetectedProvider,
                    verifiedModel = currentSettings.transcriptionDetectedModel,
                )
                res.fold(
                    onSuccess = { cloud ->
                        transcriptText = cloud.text.trim()
                        sttEngine = "${cloud.engine} (${cloud.model}) · BgSave"
                    },
                    onFailure = {
                        transcriptText = partialFallbackText.trim()
                    },
                )
            } else {
                transcriptText = partialFallbackText.trim()
            }

            val finalText = if (transcriptText.isNotBlank()) {
                rewordingEngine.polish(
                    context = this@ScatterMasterApp,
                    rawText = transcriptText,
                    settings = currentSettings,
                ).polishedText
            } else {
                "Voice note saved (${wavFile.name}) — tap to transcribe or play raw WAV"
            }

            val saved = repository.captureThought(
                rawText = finalText,
                source = source,
                audioDeviceName = audioDeviceName,
                audioFilePath = wavFile.absolutePath,
                transcriptionEngine = sttEngine,
            )

            postBackgroundSaveNotification(
                title = "Background capture saved -> ${saved.entry.bucket.displayName}",
                body = saved.entry.rawText,
            )
        }
    }

    private fun postBackgroundSaveNotification(title: String, body: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            this,
            901,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_CAPTURE_FEEDBACK)
            .setSmallIcon(R.drawable.ic_quick_capture_tile)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        manager.notify(4109, notification)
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
