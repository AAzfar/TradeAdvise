package com.tradeadvise.app.ui.watchlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.repository.RefreshResult
import com.tradeadvise.app.domain.repository.WatchlistRepository
import com.tradeadvise.app.domain.trade.PickRank
import com.tradeadvise.app.domain.trade.PickRanker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
) {
    val hasAttributeFilter: Boolean get() = shariahOnly || dividendOnly || agmOnly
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
)

/** Pure filter logic: dividend and AGM filters naturally exclude crypto (stock-only metadata). */
fun List<DailySuggestion>.applyFilters(filters: WatchlistFilters): List<DailySuggestion> = filter { s ->
    (!filters.picksOnly || s.isTodaysPick) &&
        (filters.market.assetClass == null || s.assetClass == filters.market.assetClass) &&
        (!filters.shariahOnly || s.shariahStatus == ShariahStatus.SHARIAH_COMPLIANT) &&
        (!filters.dividendOnly || (s.assetClass.isStock && s.paysDividend == true)) &&
        (!filters.agmOnly || (s.assetClass.isStock && s.hasAgm == true))
}

/** Filters, then orders most attractive first. A suggestion missing from [ranks] goes last. */
fun List<DailySuggestion>.filterAndRank(filters: WatchlistFilters, ranks: Map<String, PickRank>): List<DailySuggestion> =
    applyFilters(filters).sortedBy { ranks[it.id]?.position ?: Int.MAX_VALUE }

@HiltViewModel
class WatchlistViewModel @Inject constructor(
    private val repository: WatchlistRepository,
) : ViewModel() {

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
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WatchlistUiState())

    fun onPicksOnlySelected(picksOnly: Boolean) = filters.update { it.copy(picksOnly = picksOnly) }
    fun onMarketSelected(market: MarketFilter) = filters.update { it.copy(market = market) }
    fun onShariahOnlyToggled() = filters.update { it.copy(shariahOnly = !it.shariahOnly) }
    fun onDividendOnlyToggled() = filters.update { it.copy(dividendOnly = !it.dividendOnly) }
    fun onAgmOnlyToggled() = filters.update { it.copy(agmOnly = !it.agmOnly) }
    fun clearAttributeFilters() = filters.update { it.copy(shariahOnly = false, dividendOnly = false, agmOnly = false) }

    init {
        // First launch shows the offline seed instantly, then swaps in live data when reachable.
        runRefresh { repository.refreshIfStale(STALE_AFTER_MS) }
    }

    fun refresh() = runRefresh { repository.refresh() }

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
