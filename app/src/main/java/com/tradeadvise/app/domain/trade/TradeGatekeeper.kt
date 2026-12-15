package com.tradeadvise.app.domain.trade

import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ChecklistRule
import com.tradeadvise.app.domain.model.ShariahStatus
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlin.math.abs

data class GateInput(
    val symbol: String,
    val assetClass: AssetClass,
    val shariahStatus: ShariahStatus,
    val exDividendDate: String?,
    val agmDate: String?,
    val inputs: TradeInputs,
    val calculation: TradeCalculation,
    val rules: List<ChecklistRule>,
    val checkedRuleIds: Set<Long>,
    val today: LocalDate,
    /** Extra non-blocking warning, e.g. crypto not available on a Malaysian exchange. */
    val availabilityWarning: String? = null,
    /** Mandatory rules that market data contradicts, as "title: evidence". Each one blocks. */
    val autoFailures: List<String> = emptyList(),
)

data class GateResult(
    /** True only when there are no blockers: the "Approve & Log" CTA is unlocked. */
    val canApprove: Boolean,
    val blockers: List<String>,
    val warnings: List<String>,
    val mandatoryChecked: Int,
    val mandatoryTotal: Int,
    val optionalChecked: Int,
    val optionalTotal: Int,
    val riskPercentExceeded: Boolean,
    val riskRewardBelowMinimum: Boolean,
) {
    val allMandatoryChecked: Boolean get() = mandatoryChecked == mandatoryTotal
}

object TradeGatekeeper {
    const val EX_DIVIDEND_WARNING_DAYS = 10L
    const val AGM_WARNING_DAYS = 14L
    private const val EPSILON = 1e-9

    fun evaluate(input: GateInput): GateResult {
        val blockers = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val inputs = input.inputs
        val calc = input.calculation

        if (input.symbol.isBlank()) blockers += "Enter the symbol you plan to trade."

        // 1. Mandatory checklist items.
        val mandatory = input.rules.filter { it.isMandatory }
        val optional = input.rules.filterNot { it.isMandatory }
        val mandatoryChecked = mandatory.count { it.id in input.checkedRuleIds }
        val optionalChecked = optional.count { it.id in input.checkedRuleIds }
        val mandatoryMissing = mandatory.size - mandatoryChecked
        input.autoFailures.forEach { blockers += "Failed check: $it" }
        val manualMissing = mandatoryMissing - input.autoFailures.size
        if (manualMissing > 0) {
            blockers += "$manualMissing mandatory checklist item${if (manualMissing == 1) "" else "s"} still unchecked."
        }
        if (optional.size - optionalChecked > 0) {
            warnings += "${optional.size - optionalChecked} optional checklist item(s) unchecked."
        }

        // 2. Price and capital validity.
        val capital = inputs.accountCapital
        if (capital == null || capital <= 0.0) blockers += "Enter your account capital."
        val entry = inputs.entryPrice
        val stop = inputs.stopLossPrice
        val tp = inputs.takeProfitPrice
        if (entry == null || entry <= 0.0) blockers += "Enter a valid entry price."
        when {
            stop == null || stop <= 0.0 -> blockers += "Enter a stop-loss price. No stop, no trade."
            entry != null && abs(stop - entry) < EPSILON -> blockers += "Stop-loss cannot equal the entry price."
        }
        if (tp == null || tp <= 0.0) {
            blockers += "Enter a take-profit price."
        } else if (calc.direction != null && !calc.takeProfitValid) {
            blockers += when (calc.direction) {
                TradeDirection.LONG -> "Take-profit must be above entry for a long (stop is below entry)."
                TradeDirection.SHORT -> "Take-profit must be below entry for a short (stop is above entry)."
            }
        }

        // 3. Risk % cap.
        val riskExceeded = inputs.riskPercent > PositionSizingCalculator.MAX_RISK_PERCENT + EPSILON
        if (inputs.riskPercent <= 0.0) blockers += "Risk % must be greater than 0."
        if (riskExceeded) {
            blockers += "Risk of ${fmt(inputs.riskPercent)}% exceeds the ${fmt(PositionSizingCalculator.MAX_RISK_PERCENT)}% per-trade cap."
        }

        // 4. Risk-to-reward floor.
        val rr = calc.riskRewardRatio
        val rrBelow = rr != null && rr + EPSILON < PositionSizingCalculator.MIN_RISK_REWARD
        if (rrBelow) {
            blockers += "R:R of 1:${fmt(rr!!)} is below the minimum 1:${fmt(PositionSizingCalculator.MIN_RISK_REWARD)}."
        }

        // 5. A sized position must exist.
        val size = calc.positionSize
        if (size != null && size <= 0.0) {
            blockers += if (input.assetClass == AssetClass.MY_STOCK) {
                "Risk budget is too small to buy one ${PositionSizingCalculator.BURSA_LOT_SIZE}-share lot at this stop distance."
            } else {
                "Calculated position size is zero. Widen the risk budget or tighten the stop."
            }
        }
        val value = calc.positionValue
        if (capital != null && capital > 0.0 && value != null && value > capital + EPSILON) {
            warnings += "Position value exceeds account capital, so it would need margin or leverage."
        }
        if (calc.direction == TradeDirection.SHORT && input.shariahStatus == ShariahStatus.SHARIAH_COMPLIANT) {
            warnings += "Short selling is generally not permissible under Shariah screening. Review before proceeding."
        }

        // 6. Shariah status and corporate events (informational; enforce via mandatory rules).
        when (input.shariahStatus) {
            ShariahStatus.NON_SHARIAH -> warnings += "${input.symbol.ifBlank { "This asset" }} is not Shariah-compliant."
            ShariahStatus.UNVERIFIED -> warnings += "Shariah status is unverified. Check it against the latest screening list."
            ShariahStatus.SHARIAH_COMPLIANT -> Unit
        }
        input.availabilityWarning?.let { warnings += it }
        if (input.assetClass.isStock) {
            daysUntil(input.exDividendDate, input.today)?.let { d ->
                if (d in 0..EX_DIVIDEND_WARNING_DAYS) {
                    warnings += "Ex-dividend date is in $d day(s). Expect a price adjustment equal to the dividend on the ex-date."
                }
            }
            daysUntil(input.agmDate, input.today)?.let { d ->
                if (d in 0..AGM_WARNING_DAYS) {
                    warnings += "AGM is in $d day(s). Corporate proposals can drive volatility."
                }
            }
        }

        return GateResult(
            canApprove = blockers.isEmpty(),
            blockers = blockers,
            warnings = warnings,
            mandatoryChecked = mandatoryChecked,
            mandatoryTotal = mandatory.size,
            optionalChecked = optionalChecked,
            optionalTotal = optional.size,
            riskPercentExceeded = riskExceeded,
            riskRewardBelowMinimum = rrBelow,
        )
    }

    fun daysUntil(isoDate: String?, today: LocalDate): Long? {
        if (isoDate.isNullOrBlank()) return null
        return try {
            ChronoUnit.DAYS.between(today, LocalDate.parse(isoDate))
        } catch (e: DateTimeParseException) {
            null
        }
    }

    private fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)
}
