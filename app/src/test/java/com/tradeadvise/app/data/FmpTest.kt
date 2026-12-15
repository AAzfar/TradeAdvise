package com.tradeadvise.app.data

import com.tradeadvise.app.data.local.entity.DailySuggestionEntity
import com.tradeadvise.app.data.remote.DailySuggestionDto
import com.tradeadvise.app.data.remote.WatchlistFetch
import com.tradeadvise.app.data.remote.stocks.FmpException
import com.tradeadvise.app.data.remote.stocks.FmpParser
import com.tradeadvise.app.data.remote.stocks.FmpScreenerRow
import com.tradeadvise.app.data.remote.stocks.ShariahBusinessScreen
import com.tradeadvise.app.data.remote.stocks.UsStockUniverse
import com.tradeadvise.app.data.repository.WatchlistRepositoryImpl
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ShariahStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FmpTest {

    private fun json(s: String) = Json.parseToJsonElement(s)

    // Parsing

    @Test fun errorObjectWithHttp200Throws() {
        val e = runCatching { FmpParser.screener(json("""{"Error Message":"Limit Reach . Please upgrade your plan"}""")) }.exceptionOrNull()
        assertTrue(e is FmpException)
        assertTrue(e!!.message!!.contains("Limit Reach"))
    }

    @Test fun parsesFlatEodArrayNewestFirstIntoOldestFirstCandles() {
        val c = FmpParser.candles(
            json(
                """[{"symbol":"AAPL","date":"2026-12-14","open":2,"high":3,"low":1,"close":2.5,"volume":100,"vwap":2.1},
                    {"symbol":"AAPL","date":"2026-12-11","open":1,"high":2,"low":0.5,"close":1.5,"volume":90}]""",
            ),
        )
        assertEquals(listOf(1.5, 2.5), c.map { it.close })
        assertTrue(c.all { it.closeTime > it.openTime })
    }

    @Test fun parsesLegacyHistoricalWrapper() {
        val c = FmpParser.candles(json("""{"symbol":"AAPL","historical":[{"date":"2026-12-14","open":1,"high":2,"low":0.5,"close":1.8,"volume":5}]}"""))
        assertEquals(1.8, c.single().close, 1e-12)
    }

    @Test fun barsWithoutCloseAreDropped() {
        val c = FmpParser.candles(json("""[{"date":"2026-12-14","open":1},{"date":"bad","close":2},{"date":"2026-12-13","close":3}]"""))
        assertEquals(listOf(3.0), c.map { it.close })
    }

    @Test fun screenerToleratesMissingAndExtraFields() {
        val rows = FmpParser.screener(json("""[{"symbol":"X","marketCap":1e9,"someNewField":true},{"symbol":"Y","price":null}]"""))
        assertEquals(listOf("X", "Y"), rows.map { it.symbol })
        assertNull(rows[1].price)
    }

    // Universe selection

    private fun row(sym: String, cap: Double, name: String = sym, etf: Boolean = false, ex: String? = "NASDAQ") =
        FmpScreenerRow(symbol = sym, companyName = name, marketCap = cap, price = 10.0, isEtf = etf, exchangeShortName = ex)

    @Test fun selectsLargestOperatingCompaniesOneShareClassEach() {
        val rows = listOf(
            row("GOOG", 2.0e12, "Alphabet Inc."),
            row("GOOGL", 2.1e12, "Alphabet Inc."),
            row("SPY", 5e12, "SPDR S&P 500", etf = true),
            row("TSM", 1e12, ex = "OTC"),
            row("MSFT", 3e12, "Microsoft"),
            row("SMALL", 1e9),
        )
        assertEquals(listOf("MSFT", "GOOGL", "SMALL"), UsStockUniverse.select(rows).map { it.symbol })
        assertEquals(listOf("MSFT"), UsStockUniverse.select(rows, n = 1).map { it.symbol })
    }

    @Test fun universeExcludesNonShariahIndustriesAndBackfillsToN() {
        val rows = listOf(
            row("JPM", 9e11, "JPMorgan").copy(industry = "Banks - Diversified"),
            row("BRK-B", 8e11, "Berkshire").copy(industry = "Insurance - Diversified"),
            row("NVDA", 4e12, "NVIDIA").copy(industry = "Semiconductors"),
            row("COST", 4e11, "Costco").copy(industry = "Discount Stores"),
        )
        assertEquals(listOf("NVDA", "COST"), UsStockUniverse.select(rows, n = 2).map { it.symbol })
    }

    // Shariah business-activity screen

    @Test fun excludesImpermissibleIndustries() {
        listOf("Banks - Diversified", "Insurance - Life", "Tobacco", "Beverages - Brewers", "Gambling, Resorts & Casinos")
            .forEach { assertEquals(it, ShariahStatus.NON_SHARIAH, ShariahBusinessScreen.classify("X", it).first) }
    }

    @Test fun otherIndustriesStayUnverifiedNotCompliant() {
        val (status, basis) = ShariahBusinessScreen.classify("Technology", "Semiconductors")
        assertEquals(ShariahStatus.UNVERIFIED, status)
        assertEquals(ShariahBusinessScreen.RATIOS_PENDING, basis)
    }

    // Per-market refresh merge

    private fun entity(id: String, ac: AssetClass, live: Boolean, date: String = "2026-12-15") = DailySuggestionEntity(
        id = id, symbol = id, name = id, assetClass = ac, shariahStatus = ShariahStatus.UNVERIFIED, shariahBasis = "",
        paysDividend = null, dividendYieldPercent = null, exDividendDate = null, hasAgm = null, agmDate = null, agmStatus = null,
        setupType = "", timeframe = "", referencePrice = 1.0, keySupport = 0.9, keyResistance = 1.1, catalystNote = "",
        riskWarning = "", generatedDate = date, fetchedAt = 1L, dataSource = if (live) "FMP" else null,
    )

    private fun dto(id: String, ac: AssetClass) = DailySuggestionDto(
        id = id, symbol = id, name = id, assetClass = ac, shariahStatus = ShariahStatus.UNVERIFIED, shariahBasis = "",
        setupType = "", timeframe = "", referencePrice = 1.0, keySupport = 0.9, keyResistance = 1.1,
        catalystNote = "", riskWarning = "", generatedDate = "2026-12-15", dataSource = "x",
    )

    @Test fun usIsSkippedOnlyWhenLiveDataFromTodayIsCached() {
        val once = setOf(AssetClass.US_STOCK)
        assertEquals(once, WatchlistRepositoryImpl.quotaSkips(listOf(entity("A", AssetClass.US_STOCK, live = true)), once, "2026-12-15"))
        assertTrue(WatchlistRepositoryImpl.quotaSkips(listOf(entity("A", AssetClass.US_STOCK, live = false)), once, "2026-12-15").isEmpty())
        assertTrue(WatchlistRepositoryImpl.quotaSkips(listOf(entity("A", AssetClass.US_STOCK, live = true, date = "2026-12-14")), once, "2026-12-15").isEmpty())
    }

    @Test fun failedMarketKeepsItsCachedRowsWhileOthersUpdate() {
        val cached = listOf(entity("OLD-US", AssetClass.US_STOCK, true), entity("OLD-BTC", AssetClass.CRYPTO, true))
        val fetch = WatchlistFetch(listOf(dto("NEW-BTC", AssetClass.CRYPTO)), failures = mapOf(AssetClass.US_STOCK to "429"))
        val merged = WatchlistRepositoryImpl.mergeRefresh(cached, fetch, skip = emptySet(), fetchedAt = 99L)!!
        assertEquals(setOf("NEW-BTC", "OLD-US"), merged.map { it.id }.toSet())
    }

    @Test fun skippedMarketKeepsCachedRows() {
        val cached = listOf(entity("US1", AssetClass.US_STOCK, true))
        val merged = WatchlistRepositoryImpl.mergeRefresh(cached, WatchlistFetch(listOf(dto("BTC", AssetClass.CRYPTO))), setOf(AssetClass.US_STOCK), 5L)!!
        assertEquals(setOf("BTC", "US1"), merged.map { it.id }.toSet())
    }

    @Test fun mergeDropsNonShariahRowsFromAnySource() {
        val cachedBank = entity("OLD-BANK", AssetClass.US_STOCK, true).copy(shariahStatus = ShariahStatus.NON_SHARIAH)
        val freshCoin = dto("BAD", AssetClass.CRYPTO).copy(shariahStatus = ShariahStatus.NON_SHARIAH)
        val merged = WatchlistRepositoryImpl.mergeRefresh(
            listOf(cachedBank), WatchlistFetch(listOf(freshCoin, dto("BTC", AssetClass.CRYPTO))), setOf(AssetClass.US_STOCK), 1L,
        )!!
        assertEquals(listOf("BTC"), merged.map { it.id })
    }

    @Test fun totalFailureKeepsCacheUntouched() {
        val fetch = WatchlistFetch(emptyList(), failures = mapOf(AssetClass.CRYPTO to "down", AssetClass.US_STOCK to "down"))
        assertNull(WatchlistRepositoryImpl.mergeRefresh(listOf(entity("X", AssetClass.CRYPTO, true)), fetch, emptySet(), 1L))
    }

    @Suppress("unused") private fun unused(e: JsonElement) = e
}
