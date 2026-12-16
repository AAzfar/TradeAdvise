package com.tradeadvise.app.domain.trade

import com.tradeadvise.app.domain.model.TradeOutcome
import com.tradeadvise.app.domain.model.TradePlanSession

/** The price at which an executed long trade ended. */
data class OutcomeHit(val outcome: TradeOutcome, val exitPrice: Double)

/** One daily bar: open, high and low are all that's needed to decide stop vs target. */
data class PriceBar(val open: Double, val high: Double, val low: Double)

/**
 * Decides when an executed long trade hit its stop or its target, assuming a stop order and a limit
 * order were resting at those levels.
 * - A bar that opens beyond a level exits at the open (a gap fills worse than the stop, or better
 *   than the target).
 * - A bar that touches both levels counts as stopped out: daily bars don't show which came first,
 *   and assuming the worse case keeps the results honest.
 */
object OutcomeTracker {

    fun fromBar(plan: TradePlanSession, bar: PriceBar): OutcomeHit? {
        val stop = plan.stopLossPrice
        val target = plan.takeProfitPrice
        return when {
            bar.open <= stop -> OutcomeHit(TradeOutcome.STOPPED_OUT, bar.open)
            bar.open >= target -> OutcomeHit(TradeOutcome.TARGET_HIT, bar.open)
            bar.low <= stop -> OutcomeHit(TradeOutcome.STOPPED_OUT, stop)
            bar.high >= target -> OutcomeHit(TradeOutcome.TARGET_HIT, target)
            else -> null
        }
    }

    /** The first bar, oldest first, that ends the trade. */
    fun fromBars(plan: TradePlanSession, bars: List<PriceBar>): OutcomeHit? =
        bars.firstNotNullOfOrNull { fromBar(plan, it) }

    /** A live price at or beyond a level: the resting order would have filled at the level. */
    fun fromPrice(plan: TradePlanSession, price: Double): OutcomeHit? = when {
        price <= plan.stopLossPrice -> OutcomeHit(TradeOutcome.STOPPED_OUT, plan.stopLossPrice)
        price >= plan.takeProfitPrice -> OutcomeHit(TradeOutcome.TARGET_HIT, plan.takeProfitPrice)
        else -> null
    }
}
