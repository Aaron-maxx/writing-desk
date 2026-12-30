package site.yuyu.xiezuotai.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import site.yuyu.xiezuotai.data.WritingRepository
import java.util.concurrent.TimeUnit

/** P1-08：后台周期同步（WorkManager，联网约束，15 分钟最小周期）。 */
class SyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val repo = WritingRepository(applicationContext)
        if (!repo.credentials.hasCredentials()) return Result.success()
        return try {
            val deviceId = repo.prefs.ensureDeviceId()
            val deviceName = repo.prefs.getDeviceName().ifBlank { "Android 设备" }
            val outcome = repo.syncNow(deviceId, deviceName)
            if (outcome.ok || outcome.epochReset) Result.success() else Result.retry()
        } catch (_: Exception) {
            // 不输出正文或凭据；网络失败由 WorkManager 退避重试。
            Result.retry()
        }
    }
}

object SyncScheduler {
    const val UNIQUE_NAME = "writing-desk-periodic-sync"
    const val INTERVAL_MINUTES = 15L

    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}
