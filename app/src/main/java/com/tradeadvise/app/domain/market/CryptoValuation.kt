package com.tradeadvise.app.domain.market

import com.tradeadvise.app.domain.model.ValuationTag
import java.util.Locale

/** On-chain and supply numbers for one coin, prepared by the daily feed (pipeline/stockfeed/valuation.py). */
data class CoinMetrics(
    /** Market value / realized value: below 1 = the average holder is at a loss. */
    val mvrv: Double? = null,
    val marketCap: Double? = null,
    /** Market cap / fully diluted value: 0.4 = 60% of the supply is still to be released. */
    val circulatingShare: Double? = null,
    /** Last 30 days' network use against its longer average: 1.1 = 10% higher. */
    val usageRatio: Double? = null,
    /** What [usageRatio] measures: "active addresses" or "network fees". */
    val usageBasis: String? = null,
)

data class Valuation(val tag: ValuationTag, val note: String)

/**
 * Tags coins that look undervalued, or cheap for a reason. Same shape as the stock rule in
 * pipeline/stockfeed/valuation.py: at least [MIN_SIGNALS] measures must say cheap, and missing data
 * never counts in a coin's favour.
 */
object CryptoValuation {
    const val MIN_SIGNALS = 2
    const val MAX_MVRV = 1.0
    const val MAYER_DAYS = 200
    const val MAX_MAYER = 1.0
    /** The Mayer Multiple is only meaningful for large, established coins. */
    const val MAYER_MIN_MARKET_CAP = 1_000_000_000.0
    const val USAGE_GROWING = 1.05
    const val USAGE_FALLING = 0.8
    /** "Price flat or down" while use grows: at most this change over 30 days. */
    const val FLAT_PRICE_PERCENT = 5.0
    const val MIN_CIRCULATING_SHARE = 0.7

    /** @param closed fully closed daily candles, oldest first; the Mayer Multiple needs [MAYER_DAYS]. */
    fun evaluate(metrics: CoinMetrics, closed: List<Candle>, lastPrice: Double): Valuation? {
        val mayer = mayerMultiple(closed, lastPrice)
        val change30d = if (closed.size >= 30) (lastPrice / closed[closed.size - 30].close - 1.0) * 100.0 else null
        val usage = metrics.usageRatio
        val basis = metrics.usageBasis ?: "network use"

        val signals = buildList {
            metrics.mvrv?.takeIf { it <= MAX_MVRV }?.let { add("MVRV ${fmt(it, 2)}") }
            mayer?.takeIf { it < MAX_MAYER && (metrics.marketCap ?: 0.0) >= MAYER_MIN_MARKET_CAP }
                ?.let { add("Mayer Multiple ${fmt(it, 2)}") }
            if (usage != null && usage >= USAGE_GROWING && change30d != null && change30d <= FLAT_PRICE_PERCENT) {
                add("$basis up ${percent(usage - 1.0)} while price moved ${fmt(change30d, 0)}% in 30 days")
            }
        }
        if (signals.size < MIN_SIGNALS) return null
        val cheap = "Cheap on ${signals.joinToString(", ")}."

        val share = metrics.circulatingShare
        val problems = buildList {
            if (usage != null && usage < USAGE_FALLING) add("$basis fell ${percent(1.0 - usage)}")
            if (share != null && share < MIN_CIRCULATING_SHARE) add("${percent(1.0 - share)} of the supply is still to be released")
        }
        return when {
            problems.isNotEmpty() -> Valuation(ValuationTag.VALUE_TRAP_RISK, "$cheap But ${problems.joinToString(" and ")}.")
            usage == null || share == null -> null
            else -> Valuation(
                ValuationTag.UNDERVALUED,
                "$cheap Checks: ${percent(share)} of the supply is circulating, $basis at ${fmt(usage, 2)}× the longer average.",
            )
        }
    }

    /** Price / 200-day average; null without enough history. */
    fun mayerMultiple(closed: List<Candle>, lastPrice: Double): Double? =
        if (closed.size < MAYER_DAYS) null else lastPrice / closed.takeLast(MAYER_DAYS).map { it.close }.average()

    private fun percent(fraction: Double) = "${fmt(fraction * 100.0, 0)}%"
    private fun fmt(v: Double, d: Int) = String.format(Locale.US, "%.${d}f", v)
}
