package com.trafficledger.vpn.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.trafficledger.vpn.TrafficLedgerApp
import java.util.concurrent.TimeUnit

class RetentionCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as TrafficLedgerApp
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_AUTO_CLEANUP_ENABLED, true)
        if (!enabled) return Result.success()

        val retentionName = prefs.getString(KEY_RETENTION_POLICY, RetentionPolicy.DAYS_30.name)
            ?: RetentionPolicy.DAYS_30.name
        val policy = runCatching { RetentionPolicy.valueOf(retentionName) }
            .getOrDefault(RetentionPolicy.DAYS_30)

        app.repository.cleanupOlderThan(policy)
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "traffic_ledger_retention_cleanup"
        const val PREFS_NAME = "traffic_ledger_settings"
        const val KEY_AUTO_CLEANUP_ENABLED = "auto_cleanup_enabled"
        const val KEY_RETENTION_POLICY = "retention_policy"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<RetentionCleanupWorker>(12, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
