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
import com.tradeadvise.app.data.local.entity.DailySuggestionEntity
import com.tradeadvise.app.data.mapper.toDomain
import com.tradeadvise.app.data.remote.crypto.CryptoSuggestionSource
import com.tradeadvise.app.domain.market.Candle
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.TradeOutcome
import com.tradeadvise.app.domain.model.TradePlanSession
import com.tradeadvise.app.domain.model.TradeStatus
import com.tradeadvise.app.domain.trade.AlertMessage
import com.tradeadvise.app.domain.trade.OutcomeHit
import com.tradeadvise.app.domain.trade.OutcomeTracker
import com.tradeadvise.app.domain.trade.PlanAlertType
import com.tradeadvise.app.domain.trade.PlanAlerts
import com.tradeadvise.app.domain.trade.PriceBar
import com.tradeadvise.app.notifications.AlertPreferences
import com.tradeadvise.app.notifications.Notifier
import com.tradeadvise.app.ui.util.Formatters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Every 15 minutes (Android's minimum for periodic work; the system may stretch it):
 * 1. Records the outcome of executed trades: target hit or stopped out, with the exit price.
 *    - Crypto: daily candles after the execution day (their highs and lows), plus the latest trade.
 *    - Stocks: the last closed daily bar from the watchlist, when it is dated after the execution day.
 *      A day the watchlist wasn't refreshed is not seen.
 * 2. Sends price alerts for approved and executed plans, if they're switched on.
 * Stocks use watchlist data, so they're checked after each refresh; a stock that isn't on the
 * watchlist can't be checked.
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
        val active = plans.getAll().map { it.toDomain() }
            .filter { it.status in PlanAlerts.ACTIVE && it.outcome == null }
        prefs.retainPlans(active.map { it.id }.toSet())
        if (active.isEmpty()) return Result.success()

        val rows = suggestions.getAll().associateBy { it.assetClass to it.symbol.uppercase() }
        val candles = mutableMapOf<String, List<Candle>?>()
        val alertsOn = prefs.planAlerts.value

        for (plan in active) {
            val row = if (plan.assetClass == AssetClass.CRYPTO) null else rows[plan.assetClass to plan.symbol.trim().uppercase()]
            val coin = if (plan.assetClass == AssetClass.CRYPTO) {
                val base = PlanAlerts.cryptoBase(plan.symbol)
                candles.getOrPut(base) { fetchCandles(base) }
            } else {
                null
            }
            val price = coin?.lastOrNull()?.close ?: row?.referencePrice ?: continue
            val fmt = { v: Double -> Formatters.price(v, plan.assetClass) }

            if (plan.status == TradeStatus.EXECUTED) {
                val hit = outcomeFromBars(plan, coin, row) ?: OutcomeTracker.fromPrice(plan, price)
                if (hit != null) {
                    plans.setOutcome(plan.id, hit.outcome, hit.exitPrice, clock.millis())
                    if (alertsOn) notifier.showPlanAlert(plan.id, hit.alertType, outcomeMessage(plan, hit, fmt))
                    continue // The trade is closed: no further alerts.
                }
            }

            val (alerts, state) = PlanAlerts.evaluate(plan, price, prefs.planState(plan.id), fmt)
            prefs.savePlanState(plan.id, state)
            if (alertsOn) alerts.forEach { notifier.showPlanAlert(plan.id, it.type, it.message) }
        }
        return Result.success()
    }

    /** Bars that started after the execution day; the execution day itself is ambiguous (pre-entry prices). */
    private fun outcomeFromBars(plan: TradePlanSession, coin: List<Candle>?, row: DailySuggestionEntity?): OutcomeHit? {
        val start = plan.executedAt ?: plan.createdAt
        if (coin != null) {
            // Daily candles open at 00:00 UTC, so one that opened after the execution time is a later day.
            val after = coin.filter { it.openTime > start }
            return OutcomeTracker.fromBars(plan, after.map { PriceBar(it.open, it.high, it.low) })
        }
        if (row == null) return null
        val open = row.barOpen ?: return null
        val high = row.barHigh ?: return null
        val low = row.barLow ?: return null
        val barDate = runCatching { LocalDate.parse(row.generatedDate) }.getOrNull() ?: return null
        val executedDate = Instant.ofEpochMilli(start).atZone(clock.zone).toLocalDate()
        return if (barDate.isAfter(executedDate)) OutcomeTracker.fromBar(plan, PriceBar(open, high, low)) else null
    }

    private suspend fun fetchCandles(base: String): List<Candle>? = try {
        crypto.fetchDailyCandles(base)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "No candles for $base", e)
        null
    }

    private val OutcomeHit.alertType: PlanAlertType
        get() = if (outcome == TradeOutcome.TARGET_HIT) PlanAlertType.TARGET else PlanAlertType.STOP

    private fun outcomeMessage(plan: TradePlanSession, hit: OutcomeHit, fmt: (Double) -> String): AlertMessage {
        val r = plan.copy(outcome = hit.outcome, exitPrice = hit.exitPrice).rMultiple
        val rText = r?.let { String.format(Locale.US, "%+.1fR", it) } ?: ""
        return if (hit.outcome == TradeOutcome.TARGET_HIT) {
            AlertMessage("${plan.symbol} reached your target $rText".trim(), "Exit ${fmt(hit.exitPrice)}. Recorded in your journal: take profit as planned.")
        } else {
            AlertMessage("${plan.symbol} hit your stop $rText".trim(), "Exit ${fmt(hit.exitPrice)}. Recorded in your journal: exit as planned.")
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
