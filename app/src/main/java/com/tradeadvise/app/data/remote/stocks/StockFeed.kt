package com.tradeadvise.app.data.remote.stocks

import com.tradeadvise.app.BuildConfig
import com.tradeadvise.app.data.remote.DailySuggestionDto
import com.tradeadvise.app.domain.model.AssetClass
import kotlinx.serialization.Serializable
import retrofit2.HttpException
import retrofit2.http.GET
import retrofit2.http.Url
import javax.inject.Inject

/**
 * The daily Bursa + US file built by pipeline/build_feed.py on a schedule (see
 * .github/workflows/stock-feed.yml). One request a day replaces hundreds of per-stock calls.
 */
@Serializable
data class StockFeedDto(
    val schemaVersion: Int,
    val generatedAt: String,
    val markets: Map<String, StockFeedMarketDto> = emptyMap(),
    val suggestions: List<DailySuggestionDto> = emptyList(),
)

@Serializable
data class StockFeedMarketDto(
    val asOf: String? = null,
    val count: Int = 0,
    val error: String? = null,
)

interface StockFeedApi {
    @GET
    suspend fun get(@Url url: String): StockFeedDto
}

/** Per-market outcome: suggestions, or why that market is unusable in this feed. */
data class StockFeedResult(
    val suggestions: Map<AssetClass, List<DailySuggestionDto>>,
    val failures: Map<AssetClass, String>,
)

object StockFeedParser {
    const val SUPPORTED_SCHEMA = 1
    val MARKETS = listOf(AssetClass.MY_STOCK, AssetClass.US_STOCK)

    fun split(feed: StockFeedDto): StockFeedResult {
        require(feed.schemaVersion == SUPPORTED_SCHEMA) {
            "Stock feed schema ${feed.schemaVersion} is not supported (expected $SUPPORTED_SCHEMA): update the app."
        }
        val suggestions = mutableMapOf<AssetClass, List<DailySuggestionDto>>()
        val failures = mutableMapOf<AssetClass, String>()
        for (market in MARKETS) {
            val meta = feed.markets[market.name]
            val rows = feed.suggestions.filter { it.assetClass == market && it.referencePrice > 0.0 }
            when {
                meta == null -> failures[market] = "not in the stock feed"
                meta.error != null -> failures[market] = "stock feed build failed (${meta.error})"
                rows.isEmpty() -> failures[market] = "stock feed has no rows"
                else -> suggestions[market] = rows
            }
        }
        return StockFeedResult(suggestions, failures)
    }
}

class StockFeedSource @Inject constructor(
    private val api: StockFeedApi,
) {
    val isConfigured: Boolean get() = BuildConfig.STOCK_FEED_URL.isNotBlank()

    suspend fun fetch(): StockFeedResult {
        check(isConfigured) { "No stock feed URL configured (stocks.feedUrl in local.properties)." }
        val feed = try {
            api.get(BuildConfig.STOCK_FEED_URL)
        } catch (e: HttpException) {
            throw IllegalStateException(
                when (e.code()) {
                    404 -> "Stock feed not found (HTTP 404): has the workflow published it, and is the repo public?"
                    else -> "Stock feed request failed (HTTP ${e.code()})."
                },
            )
        }
        return StockFeedParser.split(feed)
    }
}
