package com.tradeadvise.app.domain

import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.AutoCheck
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.trade.AutoChecklist
import com.tradeadvise.app.domain.trade.AutoStatus
import com.tradeadvise.app.domain.trade.MarketContext
import com.tradeadvise.app.domain.trade.PositionSizingCalculator
import com.tradeadvise.app.domain.trade.PriceTicks
import com.tradeadvise.app.domain.trade.SignalAction
import com.tradeadvise.app.domain.trade.TradeInputs
import com.tradeadvise.app.domain.trade.TradeSignalEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AutoChecklistTest {

    private val today = LocalDate.of(2026, 12, 15)

    /** A Bursa counter in an uptrend bouncing off support at 4.00 with resistance at 4.80. */
    private fun market(
        price: Double = 4.10,
        setup: String = SetupAnalyzer.SETUP_SUPPORT_BOUNCE,
        sma20: Double = 4.05,
        sma50: Double = 3.90,
        shariah: ShariahStatus = ShariahStatus.SHARIAH_COMPLIANT,
        basis: String = "SC SAC list (2026-11-27)",
        exDiv: String? = null,
    ) = MarketContext(
        assetClass = AssetClass.MY_STOCK,
        shariahStatus = shariah,
        shariahBasis = basis,
        lastPrice = price,
        setupType = setup,
        keySupport = 4.00,
        keyResistance = 4.80,
        atr = 0.08,
        sma20 = sma20,
        sma50 = sma50,
        avgDailyValue = 20_000_000.0,
        exDividendDate = exDiv,
    )

    private fun check(c: AutoCheck, m: MarketContext = market(), entry: Double = 4.10, stop: Double = 3.98, risk: Double = 1.0): AutoStatus {
        val inputs = TradeInputs(AssetClass.MY_STOCK, 10_000.0, risk, entry, stop, 4.80)
        return AutoChecklist.evaluate(c, m, inputs, PositionSizingCalculator.calculate(inputs), today).status
    }

    @Test fun riskCap() {
        assertEquals(AutoStatus.PASS, check(AutoCheck.RISK_CAP, risk = 2.0))
        assertEquals(AutoStatus.FAIL, check(AutoCheck.RISK_CAP, risk = 2.5))
    }

    @Test fun stopMustSitJustBelowSupport() {
        assertEquals(AutoStatus.PASS, check(AutoCheck.STOP_AT_INVALIDATION, stop = 3.98))
        assertEquals(AutoStatus.FAIL, check(AutoCheck.STOP_AT_INVALIDATION, stop = 4.02)) // above support
        assertEquals(AutoStatus.FAIL, check(AutoCheck.STOP_AT_INVALIDATION, stop = 3.80)) // 2.5 ATR below
    }

    @Test fun setupAndTrend() {
        assertEquals(AutoStatus.PASS, check(AutoCheck.SETUP_PLAYBOOK))
        assertEquals(AutoStatus.FAIL, check(AutoCheck.SETUP_PLAYBOOK, market(setup = SetupAnalyzer.SETUP_RANGE)))
        assertEquals(AutoStatus.PASS, check(AutoCheck.TREND_ALIGNED))
        assertEquals(AutoStatus.FAIL, check(AutoCheck.TREND_ALIGNED, market(sma20 = 3.80)))
    }

    @Test fun liquidityComparesPositionToTurnover() {
        // RM100 risk / 0.12 per share = 833 -> 800 shares = RM3,280, far under 1% of RM20M.
        assertEquals(AutoStatus.PASS, check(AutoCheck.LIQUIDITY))
        val thin = market().copy(avgDailyValue = 100_000.0)
        assertEquals(AutoStatus.FAIL, check(AutoCheck.LIQUIDITY, thin))
    }

    @Test fun shariahAndExDividend() {
        assertEquals(AutoStatus.PASS, check(AutoCheck.SHARIAH_LIST))
        assertEquals(AutoStatus.REVIEW, check(AutoCheck.SHARIAH_LIST, market(shariah = ShariahStatus.UNVERIFIED, basis = "Industry screen OK")))
        assertEquals(AutoStatus.FAIL, check(AutoCheck.SHARIAH_LIST, market(shariah = ShariahStatus.NON_SHARIAH)))
        assertEquals(AutoStatus.REVIEW, check(AutoCheck.EX_DIVIDEND))
        assertEquals(AutoStatus.REVIEW, check(AutoCheck.EX_DIVIDEND, market(exDiv = "2026-12-20")))
        assertEquals(AutoStatus.PASS, check(AutoCheck.EX_DIVIDEND, market(exDiv = "2027-02-01")))
    }

    @Test fun signalBuySetupWithLevelsOnTicks() {
        val s = TradeSignalEngine.suggest(market())!!
        assertEquals(SignalAction.BUY_SETUP, s.action)
        assertEquals(4.10, s.entry!!, 1e-9)
        assertEquals(3.96, s.stopLoss!!, 1e-9) // 4.00 - 0.5 x 0.08, on the 0.01 tick
        assertEquals(4.80, s.takeProfit!!, 1e-9)
        assertTrue(s.riskReward!! >= PositionSizingCalculator.MIN_RISK_REWARD)
    }

    @Test fun signalWaitsWhenRewardTooSmallAndOffersBetterEntry() {
        val s = TradeSignalEngine.suggest(market(price = 4.60, setup = SetupAnalyzer.SETUP_PULLBACK, sma20 = 4.55))!!
        assertEquals(SignalAction.WAIT, s.action)
        assertNotNull(s.entry)
        // The better entry gives at least the minimum R:R to resistance.
        assertTrue((s.takeProfit!! - s.entry!!) / (s.entry!! - s.stopLoss!!) >= PositionSizingCalculator.MIN_RISK_REWARD - 1e-9)
    }

    @Test fun signalWaitsOnRangeOrDowntrendAndAvoidsNonShariah() {
        assertEquals(SignalAction.WAIT, TradeSignalEngine.suggest(market(setup = SetupAnalyzer.SETUP_RANGE))!!.action)
        assertEquals(SignalAction.WAIT, TradeSignalEngine.suggest(market(sma20 = 3.80))!!.action)
        val avoid = TradeSignalEngine.suggest(market(shariah = ShariahStatus.NON_SHARIAH))!!
        assertEquals(SignalAction.AVOID, avoid.action)
        assertNull(avoid.stopLoss)
    }

    @Test fun waitPlanNeverBuysAboveTheMarket() {
        // Range near support: price already gives a big R:R, so the wait plan uses the current price.
        val s = TradeSignalEngine.suggest(market(price = 4.05, setup = SetupAnalyzer.SETUP_RANGE))!!
        assertEquals(SignalAction.WAIT, s.action)
        assertEquals(4.05, s.entry!!, 1e-9)
    }

    @Test fun volumeBreakoutSignalUsesItsTestedPlan() {
        // Broken level 4.00, ATR 0.08: stop 3.92, entry 4.10, target 4.10 + 3 × 0.18 = 4.64. In a downtrend.
        val m = market(setup = SetupAnalyzer.SETUP_VOLUME_BREAKOUT, sma20 = 3.80).copy(keyResistance = 4.64)
        val s = TradeSignalEngine.suggest(m)!!
        assertEquals(SignalAction.BUY_SETUP, s.action)
        assertEquals(3.92, s.stopLoss!!, 1e-9)
        assertEquals(4.64, s.takeProfit!!, 1e-9)
        assertEquals(3.0, s.riskReward!!, 1e-9)
        assertEquals(20, s.holdDays)
        assertTrue(s.reasons.any { it.startsWith("Time exit") })
        assertNull(TradeSignalEngine.suggest(market())!!.holdDays)
        // The checklist agrees: no trend filter for it, and its 1 ATR stop passes (with a tick for rounding).
        assertEquals(AutoStatus.PASS, check(AutoCheck.TREND_ALIGNED, m))
        assertEquals(AutoStatus.PASS, check(AutoCheck.STOP_AT_INVALIDATION, m, stop = 3.92))
        assertEquals(AutoStatus.PASS, check(AutoCheck.STOP_AT_INVALIDATION, m, stop = 3.91))
        assertEquals(AutoStatus.FAIL, check(AutoCheck.STOP_AT_INVALIDATION, m, stop = 3.90))
    }

    @Test fun timeExitCountsWeekdays() {
        val wed = LocalDate.of(2026, 12, 16)
        val my = AssetClass.MY_STOCK
        assertEquals(LocalDate.of(2027, 1, 13), TradeSignalEngine.timeExitDate(wed, 20, my))
        assertEquals(LocalDate.of(2026, 12, 21), TradeSignalEngine.timeExitDate(LocalDate.of(2026, 12, 18), 1, my)) // Fri → Mon
        assertEquals(
            "Time exit: sell at the close on Wed 13 Jan 2027 (20 trading days) if neither the stop nor the target is hit.",
            TradeSignalEngine.timeExitNote(wed, 20, my),
        )
        // Crypto trades every day: 20 calendar days.
        assertEquals(LocalDate.of(2027, 1, 5), TradeSignalEngine.timeExitDate(wed, 20, AssetClass.CRYPTO))
        assertEquals(
            "Time exit: sell at the close on Tue 5 Jan 2027 (20 days; the daily close is 00:00 UTC) if neither the stop nor the target is hit.",
            TradeSignalEngine.timeExitNote(wed, 20, AssetClass.CRYPTO),
        )
    }

    @Test fun noSignalWithoutData() {
        assertNull(TradeSignalEngine.suggest(market().copy(atr = null)))
    }

    @Test fun bursaAndCryptoTicks() {
        assertEquals(0.995, PriceTicks.roundDown(0.998, AssetClass.MY_STOCK), 1e-9)
        assertEquals(12.34, PriceTicks.roundDown(12.35, AssetClass.MY_STOCK), 1e-9)
        assertEquals(101.1, PriceTicks.roundDown(101.19, AssetClass.MY_STOCK), 1e-9)
        assertEquals(98765.0, PriceTicks.roundDown(98765.43, AssetClass.CRYPTO), 1e-9)
        assertEquals(0.23456, PriceTicks.roundDown(0.234567, AssetClass.CRYPTO), 1e-12)
    }
}
