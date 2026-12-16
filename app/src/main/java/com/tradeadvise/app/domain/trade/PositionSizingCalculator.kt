package com.tradeadvise.app.domain.trade

import com.tradeadvise.app.domain.model.AssetClass
import java.math.BigDecimal
import java.math.RoundingMode

data class TradeInputs(
    val assetClass: AssetClass,
    val accountCapital: Double?,
    val riskPercent: Double,
    val entryPrice: Double?,
    val stopLossPrice: Double?,
    val takeProfitPrice: Double?,
)

enum class TradeDirection { LONG, SHORT }

/**
 * Output of the live math engine. Every field is null when the inputs it depends on are
 * missing or invalid, so the UI can render "—" instead of a misleading number.
 */
data class TradeCalculation(
    val riskAmount: Double? = null,
    val perUnitRisk: Double? = null,
    val rawPositionSize: Double? = null,
    /** Position size after lot / precision rounding (always rounded DOWN so risk never exceeds budget). */
    val positionSize: Double? = null,
    /** Number of 100-share board lots (Bursa only). */
    val lots: Int? = null,
    val positionValue: Double? = null,
    /** Money actually at risk after rounding: positionSize * perUnitRisk. */
    val actualRiskAmount: Double? = null,
    val potentialReward: Double? = null,
    /** Reward multiple of risk, i.e. R:R of 1 : riskRewardRatio. */
    val riskRewardRatio: Double? = null,
    val direction: TradeDirection? = null,
    /** True when take-profit is on the correct side of entry for the inferred direction. */
    val takeProfitValid: Boolean = false,
)

object PositionSizingCalculator {
    const val MAX_RISK_PERCENT = 2.0
    /**
     * Minimum reward:risk for a plan (checklist gate and trade signal). 1:1.5 with a 0.5 × ATR stop
     * was stopped out less and did better than 1:2 with a 0.25 × ATR stop in a 250-day backtest
     * (pipeline/evaluate_ranking.py). Change together with pipeline/stockfeed/ranking.py.
     */
    const val MIN_RISK_REWARD = 1.5
    const val BURSA_LOT_SIZE = 100
    const val US_STOCK_DECIMALS = 4
    const val CRYPTO_DECIMALS = 6

    private val HUNDRED = BigDecimal(100)
    private val LOT = BigDecimal(BURSA_LOT_SIZE)

    fun calculate(inputs: TradeInputs): TradeCalculation {
        val capital = inputs.accountCapital?.takeIf { it > 0.0 }
        val riskPct = inputs.riskPercent.takeIf { it > 0.0 }

        // Risk Amount = Account Capital * (Risk % / 100)
        val riskBd: BigDecimal? = if (capital != null && riskPct != null) {
            BigDecimal.valueOf(capital).multiply(BigDecimal.valueOf(riskPct)).divide(HUNDRED)
        } else null

        val entry = inputs.entryPrice?.takeIf { it > 0.0 }
        val stop = inputs.stopLossPrice?.takeIf { it > 0.0 }
        if (entry == null || stop == null) {
            return TradeCalculation(riskAmount = riskBd?.toDouble())
        }

        val entryBd = BigDecimal.valueOf(entry)
        val stopBd = BigDecimal.valueOf(stop)
        val perUnitBd = entryBd.subtract(stopBd).abs()
        if (perUnitBd.signum() == 0) {
            // Stop == entry: position size is undefined (division by zero).
            return TradeCalculation(riskAmount = riskBd?.toDouble())
        }
        val direction = if (stopBd < entryBd) TradeDirection.LONG else TradeDirection.SHORT

        // Position Size = Risk Amount / |Entry - Stop|
        var rawSize: BigDecimal? = null
        var size: BigDecimal? = null
        var lots: Int? = null
        if (riskBd != null) {
            rawSize = riskBd.divide(perUnitBd, 10, RoundingMode.HALF_UP)
            size = roundPositionSize(rawSize, inputs.assetClass)
            if (inputs.assetClass == AssetClass.MY_STOCK) lots = size.divide(LOT).toInt()
        }

        // R:R = |TP - Entry| / |Entry - Stop|, valid only if TP sits on the profit side.
        val tp = inputs.takeProfitPrice?.takeIf { it > 0.0 }
        var rr: BigDecimal? = null
        var tpValid = false
        var rewardPerUnit: BigDecimal? = null
        if (tp != null) {
            val tpBd = BigDecimal.valueOf(tp)
            tpValid = when (direction) {
                TradeDirection.LONG -> tpBd > entryBd
                TradeDirection.SHORT -> tpBd < entryBd
            }
            if (tpValid) {
                rewardPerUnit = tpBd.subtract(entryBd).abs()
                rr = rewardPerUnit.divide(perUnitBd, 4, RoundingMode.HALF_UP)
            }
        }

        return TradeCalculation(
            riskAmount = riskBd?.toDouble(),
            perUnitRisk = perUnitBd.toDouble(),
            rawPositionSize = rawSize?.toDouble(),
            positionSize = size?.toDouble(),
            lots = lots,
            positionValue = size?.multiply(entryBd)?.toDouble(),
            actualRiskAmount = size?.multiply(perUnitBd)?.toDouble(),
            potentialReward = if (size != null && rewardPerUnit != null) size.multiply(rewardPerUnit).toDouble() else null,
            riskRewardRatio = rr?.toDouble(),
            direction = direction,
            takeProfitValid = tpValid,
        )
    }

    /**
     * MY_STOCK: whole 100-share board lots. US_STOCK / CRYPTO: fractional units.
     * Always rounds down so the realised risk never exceeds the risk budget.
     */
    fun roundPositionSize(rawSize: BigDecimal, assetClass: AssetClass): BigDecimal = when (assetClass) {
        AssetClass.MY_STOCK -> rawSize.divide(LOT, 0, RoundingMode.DOWN).multiply(LOT)
        AssetClass.US_STOCK -> rawSize.setScale(US_STOCK_DECIMALS, RoundingMode.DOWN)
        AssetClass.CRYPTO -> rawSize.setScale(CRYPTO_DECIMALS, RoundingMode.DOWN)
    }
}
