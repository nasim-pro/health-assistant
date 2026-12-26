package com.pulse.collector

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters

class CollectWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (HealthConnectClient.getSdkStatus(applicationContext) != HealthConnectClient.SDK_AVAILABLE) return Result.success()
        return try {
            val client = HealthConnectClient.getOrCreate(applicationContext)
            if (!client.permissionController.getGrantedPermissions().containsAll(HealthCollector.permissions)) return Result.success()
            HealthCollector.collect(applicationContext)
            val sync = OneTimeWorkRequestBuilder<SyncWorker>().build()
            WorkManager.getInstance(applicationContext).enqueueUniqueWork("pulse-sync-after-collection", ExistingWorkPolicy.REPLACE, sync)
            Result.success()
        } catch (_: Exception) { Result.retry() }
    }
}
