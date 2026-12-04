package com.autosplit.app.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.autosplit.app.AutoSplitApplication
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? AutoSplitApplication ?: return Result.failure()
        val session = app.sessionPreferences.sessionFlow.first()
        val userId = session.signedInMemberId ?: return Result.success()
        val householdId = session.householdId ?: return Result.success()

        if (!app.repository.isRemoteConfigured) {
            return Result.success()
        }

        val queueDone = app.repository.processQueueForUser(userId)
        app.repository.refreshLedger(householdId, userId)
        return if (queueDone) Result.success() else Result.retry()
    }

    companion object {
        private const val UNIQUE_SYNC_WORK_NAME = "autosplit_ledger_sync"

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_SYNC_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
