package com.tradeadvise.app.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.tradeadvise.app.domain.repository.WatchlistRepository
import com.tradeadvise.app.domain.trade.MorningDigest
import com.tradeadvise.app.notifications.AlertPreferences
import com.tradeadvise.app.notifications.Notifier
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Refreshes the cached daily watchlist once a day, before the Bursa pre-open session, then sends the
 * morning notification of today's buy setups (if it's switched on and there is at least one).
 */
@HiltWorker
class DailyWatchlistWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: WatchlistRepository,
    private val prefs: AlertPreferences,
    private val notifier: Notifier,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        val result = repository.refresh()
        Log.i(TAG, "Daily watchlist refreshed with ${result.count} suggestions")
        result.warnings.forEach { Log.w(TAG, it) }
        if (prefs.morningDigest.value) {
            MorningDigest.build(repository.observeSuggestions().first())?.let(notifier::showDailyPicks)
        }
        Result.success(workDataOf(KEY_COUNT to result.count))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Daily watchlist refresh failed (attempt ${runAttemptCount + 1})", e)
        if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "daily_watchlist_refresh"
        const val KEY_COUNT = "suggestion_count"
        private const val TAG = "DailyWatchlistWorker"
        private const val MAX_RETRIES = 3

        /** 08:00 local: before Bursa's 08:30 pre-open and well ahead of the US session. */
        val REFRESH_TIME: LocalTime = LocalTime.of(8, 0)

        fun schedule(context: Context, now: LocalDateTime = LocalDateTime.now()) {
            val request = PeriodicWorkRequestBuilder<DailyWatchlistWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(initialDelayUntil(REFRESH_TIME, now).toMillis(), TimeUnit.MILLISECONDS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun initialDelayUntil(target: LocalTime, now: LocalDateTime): Duration {
            var next = now.toLocalDate().atTime(target)
            if (!next.isAfter(now)) next = next.plusDays(1)
            return Duration.between(now, next)
        }
    }
}
