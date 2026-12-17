package com.tradeadvise.app.ui

import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.ValuationTag
import com.tradeadvise.app.ui.watchlist.MarketFilter
import com.tradeadvise.app.ui.watchlist.WatchlistFilters
import com.tradeadvise.app.ui.watchlist.applyFilters
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchlistFilterTest {

    private fun suggestion(id: String, assetClass: AssetClass, setupType: String) = DailySuggestion(
        id = id, symbol = id, name = id, assetClass = assetClass,
        shariahStatus = ShariahStatus.SHARIAH_COMPLIANT, shariahBasis = "test",
        paysDividend = null, dividendYieldPercent = null, exDividendDate = null,
        hasAgm = null, agmDate = null, agmStatus = null,
        setupType = setupType, timeframe = "Daily", referencePrice = 10.0, keySupport = 9.0, keyResistance = 12.0,
        catalystNote = "", riskWarning = "", generatedDate = "2026-12-15", fetchedAt = 1L,
    )

    private val all = listOf(
        suggestion("BRK", AssetClass.MY_STOCK, SetupAnalyzer.SETUP_BREAKOUT),
        suggestion("RNG", AssetClass.MY_STOCK, SetupAnalyzer.SETUP_RANGE),
        suggestion("PUL", AssetClass.US_STOCK, SetupAnalyzer.SETUP_PULLBACK),
        suggestion("BNC", AssetClass.CRYPTO, SetupAnalyzer.SETUP_SUPPORT_BOUNCE),
        suggestion("CRG", AssetClass.CRYPTO, SetupAnalyzer.SETUP_RANGE),
    )

    @Test fun defaultShowsOnlyTodaysPicksAcrossMarkets() {
        assertEquals(listOf("BRK", "PUL", "BNC"), all.applyFilters(WatchlistFilters()).map { it.id })
    }

    @Test fun marketChipStillShowsOnlyPicks() {
        val f = WatchlistFilters(market = MarketFilter.CRYPTO)
        assertEquals(listOf("BNC"), all.applyFilters(f).map { it.id })
    }

    @Test fun undervaluedFilterLeavesOutValueTraps() {
        val tagged = listOf(
            all[0].copy(valuationTag = ValuationTag.UNDERVALUED),
            all[1].copy(valuationTag = ValuationTag.UNDERVALUED),
            all[2].copy(valuationTag = ValuationTag.VALUE_TRAP_RISK),
            all[3],
        )
        val f = WatchlistFilters(undervaluedOnly = true)
        assertEquals(listOf("BRK"), tagged.applyFilters(f).map { it.id })
        assertEquals(listOf("BRK", "RNG"), tagged.applyFilters(f.copy(picksOnly = false)).map { it.id })
    }

    @Test fun allCategoriesShowsEverything() {
        assertEquals(5, all.applyFilters(WatchlistFilters(picksOnly = false)).size)
        assertEquals(listOf("BRK", "RNG"), all.applyFilters(WatchlistFilters(picksOnly = false, market = MarketFilter.MY)).map { it.id })
    }
}
