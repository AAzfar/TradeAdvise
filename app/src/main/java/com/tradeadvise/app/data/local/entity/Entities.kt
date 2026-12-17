package com.tradeadvise.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.RuleCategory
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.TradeOutcome
import com.tradeadvise.app.domain.model.TradeStatus
import com.tradeadvise.app.domain.model.ValuationTag

// Enum columns use Room's built-in enum <-> TEXT (enum name) adapter.

@Entity(tableName = "checklist_rules", indices = [Index("assetClass"), Index("category")])
data class ChecklistRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val assetClass: AssetClass?,
    val category: RuleCategory,
    val title: String,
    val description: String,
    val isMandatory: Boolean,
    val orderIndex: Int,
    val isDefault: Boolean = false,
    /** AutoCheck name; null = manual rule. Added in DB version 3. */
    val autoCheck: String? = null,
)

@Entity(tableName = "trade_plan_sessions", indices = [Index("createdAt"), Index("status")])
data class TradePlanSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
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
    /** JSON array of ChecklistSnapshotItem. */
    val checklistSnapshotJson: String,
    val createdAt: Long,
    // Added in DB version 4: automatic trade outcomes.
    val executedAt: Long? = null,
    val outcome: TradeOutcome? = null,
    val exitPrice: Double? = null,
    val closedAt: Long? = null,
)

@Entity(tableName = "daily_suggestions", indices = [Index("assetClass"), Index("generatedDate")])
data class DailySuggestionEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val name: String,
    val assetClass: AssetClass,
    val shariahStatus: ShariahStatus,
    val shariahBasis: String,
    val paysDividend: Boolean?,
    val dividendYieldPercent: Double?,
    val exDividendDate: String?,
    val hasAgm: Boolean?,
    val agmDate: String?,
    val agmStatus: String?,
    val setupType: String,
    val timeframe: String,
    val referencePrice: Double,
    val keySupport: Double,
    val keyResistance: Double,
    val catalystNote: String,
    val riskWarning: String,
    val generatedDate: String,
    val fetchedAt: Long,
    /** Live data provider (e.g. "Binance"); null = sample data. Added in DB version 2. */
    val dataSource: String? = null,
    /** Crypto only: Malaysian exchange listing it; null = not listed. Added in DB version 2. */
    val malaysiaVenue: String? = null,
    // Added in DB version 3.
    val atr: Double? = null,
    val sma20: Double? = null,
    val sma50: Double? = null,
    val avgDailyValue: Double? = null,
    val volumeRatio: Double? = null,
    // Added in DB version 4: last closed daily bar.
    val barOpen: Double? = null,
    val barHigh: Double? = null,
    val barLow: Double? = null,
    // Added in DB version 5.
    val valuationTag: ValuationTag? = null,
    val valuationNote: String? = null,
)
