package com.tradeadvise.app.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tradeadvise.app.data.local.dao.DailySuggestionDao
import com.tradeadvise.app.data.local.dao.TradePlanSessionDao
import com.tradeadvise.app.data.mapper.toDomain
import com.tradeadvise.app.data.remote.crypto.CryptoAssetCatalog
import com.tradeadvise.app.data.remote.crypto.CryptoSuggestionSource
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.trade.PlanAlerts
import com.tradeadvise.app.notifications.AlertPreferences
import com.tradeadvise.app.notifications.Notifier
import com.tradeadvise.app.ui.util.Formatters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Checks approved and executed plans against the latest price every 15 minutes (Android's minimum
 * for periodic work; the system may stretch it to save battery).
 * - Crypto: the latest trade from Binance or Bitget.
 * - Stocks: the last close from the cached watchlist, so a stock alert comes after the next refresh
 *   (08:00, or when the app is opened). A stock that isn't on the watchlist can't be checked.
 */
@HiltWorker
class PlanAlertWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val plans: TradePlanSessionDao,
    private val suggestions: DailySuggestionDao,
    private val crypto: CryptoSuggestionSource,
    private val prefs: AlertPreferences,
    private val notifier: Notifier,
    private val clock: Clock,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val active = plans.getAll().map { it.toDomain() }.filter { it.status in PlanAlerts.ACTIVE }
        prefs.retainPlans(active.map { it.id }.toSet())
        if (!prefs.planAlerts.value || active.isEmpty()) return Result.success()

        val closes = suggestions.getAll().associate { (it.assetClass to it.symbol.uppercase()) to it.referencePrice }
        val cryptoPrices = mutableMapOf<String, Double?>()

        for (plan in active) {
            val price = if (plan.assetClass == AssetClass.CRYPTO) {
                val base = PlanAlerts.cryptoBase(plan.symbol)
                cryptoPrices.getOrPut(base) { cryptoPrice(base) }
            } else {
                closes[plan.assetClass to plan.symbol.trim().uppercase()]
            } ?: continue

            val (alerts, state) = PlanAlerts.evaluate(plan, price, prefs.planState(plan.id)) {
                Formatters.price(it, plan.assetClass)
            }
            prefs.savePlanState(plan.id, state)
            alerts.forEach { notifier.showPlanAlert(plan.id, it.type, it.message) }
        }
        return Result.success()
    }

    private suspend fun cryptoPrice(base: String): Double? {
        val asset = CryptoAssetCatalog.assets.firstOrNull { it.base == base } ?: return null
        return try {
            crypto.fetchOne("CR-${asset.exchangeSymbol}", LocalDate.now(clock)).referencePrice
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No price for $base", e)
            null
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "plan_price_alerts"
        private const val TAG = "PlanAlertWorker"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<PlanAlertWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
