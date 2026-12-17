package com.tradeadvise.app.data.remote

import com.tradeadvise.app.data.remote.crypto.CryptoSuggestionSource
import com.tradeadvise.app.data.remote.mock.SampleMarketData
import com.tradeadvise.app.data.remote.stocks.FmpUsStockSuggestionSource
import com.tradeadvise.app.data.remote.stocks.StockFeedParser
import com.tradeadvise.app.data.remote.stocks.StockFeedResult
import com.tradeadvise.app.data.remote.stocks.StockFeedSource
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.ValuationTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Query
import java.time.LocalDate
import javax.inject.Inject

@Serializable
data class DailySuggestionDto(
    val id: String,
    val symbol: String,
    val name: String,
    val assetClass: AssetClass,
    val shariahStatus: ShariahStatus,
    val shariahBasis: String,
    val paysDividend: Boolean? = null,
    val dividendYieldPercent: Double? = null,
    val exDividendDate: String? = null,
    /** Stocks: true/false when known, null when the provider has no AGM data. */
    val hasAgm: Boolean? = null,
    val agmDate: String? = null,
    val agmStatus: String? = null,
    val setupType: String,
    val timeframe: String,
    val referencePrice: Double,
    val keySupport: Double,
    val keyResistance: Double,
    val catalystNote: String,
    val riskWarning: String,
    val generatedDate: String,
    /** Provider of live data (e.g. "Binance", "FMP"); null means illustrative sample data. */
    val dataSource: String? = null,
    /** Crypto only: SC-registered Malaysian exchange listing it (e.g. "Luno MY"); null = not listed there. */
    val malaysiaVenue: String? = null,
    // Daily-candle metrics behind the setup (null for sample data). Used by the checklist auto-checks.
    val atr: Double? = null,
    val sma20: Double? = null,
    val sma50: Double? = null,
    /** Average daily traded value over 20 days, in the quote currency (RM, US$, USDT). */
    val avgDailyValue: Double? = null,
    val volumeRatio: Double? = null,
    // Last closed daily bar (stock feed only), dated generatedDate.
    val barOpen: Double? = null,
    val barHigh: Double? = null,
    val barLow: Double? = null,
    /** Set only when the data supports it; null = not cheap, or not enough data. */
    val valuationTag: ValuationTag? = null,
    val valuationNote: String? = null,
)

/**
 * Result of one fetch. Markets fail independently: the repository keeps the cached rows of any
 * market listed in [failures] or skipped, and replaces the rest.
 */
data class WatchlistFetch(
    val suggestions: List<DailySuggestionDto>,
    val failures: Map<AssetClass, String> = emptyMap(),
)

/** Retrofit contract for a live watchlist backend. */
interface WatchlistApi {
    @GET("v1/watchlist/daily")
    suspend fun getDailySuggestions(@Query("date") isoDate: String): List<DailySuggestionDto>
}

/** Seam between the repository and wherever suggestions come from (mock, exchanges or a backend). */
interface WatchlistRemoteDataSource {
    /**
     * Markets on a tight daily API quota. The repository skips them once they hold live data
     * generated today, so repeated refreshes only re-fetch the other markets.
     */
    val oncePerDay: Set<AssetClass> get() = emptySet()

    suspend fun fetch(date: LocalDate, skip: Set<AssetClass> = emptySet()): WatchlistFetch
}

class RetrofitWatchlistDataSource @Inject constructor(
    private val api: WatchlistApi,
) : WatchlistRemoteDataSource {
    override suspend fun fetch(date: LocalDate, skip: Set<AssetClass>): WatchlistFetch =
        WatchlistFetch(api.getDailySuggestions(date.toString()).filter { it.assetClass !in skip })
}

/**
 * Live data where a provider exists:
 * - Crypto: Binance / Bitget daily candles, fetched on the phone.
 *   Their valuation numbers come from the stock feed; without it coins load untagged.
 * - Bursa + US stocks: the daily stock feed (one JSON file) when a feed URL is configured.
 *   Otherwise US from FMP if an API key is set, and sample data for the rest.
 */
class LiveWatchlistDataSource @Inject constructor(
    private val crypto: CryptoSuggestionSource,
    private val stockFeed: StockFeedSource,
    private val usStocks: FmpUsStockSuggestionSource,
) : WatchlistRemoteDataSource {

    /** Only the FMP route has a tight daily quota; the feed is one cheap request. */
    override val oncePerDay: Set<AssetClass>
        get() = if (!stockFeed.isConfigured && usStocks.isConfigured) setOf(AssetClass.US_STOCK) else emptySet()

    override suspend fun fetch(date: LocalDate, skip: Set<AssetClass>): WatchlistFetch = coroutineScope {
        val sample = SampleMarketData.suggestions(date)
        val stockMarkets = StockFeedParser.MARKETS.filter { it !in skip }
        val feedJob = async { if (stockFeed.isConfigured) capture { stockFeed.fetch() } else null }
        val cryptoJob = async {
            if (AssetClass.CRYPTO in skip) return@async null
            capture {
                val valuation = feedJob.await()?.getOrNull()?.cryptoValuation
                crypto.fetchSuggestions(date, valuation?.metricsOn(date).orEmpty())
            }
        }
        val stocksJob = async { stocks(stockMarkets, date, sample, feedJob.await()) }

        val suggestions = mutableListOf<DailySuggestionDto>()
        val failures = mutableMapOf<AssetClass, String>()
        cryptoJob.await()
            ?.onSuccess { suggestions += it }
            ?.onFailure { failures[AssetClass.CRYPTO] = it.message ?: "unknown error" }
        stocksJob.await().forEach { (market, result) ->
            result.onSuccess { suggestions += it }.onFailure { failures[market] = it.message ?: "unknown error" }
        }
        WatchlistFetch(suggestions, failures)
    }

    private suspend fun stocks(
        markets: List<AssetClass>,
        date: LocalDate,
        sample: List<DailySuggestionDto>,
        /** null = no feed URL configured. */
        feed: Result<StockFeedResult>?,
    ): Map<AssetClass, Result<List<DailySuggestionDto>>> {
        if (markets.isEmpty()) return emptyMap()
        fun sampleOf(market: AssetClass) = Result.success(sample.filter { it.assetClass == market })

        if (feed != null) {
            return markets.associateWith { market ->
                feed.fold(
                    onSuccess = { r ->
                        r.suggestions[market]?.let { Result.success(it) }
                            ?: Result.failure(IllegalStateException(r.failures[market] ?: "not in the stock feed"))
                    },
                    onFailure = { Result.failure(it) },
                )
            }
        }
        return markets.associateWith { market ->
            if (market == AssetClass.US_STOCK && usStocks.isConfigured) capture { usStocks.fetchSuggestions(date) } else sampleOf(market)
        }
    }

    private suspend fun <T> capture(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/** Offline stub that simulates network latency and returns realistic sample setups. */
class MockWatchlistDataSource @Inject constructor() : WatchlistRemoteDataSource {
    override suspend fun fetch(date: LocalDate, skip: Set<AssetClass>): WatchlistFetch {
        delay(SIMULATED_LATENCY_MS)
        return WatchlistFetch(SampleMarketData.suggestions(date).filter { it.assetClass !in skip })
    }

    private companion object {
        const val SIMULATED_LATENCY_MS = 900L
    }
}
