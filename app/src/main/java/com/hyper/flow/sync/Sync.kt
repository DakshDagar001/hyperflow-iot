package com.hyper.flow.sync

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

/** Optional non-identity sync hook. Local accounts and their password hashes are never cloud payloads. */
interface RemoteDataSource {
    val isConfigured: Boolean
    suspend fun syncLocalData(): Boolean
}

object NoRemote : RemoteDataSource {
    override val isConfigured = false
    override suspend fun syncLocalData() = false
}

object RemoteProvider {
    var remote: RemoteDataSource = NoRemote
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val remote = RemoteProvider.remote
        if (!remote.isConfigured) return Result.success()

        return try {
            if (remote.syncLocalData()) Result.success() else Result.retry()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}

object SyncScheduler {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Call once at startup. Runs every 15 min whenever the phone has a connection. */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(online).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "hf_periodic_sync", ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    /** Call after any local write. Waits for a connection, then retries with backoff. */
    fun syncNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "hf_sync_now", ExistingWorkPolicy.REPLACE, request
        )
    }
}
