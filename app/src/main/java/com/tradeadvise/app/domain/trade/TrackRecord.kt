package com.tradeadvise.app.domain.trade

import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Results of one group of simulated trades, in R (result ÷ planned risk). */
data class TrackRecordStats(
    val trades: Int,
    val avgR: Double,
    val winRatePercent: Double,
    val targetHitPercent: Double,
    val stoppedPercent: Double,
)

/**
 * How buy setups have done, from the weekly ranking check (pipeline/evaluate_ranking.py): a year of
 * backtested picks, one position per stock at a time, before trading costs.
 */
data class TrackRecord(
    /** "backtest" (rebuilt from price history) or "recorded" (the picks the feed actually published). */
    val source: String,
    val from: LocalDate?,
    val to: LocalDate?,
    val tradingDays: Int,
    val buySetups: TrackRecordStats,
    val byMarket: Map<AssetClass, TrackRecordStats>,
    /** The rule the trades were tested with; compared with the app's own constants. */
    val stopBufferAtr: Double,
    val minRiskReward: Double,
    /** The volume breakout trades among [buySetups]; null if none finished. */
    val volumeBreakouts: TrackRecordStats? = null,
    /** The volume breakout plan tested: stop ATRs, target R, hold days; null before volume breakouts existed. */
    val volumeBreakoutRule: Triple<Double, Double, Int>? = null,
    val includesCosts: Boolean,
) {
    val isPositive: Boolean get() = buySetups.avgR > 0.0

    /** False when the check ran with a different stop, R:R or volume breakout rule than this version of the app uses. */
    val matchesAppRule: Boolean
        get() = abs(stopBufferAtr - TradeSignalEngine.STOP_BUFFER_ATR) < 1e-9 &&
            abs(minRiskReward - PositionSizingCalculator.MIN_RISK_REWARD) < 1e-9 &&
            volumeBreakoutRule == APP_VOLUME_BREAKOUT_RULE

    companion object {
        val APP_VOLUME_BREAKOUT_RULE = Triple(
            SetupAnalyzer.VOLUME_BREAKOUT_STOP_ATR,
            SetupAnalyzer.VOLUME_BREAKOUT_TARGET_R,
            SetupAnalyzer.VOLUME_BREAKOUT_HOLD_DAYS,
        )
    }
}

/** The watchlist's track-record lines. */
object TrackRecordText {
    private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

    /** e.g. "Buy setups have averaged −0.02R per trade over the past year (backtest, 995 trades)." */
    fun headline(tr: TrackRecord): String {
        val period = if (tr.tradingDays >= 240) "the past year" else "the last ${tr.tradingDays} trading days"
        val trades = "${tr.buySetups.trades} trade" + if (tr.buySetups.trades == 1) "" else "s"
        return "Buy setups have averaged ${r(tr.buySetups.avgR)} per trade over $period (${tr.source}, $trades)."
    }

    /** e.g. "Dec 2025 – Nov 2026 · 25% hit target, 64% stopped · Bursa −0.04R, US 0.00R · Volume breakouts +0.11R (120) · Before trading costs; not a forecast." */
    fun detail(tr: TrackRecord): String {
        val parts = mutableListOf<String>()
        if (tr.from != null && tr.to != null) parts += "${MONTH.format(tr.from)} – ${MONTH.format(tr.to)}"
        parts += "${tr.buySetups.targetHitPercent.roundToInt()}% hit target, ${tr.buySetups.stoppedPercent.roundToInt()}% stopped"
        val markets = listOf(AssetClass.MY_STOCK to "Bursa", AssetClass.US_STOCK to "US")
            .mapNotNull { (m, name) -> tr.byMarket[m]?.let { "$name ${r(it.avgR)}" } }
        if (markets.isNotEmpty()) parts += markets.joinToString(", ")
        tr.volumeBreakouts?.let { parts += "Volume breakouts ${r(it.avgR)} (${it.trades})" }
        if (!tr.matchesAppRule) parts += "Tested with an older rule"
        parts += (if (tr.includesCosts) "After trading costs" else "Before trading costs") + "; not a forecast."
        return parts.joinToString(" · ")
    }

    /** Signed R with a real minus sign; values that round to zero show as 0.00R. */
    fun r(value: Double): String {
        if (abs(value) < 0.005) return "0.00R"
        val s = String.format(Locale.US, "%+.2fR", value)
        return s.replace('-', '−')
    }
}
