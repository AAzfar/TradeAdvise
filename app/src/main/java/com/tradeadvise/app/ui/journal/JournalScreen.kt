package com.tradeadvise.app.ui.journal

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradeadvise.app.domain.model.JournalStats
import com.tradeadvise.app.domain.model.TradeOutcome
import com.tradeadvise.app.domain.model.TradeResults
import com.tradeadvise.app.ui.components.MetaBadge
import java.util.Locale
import com.tradeadvise.app.domain.model.TradePlanSession
import com.tradeadvise.app.domain.model.TradeStatus
import com.tradeadvise.app.domain.trade.PositionSizingCalculator
import com.tradeadvise.app.ui.components.AssetClassBadge
import com.tradeadvise.app.ui.components.AssetMetaBadges
import com.tradeadvise.app.ui.components.TradeStatusBadge
import com.tradeadvise.app.ui.theme.LossRed
import com.tradeadvise.app.ui.theme.NumericStyle
import com.tradeadvise.app.ui.theme.ProfitGreen
import com.tradeadvise.app.ui.theme.WarningAmber
import com.tradeadvise.app.ui.util.Formatters

@Composable
fun JournalRoute(onNewPlan: () -> Unit, viewModel: JournalViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    JournalScreen(
        state = state,
        onFilterSelected = viewModel::onFilterSelected,
        onToggleExpanded = viewModel::onToggleExpanded,
        onMarkExecuted = { viewModel.markExecuted(it) },
        onCancel = { viewModel.cancel(it) },
        onDelete = { viewModel.delete(it) },
        onNewPlan = onNewPlan,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun JournalScreen(
    state: JournalUiState,
    onFilterSelected: (JournalFilter) -> Unit,
    onToggleExpanded: (Long) -> Unit,
    onMarkExecuted: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onNewPlan: () -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<TradePlanSession?>(null) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Trade Journal") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewPlan,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("New plan") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "stats") { StatsHeader(state.stats) }
            item(key = "filters") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JournalFilter.entries.forEach { f ->
                        FilterChip(selected = state.filter == f, onClick = { onFilterSelected(f) }, label = { Text(f.label) })
                    }
                }
            }
            if (!state.isLoading && state.sessions.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "No trade plans here yet. Run the pre-trade checklist from the watchlist, or tap New plan.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            items(state.sessions, key = { it.id }) { session ->
                TradePlanCard(
                    session = session,
                    expanded = session.id in state.expandedIds,
                    onToggleExpanded = { onToggleExpanded(session.id) },
                    onMarkExecuted = { onMarkExecuted(session.id) },
                    onCancel = { onCancel(session.id) },
                    onDelete = { pendingDelete = session },
                )
            }
        }
    }

    pendingDelete?.let { session ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete ${session.symbol} plan?") },
            text = { Text("This permanently removes the plan and its checklist snapshot from your journal.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(session.id)
                    pendingDelete = null
                }) { Text("Delete", color = LossRed) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun StatsHeader(stats: JournalStats) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlanStatsRow(stats)
        ResultsRow(stats.results)
        val byMarket = stats.resultsByMarket.entries.joinToString(" · ") { (market, r) ->
            "${market.label}: ${r.wins}/${r.closedTrades} won, ${signedR(r.totalR)}"
        }
        val open = if (stats.openTrades > 0) "${stats.openTrades} open ${if (stats.openTrades == 1) "trade" else "trades"} tracked automatically" else null
        listOfNotNull(byMarket.ifBlank { null }, open).takeIf { it.isNotEmpty() }?.let { lines ->
            Text(
                lines.joinToString("\n"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Results of closed trades: how many, how often they won, and the average R (expectancy). */
@Composable
private fun ResultsRow(results: TradeResults) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile("Closed trades", results.closedTrades.toString(), Modifier.weight(1f))
        StatTile(
            "Win rate",
            Formatters.percent(results.winRatePercent, 0),
            Modifier.weight(1f),
        )
        StatTile(
            "Avg result",
            results.averageR?.let { signedR(it) } ?: "—",
            Modifier.weight(1f),
            valueColor = results.averageR?.let { if (it > 0.0) ProfitGreen else LossRed },
        )
    }
}

private fun signedR(r: Double) = String.format(Locale.US, "%+.2fR", r)

@Composable
private fun PlanStatsRow(stats: JournalStats) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile("Logged plans", stats.totalPlans.toString(), Modifier.weight(1f))
        StatTile(
            "Avg planned R:R",
            stats.averageRiskReward?.let { Formatters.ratio(it) } ?: "—",
            Modifier.weight(1f),
            valueColor = stats.averageRiskReward?.let { if (it >= PositionSizingCalculator.MIN_RISK_REWARD) ProfitGreen else WarningAmber },
        )
        StatTile(
            "Discipline rate",
            Formatters.percent(stats.complianceRatePercent, 0),
            Modifier.weight(1f),
            valueColor = stats.complianceRatePercent?.let {
                when {
                    it >= 90.0 -> ProfitGreen
                    it >= 70.0 -> WarningAmber
                    else -> LossRed
                }
            },
        )
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color? = null) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                style = NumericStyle.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize),
                color = valueColor ?: MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun TradePlanCard(
    session: TradePlanSession,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onMarkExecuted: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val ac = session.assetClass
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(session.symbol, style = MaterialTheme.typography.titleLarge)
                    Text(
                        Formatters.dateTime(session.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TradeStatusBadge(session.status)
                    AssetClassBadge(ac)
                }
            }

            // Labels recorded at entry time, not today's values.
            AssetMetaBadges(
                assetClass = ac,
                shariahStatus = session.shariahStatus,
                shariahBasis = session.shariahBasis,
                paysDividend = session.paysDividend,
                dividendYieldPercent = session.dividendYieldPercent,
                exDividendDate = session.exDividendDate,
                hasAgm = session.hasUpcomingAgm || session.agmDate != null,
                agmDate = session.agmDate,
                agmStatus = if (session.hasUpcomingAgm) "Upcoming AGM" else if (session.agmDate != null) "AGM Completed" else null,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PriceCell("Entry", Formatters.price(session.entryPrice, ac), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                PriceCell("Stop", Formatters.price(session.stopLossPrice, ac), LossRed, Modifier.weight(1f))
                PriceCell("Target", Formatters.price(session.takeProfitPrice, ac), ProfitGreen, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PriceCell("Size", Formatters.quantity(session.calculatedPositionSize, ac), MaterialTheme.colorScheme.onSurface, Modifier.weight(2f))
                PriceCell(
                    "R:R",
                    Formatters.ratio(session.calculatedRiskRewardRatio.takeIf { it > 0 }),
                    if (session.calculatedRiskRewardRatio >= PositionSizingCalculator.MIN_RISK_REWARD) ProfitGreen else WarningAmber,
                    Modifier.weight(1f),
                )
            }
            Text(
                "Risk ${Formatters.percent(session.riskPercentage)} = ${Formatters.money(session.riskAmount, ac)} of ${Formatters.money(session.accountCapital, ac)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (session.passedAllMandatoryChecks) Icons.Default.Check else Icons.Default.Close,
                    contentDescription = null,
                    tint = if (session.passedAllMandatoryChecks) ProfitGreen else LossRed,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                val checked = session.checklistSnapshot.count { it.isChecked }
                Text(
                    (if (session.passedAllMandatoryChecks) "All mandatory checks passed" else "Mandatory checks incomplete") +
                        " · $checked/${session.checklistSnapshot.size} items",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onToggleExpanded) { Text(if (expanded) "Hide" else "Checklist") }
            }

            if (expanded) {
                session.checklistSnapshot.groupBy { it.category }.forEach { (category, items) ->
                    Text(category.displayName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    items.forEach { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (item.isChecked) Icons.Default.Check else Icons.Default.Close,
                                contentDescription = if (item.isChecked) "Checked" else "Unchecked",
                                tint = if (item.isChecked) ProfitGreen else if (item.isMandatory) LossRed else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                item.title + if (item.isMandatory) " *" else "",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            OutcomeLine(session)

            if (session.notes.isNotBlank()) {
                Text("“${session.notes}”", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Light)
            }

            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                if (session.status == TradeStatus.APPROVED) {
                    TextButton(onClick = onMarkExecuted) { Text("Mark executed") }
                }
                if (session.status == TradeStatus.APPROVED || session.status == TradeStatus.DRAFT) {
                    TextButton(onClick = onCancel) { Text("Cancel plan") }
                }
                TextButton(onClick = onDelete) { Text("Delete", color = LossRed) }
            }
        }
    }
}

/** Executed trades: the recorded result, or that it's still open and being tracked. */
@Composable
private fun OutcomeLine(session: TradePlanSession) {
    if (session.status != TradeStatus.EXECUTED) return
    val ac = session.assetClass
    val outcome = session.outcome
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (outcome == null) {
            MetaBadge("Open", WarningAmber)
            Text(
                "Tracking: closes automatically at the stop or the target.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val won = outcome == TradeOutcome.TARGET_HIT
            MetaBadge(outcome.label, if (won) ProfitGreen else LossRed, filled = true)
            val r = session.rMultiple?.let { signedR(it) }
            Text(
                listOfNotNull(
                    session.exitPrice?.let { "Exit ${Formatters.price(it, ac)}" },
                    r,
                    session.closedAt?.let { Formatters.dateTime(it) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = if (won) ProfitGreen else LossRed,
            )
        }
    }
}

@Composable
private fun PriceCell(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = NumericStyle, color = color)
    }
}
