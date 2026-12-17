package com.tradeadvise.app.data

import com.tradeadvise.app.data.remote.stocks.StockFeedDto
import com.tradeadvise.app.data.remote.stocks.StockFeedParser
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.ValuationTag
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StockFeedTest {

    /** Same configuration as AppModule.provideJson. */
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Shape written by pipeline/stockfeed/feed.py, including fields the app ignores (score, code). */
    private fun feed(usMarket: String) = """
        {"schemaVersion":1,"generatedAt":"2026-12-15T09:30:00Z",
         "markets":{"MY_STOCK":{"asOf":"2026-12-15","count":1,"universe":200,"excludedNonShariah":40,"failed":0,"shariahListAsOf":"2026-11","error":null},
                    "US_STOCK":$usMarket},
         "suggestions":[
          {"id":"MY-5347","symbol":"TENAGA","name":"Tenaga Nasional Berhad (5347)","assetClass":"MY_STOCK",
           "shariahStatus":"SHARIAH_COMPLIANT","shariahBasis":"SC SAC list (2026-11)","paysDividend":true,
           "dividendYieldPercent":3.1,"exDividendDate":null,"hasAgm":null,"agmDate":null,"agmStatus":null,
           "setupType":"Support Bounce","timeframe":"Daily","referencePrice":13.42,"keySupport":13.1,"keyResistance":14.0,
           "catalystNote":"7-day change +1.2%. Setup score 2/3.","riskWarning":"Daily range (ATR 14) is 1.8% of price.",
           "generatedDate":"2026-12-15","dataSource":"Yahoo (daily batch)","malaysiaVenue":null,"score":2,"code":"5347"}
         ]}
    """.trimIndent()

    @Test fun decodesPipelineOutputAndSplitsByMarket() {
        val dto = json.decodeFromString<StockFeedDto>(feed("""{"asOf":null,"count":0,"error":"RuntimeError: boom"}"""))
        val result = StockFeedParser.split(dto)

        val tenaga = result.suggestions.getValue(AssetClass.MY_STOCK).single()
        assertEquals("TENAGA", tenaga.symbol)
        assertEquals(ShariahStatus.SHARIAH_COMPLIANT, tenaga.shariahStatus)
        assertNull(tenaga.hasAgm)
        assertEquals("Yahoo (daily batch)", tenaga.dataSource)

        // A failed market is reported, so the repository keeps its cached rows.
        assertTrue(AssetClass.US_STOCK !in result.suggestions)
        assertTrue(result.failures.getValue(AssetClass.US_STOCK).contains("boom"))
    }

    @Test fun readsValuationTagsAndDropsStaleCoinMetrics() {
        val text = feed("""{"asOf":null,"count":0,"error":"x"}""")
            .replace("\"score\":2", "\"valuationTag\":\"UNDERVALUED\",\"valuationNote\":\"Cheap on P/B 0.80.\",\"score\":2")
            .replaceFirst("\"schemaVersion\":1", """"schemaVersion":1,"cryptoValuation":{"asOf":"2026-12-15","coins":{"BTC":{"mvrv":0.87,"usageBasis":null}}}""")
        val result = StockFeedParser.split(json.decodeFromString<StockFeedDto>(text))
        val tenaga = result.suggestions.getValue(AssetClass.MY_STOCK).single()
        assertEquals(ValuationTag.UNDERVALUED, tenaga.valuationTag)
        assertEquals("Cheap on P/B 0.80.", tenaga.valuationNote)

        val coins = result.cryptoValuation!!
        assertEquals(0.87, coins.metricsOn(LocalDate.parse("2026-12-22")).getValue("BTC").mvrv!!, 0.0)
        assertTrue(coins.metricsOn(LocalDate.parse("2026-12-23")).isEmpty())
    }

    @Test fun unknownValuationTagAndOlderFeedsStillLoad() {
        val old = feed("""{"asOf":null,"count":0,"error":"x"}""")
        val newer = old.replace("\"score\":2", "\"valuationTag\":\"SOMETHING_NEW\",\"score\":2")
        for (text in listOf(old, newer)) {
            val result = StockFeedParser.split(json.decodeFromString<StockFeedDto>(text))
            assertNull(result.suggestions.getValue(AssetClass.MY_STOCK).single().valuationTag)
            assertNull(result.cryptoValuation)
        }
    }

    @Test fun marketWithoutRowsIsAFailure() {
        val dto = json.decodeFromString<StockFeedDto>(feed("""{"asOf":"2026-12-15","count":0,"error":null}"""))
        assertEquals("stock feed has no rows", StockFeedParser.split(dto).failures[AssetClass.US_STOCK])
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownSchema() {
        StockFeedParser.split(StockFeedDto(schemaVersion = 2, generatedAt = "x"))
    }
}
