package com.tradeadvise.app.domain.model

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
) {
    val isLive: Boolean get() = dataSource != null
}

/** Frozen copy of one checklist line at the moment a plan was logged. */
@Serializable
data class ChecklistSnapshotItem(
    val title: String,
    val category: RuleCategory,
    val isMandatory: Boolean,
    val isChecked: Boolean,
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
)

data class JournalStats(
    val totalPlans: Int,
    val averageRiskReward: Double?,
    /** Share of logged plans (0..100) that passed every mandatory check. */
    val complianceRatePercent: Double?,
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
            )
        }
    }
}
