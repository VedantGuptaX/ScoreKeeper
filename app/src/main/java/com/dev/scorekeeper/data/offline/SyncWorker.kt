package com.dev.scorekeeper.data.offline

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SyncEntryPoint {
    fun offlineSync(): OfflineSync
}

/**
 * Sends the waiting referee actions in the background: with the screen off, or after the app was closed.
 * Android runs it as soon as there is a network, and retries with a growing delay if sending fails.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = EntryPointAccessors.fromApplication(applicationContext, SyncEntryPoint::class.java).offlineSync()
        val before = sync.queue.ops.value.size
        if (!sync.ready()) {
            android.util.Log.i("SyncWorker", "not signed in yet, retrying later (waiting=$before)")
            return Result.retry()
        }
        val ok = sync.engine.drain()
        android.util.Log.i("SyncWorker", "drain: waiting before=$before after=${sync.queue.ops.value.size} complete=$ok attempt=$runAttemptCount")
        return if (ok) Result.success() else Result.retry()
    }
}

object SyncScheduler {
    private const val NAME = "referee-sync"

    /** Make sure Android sends the waiting actions as soon as there is a network, even if the app is closed. */
    fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        // APPEND_OR_REPLACE: an action added while a run is finishing still gets its own run
        WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}
