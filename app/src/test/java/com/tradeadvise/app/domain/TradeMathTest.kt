package com.tradeadvise.app.domain

import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ChecklistRule
import com.tradeadvise.app.domain.model.RuleCategory
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.trade.GateInput
import com.tradeadvise.app.domain.trade.PositionSizingCalculator
import com.tradeadvise.app.domain.trade.TradeDirection
import com.tradeadvise.app.domain.trade.TradeGatekeeper
import com.tradeadvise.app.domain.trade.TradeInputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TradeMathTest {

    private fun inputs(
        ac: AssetClass = AssetClass.US_STOCK,
        capital: Double? = 10_000.0,
        risk: Double = 1.0,
        entry: Double? = 100.0,
        stop: Double? = 95.0,
        tp: Double? = 110.0,
    ) = TradeInputs(ac, capital, risk, entry, stop, tp)

    @Test fun riskAmountIsCapitalTimesRiskPercent() {
        val c = PositionSizingCalculator.calculate(inputs(capital = 25_000.0, risk = 1.5))
        assertEquals(375.0, c.riskAmount!!, 1e-9)
    }

    @Test fun usStockPositionIsFractional() {
        val c = PositionSizingCalculator.calculate(inputs(entry = 178.5, stop = 172.0))
        // 100 / 6.5 = 15.384615... -> floor to 4dp
        assertEquals(15.3846, c.positionSize!!, 1e-9)
        assertEquals(TradeDirection.LONG, c.direction)
    }

    @Test fun bursaPositionRoundsDownToBoardLots() {
        val c = PositionSizingCalculator.calculate(inputs(ac = AssetClass.MY_STOCK, entry = 2.00, stop = 1.93, tp = 2.20))
        // 100 / 0.07 = 1428.57 shares -> 1400 (14 lots)
        assertEquals(1400.0, c.positionSize!!, 1e-9)
        assertEquals(14, c.lots)
    }

    @Test fun bursaExactLotIsNotLostToFloatingPointError() {
        // 2.0 - 1.9 in double is 0.10000000000000009; BigDecimal keeps it at exactly 1000 shares.
        val c = PositionSizingCalculator.calculate(inputs(ac = AssetClass.MY_STOCK, entry = 2.0, stop = 1.9, tp = 2.3))
        assertEquals(1000.0, c.positionSize!!, 1e-9)
    }

    @Test fun cryptoPositionUsesSixDecimals() {
        val c = PositionSizingCalculator.calculate(inputs(ac = AssetClass.CRYPTO, entry = 94_500.0, stop = 91_800.0, tp = 101_000.0))
        // 100 / 2700 = 0.037037...
        assertEquals(0.037037, c.positionSize!!, 1e-12)
    }

    @Test fun riskRewardRatio() {
        val c = PositionSizingCalculator.calculate(inputs(entry = 100.0, stop = 95.0, tp = 112.5))
        assertEquals(2.5, c.riskRewardRatio!!, 1e-9)
    }

    @Test fun shortDirectionInferredFromStopAboveEntry() {
        val c = PositionSizingCalculator.calculate(inputs(entry = 100.0, stop = 105.0, tp = 85.0))
        assertEquals(TradeDirection.SHORT, c.direction)
        assertEquals(3.0, c.riskRewardRatio!!, 1e-9)
    }

    @Test fun stopEqualToEntryYieldsNoSize() {
        val c = PositionSizingCalculator.calculate(inputs(entry = 100.0, stop = 100.0))
        assertNull(c.positionSize)
        assertNull(c.riskRewardRatio)
    }

    // Gatekeeper

    private val rules = listOf(
        ChecklistRule(1, null, RuleCategory.RISK, "Risk ok", "", isMandatory = true, orderIndex = 0),
        ChecklistRule(2, null, RuleCategory.SETUP, "Setup ok", "", isMandatory = true, orderIndex = 0),
        ChecklistRule(3, null, RuleCategory.SHARIAH, "Shariah verified", "", isMandatory = false, orderIndex = 0),
    )

    private fun gate(i: TradeInputs, checked: Set<Long> = setOf(1, 2), symbol: String = "NVDA") =
        TradeGatekeeper.evaluate(
            GateInput(
                symbol = symbol,
                assetClass = i.assetClass,
                shariahStatus = ShariahStatus.SHARIAH_COMPLIANT,
                exDividendDate = null,
                agmDate = null,
                inputs = i,
                calculation = PositionSizingCalculator.calculate(i),
                rules = rules,
                checkedRuleIds = checked,
                today = LocalDate.of(2026, 12, 11),
            ),
        )

    @Test fun gateOpensWhenAllConditionsMet() {
        val g = gate(inputs(tp = 110.0))
        assertTrue(g.blockers.toString(), g.canApprove)
    }

    @Test fun gateLockedWhenMandatoryUnchecked() {
        assertFalse(gate(inputs(), checked = setOf(1)).canApprove)
    }

    @Test fun optionalRuleDoesNotLockGate() {
        assertTrue(gate(inputs(), checked = setOf(1, 2)).canApprove)
    }

    @Test fun gateLockedWhenRiskAboveTwoPercent() {
        val g = gate(inputs(risk = 2.25))
        assertFalse(g.canApprove)
        assertTrue(g.riskPercentExceeded)
    }

    @Test fun exactlyTwoPercentRiskAndTwoRrIsAllowed() {
        assertTrue(gate(inputs(risk = 2.0, entry = 100.0, stop = 95.0, tp = 110.0)).canApprove)
    }

    @Test fun gateLockedWhenRiskRewardBelowMinimum() {
        // Entry 100, stop 95: target 107 is 1:1.4, under the 1:1.5 minimum.
        val g = gate(inputs(tp = 107.0))
        assertFalse(g.canApprove)
        assertTrue(g.riskRewardBelowMinimum)
    }

    @Test fun gateAcceptsExactlyTheMinimumRiskReward() {
        // Target 107.5 is exactly 1:1.5.
        assertFalse(gate(inputs(tp = 107.5)).riskRewardBelowMinimum)
    }

    @Test fun gateLockedWhenStopEqualsEntry() {
        assertFalse(gate(inputs(stop = 100.0)).canApprove)
    }

    @Test fun gateLockedWhenTakeProfitOnWrongSide() {
        assertFalse(gate(inputs(entry = 100.0, stop = 95.0, tp = 90.0)).canApprove)
    }

    @Test fun gateLockedWhenBursaBudgetBelowOneLot() {
        // RM 1,000 * 1% = RM 10 risk, 0.50 stop distance -> 20 shares -> 0 lots.
        val g = gate(inputs(ac = AssetClass.MY_STOCK, capital = 1_000.0, entry = 10.0, stop = 9.5, tp = 11.5), symbol = "TENAGA")
        assertFalse(g.canApprove)
    }
}
