package com.tradeadvise.app.ui.checklist

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.RuleCategory
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.trade.PositionSizingCalculator
import com.tradeadvise.app.domain.trade.AutoStatus
import com.tradeadvise.app.domain.trade.SignalAction
import com.tradeadvise.app.domain.trade.TradeDirection
import com.tradeadvise.app.ui.components.AssetClassBadge
import com.tradeadvise.app.ui.components.AssetMetaBadges
import com.tradeadvise.app.ui.components.MetaBadge
import com.tradeadvise.app.ui.components.color
import com.tradeadvise.app.ui.theme.LossRed
import com.tradeadvise.app.ui.theme.NumericStyle
import com.tradeadvise.app.ui.theme.ProfitGreen
import com.tradeadvise.app.ui.theme.WarningAmber
import com.tradeadvise.app.ui.util.Formatters

@Composable
fun ChecklistRoute(
    onBack: () -> Unit,
    onPlanLogged: () -> Unit,
    viewModel: ChecklistViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ChecklistEvent.PlanLogged -> onPlanLogged()
                is ChecklistEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    ChecklistScreen(
        state = state,
        snackbarHostState = snackbarHostState,
        actions = ChecklistActions(
            onBack = onBack,
            onSymbolChange = viewModel::onSymbolChange,
            onAssetClassChange = viewModel::onAssetClassChange,
            onShariahStatusChange = viewModel::onShariahStatusChange,
            onPaysDividendToggle = viewModel::onPaysDividendToggle,
            onHasAgmToggle = viewModel::onHasAgmToggle,
            onCapitalChange = viewModel::onCapitalChange,
            onRiskPercentChange = viewModel::onRiskPercentChange,
            onEntryChange = viewModel::onEntryChange,
            onStopLossChange = viewModel::onStopLossChange,
            onTakeProfitChange = viewModel::onTakeProfitChange,
            onApplySuggestedLevels = viewModel::applySuggestedLevels,
            onApplySignal = viewModel::applySignal,
            onRefreshMarket = viewModel::refreshMarketData,
            onRuleToggled = viewModel::onRuleToggled,
            onCategoryToggleAll = viewModel::onCategoryToggleAll,
            onNotesChange = viewModel::onNotesChange,
            onApprove = viewModel::approveAndLog,
            onSaveDraft = viewModel::saveDraft,
        ),
    )
}

data class ChecklistActions(
    val onBack: () -> Unit,
    val onSymbolChange: (String) -> Unit,
    val onAssetClassChange: (AssetClass) -> Unit,
    val onShariahStatusChange: (ShariahStatus) -> Unit,
    val onPaysDividendToggle: () -> Unit,
    val onHasAgmToggle: () -> Unit,
    val onCapitalChange: (String) -> Unit,
    val onRiskPercentChange: (Double) -> Unit,
    val onEntryChange: (String) -> Unit,
    val onStopLossChange: (String) -> Unit,
    val onTakeProfitChange: (String) -> Unit,
    val onApplySuggestedLevels: () -> Unit,
    val onApplySignal: () -> Unit,
    val onRefreshMarket: () -> Unit,
    val onRuleToggled: (Long) -> Unit,
    val onCategoryToggleAll: (RuleCategory) -> Unit,
    val onNotesChange: (String) -> Unit,
    val onApprove: () -> Unit,
    val onSaveDraft: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChecklistScreen(
    state: ChecklistUiState,
    snackbarHostState: SnackbarHostState,
    actions: ChecklistActions,
) {
    Scaffold(
        modifier = Modifier.imePadding(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Pre-Trade Checklist")
                        Text(
                            state.asset.symbol.ifBlank { "New trade plan" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            GateActionBar(state = state, onApprove = actions.onApprove, onSaveDraft = actions.onSaveDraft)
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "banner") { AssetSummaryBanner(state, actions) }
            if (!state.isManualEntry) {
                item(key = "signal") { TradeSignalCard(state, actions) }
            }
            item(key = "calculator") { TradeCalculatorCard(state, actions) }
            item(key = "results") { MathResultsCard(state) }
            items(state.sections, key = { it.category.name }) { section ->
                ChecklistSectionCard(section, onRuleToggled = actions.onRuleToggled, onToggleAll = { actions.onCategoryToggleAll(section.category) })
            }
            item(key = "gate") { GateStatusCard(state) }
            item(key = "notes") {
                OutlinedTextField(
                    value = state.form.notes,
                    onValueChange = actions.onNotesChange,
                    label = { Text("Trade notes / thesis") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

// Asset summary banner

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssetSummaryBanner(state: ChecklistUiState, actions: ChecklistActions) {
    val a = state.asset
    SectionCard(borderColor = a.shariahStatus.color().copy(alpha = 0.5f)) {
        if (state.isManualEntry) {
            OutlinedTextField(
                value = a.symbol,
                onValueChange = actions.onSymbolChange,
                label = { Text("Symbol (e.g. BIMB, NVDA, BTC/USDT)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Market", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssetClass.entries.forEach { ac ->
                    FilterChip(selected = a.assetClass == ac, onClick = { actions.onAssetClassChange(ac) }, label = { Text(ac.label) })
                }
            }
            Text("Shariah status (self-declared)", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShariahStatus.entries.forEach { s ->
                    FilterChip(selected = a.shariahStatus == s, onClick = { actions.onShariahStatusChange(s) }, label = { Text(s.label) })
                }
            }
            if (a.assetClass.isStock) {
                Text("Corporate events", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = a.paysDividend, onClick = actions.onPaysDividendToggle, label = { Text("Pays dividend") })
                    FilterChip(selected = a.hasAgm == true, onClick = actions.onHasAgmToggle, label = { Text("AGM upcoming") })
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.symbol, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    a.name?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                AssetClassBadge(a.assetClass)
            }
            a.setupLabel?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
        }

        AssetMetaBadges(
            assetClass = a.assetClass,
            shariahStatus = a.shariahStatus,
            shariahBasis = a.shariahBasis,
            paysDividend = a.paysDividend,
            dividendYieldPercent = a.dividendYieldPercent,
            exDividendDate = a.exDividendDate,
            hasAgm = a.hasAgm,
            agmDate = a.agmDate,
            agmStatus = a.agmStatus,
            showMalaysiaVenue = a.venueKnown,
            malaysiaVenue = a.malaysiaVenue,
        )

        if (a.keySupport != null || a.keyResistance != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "S ${Formatters.price(a.keySupport, a.assetClass)} · R ${Formatters.price(a.keyResistance, a.assetClass)}",
                    style = NumericStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = actions.onApplySuggestedLevels) { Text("Use S/R as SL/TP") }
            }
        }
    }
}

// Trade calculator inputs

@Composable
private fun TradeCalculatorCard(state: ChecklistUiState, actions: ChecklistActions) {
    val f = state.form
    val ccy = f.asset.assetClass.currencySymbol
    val riskTooHigh = state.gate.riskPercentExceeded
    SectionCard {
        SectionTitle("Trade Calculator")
        NumberField(f.capital, actions.onCapitalChange, "Account capital ($ccy)", Modifier.fillMaxWidth())

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Risk per trade", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                Formatters.percent(f.riskPercent),
                style = NumericStyle,
                color = if (riskTooHigh) LossRed else MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = f.riskPercent.toFloat(),
            onValueChange = { actions.onRiskPercentChange(it.toDouble()) },
            valueRange = RISK_SLIDER_MIN..RISK_SLIDER_MAX,
            steps = RISK_SLIDER_STEPS,
            colors = if (riskTooHigh) {
                SliderDefaults.colors(thumbColor = LossRed, activeTrackColor = LossRed)
            } else SliderDefaults.colors(),
        )
        if (riskTooHigh) {
            InlineNotice(
                "Risk above ${PositionSizingCalculator.MAX_RISK_PERCENT}% per trade. The plan cannot be approved.",
                LossRed,
            )
        }

        NumberField(f.entry, actions.onEntryChange, "Entry price", Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(f.stopLoss, actions.onStopLossChange, "Stop-loss", Modifier.weight(1f))
            NumberField(f.takeProfit, actions.onTakeProfitChange, "Take-profit", Modifier.weight(1f))
        }
    }
}

// Live math results

@Composable
private fun MathResultsCard(state: ChecklistUiState) {
    val c = state.calculation
    val ac = state.asset.assetClass
    val rr = c.riskRewardRatio
    val rrColor = when {
        rr == null -> MaterialTheme.colorScheme.onSurface
        rr >= PositionSizingCalculator.MIN_RISK_REWARD -> ProfitGreen
        else -> LossRed
    }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Live Math Engine", Modifier.weight(1f))
            c.direction?.let {
                MetaBadge(if (it == TradeDirection.LONG) "LONG" else "SHORT", if (it == TradeDirection.LONG) ProfitGreen else LossRed)
            }
        }
        MetricRow("Risk amount", Formatters.money(c.riskAmount, ac))
        MetricRow("Risk per unit", Formatters.price(c.perUnitRisk, ac))
        MetricRow(
            "Position size",
            Formatters.quantity(c.positionSize, ac),
            valueColor = if (c.positionSize != null && c.positionSize <= 0.0) LossRed else MaterialTheme.colorScheme.onSurface,
        )
        if (ac == AssetClass.MY_STOCK && c.rawPositionSize != null) {
            Text(
                "Raw ${String.format(java.util.Locale.US, "%,.0f", c.rawPositionSize)} shares, rounded down to ${PositionSizingCalculator.BURSA_LOT_SIZE}-share board lots.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MetricRow("Position value", Formatters.money(c.positionValue, ac))
        MetricRow("Actual risk after rounding", Formatters.money(c.actualRiskAmount, ac))
        MetricRow("Potential reward", Formatters.money(c.potentialReward, ac), valueColor = ProfitGreen)
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        MetricRow("Risk : Reward", Formatters.ratio(rr), valueColor = rrColor, emphasize = true)
        if (state.gate.riskRewardBelowMinimum) {
            InlineNotice("R:R is below the 1 : ${PositionSizingCalculator.MIN_RISK_REWARD} minimum.", LossRed)
        }
    }
}

// Checklist section

@Composable
private fun ChecklistSectionCard(section: ChecklistSection, onRuleToggled: (Long) -> Unit, onToggleAll: () -> Unit) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionTitle(section.category.displayName)
                Text(
                    "${section.checkedCount}/${section.items.size} checked",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onToggleAll) {
                Text(if (section.checkedCount == section.items.size) "Clear" else "Check all")
            }
        }
        LinearProgressIndicator(
            progress = { if (section.items.isEmpty()) 0f else section.checkedCount / section.items.size.toFloat() },
            modifier = Modifier.fillMaxWidth(),
        )
        section.items.forEach { item -> ChecklistRow(item, onToggle = { onRuleToggled(item.rule.id) }) }
    }
}

@Composable
private fun ChecklistRow(item: ChecklistItemUi, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !item.locked, onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(checked = item.checked, onCheckedChange = { onToggle() }, enabled = !item.locked)
        Column(Modifier.weight(1f).padding(top = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.rule.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f, fill = false))
                if (item.rule.isMandatory) {
                    Spacer(Modifier.width(6.dp))
                    MetaBadge("Required", if (item.checked) ProfitGreen else WarningAmber)
                }
            }
            if (item.rule.description.isNotBlank()) {
                Text(item.rule.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item.auto?.let { auto ->
                val (label, color) = when (auto.status) {
                    AutoStatus.PASS -> "Auto-verified" to ProfitGreen
                    AutoStatus.FAIL -> "Auto-check failed" to LossRed
                    AutoStatus.REVIEW -> "Check manually" to WarningAmber
                }
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = 2.dp)) {
                    MetaBadge(label, color)
                    Spacer(Modifier.width(6.dp))
                    Text(auto.evidence, style = MaterialTheme.typography.bodySmall, color = color)
                }
            }
            if (item.rule.assetClass != null) {
                Text(
                    "${item.rule.assetClass.label} rule",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

// Trade signal from market data

@Composable
private fun TradeSignalCard(state: ChecklistUiState, actions: ChecklistActions) {
    val market = state.market
    val signal = state.signal
    val ac = state.asset.assetClass
    val color = when (signal?.action) {
        SignalAction.BUY_SETUP -> ProfitGreen
        SignalAction.WAIT -> WarningAmber
        SignalAction.AVOID -> LossRed
        null -> MaterialTheme.colorScheme.outline
    }
    SectionCard(borderColor = color.copy(alpha = 0.6f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Trade Signal", Modifier.weight(1f))
            if (market.isLoading) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else if (market.canRefresh) {
                IconButton(onClick = actions.onRefreshMarket) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh live prices")
                }
            }
        }
        Text(
            market.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (market.isLive) ProfitGreen else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        market.error?.let { InlineNotice(it, WarningAmber, Icons.Default.Warning) }

        if (signal == null) {
            Text(
                "Not enough market data for a signal. Refresh the watchlist to load live data.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            MetaBadge(signal.action.label.uppercase(), color)
            Spacer(Modifier.width(8.dp))
            Text(signal.headline, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        if (signal.entry != null || signal.stopLoss != null) {
            MetricRow(if (signal.action == SignalAction.BUY_SETUP) "Entry (last price)" else "Better entry at or below", Formatters.price(signal.entry, ac))
            MetricRow("Stop-loss", Formatters.price(signal.stopLoss, ac), valueColor = LossRed)
            MetricRow("Take-profit (resistance)", Formatters.price(signal.takeProfit, ac), valueColor = ProfitGreen)
            MetricRow("Risk : Reward", Formatters.ratio(signal.riskReward), emphasize = true)
        }
        signal.reasons.forEach { InlineNotice(it, MaterialTheme.colorScheme.onSurfaceVariant) }
        if (signal.action != SignalAction.AVOID && signal.stopLoss != null) {
            OutlinedButton(onClick = actions.onApplySignal, modifier = Modifier.fillMaxWidth()) {
                Text(if (signal.action == SignalAction.BUY_SETUP) "Apply plan to calculator" else "Apply as limit-order plan")
            }
        }
        Text(
            "Rule-based levels from daily candles, long only. Not investment advice: the checklist gate still decides.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// Gate status and CTA

@Composable
private fun GateStatusCard(state: ChecklistUiState) {
    val gate = state.gate
    SectionCard(borderColor = if (gate.canApprove) ProfitGreen.copy(alpha = 0.6f) else LossRed.copy(alpha = 0.5f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (gate.canApprove) Icons.Default.CheckCircle else Icons.Default.Lock,
                contentDescription = null,
                tint = if (gate.canApprove) ProfitGreen else LossRed,
            )
            Spacer(Modifier.width(8.dp))
            SectionTitle(if (gate.canApprove) "Gate passed: plan can be logged" else "Gate locked")
        }
        Text(
            "Mandatory checks: ${gate.mandatoryChecked}/${gate.mandatoryTotal} · Optional: ${gate.optionalChecked}/${gate.optionalTotal}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        gate.blockers.forEach { InlineNotice(it, LossRed, Icons.Default.Lock) }
        gate.warnings.forEach { InlineNotice(it, WarningAmber, Icons.Default.Warning) }
    }
}

@Composable
private fun GateActionBar(state: ChecklistUiState, onApprove: () -> Unit, onSaveDraft: () -> Unit) {
    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            val gate = state.gate
            Text(
                if (gate.canApprove) {
                    "All gate conditions met."
                } else {
                    "${gate.blockers.size} blocker${if (gate.blockers.size == 1) "" else "s"}: ${gate.blockers.firstOrNull().orEmpty()}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (gate.canApprove) ProfitGreen else LossRed,
                maxLines = 2,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSaveDraft, enabled = !state.isSaving) { Text("Save Draft") }
                Button(
                    onClick = onApprove,
                    enabled = gate.canApprove && !state.isSaving,
                    modifier = Modifier.weight(1f),
                ) {
                    if (state.isSaving) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        if (!gate.canApprove) {
                            Icon(Icons.Default.Lock, contentDescription = "Locked", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Approve & Log Trade Plan")
                    }
                }
            }
        }
    }
}

// Small building blocks

@Composable
private fun SectionCard(borderColor: Color? = null, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = borderColor?.let { BorderStroke(1.dp, it) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier)
}

@Composable
private fun NumberField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        textStyle = NumericStyle,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        modifier = modifier,
    )
}

@Composable
private fun MetricRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface, emphasize: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(
            value,
            style = if (emphasize) NumericStyle.copy(fontWeight = FontWeight.Bold, fontSize = MaterialTheme.typography.titleMedium.fontSize) else NumericStyle,
            color = valueColor,
        )
    }
}

@Composable
private fun InlineNotice(text: String, color: Color, icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.Info) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

private const val RISK_SLIDER_MIN = 0.25f
private const val RISK_SLIDER_MAX = 5.0f
// 0.25% increments from 0.25% to 5.00% = 20 positions = 18 intermediate steps.
private const val RISK_SLIDER_STEPS = 18
