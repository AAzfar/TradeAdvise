package com.tradeadvise.app.domain

import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.TradePlanSession
import com.tradeadvise.app.domain.model.TradeStatus
import com.tradeadvise.app.domain.trade.MorningDigest
import com.tradeadvise.app.domain.trade.PlanAlertState
import com.tradeadvise.app.domain.trade.PlanAlertType
import com.tradeadvise.app.domain.trade.PlanAlerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsTest {

    // Plan: entry 10, stop 9.5, target 11.
    private fun plan(status: TradeStatus, id: Long = 1) = TradePlanSession(
        id = id, symbol = "BTC/USDT", assetClass = AssetClass.CRYPTO,
        shariahStatus = ShariahStatus.SHARIAH_COMPLIANT, shariahBasis = null,
        paysDividend = false, dividendYieldPercent = null, exDividendDate = null,
        hasUpcomingAgm = false, agmDate = null,
        accountCapital = 10_000.0, riskAmount = 100.0,
        entryPrice = 10.0, stopLossPrice = 9.5, takeProfitPrice = 11.0,
        calculatedPositionSize = 200.0, calculatedRiskRewardRatio = 2.0,
        passedAllMandatoryChecks = true, status = status, notes = "",
        checklistSnapshot = emptyList(), createdAt = 0L,
    )

    private fun check(status: TradeStatus, price: Double, state: PlanAlertState = PlanAlertState()) =
        PlanAlerts.evaluate(plan(status), price, state) { "%.2f".format(it) }

    private fun types(status: TradeStatus, price: Double, state: PlanAlertState = PlanAlertState()) =
        check(status, price, state).first.map { it.type }

    @Test fun firstCheckOnlyRecordsThePriceForEntry() {
        val (alerts, state) = check(TradeStatus.APPROVED, 10.0)
        assertTrue(alerts.isEmpty())
        assertEquals(10.0, state.lastPrice!!, 0.0)
    }

    @Test fun entryFiresWhenPriceCrossesItEitherWay() {
        assertEquals(listOf(PlanAlertType.ENTRY), types(TradeStatus.APPROVED, 9.9, PlanAlertState(lastPrice = 10.3)))
        assertEquals(listOf(PlanAlertType.ENTRY), types(TradeStatus.APPROVED, 10.1, PlanAlertState(lastPrice = 9.8)))
        assertEquals(emptyList<PlanAlertType>(), types(TradeStatus.APPROVED, 10.5, PlanAlertState(lastPrice = 10.3)))
    }

    @Test fun executedPlansGetNoEntryAlert() {
        assertEquals(emptyList<PlanAlertType>(), types(TradeStatus.EXECUTED, 9.9, PlanAlertState(lastPrice = 10.3)))
    }

    @Test fun stopAndTargetFireEvenOnTheFirstCheck() {
        assertEquals(listOf(PlanAlertType.STOP), types(TradeStatus.EXECUTED, 9.5))
        assertEquals(listOf(PlanAlertType.TARGET), types(TradeStatus.EXECUTED, 11.2))
    }

    @Test fun fallingThroughEntryToTheStopSendsOnlyTheStop() {
        val (alerts, _) = check(TradeStatus.APPROVED, 9.4, PlanAlertState(lastPrice = 10.3))
        assertEquals(listOf(PlanAlertType.STOP), alerts.map { it.type })
        assertEquals("BTC/USDT fell to your stop", alerts.single().message.title)
    }

    @Test fun messagesDifferBeforeAndAfterEntry() {
        assertEquals("BTC/USDT hit your stop", check(TradeStatus.EXECUTED, 9.0).first.single().message.title)
        assertEquals("BTC/USDT reached your target", check(TradeStatus.EXECUTED, 11.0).first.single().message.title)
        assertEquals("BTC/USDT reached your target before entry", check(TradeStatus.APPROVED, 11.0).first.single().message.title)
        assertTrue(check(TradeStatus.EXECUTED, 9.0).first.single().message.text.contains("stop 9.50"))
    }

    @Test fun eachAlertIsSentOnlyOnce() {
        val (_, afterFirst) = check(TradeStatus.EXECUTED, 9.0)
        assertEquals(emptyList<PlanAlertType>(), types(TradeStatus.EXECUTED, 8.8, afterFirst))
        // A different alert for the same plan still comes through.
        assertEquals(listOf(PlanAlertType.TARGET), types(TradeStatus.EXECUTED, 11.5, afterFirst))
    }

    @Test fun executingAnApprovedPlanResetsItsAlerts() {
        val (_, approvedStop) = check(TradeStatus.APPROVED, 9.0)
        assertEquals(listOf(PlanAlertType.STOP), types(TradeStatus.EXECUTED, 9.0, approvedStop))
    }

    @Test fun inactivePlansAreIgnored() {
        assertEquals(emptyList<PlanAlertType>(), types(TradeStatus.DRAFT, 9.0))
        assertEquals(emptyList<PlanAlertType>(), types(TradeStatus.CANCELLED, 12.0))
    }

    @Test fun cryptoBaseNormalisesSymbols() {
        assertEquals("BTC", PlanAlerts.cryptoBase("BTC/USDT"))
        assertEquals("BTC", PlanAlerts.cryptoBase("btcusdt"))
        assertEquals("RENDER", PlanAlerts.cryptoBase(" render "))
    }

    // Morning digest

    private fun suggestion(id: String, setupType: String, resistance: Double = 11.0) = DailySuggestion(
        id = id, symbol = id, name = id, assetClass = AssetClass.MY_STOCK,
        shariahStatus = ShariahStatus.SHARIAH_COMPLIANT, shariahBasis = "test",
        paysDividend = null, dividendYieldPercent = null, exDividendDate = null,
        hasAgm = null, agmDate = null, agmStatus = null,
        setupType = setupType, timeframe = "Daily", referencePrice = 10.0, keySupport = 9.8, keyResistance = resistance,
        catalystNote = "", riskWarning = "", generatedDate = "2026-12-16", fetchedAt = 1L,
        dataSource = "test", atr = 0.4, sma20 = 9.9, sma50 = 9.5, avgDailyValue = 1e7, volumeRatio = 1.0,
    )

    @Test fun digestNamesTheTopThreeBuySetups() {
        val all = listOf(
            suggestion("A", SetupAnalyzer.SETUP_PULLBACK, resistance = 11.0),
            suggestion("B", SetupAnalyzer.SETUP_PULLBACK, resistance = 11.2),
            suggestion("C", SetupAnalyzer.SETUP_PULLBACK, resistance = 11.4),
            suggestion("D", SetupAnalyzer.SETUP_PULLBACK, resistance = 11.6),
            suggestion("WAIT", SetupAnalyzer.SETUP_RANGE),
        )
        val digest = MorningDigest.build(all)!!
        assertEquals("4 buy setups today", digest.title)
        // B, C and D all hit the R:R cap, so upside decides: D, C, B; A (lower R:R) is 4th.
        assertEquals("#1 D, #2 C, #3 B and 1 more", digest.text)
    }

    @Test fun digestForOneSetup() {
        val digest = MorningDigest.build(listOf(suggestion("A", SetupAnalyzer.SETUP_PULLBACK)))!!
        assertEquals("1 buy setup today", digest.title)
        assertEquals("#1 A", digest.text)
    }

    @Test fun noDigestWithoutBuySetups() {
        assertNull(MorningDigest.build(listOf(suggestion("WAIT", SetupAnalyzer.SETUP_RANGE))))
        assertNull(MorningDigest.build(emptyList()))
    }
}
