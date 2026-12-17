package com.tradeadvise.app.domain

import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.trade.PickRanker
import com.tradeadvise.app.ui.watchlist.WatchlistFilters
import com.tradeadvise.app.ui.watchlist.filterAndRank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PickRankerTest {

    /** Defaults: a clean uptrend pullback. Price 10, stop 9.8 − 0.5 × 0.4 = 9.6, target 11 → R:R 2.5. */
    private fun suggestion(
        id: String,
        assetClass: AssetClass = AssetClass.MY_STOCK,
        setupType: String = SetupAnalyzer.SETUP_PULLBACK,
        price: Double = 10.0,
        support: Double = 9.8,
        resistance: Double = 11.0,
        atr: Double? = 0.4,
        sma20: Double? = 9.9,
        sma50: Double? = 9.5,
        volumeRatio: Double? = 1.0,
        shariah: ShariahStatus = ShariahStatus.SHARIAH_COMPLIANT,
        riskWarning: String = "",
    ) = DailySuggestion(
        id = id, symbol = id, name = id, assetClass = assetClass,
        shariahStatus = shariah, shariahBasis = "test",
        paysDividend = null, dividendYieldPercent = null, exDividendDate = null,
        hasAgm = null, agmDate = null, agmStatus = null,
        setupType = setupType, timeframe = "Daily", referencePrice = price, keySupport = support, keyResistance = resistance,
        catalystNote = "", riskWarning = riskWarning, generatedDate = "2026-12-16", fetchedAt = 1L,
        dataSource = "test", atr = atr, sma20 = sma20, sma50 = sma50, avgDailyValue = 1e7, volumeRatio = volumeRatio,
    )

    @Test fun scoreCountsNearSupportAboveSma50AndVolumeSurge() {
        assertEquals(2, PickRanker.score(suggestion("A")))
        assertEquals(3, PickRanker.score(suggestion("B", volumeRatio = 1.5)))
        assertEquals(0, PickRanker.score(suggestion("C", support = 8.0, sma50 = 10.5)))
        // Sample data has no metrics: nothing counts.
        assertEquals(0, PickRanker.score(suggestion("D", atr = null, sma20 = null, sma50 = null, volumeRatio = null)))
    }

    @Test fun cleanPullbackIsActionableWithRiskReward() {
        val r = PickRanker.rank(listOf(suggestion("A"))).getValue("A")
        assertTrue(r.actionable)
        assertEquals(2.5, r.riskReward!!, 1e-9)
        assertEquals(10.0, r.upsidePercent, 1e-9)
        assertEquals(4.0, r.riskPercent!!, 1e-9)
        assertEquals(1, r.position)
    }

    @Test fun buySetupOutranksHigherScoringRangeWithNoTrigger() {
        val ranks = PickRanker.rank(
            listOf(
                suggestion("RANGE", setupType = SetupAnalyzer.SETUP_RANGE, volumeRatio = 2.0),
                suggestion("BUY"),
            ),
        )
        assertFalse(ranks.getValue("RANGE").actionable)
        assertTrue(ranks.getValue("RANGE").points > ranks.getValue("BUY").points)
        assertEquals(1, ranks.getValue("BUY").position)
        assertEquals(2, ranks.getValue("RANGE").position)
    }

    @Test fun rewardBelowTheAppMinimumIsNotActionable() {
        // Target 10.4: R:R 1.0, under the 1:1.5 minimum the trade signal uses.
        assertFalse(PickRanker.rank(listOf(suggestion("A", resistance = 10.4))).getValue("A").actionable)
    }

    @Test fun riskRewardIsCappedSoAThinStopCannotWinAlone() {
        val ranks = PickRanker.rank(
            listOf(
                // Score 1 (near support only), R:R 800 from a hair-thin stop, no trigger.
                suggestion("THIN", setupType = SetupAnalyzer.SETUP_RANGE, support = 9.99, atr = 0.01, resistance = 20.0, sma50 = 10.5),
                suggestion("SOLID", setupType = SetupAnalyzer.SETUP_RANGE, volumeRatio = 2.0),
            ),
        )
        assertEquals(1, ranks.getValue("SOLID").position)
    }

    @Test fun projectedTargetAndShariahAdjustPoints() {
        val ranks = PickRanker.rank(
            listOf(
                suggestion("PLAIN", shariah = ShariahStatus.UNVERIFIED),
                suggestion("PROJ", shariah = ShariahStatus.UNVERIFIED, riskWarning = "At range highs: resistance is projected (3 × ATR), not tested."),
                suggestion("HALAL"),
            ),
        )
        assertTrue(ranks.getValue("PROJ").targetProjected)
        assertEquals(listOf("HALAL", "PLAIN", "PROJ"), ranks.entries.sortedBy { it.value.position }.map { it.key })
    }

    @Test fun breakoutsRankBelowOtherBuySetups() {
        val ranks = PickRanker.rank(
            listOf(
                // Same levels and score: only the setup type differs. "BRK" sorts first alphabetically,
                // so it would come first without the penalty.
                suggestion("BRK", setupType = SetupAnalyzer.SETUP_BREAKOUT),
                suggestion("PUL"),
            ),
        )
        assertTrue(ranks.getValue("BRK").actionable)
        assertEquals(1, ranks.getValue("PUL").position)
        assertEquals(PickRanker.BREAKOUT_PENALTY, ranks.getValue("PUL").points - ranks.getValue("BRK").points, 1e-9)
    }

    @Test fun volumeBreakoutsUseTheirOwnPlanAndRankFirst() {
        // Same case as the pipeline's test_volume_breakout_plan_and_rank. Broken level 10, ATR 0.4: stop 9.6,
        // entry 10.2, target 12.0 (3R). A downtrend and a Bursa stock don't stop it ranking above a better-scoring pullback.
        val vb = suggestion("VB", setupType = SetupAnalyzer.SETUP_VOLUME_BREAKOUT, price = 10.2, support = 10.0, resistance = 12.0, sma20 = 10.5, sma50 = 11.0)
        val ranks = PickRanker.rank(listOf(vb, suggestion("PUL", AssetClass.US_STOCK, volumeRatio = 2.0)))
        val r = ranks.getValue("VB")
        assertTrue(r.actionable)
        assertTrue(r.volumeBreakout)
        assertEquals(3.0, r.riskReward!!, 1e-9)
        assertEquals(1, r.position)
        assertEquals(2, ranks.getValue("PUL").position)
        // Not a buy (non-Shariah): no head start.
        val notBuy = PickRanker.rank(listOf(vb.copy(shariahStatus = ShariahStatus.NON_SHARIAH), suggestion("PUL")))
        assertEquals(1, notBuy.getValue("PUL").position)
    }

    @Test fun bursaBuySetupsRankBelowUsOnesButAboveWaits() {
        val ranks = PickRanker.rank(
            listOf(
                // Same levels and score: only the market differs. "MY-BUY" sorts first alphabetically.
                suggestion("MY-BUY"),
                suggestion("US-BUY", AssetClass.US_STOCK),
                suggestion("US-WAIT", AssetClass.US_STOCK, resistance = 10.4),
            ),
        )
        assertEquals(listOf("US-BUY", "MY-BUY", "US-WAIT"), ranks.entries.sortedBy { it.value.position }.map { it.key })
        assertEquals(PickRanker.BURSA_BUY_SETUP_PENALTY, ranks.getValue("US-BUY").points - ranks.getValue("MY-BUY").points, 1e-9)
    }

    @Test fun mixesMarketsAndSortsTheFilteredList() {
        val all = listOf(
            suggestion("US-WAIT", AssetClass.US_STOCK, resistance = 10.4),
            suggestion("CR-BUY", AssetClass.CRYPTO),
            suggestion("MY-RANGE", setupType = SetupAnalyzer.SETUP_RANGE),
        )
        val ranks = PickRanker.rank(all)
        assertEquals(listOf("CR-BUY", "US-WAIT"), all.filterAndRank(WatchlistFilters(), ranks).map { it.id })
        assertEquals(3, all.filterAndRank(WatchlistFilters(picksOnly = false), ranks).size)
    }
}
