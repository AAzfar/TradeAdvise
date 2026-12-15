package com.tradeadvise.app.data

import com.tradeadvise.app.data.remote.crypto.BinanceMarketApi
import com.tradeadvise.app.data.remote.crypto.BitgetMarketApi
import com.tradeadvise.app.data.remote.crypto.CryptoAssetCatalog
import com.tradeadvise.app.data.remote.crypto.CryptoSuggestionSource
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

    @Test fun fetchesEveryTrackedCoin() = runBlocking {
        assumeTrue("Set LIVE_CRYPTO=1 to run", System.getenv("LIVE_CRYPTO") == "1")

        val retrofit = Retrofit.Builder()
            .baseUrl("https://localhost/") // every call passes an absolute @Url
            .client(OkHttpClient())
            .addConverterFactory(Json { ignoreUnknownKeys = true; coerceInputValues = true }.asConverterFactory("application/json".toMediaType()))
            .build()
        val source = CryptoSuggestionSource(
            retrofit.create(BinanceMarketApi::class.java),
            retrofit.create(BitgetMarketApi::class.java),
            Clock.systemUTC(),
        )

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
