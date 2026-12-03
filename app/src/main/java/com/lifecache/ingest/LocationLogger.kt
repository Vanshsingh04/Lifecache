package com.lifecache.ingest

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lifecache.data.SignalStore
import java.util.concurrent.TimeUnit

/** Saves the last known location about every 15 minutes (the Android minimum) into local storage. */
class LocationLogger(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val store = SignalStore(applicationContext)
        val s = runCatching { DeviceIngestor(applicationContext).lastLocation() }.getOrNull()
        if (s != null && store.loadLive().none { it.id == s.id }) store.appendLive(s)
        return Result.success()
    }

    companion object {
        private const val NAME = "lifecache_location_trail"
        fun enable(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<LocationLogger>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
        fun disable(ctx: Context) { WorkManager.getInstance(ctx).cancelUniqueWork(NAME) }
    }
}
