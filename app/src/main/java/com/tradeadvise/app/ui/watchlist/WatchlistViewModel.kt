package com.tradeadvise.app.ui.watchlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tradeadvise.app.data.repository.TrackRecordStore
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.ValuationTag
import com.tradeadvise.app.domain.repository.RefreshResult
import com.tradeadvise.app.domain.repository.WatchlistRepository
import com.tradeadvise.app.domain.trade.PickRank
import com.tradeadvise.app.domain.trade.FeedFreshness
import com.tradeadvise.app.domain.trade.PickRanker
import com.tradeadvise.app.domain.trade.StaleMarket
import com.tradeadvise.app.domain.trade.TrackRecord
import com.tradeadvise.app.notifications.AlertPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

enum class MarketFilter(val label: String, val assetClass: AssetClass?) {
    ALL("All", null),
    MY("Bursa (MY)", AssetClass.MY_STOCK),
    US("US Stocks", AssetClass.US_STOCK),
    CRYPTO("Crypto", AssetClass.CRYPTO),
}

data class WatchlistFilters(
    /** true (default): only today's picks. false: "All Categories", including ranges with no trigger. */
    val picksOnly: Boolean = true,
    val market: MarketFilter = MarketFilter.ALL,
    val shariahOnly: Boolean = false,
    val dividendOnly: Boolean = false,
    val agmOnly: Boolean = false,
    val undervaluedOnly: Boolean = false,
    /** Free-text search on symbol, name or code. While not blank it searches every category, not only picks. */
    val query: String = "",
) {
    val hasAttributeFilter: Boolean get() = shariahOnly || dividendOnly || agmOnly || undervaluedOnly
    val isSearching: Boolean get() = query.isNotBlank()
}

data class WatchlistUiState(
    val isLoading: Boolean = true,
    /** Filtered, most attractive first (see [PickRanker]). */
    val suggestions: List<DailySuggestion> = emptyList(),
    /** Rank of every tracked suggestion across all markets, by suggestion id. */
    val ranks: Map<String, PickRank> = emptyMap(),
    val totalCount: Int = 0,
    /** How many tracked suggestions are buy setups today. */
    val actionableCount: Int = 0,
    val filters: WatchlistFilters = WatchlistFilters(),
    val isRefreshing: Boolean = false,
    val generatedDate: String? = null,
    val lastFetchedAt: Long? = null,
    val errorMessage: String? = null,
    /** Stock markets whose feed stopped updating (see [FeedFreshness]). */
    val staleMarkets: List<StaleMarket> = emptyList(),
)

/** Pure filter logic: dividend and AGM filters naturally exclude crypto (stock-only metadata). */
fun List<DailySuggestion>.applyFilters(filters: WatchlistFilters): List<DailySuggestion> = filter { s ->
    (filters.isSearching || !filters.picksOnly || s.isTodaysPick) &&
        (!filters.isSearching || searchRelevance(s, filters.query) != null) &&
        (filters.market.assetClass == null || s.assetClass == filters.market.assetClass) &&
        (!filters.shariahOnly || s.shariahStatus == ShariahStatus.SHARIAH_COMPLIANT) &&
        (!filters.dividendOnly || (s.assetClass.isStock && s.paysDividend == true)) &&
        (!filters.agmOnly || (s.assetClass.isStock && s.hasAgm == true)) &&
        (!filters.undervaluedOnly || s.valuationTag == ValuationTag.UNDERVALUED)
}

/**
 * How well [s] matches [query], lower is better; null = no match. Every word of the query must appear
 * in the symbol, the name (Bursa names carry the stock code, e.g. "(6033)") or the id ("CR-BTCUSDT").
 * 0 = exact symbol, 1 = symbol starts with the query, 2 = a name word starts with it, 3 = anywhere.
 */
fun searchRelevance(s: DailySuggestion, query: String): Int? {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return 0
    val symbol = s.symbol.lowercase()
    val name = s.name.lowercase()
    val haystack = "$symbol $name ${s.id.lowercase()}"
    if (q.split(WHITESPACE).any { it !in haystack }) return null
    return when {
        symbol == q -> 0
        symbol.startsWith(q) -> 1
        name.startsWith(q) || name.split(NAME_SEPARATORS).any { it.startsWith(q) } -> 2
        else -> 3
    }
}

private val WHITESPACE = Regex("\\s+")
private val NAME_SEPARATORS = Regex("[\\s()&.,-]+")

/**
 * Filters, then orders most attractive first. While searching, the best text match comes first and
 * the ranking breaks ties. A suggestion missing from [ranks] goes last.
 */
fun List<DailySuggestion>.filterAndRank(filters: WatchlistFilters, ranks: Map<String, PickRank>): List<DailySuggestion> {
    val byRank = compareBy<DailySuggestion> { ranks[it.id]?.position ?: Int.MAX_VALUE }
    val order = if (filters.isSearching) {
        compareBy<DailySuggestion> { searchRelevance(it, filters.query) ?: Int.MAX_VALUE }.then(byRank)
    } else {
        byRank
    }
    return applyFilters(filters).sortedWith(order)
}

@HiltViewModel
class WatchlistViewModel @Inject constructor(
    private val repository: WatchlistRepository,
    private val alertPreferences: AlertPreferences,
    private val trackRecordStore: TrackRecordStore,
    private val clock: Clock,
) : ViewModel() {

    /** How buy setups have done over the past year (weekly ranking check); null until one is available. */
    val trackRecord: StateFlow<TrackRecord?> = trackRecordStore.record

    /** Alert switches, shown in the bell dialog. */
    val morningDigest: StateFlow<Boolean> = alertPreferences.morningDigest
    val planAlerts: StateFlow<Boolean> = alertPreferences.planAlerts
    fun onMorningDigestChanged(on: Boolean) = alertPreferences.setMorningDigest(on)
    fun onPlanAlertsChanged(on: Boolean) = alertPreferences.setPlanAlerts(on)

    private val filters = MutableStateFlow(WatchlistFilters())
    private val refreshing = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)

    val uiState: StateFlow<WatchlistUiState> = combine(
        repository.observeSuggestions(),
        filters,
        refreshing,
        error,
    ) { all, f, isRefreshing, err ->
        val ranks = PickRanker.rank(all)
        WatchlistUiState(
            isLoading = false,
            suggestions = all.filterAndRank(f, ranks),
            ranks = ranks,
            totalCount = all.size,
            actionableCount = ranks.values.count { it.actionable },
            filters = f,
            isRefreshing = isRefreshing,
            generatedDate = all.maxOfOrNull { it.generatedDate },
            lastFetchedAt = all.maxOfOrNull { it.fetchedAt }?.takeIf { it > 0L },
            errorMessage = err,
            staleMarkets = FeedFreshness.staleMarkets(all, clock.instant()),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WatchlistUiState())

    fun onPicksOnlySelected(picksOnly: Boolean) = filters.update { it.copy(picksOnly = picksOnly) }
    fun onMarketSelected(market: MarketFilter) = filters.update { it.copy(market = market) }
    fun onShariahOnlyToggled() = filters.update { it.copy(shariahOnly = !it.shariahOnly) }
    fun onDividendOnlyToggled() = filters.update { it.copy(dividendOnly = !it.dividendOnly) }
    fun onAgmOnlyToggled() = filters.update { it.copy(agmOnly = !it.agmOnly) }
    fun onUndervaluedOnlyToggled() = filters.update { it.copy(undervaluedOnly = !it.undervaluedOnly) }
    fun onQueryChanged(query: String) = filters.update { it.copy(query = query) }
    fun clearQuery() = filters.update { it.copy(query = "") }
    fun clearAttributeFilters() = filters.update {
        it.copy(shariahOnly = false, dividendOnly = false, agmOnly = false, undervaluedOnly = false)
    }

    init {
        // First launch shows the offline seed instantly, then swaps in live data when reachable.
        runRefresh { repository.refreshIfStale(STALE_AFTER_MS) }
        viewModelScope.launch { trackRecordStore.refresh() }
    }

    fun refresh() {
        runRefresh { repository.refresh() }
        viewModelScope.launch { trackRecordStore.refresh() }
    }

    private fun runRefresh(block: suspend () -> RefreshResult?) {
        if (refreshing.value) return
        refreshing.value = true
        viewModelScope.launch {
            try {
                block()?.warnings?.takeIf { it.isNotEmpty() }?.let { error.value = it.joinToString(" · ") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = "Couldn't refresh suggestions: ${e.message ?: "unknown error"}. Showing cached list."
            } finally {
                refreshing.value = false
            }
        }
    }

    fun onErrorShown() {
        error.value = null
    }

    private companion object {
        const val STALE_AFTER_MS = 60 * 60 * 1000L
    }
}
