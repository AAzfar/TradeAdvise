package com.tradeadvise.app.domain

import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.JournalStats
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.TradeOutcome
import com.tradeadvise.app.domain.model.TradePlanSession
import com.tradeadvise.app.domain.model.TradeStatus
import com.tradeadvise.app.domain.trade.OutcomeHit
import com.tradeadvise.app.domain.trade.OutcomeTracker
import com.tradeadvise.app.domain.trade.PriceBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutcomesTest {

    // Entry 10, stop 9.5 (risk 0.5), target 11 (2R).
    private fun plan(
        assetClass: AssetClass = AssetClass.CRYPTO,
        status: TradeStatus = TradeStatus.EXECUTED,
        outcome: TradeOutcome? = null,
        exit: Double? = null,
    ) = TradePlanSession(
        symbol = "X", assetClass = assetClass,
        shariahStatus = ShariahStatus.SHARIAH_COMPLIANT, shariahBasis = null,
        paysDividend = false, dividendYieldPercent = null, exDividendDate = null,
        hasUpcomingAgm = false, agmDate = null,
        accountCapital = 10_000.0, riskAmount = 100.0,
        entryPrice = 10.0, stopLossPrice = 9.5, takeProfitPrice = 11.0,
        calculatedPositionSize = 200.0, calculatedRiskRewardRatio = 2.0,
        passedAllMandatoryChecks = true, status = status, notes = "",
        checklistSnapshot = emptyList(), createdAt = 0L,
        outcome = outcome, exitPrice = exit,
    )

    @Test fun barInsideTheLevelsKeepsTheTradeOpen() {
        assertNull(OutcomeTracker.fromBar(plan(), PriceBar(open = 10.1, high = 10.8, low = 9.6)))
    }

    @Test fun touchingALevelExitsAtTheLevel() {
        assertEquals(OutcomeHit(TradeOutcome.STOPPED_OUT, 9.5), OutcomeTracker.fromBar(plan(), PriceBar(10.0, 10.4, 9.4)))
        assertEquals(OutcomeHit(TradeOutcome.TARGET_HIT, 11.0), OutcomeTracker.fromBar(plan(), PriceBar(10.0, 11.3, 9.8)))
    }

    @Test fun gapsExitAtTheOpen() {
        assertEquals(OutcomeHit(TradeOutcome.STOPPED_OUT, 9.2), OutcomeTracker.fromBar(plan(), PriceBar(9.2, 9.9, 9.0)))
        assertEquals(OutcomeHit(TradeOutcome.TARGET_HIT, 11.4), OutcomeTracker.fromBar(plan(), PriceBar(11.4, 11.8, 11.1)))
    }

    @Test fun aBarTouchingBothLevelsCountsAsStoppedOut() {
        assertEquals(TradeOutcome.STOPPED_OUT, OutcomeTracker.fromBar(plan(), PriceBar(10.0, 11.5, 9.0))!!.outcome)
    }

    @Test fun firstDecisiveBarWins() {
        val bars = listOf(PriceBar(10.0, 10.5, 9.8), PriceBar(10.4, 11.2, 10.2), PriceBar(10.0, 10.1, 9.0))
        assertEquals(OutcomeHit(TradeOutcome.TARGET_HIT, 11.0), OutcomeTracker.fromBars(plan(), bars))
    }

    @Test fun livePriceBeyondALevelFillsAtTheLevel() {
        assertEquals(OutcomeHit(TradeOutcome.STOPPED_OUT, 9.5), OutcomeTracker.fromPrice(plan(), 9.3))
        assertEquals(OutcomeHit(TradeOutcome.TARGET_HIT, 11.0), OutcomeTracker.fromPrice(plan(), 11.2))
        assertNull(OutcomeTracker.fromPrice(plan(), 10.4))
    }

    @Test fun rMultipleMeasuresTheResultInPlannedRisk() {
        assertEquals(2.0, plan(outcome = TradeOutcome.TARGET_HIT, exit = 11.0).rMultiple!!, 1e-9)
        assertEquals(-1.0, plan(outcome = TradeOutcome.STOPPED_OUT, exit = 9.5).rMultiple!!, 1e-9)
        assertEquals(-1.6, plan(outcome = TradeOutcome.STOPPED_OUT, exit = 9.2).rMultiple!!, 1e-9)
        assertNull(plan().rMultiple)
    }

    @Test fun statsCountClosedTradesWinRateAndAverageR() {
        val stats = JournalStats.from(
            listOf(
                plan(outcome = TradeOutcome.TARGET_HIT, exit = 11.0), // +2R
                plan(outcome = TradeOutcome.STOPPED_OUT, exit = 9.5), // -1R
                plan(AssetClass.MY_STOCK, outcome = TradeOutcome.TARGET_HIT, exit = 11.0), // +2R
                plan(), // open
                plan(status = TradeStatus.APPROVED), // not executed
            ),
        )
        assertEquals(3, stats.results.closedTrades)
        assertEquals(2, stats.results.wins)
        assertEquals(66.67, stats.results.winRatePercent!!, 0.01)
        assertEquals(3.0, stats.results.totalR, 1e-9)
        assertEquals(1.0, stats.results.averageR!!, 1e-9)
        assertEquals(1, stats.openTrades)
        assertEquals(setOf(AssetClass.CRYPTO, AssetClass.MY_STOCK), stats.resultsByMarket.keys)
        assertEquals(1.0, stats.resultsByMarket.getValue(AssetClass.CRYPTO).totalR, 1e-9)
    }

    @Test fun noClosedTradesMeansNoRates() {
        val stats = JournalStats.from(listOf(plan()))
        assertEquals(0, stats.results.closedTrades)
        assertNull(stats.results.winRatePercent)
        assertNull(stats.results.averageR)
    }
}
