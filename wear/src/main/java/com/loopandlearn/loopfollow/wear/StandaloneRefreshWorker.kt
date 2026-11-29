package com.loopandlearn.loopfollow.wear

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** The background check for stale phone data, every 15 minutes while the app is closed. */
class StandaloneRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        withContext(Dispatchers.Main) { WatchSession.refreshIfNeeded() }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "standalone",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<StandaloneRefreshWorker>(15, TimeUnit.MINUTES).build(),
            )
        }
    }
}
