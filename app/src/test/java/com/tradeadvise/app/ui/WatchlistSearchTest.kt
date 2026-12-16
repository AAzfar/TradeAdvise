package com.tradeadvise.app.ui

import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.trade.PickRank
import com.tradeadvise.app.ui.watchlist.MarketFilter
import com.tradeadvise.app.ui.watchlist.WatchlistFilters
import com.tradeadvise.app.ui.watchlist.filterAndRank
import com.tradeadvise.app.ui.watchlist.searchRelevance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchlistSearchTest {

    private fun suggestion(
        id: String,
        symbol: String,
        name: String,
        assetClass: AssetClass,
        setupType: String = SetupAnalyzer.SETUP_RANGE,
        shariah: ShariahStatus = ShariahStatus.SHARIAH_COMPLIANT,
    ) = DailySuggestion(
        id = id, symbol = symbol, name = name, assetClass = assetClass,
        shariahStatus = shariah, shariahBasis = "test",
        paysDividend = null, dividendYieldPercent = null, exDividendDate = null,
        hasAgm = null, agmDate = null, agmStatus = null,
        setupType = setupType, timeframe = "Daily", referencePrice = 10.0, keySupport = 9.0, keyResistance = 12.0,
        catalystNote = "", riskWarning = "", generatedDate = "2026-12-16", fetchedAt = 1L,
    )

    private val tenaga = suggestion("MY-5347", "TENAGA", "Tenaga Nasional Berhad (5347)", AssetClass.MY_STOCK)
    private val petgas = suggestion("MY-6033", "PETGAS", "PETRONAS Gas Berhad (6033)", AssetClass.MY_STOCK, SetupAnalyzer.SETUP_PULLBACK)
    private val petdag = suggestion("MY-5681", "PETDAG", "PETRONAS Dagangan Berhad (5681)", AssetClass.MY_STOCK)
    private val btc = suggestion("CR-BTCUSDT", "BTC", "Bitcoin", AssetClass.CRYPTO)
    private val bch = suggestion("CR-BCHUSDT", "BCH", "Bitcoin Cash", AssetClass.CRYPTO, shariah = ShariahStatus.UNVERIFIED)
    private val sbux = suggestion("US-SBUX", "SBUX", "Starbucks Corporation", AssetClass.US_STOCK, SetupAnalyzer.SETUP_SUPPORT_BOUNCE)
    private val all = listOf(tenaga, petgas, petdag, btc, bch, sbux)

    private fun rank(vararg ids: String): Map<String, PickRank> = ids.mapIndexed { i, id ->
        id to PickRank(i + 1, 0, null, 0.0, null, actionable = false, targetProjected = false, points = 0.0)
    }.toMap()

    private val ranks = rank("US-SBUX", "MY-6033", "CR-BCHUSDT", "MY-5681", "CR-BTCUSDT", "MY-5347")

    private fun search(query: String, filters: WatchlistFilters = WatchlistFilters()) =
        all.filterAndRank(filters.copy(query = query), ranks).map { it.symbol }

    @Test fun matchesSymbolNameAndCodeIgnoringCase() {
        assertEquals(listOf("TENAGA"), search("tenaga"))
        assertEquals(listOf("TENAGA"), search("5347"))
        assertEquals(listOf("SBUX"), search("starbucks"))
        assertEquals(listOf("BTC"), search("btcusdt"))
    }

    @Test fun searchFindsAssetsThatAreNotTodaysPicks() {
        // Default filters show picks only; Tenaga is a range with no trigger, yet search still finds it.
        assertEquals(listOf("TENAGA"), search("TENAGA"))
    }

    @Test fun exactSymbolBeatsPrefixBeatsNameMatch() {
        // "b": symbols starting with B first, then names with a word starting with B ("Berhad"), then
        // anything containing it. SBUX is ranked #1 overall but only contains "b", so it comes last.
        assertEquals(listOf("BCH", "BTC", "PETGAS", "PETDAG", "TENAGA", "SBUX"), search("b"))
        assertEquals(0, searchRelevance(btc, "btc"))
        assertEquals(1, searchRelevance(petgas, "pet"))
        assertEquals(2, searchRelevance(btc, "bit"))
        assertEquals(3, searchRelevance(petgas, "tronas"))
    }

    @Test fun equalMatchesFollowTheRanking() {
        // Both start with "PET": PETGAS is ranked above PETDAG.
        assertEquals(listOf("PETGAS", "PETDAG"), search("pet"))
    }

    @Test fun everyWordMustMatch() {
        assertEquals(listOf("PETDAG"), search("petronas dagangan"))
        assertEquals(listOf("BCH"), search("bitcoin cash"))
        assertNull(searchRelevance(tenaga, "tenaga gas"))
    }

    @Test fun marketAndAttributeFiltersStillApply() {
        assertEquals(emptyList<String>(), search("tenaga", WatchlistFilters(market = MarketFilter.CRYPTO)))
        assertEquals(listOf("BTC"), search("bitcoin", WatchlistFilters(shariahOnly = true)))
    }

    @Test fun blankQueryKeepsTheNormalList() {
        assertEquals(listOf("SBUX", "PETGAS"), search("   "))
    }
}
