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
import com.autosplit.app.data.remote.RemoteFailureReason
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.data.repository.toDomain
import com.autosplit.app.domain.model.SyncStatus
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? AutoSplitApplication ?: return Result.failure()
        val dao = app.database.autoSplitDao()
        val gateway = app.ledgerRemoteGateway

        if (!gateway.isConfigured) {
            // Leave items in WAITING_TO_SYNC until the user configures a remote endpoint.
            return Result.success()
        }

        var shouldRetry = false

        val pendingExpenses = dao.getPendingExpenses()
        for (expenseEntity in pendingExpenses) {
            val fullExpense = dao.getExpenseWithSharesById(expenseEntity.id) ?: continue
            when (val res = gateway.pushExpenseIdempotently(fullExpense.toDomain())) {
                is RemoteResult.Success -> {
                    dao.updateExpenseSyncStatus(expenseEntity.id, SyncStatus.SYNCED.name)
                }
                is RemoteResult.Failure -> {
                    if (res.reason == RemoteFailureReason.OFFLINE || res.reason == RemoteFailureReason.SERVER_ERROR) {
                        dao.updateExpenseSyncStatus(expenseEntity.id, SyncStatus.WAITING_TO_SYNC.name)
                        shouldRetry = true
                    } else if (res.reason == RemoteFailureReason.UNAUTHORIZED) {
                        dao.updateExpenseSyncStatus(expenseEntity.id, SyncStatus.SYNC_FAILED.name)
                    }
                }
            }
        }

        val pendingRepayments = dao.getPendingRepayments()
        for (repaymentEntity in pendingRepayments) {
            when (val res = gateway.pushRepaymentIdempotently(repaymentEntity.toDomain())) {
                is RemoteResult.Success -> {
                    dao.updateRepaymentSyncStatus(repaymentEntity.id, SyncStatus.SYNCED.name)
                }
                is RemoteResult.Failure -> {
                    if (res.reason == RemoteFailureReason.OFFLINE || res.reason == RemoteFailureReason.SERVER_ERROR) {
                        dao.updateRepaymentSyncStatus(repaymentEntity.id, SyncStatus.WAITING_TO_SYNC.name)
                        shouldRetry = true
                    } else if (res.reason == RemoteFailureReason.UNAUTHORIZED) {
                        dao.updateRepaymentSyncStatus(repaymentEntity.id, SyncStatus.SYNC_FAILED.name)
                    }
                }
            }
        }

        return if (shouldRetry) Result.retry() else Result.success()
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
