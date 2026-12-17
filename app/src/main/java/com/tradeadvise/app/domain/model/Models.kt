package com.tradeadvise.app.domain.model

import com.tradeadvise.app.domain.market.SetupAnalyzer
import kotlinx.serialization.Serializable

data class ChecklistRule(
    val id: Long = 0,
    /** null = universal rule that applies to every asset class. */
    val assetClass: AssetClass?,
    val category: RuleCategory,
    val title: String,
    val description: String,
    val isMandatory: Boolean,
    val orderIndex: Int,
    /** Rule the app can evaluate from market data; null = manual. Cleared when a rule is edited. */
    val autoCheck: AutoCheck? = null,
)

data class DailySuggestion(
    val id: String,
    val symbol: String,
    val name: String,
    val assetClass: AssetClass,
    val shariahStatus: ShariahStatus,
    val shariahBasis: String,
    // Stock-only metadata: null for CRYPTO.
    val paysDividend: Boolean?,
    val dividendYieldPercent: Double?,
    val exDividendDate: String?,
    val hasAgm: Boolean?,
    val agmDate: String?,
    val agmStatus: String?,
    // Trade setup.
    val setupType: String,
    val timeframe: String,
    val referencePrice: Double,
    val keySupport: Double,
    val keyResistance: Double,
    val catalystNote: String,
    val riskWarning: String,
    val generatedDate: String,
    val fetchedAt: Long,
    /** Live data provider (e.g. "Binance"); null = illustrative sample data. */
    val dataSource: String? = null,
    /** Crypto only: SC-registered Malaysian exchange listing it (e.g. "Luno MY"); null = not listed there. */
    val malaysiaVenue: String? = null,
    // Daily-candle metrics behind the setup (null for sample data). Used by the checklist auto-checks.
    val atr: Double? = null,
    val sma20: Double? = null,
    val sma50: Double? = null,
    /** Average daily traded value over 20 days, in the quote currency (RM, US$, USDT). */
    val avgDailyValue: Double? = null,
    val volumeRatio: Double? = null,
    // Last closed daily bar (stocks, from the feed), dated generatedDate. Used to record trade outcomes.
    val barOpen: Double? = null,
    val barHigh: Double? = null,
    val barLow: Double? = null,
    val valuationTag: ValuationTag? = null,
    /** The measures behind [valuationTag], in words. */
    val valuationNote: String? = null,
) {
    val isLive: Boolean get() = dataSource != null

    /** Today's pick: an actionable setup (breakout, pullback, support bounce), not a range with no trigger. */
    val isTodaysPick: Boolean get() = setupType != SetupAnalyzer.SETUP_RANGE
}

/** Frozen copy of one checklist line at the moment a plan was logged. */
@Serializable
data class ChecklistSnapshotItem(
    val title: String,
    val category: RuleCategory,
    val isMandatory: Boolean,
    val isChecked: Boolean,
    /** Evidence when the app evaluated this rule from market data; null = ticked by hand. */
    val autoEvidence: String? = null,
)

data class TradePlanSession(
    val id: Long = 0,
    val symbol: String,
    val assetClass: AssetClass,
    val shariahStatus: ShariahStatus,
    val shariahBasis: String?,
    val paysDividend: Boolean,
    val dividendYieldPercent: Double?,
    val exDividendDate: String?,
    val hasUpcomingAgm: Boolean,
    val agmDate: String?,
    val accountCapital: Double,
    val riskPercentage: Double = 1.0,
    val riskAmount: Double,
    val entryPrice: Double,
    val stopLossPrice: Double,
    val takeProfitPrice: Double,
    val calculatedPositionSize: Double,
    val calculatedRiskRewardRatio: Double,
    val passedAllMandatoryChecks: Boolean,
    val status: TradeStatus,
    val notes: String,
    val checklistSnapshot: List<ChecklistSnapshotItem>,
    val createdAt: Long,
    /** When the plan was marked executed; null for plans executed before this was recorded. */
    val executedAt: Long? = null,
    /** Set automatically once price reaches the stop or the target; null = open (or not executed). */
    val outcome: TradeOutcome? = null,
    val exitPrice: Double? = null,
    val closedAt: Long? = null,
) {
    /** Result in multiples of the planned risk: +2.0 = won twice the risk, −1.0 = lost the planned risk. */
    val rMultiple: Double?
        get() {
            val exit = exitPrice ?: return null
            val risk = entryPrice - stopLossPrice
            return if (risk > 0.0) (exit - entryPrice) / risk else null
        }

    val isOpenTrade: Boolean get() = status == TradeStatus.EXECUTED && outcome == null
}

/** Results of trades that have ended (target hit or stopped out). */
data class TradeResults(
    val closedTrades: Int,
    val wins: Int,
    /** Sum of R multiples: +3.0 = three times the planned risk gained overall. */
    val totalR: Double,
) {
    val winRatePercent: Double? get() = if (closedTrades == 0) null else wins * 100.0 / closedTrades
    /** Average R per closed trade (expectancy). Positive = the trades made money on average. */
    val averageR: Double? get() = if (closedTrades == 0) null else totalR / closedTrades

    companion object {
        val EMPTY = TradeResults(0, 0, 0.0)

        fun from(sessions: List<TradePlanSession>): TradeResults {
            val closed = sessions.mapNotNull { s -> s.rMultiple?.takeIf { s.outcome != null } }
            return TradeResults(closed.size, closed.count { it > 0.0 }, closed.sum())
        }
    }
}

data class JournalStats(
    val totalPlans: Int,
    val averageRiskReward: Double?,
    /** Share of logged plans (0..100) that passed every mandatory check. */
    val complianceRatePercent: Double?,
    val results: TradeResults = TradeResults.EMPTY,
    /** Results split by market, only markets with at least one closed trade. */
    val resultsByMarket: Map<AssetClass, TradeResults> = emptyMap(),
    /** Executed trades still waiting for their stop or target. */
    val openTrades: Int = 0,
) {
    companion object {
        fun from(sessions: List<TradePlanSession>): JournalStats {
            if (sessions.isEmpty()) return JournalStats(0, null, null)
            val withRr = sessions.filter { it.calculatedRiskRewardRatio > 0.0 }
            val avgRr = if (withRr.isEmpty()) null else withRr.sumOf { it.calculatedRiskRewardRatio } / withRr.size
            val compliant = sessions.count { it.passedAllMandatoryChecks }
            return JournalStats(
                totalPlans = sessions.size,
                averageRiskReward = avgRr,
                complianceRatePercent = compliant * 100.0 / sessions.size,
                results = TradeResults.from(sessions),
                resultsByMarket = sessions.groupBy { it.assetClass }
                    .mapValues { (_, list) -> TradeResults.from(list) }
                    .filterValues { it.closedTrades > 0 },
                openTrades = sessions.count { it.isOpenTrade },
            )
        }
    }
}
