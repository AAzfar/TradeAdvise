package com.tradeadvise.app.data

import com.tradeadvise.app.data.remote.crypto.BinanceMarketApi
import com.tradeadvise.app.data.remote.crypto.BitgetMarketApi
import com.tradeadvise.app.data.remote.crypto.CryptoAssetCatalog
import com.tradeadvise.app.data.remote.crypto.CryptoSuggestionSource
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.AutoCheck
import com.tradeadvise.app.domain.trade.AutoChecklist
import com.tradeadvise.app.domain.trade.MarketContext
import com.tradeadvise.app.domain.trade.PositionSizingCalculator
import com.tradeadvise.app.domain.trade.TradeInputs
import com.tradeadvise.app.domain.trade.TradeSignalEngine
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.Clock
import java.time.LocalDate

/**
 * Hits the real Binance and Bitget APIs for every tracked coin. Skipped unless LIVE_CRYPTO=1, so
 * normal test runs stay offline:
 *   LIVE_CRYPTO=1 ./gradlew testDebugUnitTest --tests '*CryptoLiveSmokeTest*'
 */
class CryptoLiveSmokeTest {

    private fun source(): CryptoSuggestionSource {
        val retrofit = Retrofit.Builder()
            .baseUrl("https://localhost/") // every call passes an absolute @Url
            .client(OkHttpClient())
            .addConverterFactory(Json { ignoreUnknownKeys = true; coerceInputValues = true }.asConverterFactory("application/json".toMediaType()))
            .build()
        return CryptoSuggestionSource(
            retrofit.create(BinanceMarketApi::class.java),
            retrofit.create(BitgetMarketApi::class.java),
            Clock.systemUTC(),
        )
    }

    /** One coin, as the checklist loads it: live levels, metrics, the auto-checks and the signal. */
    @Test fun checklistSignalFromLiveData() = runBlocking {
        assumeTrue("Set LIVE_CRYPTO=1 to run", System.getenv("LIVE_CRYPTO") == "1")
        for (id in listOf("CR-BTCUSDT", "CR-ETHUSDT", "CR-BGBUSDT")) {
            val s = source().fetchOne(id, LocalDate.now())
            val m = MarketContext(
                s.assetClass, s.shariahStatus, s.shariahBasis, s.referencePrice, s.setupType, s.keySupport,
                s.keyResistance, s.atr, s.sma20, s.sma50, s.avgDailyValue, null,
            )
            assertTrue("$id metrics", s.atr != null && s.sma20 != null && s.avgDailyValue != null)
            val signal = TradeSignalEngine.suggest(m)
            println("$id ${s.dataSource} price=${s.referencePrice} S=${s.keySupport} R=${s.keyResistance} atr=${s.atr} sma50=${s.sma50} adv=${s.avgDailyValue}")
            println("  setup=${s.setupType} -> ${signal?.action} ${signal?.headline} entry=${signal?.entry} sl=${signal?.stopLoss} tp=${signal?.takeProfit} rr=${signal?.riskReward}")
            signal?.reasons?.forEach { println("    - $it") }
            val inputs = TradeInputs(AssetClass.CRYPTO, 10_000.0, 1.0, signal?.entry, signal?.stopLoss, signal?.takeProfit)
            val calc = PositionSizingCalculator.calculate(inputs)
            AutoCheck.entries.filter { it != AutoCheck.EX_DIVIDEND }.forEach { c ->
                val r = AutoChecklist.evaluate(c, m, inputs, calc, LocalDate.now())
                println("    [${r.status}] $c: ${r.evidence}")
            }
        }
    }

    @Test fun fetchesEveryTrackedCoin() = runBlocking {
        assumeTrue("Set LIVE_CRYPTO=1 to run", System.getenv("LIVE_CRYPTO") == "1")
        val source = source()

        val suggestions = source.fetchSuggestions(LocalDate.now())
        val missing = CryptoAssetCatalog.assets.map { it.displaySymbol } - suggestions.map { it.symbol }.toSet()

        suggestions.forEach { s ->
            println(
                "${s.symbol.padEnd(13)} ${s.dataSource!!.padEnd(8)} ${(s.malaysiaVenue ?: "-").padEnd(8)} " +
                    "${s.setupType.padEnd(26)} price=${s.referencePrice}",
            )
            assertTrue("${s.symbol} support", s.keySupport < s.referencePrice)
            assertTrue("${s.symbol} resistance", s.keyResistance > s.referencePrice)
        }
        assertEquals("Coins that failed to load: $missing", emptyList<String>(), missing)
    }
}
