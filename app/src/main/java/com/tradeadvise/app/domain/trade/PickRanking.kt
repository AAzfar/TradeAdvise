package com.tradeadvise.app.domain.trade

import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ShariahStatus
import kotlin.math.min

/** Where one suggestion sits in today's mixed ranking (stocks and crypto together). */
data class PickRank(
    /** 1 = most attractive setup across every market. */
    val position: Int,
    /** 0-3: near support, above the 50-day average, volume surge. Same rule as the stock feed's score. */
    val score: Int,
    /** Reward to resistance over risk to the stop (support − 0.5 × ATR, or 1 × ATR for a volume breakout), from the last price; null if price is at or under the stop. */
    val riskReward: Double?,
    val upsidePercent: Double,
    val riskPercent: Double?,
    /** The checklist's trade signal would call this a buy setup today. */
    val actionable: Boolean,
    /** Resistance is projected from volatility at range highs, not a tested level. */
    val targetProjected: Boolean,
    val points: Double,
    /** An actionable volume breakout: ranked ahead of the other buy setups. */
    val volumeBreakout: Boolean = false,
)

/**
 * Orders the watchlist from the most to the least attractive setup. A ranking of how clean a setup
 * is, not a forecast of profit:
 * 1. Actionable first: [TradeSignalEngine] returns a buy setup (trigger, uptrend, stop within 3 ATR, R:R ≥ 1:1.5),
 *    and among those, volume breakouts first: the only setup that made money in every year of the
 *    2022-2025 backtest, in both markets.
 * 2. Then by points: setup score × 2, plus R:R capped at [RR_CAP] (so a hair-thin stop can't win alone),
 *    plus 1 for a real trigger, plus 0.5 for verified Shariah-compliant, minus 0.5 for a projected target,
 *    minus [BREAKOUT_PENALTY] for a breakout (breakouts did worst in the 250-day backtest), and minus
 *    [BURSA_BUY_SETUP_PENALTY] for a Bursa buy setup (they lost money in the backtest while US ones
 *    didn't; it moves them down among buy setups, never below the setups that aren't buys; volume
 *    breakouts are exempt).
 * 3. Ties by upside to resistance.
 */
object PickRanker {
    const val NEAR_SUPPORT_ATR = 1.5
    const val VOLUME_SURGE_RATIO = 1.5
    const val RR_CAP = 4.0
    const val BREAKOUT_PENALTY = 2.0
    const val BURSA_BUY_SETUP_PENALTY = 2.0

    fun rank(suggestions: List<DailySuggestion>): Map<String, PickRank> =
        suggestions
            .map { it to rate(it) }
            .sortedWith(
                compareByDescending<Pair<DailySuggestion, Rating>> { it.second.actionable }
                    .thenByDescending { it.second.volumeBreakout }
                    .thenByDescending { it.second.points }
                    .thenByDescending { it.second.upsidePercent }
                    .thenBy { it.first.symbol },
            )
            .mapIndexed { i, (s, r) ->
                s.id to PickRank(
                    position = i + 1,
                    score = r.score,
                    riskReward = r.riskReward,
                    upsidePercent = r.upsidePercent,
                    riskPercent = r.riskPercent,
                    actionable = r.actionable,
                    targetProjected = r.targetProjected,
                    points = r.points,
                    volumeBreakout = r.volumeBreakout,
                )
            }
            .toMap()

    /** 0-3 setup score; a missing input (sample data) counts as not met. */
    fun score(s: DailySuggestion): Int {
        val price = s.referencePrice
        val nearSupport = s.atr?.let { price - s.keySupport <= NEAR_SUPPORT_ATR * it } == true
        val aboveSma50 = s.sma50?.let { price > it } == true
        val volumeSurge = s.volumeRatio?.let { it >= VOLUME_SURGE_RATIO } == true
        return listOf(nearSupport, aboveSma50, volumeSurge).count { it }
    }

    private data class Rating(
        val score: Int,
        val riskReward: Double?,
        val upsidePercent: Double,
        val riskPercent: Double?,
        val actionable: Boolean,
        val targetProjected: Boolean,
        val points: Double,
        val volumeBreakout: Boolean,
    )

    private fun rate(s: DailySuggestion): Rating {
        val entry = s.referencePrice
        val stop = s.keySupport - TradeSignalEngine.stopBufferAtr(s.setupType) * (s.atr ?: 0.0)
        val risk = entry - stop
        val rr = if (risk > 0.0) (s.keyResistance - entry) / risk else null
        val upside = if (entry > 0.0) (s.keyResistance - entry) / entry * 100.0 else 0.0
        val score = score(s)
        val trigger = s.setupType != SetupAnalyzer.SETUP_RANGE
        // The analyzer flags a projected resistance only in the risk warning text.
        val projected = s.riskWarning.contains("resistance is projected")
        val actionable = TradeSignalEngine.suggest(s.toMarketContext())?.action == SignalAction.BUY_SETUP
        val volumeBreakout = actionable && s.setupType == SetupAnalyzer.SETUP_VOLUME_BREAKOUT
        val points = score * 2.0 +
            min(rr ?: 0.0, RR_CAP).coerceAtLeast(0.0) +
            (if (trigger) 1.0 else 0.0) +
            (if (s.shariahStatus == ShariahStatus.SHARIAH_COMPLIANT) 0.5 else 0.0) -
            (if (projected) 0.5 else 0.0) -
            (if (s.setupType == SetupAnalyzer.SETUP_BREAKOUT) BREAKOUT_PENALTY else 0.0) -
            (if (actionable && !volumeBreakout && s.assetClass == AssetClass.MY_STOCK) BURSA_BUY_SETUP_PENALTY else 0.0)
        return Rating(
            score = score,
            riskReward = rr,
            upsidePercent = upside,
            riskPercent = if (risk > 0.0 && entry > 0.0) risk / entry * 100.0 else null,
            actionable = actionable,
            targetProjected = projected,
            points = points,
            volumeBreakout = volumeBreakout,
        )
    }

    private fun DailySuggestion.toMarketContext() = MarketContext(
        assetClass = assetClass,
        shariahStatus = shariahStatus,
        shariahBasis = shariahBasis,
        lastPrice = referencePrice,
        setupType = setupType,
        keySupport = keySupport,
        keyResistance = keyResistance,
        atr = atr,
        sma20 = sma20,
        sma50 = sma50,
        avgDailyValue = avgDailyValue,
        exDividendDate = exDividendDate,
    )
}
