package app.myvibe.widget

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.myvibe.data.VibeRepository
import java.util.concurrent.TimeUnit

/** Fetches the forecast every two hours. Between visits the hourly forecast keeps the widget accurate. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ok = VibeRepository.get(applicationContext).refresh(maxAge = 45 * 60)
        VibeWidget.drawAll(applicationContext)
        return if (ok || runAttemptCount >= 3) Result.success() else Result.retry()
    }

    companion object {
        private const val PERIODIC = "forecast"
        private const val ONCE = "forecast-now"
        private fun online() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)

        fun schedule(context: Context) {
            val work = PeriodicWorkRequestBuilder<RefreshWorker>(2, TimeUnit.HOURS, 30, TimeUnit.MINUTES)
                .setConstraints(online().setRequiresBatteryNotLow(true).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, work)
        }

        fun now(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<RefreshWorker>().setConstraints(online().build()).build())
        }

        fun stop(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }
    }
}
