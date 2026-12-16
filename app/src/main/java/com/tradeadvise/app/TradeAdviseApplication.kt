package com.tradeadvise.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.tradeadvise.app.notifications.Notifier
import com.tradeadvise.app.worker.DailyWatchlistWorker
import com.tradeadvise.app.worker.PlanAlertWorker
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class TradeAdviseApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var notifier: Notifier

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        DailyWatchlistWorker.schedule(this)
        PlanAlertWorker.schedule(this)
    }
}
