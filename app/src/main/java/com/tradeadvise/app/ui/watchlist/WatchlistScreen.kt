package com.tradeadvise.app.ui.watchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradeadvise.app.domain.market.SetupAnalyzer
import com.tradeadvise.app.domain.model.DailySuggestion
import com.tradeadvise.app.domain.model.ValuationTag
import com.tradeadvise.app.domain.trade.FeedFreshness
import com.tradeadvise.app.domain.trade.PickRank
import com.tradeadvise.app.domain.trade.StaleMarket
import com.tradeadvise.app.domain.trade.TrackRecord
import com.tradeadvise.app.domain.trade.TrackRecordText
import com.tradeadvise.app.ui.components.AssetClassBadge
import com.tradeadvise.app.ui.components.AssetMetaBadges
import com.tradeadvise.app.ui.components.MetaBadge
import com.tradeadvise.app.ui.components.ValuationBadge
import com.tradeadvise.app.ui.theme.LossRed
import com.tradeadvise.app.ui.theme.UnverifiedGrey
import com.tradeadvise.app.ui.theme.NumericStyle
import com.tradeadvise.app.ui.theme.ProfitGreen
import com.tradeadvise.app.ui.theme.WarningAmber
import com.tradeadvise.app.ui.util.Formatters

@Composable
fun WatchlistRoute(
    onRunChecklist: (DailySuggestion) -> Unit,
    viewModel: WatchlistViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val morningDigest by viewModel.morningDigest.collectAsStateWithLifecycle()
    val planAlerts by viewModel.planAlerts.collectAsStateWithLifecycle()
    val trackRecord by viewModel.trackRecord.collectAsStateWithLifecycle()
    var showAlerts by rememberSaveable { mutableStateOf(false) }
    if (showAlerts) {
        AlertSettingsDialog(
            morningDigest = morningDigest,
            planAlerts = planAlerts,
            onMorningDigestChanged = viewModel::onMorningDigestChanged,
            onPlanAlertsChanged = viewModel::onPlanAlertsChanged,
            onDismiss = { showAlerts = false },
        )
    }
    WatchlistScreen(
        state = state,
        trackRecord = trackRecord,
        onAlertsClick = { showAlerts = true },
        onPicksOnlySelected = viewModel::onPicksOnlySelected,
        onMarketSelected = viewModel::onMarketSelected,
        onShariahOnlyToggled = viewModel::onShariahOnlyToggled,
        onDividendOnlyToggled = viewModel::onDividendOnlyToggled,
        onAgmOnlyToggled = viewModel::onAgmOnlyToggled,
        onUndervaluedOnlyToggled = viewModel::onUndervaluedOnlyToggled,
        onQueryChanged = viewModel::onQueryChanged,
        onClearQuery = viewModel::clearQuery,
        onClearFilters = viewModel::clearAttributeFilters,
        onRefresh = viewModel::refresh,
        onErrorShown = viewModel::onErrorShown,
        onRunChecklist = onRunChecklist,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistScreen(
    state: WatchlistUiState,
    onAlertsClick: () -> Unit,
    onPicksOnlySelected: (Boolean) -> Unit,
    onMarketSelected: (MarketFilter) -> Unit,
    onShariahOnlyToggled: () -> Unit,
    onDividendOnlyToggled: () -> Unit,
    onAgmOnlyToggled: () -> Unit,
    onUndervaluedOnlyToggled: () -> Unit,
    onQueryChanged: (String) -> Unit,
    onClearQuery: () -> Unit,
    onClearFilters: () -> Unit,
    onRefresh: () -> Unit,
    onErrorShown: () -> Unit,
    onRunChecklist: (DailySuggestion) -> Unit,
    trackRecord: TrackRecord? = null,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            onErrorShown()
        }
    }

    val pullState = rememberPullToRefreshState()
    if (pullState.isRefreshing) {
        LaunchedEffect(Unit) { onRefresh() }
    }
    LaunchedEffect(state.isRefreshing) {
        if (state.isRefreshing) pullState.startRefresh() else pullState.endRefresh()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Daily Watchlist")
                        val subtitle = buildString {
                            state.generatedDate?.let { append("Setups for ${Formatters.isoDate(it)}") }
                            state.lastFetchedAt?.let { append(" · updated ${Formatters.time(it)}") }
                        }
                        if (subtitle.isNotEmpty()) {
                            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onAlertsClick) {
                        Icon(Icons.Default.Notifications, contentDescription = "Alert settings")
                    }
                    if (state.isRefreshing) {
                        CircularProgressIndicator(Modifier.size(20.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                    } else {
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh suggestions")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .nestedScroll(pullState.nestedScrollConnection),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "filters") {
                    FilterSection(
                        filters = state.filters,
                        shown = state.suggestions.size,
                        total = state.totalCount,
                        actionable = state.actionableCount,
                        onPicksOnlySelected = onPicksOnlySelected,
                        onMarketSelected = onMarketSelected,
                        onShariahOnlyToggled = onShariahOnlyToggled,
                        onDividendOnlyToggled = onDividendOnlyToggled,
                        onAgmOnlyToggled = onAgmOnlyToggled,
                        onUndervaluedOnlyToggled = onUndervaluedOnlyToggled,
                        onQueryChanged = onQueryChanged,
                        onClearQuery = onClearQuery,
                    )
                }
                if (state.staleMarkets.isNotEmpty()) {
                    item(key = "stale-feed") { StaleFeedWarning(state.staleMarkets) }
                }
                if (trackRecord != null && !state.filters.isSearching) {
                    item(key = "track-record") { TrackRecordLine(trackRecord) }
                }
                if (!state.isLoading && state.suggestions.isEmpty()) {
                    item(key = "empty") {
                        EmptyWatchlist(
                            query = state.filters.query.trim(),
                            market = state.filters.market,
                            onAllMarkets = { onMarketSelected(MarketFilter.ALL) },
                            onClearQuery = onClearQuery,
                            hasFilters = state.filters.hasAttributeFilter,
                            noPicks = state.filters.picksOnly && state.totalCount > 0,
                            undervaluedOnly = state.filters.undervaluedOnly,
                            onShowAll = { onPicksOnlySelected(false) },
                            onClearFilters = onClearFilters,
                            onRefresh = onRefresh,
                        )
                    }
                }
                items(state.suggestions, key = { it.id }) { suggestion ->
                    SuggestionCard(
                        suggestion = suggestion,
                        rank = state.ranks[suggestion.id],
                        totalRanked = state.ranks.size,
                        onRunChecklist = { onRunChecklist(suggestion) },
                    )
                }
                item(key = "disclaimer") {
                    Text(
                        "Not investment advice. Live cards use daily candles (crypto from Binance or Bitget, Bursa and US " +
                            "stocks from the daily stock feed); their setup, support and resistance are " +
                            "calculated automatically. Undervalued is a rule-based screen, not a price forecast. Cards marked Sample use illustrative data. Shariah status can change " +
                            "at each review. Verify against the latest SC SAC list (Bursa) or your chosen screening methodology.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            PullToRefreshContainer(state = pullState, modifier = Modifier.align(Alignment.TopCenter))
        }
    }
}

/** The daily stock feed stopped updating: its prices and setups are out of date. */
@Composable
private fun StaleFeedWarning(stale: List<StaleMarket>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WarningAmber.copy(alpha = 0.15f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = WarningAmber, modifier = Modifier.size(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stale.joinToString(" ") { FeedFreshness.message(it) },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "The daily stock feed may have stopped updating, so these prices and setups are out of date. " +
                        "Pull to refresh; if it stays, check the Daily stock feed workflow on GitHub. " +
                        "A market holiday can also cause this.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** One line of evidence: how buy setups have done over the past year (from the weekly ranking check). */
@Composable
private fun TrackRecordLine(record: TrackRecord) {
    val tone = if (record.isPositive) ProfitGreen else WarningAmber
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                TrackRecordText.headline(record),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = tone,
            )
            Text(
                TrackRecordText.detail(record),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSection(
    filters: WatchlistFilters,
    shown: Int,
    total: Int,
    actionable: Int,
    onPicksOnlySelected: (Boolean) -> Unit,
    onMarketSelected: (MarketFilter) -> Unit,
    onShariahOnlyToggled: () -> Unit,
    onDividendOnlyToggled: () -> Unit,
    onAgmOnlyToggled: () -> Unit,
    onUndervaluedOnlyToggled: () -> Unit,
    onQueryChanged: (String) -> Unit,
    onClearQuery: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = filters.query,
            onValueChange = onQueryChanged,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search symbol, name or code (e.g. BTC, Tenaga, 6033)") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (filters.query.isNotEmpty()) {
                {
                    IconButton(onClick = onClearQuery) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                    }
                }
            } else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = filters.picksOnly,
                onClick = { onPicksOnlySelected(true) },
                label = { Text("Today’s Picks") },
            )
            FilterChip(
                selected = !filters.picksOnly,
                onClick = { onPicksOnlySelected(false) },
                label = { Text("All Categories") },
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MarketFilter.entries.forEach { market ->
                FilterChip(
                    selected = filters.market == market,
                    onClick = { onMarketSelected(market) },
                    label = { Text(market.label) },
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AttributeChip("Shariah Only", filters.shariahOnly, onShariahOnlyToggled)
            AttributeChip("Dividend Stocks", filters.dividendOnly, onDividendOnlyToggled)
            AttributeChip("AGM Announced", filters.agmOnly, onAgmOnlyToggled)
            AttributeChip("Undervalued", filters.undervaluedOnly, onUndervaluedOnlyToggled)
        }
        val showing = if (filters.isSearching) {
            "Found $shown ${if (shown == 1) "match" else "matches"} for “${filters.query.trim()}” in all categories"
        } else if (filters.picksOnly) {
            "Showing $shown picks (breakouts, pullbacks, support bounces) of $total tracked"
        } else {
            "Showing $shown of $total setups"
        }
        Text(
            "$showing. Ranked best first across all markets; $actionable buy setups today.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AttributeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else null,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SuggestionCard(
    suggestion: DailySuggestion,
    onRunChecklist: () -> Unit,
    rank: PickRank? = null,
    totalRanked: Int = 0,
) {
    val ac = suggestion.assetClass
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Line 1: rank and symbol on the left, price on the right. The symbol never wraps.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        if (rank != null) {
                            Text(
                                "#${rank.position}",
                                style = MaterialTheme.typography.titleLarge,
                                color = if (rank.actionable) ProfitGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            suggestion.symbol,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(Formatters.price(suggestion.referencePrice, ac), style = NumericStyle, maxLines = 1, softWrap = false)
                }
                Text(
                    suggestion.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // Line 3: data source and market, on their own line so they don't squeeze the symbol.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DataSourceBadge(suggestion.dataSource)
                    AssetClassBadge(ac)
                }
            }

            AssetMetaBadges(
                assetClass = ac,
                shariahStatus = suggestion.shariahStatus,
                shariahBasis = suggestion.shariahBasis,
                paysDividend = suggestion.paysDividend,
                dividendYieldPercent = suggestion.dividendYieldPercent,
                exDividendDate = suggestion.exDividendDate,
                hasAgm = suggestion.hasAgm,
                agmDate = suggestion.agmDate,
                agmStatus = suggestion.agmStatus,
                showMalaysiaVenue = true,
                malaysiaVenue = suggestion.malaysiaVenue,
            )

            suggestion.valuationTag?.let { ValuationRow(it, suggestion.valuationNote) }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            Text(
                "${suggestion.setupType} · ${suggestion.timeframe}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            // A volume breakout's levels are its broken level and its 3R target, not chart support/resistance.
            val volumeBreakout = suggestion.setupType == SetupAnalyzer.SETUP_VOLUME_BREAKOUT
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LevelCell(if (volumeBreakout) "Broken level" else "Support", Formatters.price(suggestion.keySupport, ac), ProfitGreen, Modifier.weight(1f))
                LevelCell(if (volumeBreakout) "Target (3R)" else "Resistance", Formatters.price(suggestion.keyResistance, ac), LossRed, Modifier.weight(1f))
            }
            if (rank != null) RankRow(rank, totalRanked)
            Text(suggestion.catalystNote, style = MaterialTheme.typography.bodyMedium)
            if (suggestion.riskWarning.isNotBlank()) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = WarningAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(suggestion.riskWarning, style = MaterialTheme.typography.bodySmall, color = WarningAmber)
                }
            }
            Button(onClick = onRunChecklist, modifier = Modifier.fillMaxWidth()) {
                Text("Run Pre-Trade Checklist")
            }
        }
    }
}

/** Valuation label with the measures behind it. Separate from the trade setup, and not part of the ranking. */
@Composable
private fun ValuationRow(tag: ValuationTag, note: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ValuationBadge(tag)
        if (!note.isNullOrBlank()) {
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Why the card sits where it does in the ranking. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RankRow(rank: PickRank, totalRanked: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (rank.actionable) {
                MetaBadge("Buy setup", ProfitGreen, filled = true)
            } else {
                MetaBadge("Wait", UnverifiedGrey)
            }
            MetaBadge("Score ${rank.score}/3", if (rank.score >= 2) ProfitGreen else UnverifiedGrey)
            MetaBadge("R:R ${Formatters.ratio(rank.riskReward)}", if ((rank.riskReward ?: 0.0) >= 2.0) ProfitGreen else WarningAmber)
            if (rank.targetProjected) MetaBadge("Target projected", WarningAmber)
        }
        Text(
            "Rank ${rank.position} of $totalRanked · upside ${Formatters.percent(rank.upsidePercent, 1)} to resistance · " +
                "risk ${Formatters.percent(rank.riskPercent, 1)} to stop",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Makes it explicit whether a card is built from live market data or illustrative sample data. */
@Composable
private fun DataSourceBadge(dataSource: String?) {
    if (dataSource != null) {
        MetaBadge("Live · $dataSource", ProfitGreen, filled = true)
    } else {
        MetaBadge("Sample", UnverifiedGrey)
    }
}

@Composable
private fun LevelCell(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = NumericStyle, color = color)
    }
}

@Composable
private fun EmptyWatchlist(
    query: String,
    market: MarketFilter,
    onAllMarkets: () -> Unit,
    onClearQuery: () -> Unit,
    hasFilters: Boolean,
    noPicks: Boolean,
    undervaluedOnly: Boolean,
    onShowAll: () -> Unit,
    onClearFilters: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            when {
                query.isNotEmpty() && hasFilters -> "Nothing matches “$query” with these filters."
                query.isNotEmpty() && market != MarketFilter.ALL -> "Nothing in ${market.label} matches “$query”."
                query.isNotEmpty() -> "Nothing tracked matches “$query”."
                hasFilters -> "No setups match these filters."
                noPicks -> "No actionable setups today."
                else -> "No suggestions cached yet."
            },
            style = MaterialTheme.typography.titleMedium,
        )
        if (query.isNotEmpty()) {
            if (market != MarketFilter.ALL) {
                TextButton(onClick = onAllMarkets) { Text("Search all markets") }
            }
            if (hasFilters) {
                TextButton(onClick = onClearFilters) { Text("Clear attribute filters") }
            }
            TextButton(onClick = onClearQuery) { Text("Clear search") }
        } else if (hasFilters) {
            // Cheap assets often have no setup today, so they sit outside Today's Picks.
            if (noPicks && undervaluedOnly) {
                TextButton(onClick = onShowAll) { Text("Show All Categories") }
            }
            TextButton(onClick = onClearFilters) { Text("Clear attribute filters") }
        } else if (noPicks) {
            TextButton(onClick = onShowAll) { Text("Show All Categories") }
        } else {
            Button(onClick = onRefresh) { Text("Refresh Suggestions") }
        }
    }
}
