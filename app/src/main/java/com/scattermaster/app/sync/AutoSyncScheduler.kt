package com.scattermaster.app.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.scattermaster.app.ScatterMasterApp
import java.util.concurrent.TimeUnit

class DriveSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ScatterMasterApp ?: return Result.success()
        val settings = app.settingsStore.settings.value
        val hasGoogle = settings.googleRefreshToken.isNotBlank() || settings.googleAccessToken.isNotBlank()
        val hasLan = settings.lanSyncEnabled && settings.lanPeerEndpoint.isNotBlank()
        if (!hasGoogle && !hasLan) return Result.success()

        val local = app.repository.buildSyncEnvelope()
        var succeeded = false

        if (hasGoogle) {
            app.googleSync.syncEnvelope(local).onSuccess { merged ->
                app.repository.applyMergedEnvelope(merged)
                succeeded = true
            }
        }
        if (hasLan) {
            val refreshedLocal = app.repository.buildSyncEnvelope()
            LanSyncClient.syncWithPeer(settings.lanPeerEndpoint, refreshedLocal).onSuccess { merged ->
                app.repository.applyMergedEnvelope(merged)
                app.settingsStore.update {
                    it.copy(
                        lastCloudSyncEpochMs = System.currentTimeMillis(),
                        lastSyncStatus = "LAN Synced ${merged.entries.size} thoughts with Mac peer",
                    )
                }
                succeeded = true
            }
        }
        return if (succeeded) Result.success() else Result.retry()
    }
}

object AutoSyncScheduler {
    private const val PERIODIC_WORK_NAME = "scattermaster_periodic_auto_sync"
    private const val IMMEDIATE_WORK_NAME = "scattermaster_immediate_capture_sync"

    fun schedulePeriodic(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<DriveSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            req,
        )
    }

    fun enqueueImmediateCaptureSync(context: Context) {
        val app = context.applicationContext as? ScatterMasterApp ?: return
        val s = app.settingsStore.settings.value
        if (!s.autoSyncOnCapture) return
        val hasGoogle = s.googleRefreshToken.isNotBlank() || s.googleAccessToken.isNotBlank()
        val hasLan = s.lanSyncEnabled && s.lanPeerEndpoint.isNotBlank()
        if (!hasGoogle && !hasLan) return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = OneTimeWorkRequestBuilder<DriveSyncWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            req,
        )
    }
}
