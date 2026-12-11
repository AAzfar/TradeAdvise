package com.tradeadvise.app.data.remote

import com.tradeadvise.app.data.remote.mock.SampleMarketData
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ShariahStatus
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
)

/** Retrofit contract for a live watchlist backend. */
interface WatchlistApi {
    @GET("v1/watchlist/daily")
    suspend fun getDailySuggestions(@Query("date") isoDate: String): List<DailySuggestionDto>
}

/** Seam between the repository and wherever suggestions come from (mock or live API). */
interface WatchlistRemoteDataSource {
    suspend fun fetchDailySuggestions(date: LocalDate): List<DailySuggestionDto>
}

class RetrofitWatchlistDataSource @Inject constructor(
    private val api: WatchlistApi,
) : WatchlistRemoteDataSource {
    override suspend fun fetchDailySuggestions(date: LocalDate): List<DailySuggestionDto> =
        api.getDailySuggestions(date.toString())
}

/** Offline stub that simulates network latency and returns realistic sample setups. */
class MockWatchlistDataSource @Inject constructor() : WatchlistRemoteDataSource {
    override suspend fun fetchDailySuggestions(date: LocalDate): List<DailySuggestionDto> {
        delay(SIMULATED_LATENCY_MS)
        return SampleMarketData.suggestions(date)
    }

    private companion object {
        const val SIMULATED_LATENCY_MS = 900L
    }
}
