package com.tradeadvise.app.data

import com.tradeadvise.app.data.remote.stocks.FmpApi
import com.tradeadvise.app.data.remote.stocks.FmpApiKeyInterceptor
import com.tradeadvise.app.data.remote.stocks.FmpEndpoints
import com.tradeadvise.app.data.remote.stocks.FmpParser
import com.tradeadvise.app.data.remote.stocks.UsStockUniverse
import com.tradeadvise.app.domain.market.SetupAnalyzer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.LocalDate

/**
 * Confirms the real FMP response shapes with ~6 API calls (not the full 200-stock refresh).
 * Skipped unless FMP_API_KEY is set:
 *   FMP_API_KEY=yourkey ./gradlew testDebugUnitTest --tests '*FmpLiveSmokeTest*'
 */
class FmpLiveSmokeTest {

    @Test fun realResponsesParse() = runBlocking {
        val key = System.getenv("FMP_API_KEY").orEmpty()
        assumeTrue("Set FMP_API_KEY to run", key.isNotBlank())

        val api = Retrofit.Builder()
            .baseUrl("https://${FmpEndpoints.HOST}/")
            .client(OkHttpClient.Builder().addInterceptor(FmpApiKeyInterceptor(key)).build())
            .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(FmpApi::class.java)
        val today = LocalDate.now()

        val raw = api.get(FmpEndpoints.SCREENER, mapOf("country" to "US", "isEtf" to "false", "isFund" to "false", "isActivelyTrading" to "true", "marketCapMoreThan" to "5000000000", "limit" to "1000"))
        val universe = UsStockUniverse.select(FmpParser.screener(raw))
        println("Screener: ${universe.size} selected. Top 5: " + universe.take(5).joinToString { "${it.symbol} (${it.industry})" })
        assertTrue("expected ~200 US stocks, got ${universe.size}", universe.size >= 150)

        val window = mapOf("from" to today.toString(), "to" to today.plusDays(60).toString())
        println("Dividend calendar events: ${FmpParser.events(api.get(FmpEndpoints.DIVIDENDS_CALENDAR, window)).size}")
        println("Earnings calendar events: ${FmpParser.events(api.get(FmpEndpoints.EARNINGS_CALENDAR, window)).size}")

        for (row in universe.take(3)) {
            val candles = FmpParser.candles(
                api.get(FmpEndpoints.HISTORICAL_EOD, mapOf("symbol" to row.symbol, "from" to today.minusDays(200).toString(), "to" to today.toString())),
            )
            val a = SetupAnalyzer.analyze(candles.filter { it.closeTime < System.currentTimeMillis() }, candles.last().close)
            println("${row.symbol}: ${candles.size} bars, ${a.setupType}, S=${a.keySupport} R=${a.keyResistance}")
            assertTrue(candles.size >= SetupAnalyzer.MIN_CANDLES)
        }
    }
}
