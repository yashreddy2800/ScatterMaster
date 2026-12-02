package com.scattermaster.app.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.scattermaster.app.ScatterMasterApp
import java.util.concurrent.TimeUnit

/**
 * Automatically retries AI transcript rewording + 4-bucket classification for notes whose
 * spoken raw transcription succeeded while rewording timed out, hit rate limits, or was offline.
 */
class RewordRetryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ScatterMasterApp ?: return Result.success()
        val result = app.repository.processAllPendingRewords()
        return if (result.remainingPending > 0) Result.retry() else Result.success()
    }

    companion object {
        private const val WORK_NAME = "scattermaster_reword_retry"

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<RewordRetryWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }
    }
}
