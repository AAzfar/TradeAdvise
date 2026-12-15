package com.tradeadvise.app.ui.checklist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ChecklistRule
import com.tradeadvise.app.domain.model.ChecklistSnapshotItem
import com.tradeadvise.app.domain.model.RuleCategory
import com.tradeadvise.app.domain.model.ShariahStatus
import com.tradeadvise.app.domain.model.TradePlanSession
import com.tradeadvise.app.domain.model.TradeStatus
import com.tradeadvise.app.domain.repository.ChecklistRepository
import com.tradeadvise.app.domain.repository.TradePlanRepository
import com.tradeadvise.app.domain.trade.GateInput
import com.tradeadvise.app.domain.trade.GateResult
import com.tradeadvise.app.domain.trade.PositionSizingCalculator
import com.tradeadvise.app.domain.trade.TradeCalculation
import com.tradeadvise.app.domain.trade.TradeGatekeeper
import com.tradeadvise.app.domain.trade.TradeInputs
import com.tradeadvise.app.ui.navigation.ChecklistDestination as Args
import com.tradeadvise.app.ui.util.Formatters
import com.tradeadvise.app.ui.util.toAmountOrNull
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

/** Everything known about the asset before entry: shown in the summary banner and frozen into the journal. */
data class AssetContext(
    val symbol: String = "",
    val name: String? = null,
    val assetClass: AssetClass = AssetClass.MY_STOCK,
    val shariahStatus: ShariahStatus = ShariahStatus.UNVERIFIED,
    val shariahBasis: String? = null,
    val paysDividend: Boolean = false,
    val dividendYieldPercent: Double? = null,
    val exDividendDate: String? = null,
    /** null = unknown (provider has no AGM data). */
    val hasAgm: Boolean? = null,
    val agmDate: String? = null,
    val agmStatus: String? = null,
    val referencePrice: Double? = null,
    val keySupport: Double? = null,
    val keyResistance: Double? = null,
    val setupLabel: String? = null,
    /** Crypto only: Malaysian exchange listing it. Meaningful only when [venueKnown]. */
    val malaysiaVenue: String? = null,
    /** True when the suggestion told us where (or whether) the coin trades in Malaysia. */
    val venueKnown: Boolean = false,
)

data class TradeForm(
    val asset: AssetContext,
    val capital: String = DEFAULT_CAPITAL,
    val riskPercent: Double = DEFAULT_RISK_PERCENT,
    val entry: String = "",
    val stopLoss: String = "",
    val takeProfit: String = "",
    val notes: String = "",
) {
    fun toInputs() = TradeInputs(
        assetClass = asset.assetClass,
        accountCapital = capital.toAmountOrNull(),
        riskPercent = riskPercent,
        entryPrice = entry.toAmountOrNull(),
        stopLossPrice = stopLoss.toAmountOrNull(),
        takeProfitPrice = takeProfit.toAmountOrNull(),
    )

    companion object {
        const val DEFAULT_CAPITAL = "10000"
        const val DEFAULT_RISK_PERCENT = 1.0
    }
}

data class ChecklistItemUi(val rule: ChecklistRule, val checked: Boolean)

data class ChecklistSection(val category: RuleCategory, val items: List<ChecklistItemUi>) {
    val checkedCount: Int get() = items.count { it.checked }
}

data class ChecklistUiState(
    val form: TradeForm,
    /** True when opened without a suggestion: symbol, market and labels are user-editable. */
    val isManualEntry: Boolean,
    val sections: List<ChecklistSection> = emptyList(),
    val calculation: TradeCalculation = TradeCalculation(),
    val gate: GateResult,
    val isSaving: Boolean = false,
) {
    val asset: AssetContext get() = form.asset
}

sealed interface ChecklistEvent {
    data class PlanLogged(val id: Long, val status: TradeStatus) : ChecklistEvent
    data class Message(val text: String) : ChecklistEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChecklistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val checklistRepository: ChecklistRepository,
    private val tradePlanRepository: TradePlanRepository,
    private val clock: Clock,
) : ViewModel() {

    private val initialAsset: AssetContext = savedStateHandle.toAssetContext()
    private val isManualEntry = initialAsset.symbol.isBlank()

    private val form = MutableStateFlow(
        TradeForm(
            asset = initialAsset,
            entry = initialAsset.referencePrice?.let(Formatters::plain).orEmpty(),
        ),
    )
    private val checkedRuleIds = MutableStateFlow<Set<Long>>(emptySet())
    private val isSaving = MutableStateFlow(false)

    private val rules: Flow<List<ChecklistRule>> = form
        .map { it.asset.assetClass }
        .distinctUntilChanged()
        .flatMapLatest { checklistRepository.observeRulesFor(it) }

    private val _events = Channel<ChecklistEvent>(Channel.BUFFERED)
    val events: Flow<ChecklistEvent> = _events.receiveAsFlow()

    val uiState: StateFlow<ChecklistUiState> = combine(form, rules, checkedRuleIds, isSaving) { f, r, checked, saving ->
        buildState(f, r, checked, saving)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildState(form.value, emptyList(), emptySet(), false),
    )

    // Trade calculator inputs

    fun onCapitalChange(value: String) = form.update { it.copy(capital = value.sanitizeDecimal()) }
    fun onRiskPercentChange(value: Double) = form.update { it.copy(riskPercent = (Math.round(value * 100.0) / 100.0)) }
    fun onEntryChange(value: String) = form.update { it.copy(entry = value.sanitizeDecimal()) }
    fun onStopLossChange(value: String) = form.update { it.copy(stopLoss = value.sanitizeDecimal()) }
    fun onTakeProfitChange(value: String) = form.update { it.copy(takeProfit = value.sanitizeDecimal()) }
    fun onNotesChange(value: String) = form.update { it.copy(notes = value) }

    /** Fills stop at key support and target at key resistance from the suggestion (long setup). */
    fun applySuggestedLevels() = form.update { f ->
        val a = f.asset
        f.copy(
            entry = f.entry.ifBlank { a.referencePrice?.let(Formatters::plain).orEmpty() },
            stopLoss = a.keySupport?.let(Formatters::plain) ?: f.stopLoss,
            takeProfit = a.keyResistance?.let(Formatters::plain) ?: f.takeProfit,
        )
    }

    // Manual-entry asset fields (only editable when no suggestion was passed in)

    fun onSymbolChange(value: String) {
        if (!isManualEntry) return
        form.update { it.copy(asset = it.asset.copy(symbol = value.uppercase().take(20))) }
    }

    fun onAssetClassChange(assetClass: AssetClass) {
        if (!isManualEntry) return
        form.update { f ->
            f.copy(
                asset = f.asset.copy(
                    assetClass = assetClass,
                    paysDividend = if (assetClass.isStock) f.asset.paysDividend else false,
                    hasAgm = if (assetClass.isStock) f.asset.hasAgm else null,
                ),
            )
        }
        // Rule set changes with the market, so stale ticks must not carry over.
        checkedRuleIds.value = emptySet()
    }

    fun onShariahStatusChange(status: ShariahStatus) {
        if (!isManualEntry) return
        form.update { it.copy(asset = it.asset.copy(shariahStatus = status, shariahBasis = "Self-declared")) }
    }

    fun onPaysDividendToggle() {
        if (!isManualEntry) return
        form.update { it.copy(asset = it.asset.copy(paysDividend = !it.asset.paysDividend)) }
    }

    fun onHasAgmToggle() {
        if (!isManualEntry) return
        form.update { it.copy(asset = it.asset.copy(hasAgm = it.asset.hasAgm != true)) }
    }

    // Checklist

    fun onRuleToggled(ruleId: Long) = checkedRuleIds.update { if (ruleId in it) it - ruleId else it + ruleId }

    fun onCategoryToggleAll(category: RuleCategory) {
        val ids = uiState.value.sections.firstOrNull { it.category == category }?.items?.map { it.rule.id }.orEmpty()
        if (ids.isEmpty()) return
        checkedRuleIds.update { current -> if (current.containsAll(ids)) current - ids.toSet() else current + ids }
    }

    // Persistence

    /** Primary CTA. Hard-gated: refuses to persist unless every gate condition passes. */
    fun approveAndLog() {
        val state = uiState.value
        if (!state.gate.canApprove) {
            viewModelScope.launch { _events.send(ChecklistEvent.Message("Locked: ${state.gate.blockers.firstOrNull() ?: "gate not passed"}")) }
            return
        }
        persist(state, TradeStatus.APPROVED)
    }

    /** Drafts can be saved with failing checks. They count against the discipline compliance rate. */
    fun saveDraft() {
        val state = uiState.value
        if (state.asset.symbol.isBlank()) {
            viewModelScope.launch { _events.send(ChecklistEvent.Message("Enter a symbol before saving a draft.")) }
            return
        }
        persist(state, TradeStatus.DRAFT)
    }

    private fun persist(state: ChecklistUiState, status: TradeStatus) {
        if (isSaving.value) return
        isSaving.value = true
        viewModelScope.launch {
            try {
                val id = tradePlanRepository.save(state.toSession(status, clock.millis()))
                _events.send(ChecklistEvent.PlanLogged(id, status))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(ChecklistEvent.Message("Couldn't save trade plan: ${e.message ?: "unknown error"}"))
            } finally {
                isSaving.value = false
            }
        }
    }

    private fun buildState(f: TradeForm, rules: List<ChecklistRule>, checked: Set<Long>, saving: Boolean): ChecklistUiState {
        val inputs = f.toInputs()
        val calculation = PositionSizingCalculator.calculate(inputs)
        // Only ids of rules currently shown count (rules may have been deleted in Settings).
        val validChecked = checked.intersect(rules.map { it.id }.toSet())
        val gate = TradeGatekeeper.evaluate(
            GateInput(
                symbol = f.asset.symbol,
                assetClass = f.asset.assetClass,
                shariahStatus = f.asset.shariahStatus,
                exDividendDate = f.asset.exDividendDate,
                agmDate = f.asset.agmDate,
                inputs = inputs,
                calculation = calculation,
                rules = rules,
                checkedRuleIds = validChecked,
                today = LocalDate.now(clock),
                availabilityWarning = f.asset.availabilityWarning(),
            ),
        )
        val sections = rules
            .groupBy { it.category }
            .toSortedMap(compareBy { it.ordinal })
            .map { (category, list) -> ChecklistSection(category, list.map { ChecklistItemUi(it, it.id in validChecked) }) }

        return ChecklistUiState(
            form = f,
            isManualEntry = isManualEntry,
            sections = sections,
            calculation = calculation,
            gate = gate,
            isSaving = saving,
        )
    }
}

private fun ChecklistUiState.toSession(status: TradeStatus, now: Long): TradePlanSession {
    val inputs = form.toInputs()
    val a = asset
    return TradePlanSession(
        symbol = a.symbol.trim(),
        assetClass = a.assetClass,
        shariahStatus = a.shariahStatus,
        shariahBasis = a.shariahBasis,
        paysDividend = a.assetClass.isStock && a.paysDividend,
        dividendYieldPercent = if (a.assetClass.isStock) a.dividendYieldPercent else null,
        exDividendDate = if (a.assetClass.isStock) a.exDividendDate else null,
        hasUpcomingAgm = a.assetClass.isStock && a.hasAgm == true && a.agmStatus?.contains("completed", ignoreCase = true) != true,
        agmDate = if (a.assetClass.isStock) a.agmDate else null,
        accountCapital = inputs.accountCapital ?: 0.0,
        riskPercentage = inputs.riskPercent,
        riskAmount = calculation.actualRiskAmount ?: calculation.riskAmount ?: 0.0,
        entryPrice = inputs.entryPrice ?: 0.0,
        stopLossPrice = inputs.stopLossPrice ?: 0.0,
        takeProfitPrice = inputs.takeProfitPrice ?: 0.0,
        calculatedPositionSize = calculation.positionSize ?: 0.0,
        calculatedRiskRewardRatio = calculation.riskRewardRatio ?: 0.0,
        passedAllMandatoryChecks = gate.allMandatoryChecked,
        status = status,
        notes = form.notes.trim(),
        checklistSnapshot = sections.flatMap { section ->
            section.items.map { ChecklistSnapshotItem(it.rule.title, it.rule.category, it.rule.isMandatory, it.checked) }
        },
        createdAt = now,
    )
}

private fun AssetContext.availabilityWarning(): String? =
    if (assetClass == AssetClass.CRYPTO && venueKnown && malaysiaVenue == null) {
        "$symbol isn't listed on Luno Malaysia. Check that an SC-registered exchange lists it before trading."
    } else null

private fun SavedStateHandle.toAssetContext(): AssetContext {
    fun str(key: String): String? = get<String>(key)?.takeIf { it.isNotBlank() }
    val assetClass = str(Args.ARG_ASSET_CLASS)?.let { runCatching { AssetClass.valueOf(it) }.getOrNull() } ?: AssetClass.MY_STOCK
    val shariah = str(Args.ARG_SHARIAH)?.let { runCatching { ShariahStatus.valueOf(it) }.getOrNull() } ?: ShariahStatus.UNVERIFIED
    return AssetContext(
        symbol = str(Args.ARG_SYMBOL).orEmpty(),
        name = str(Args.ARG_NAME),
        assetClass = assetClass,
        shariahStatus = shariah,
        shariahBasis = str(Args.ARG_SHARIAH_BASIS),
        paysDividend = str(Args.ARG_PAYS_DIVIDEND) == "true",
        dividendYieldPercent = str(Args.ARG_DIVIDEND_YIELD)?.toDoubleOrNull(),
        exDividendDate = str(Args.ARG_EX_DIVIDEND),
        hasAgm = str(Args.ARG_HAS_AGM)?.toBooleanStrictOrNull(),
        agmDate = str(Args.ARG_AGM_DATE),
        agmStatus = str(Args.ARG_AGM_STATUS),
        referencePrice = str(Args.ARG_PRICE)?.toDoubleOrNull(),
        keySupport = str(Args.ARG_SUPPORT)?.toDoubleOrNull(),
        keyResistance = str(Args.ARG_RESISTANCE)?.toDoubleOrNull(),
        setupLabel = str(Args.ARG_SETUP),
        malaysiaVenue = str(Args.ARG_MY_VENUE)?.takeIf { it != Args.VENUE_NONE },
        venueKnown = str(Args.ARG_MY_VENUE) != null,
    )
}

/** Keeps digits, one decimal point and grouping commas so the keyboard can't inject junk. */
private fun String.sanitizeDecimal(): String {
    val filtered = filter { it.isDigit() || it == '.' || it == ',' }
    val firstDot = filtered.indexOf('.')
    return if (firstDot < 0) filtered else filtered.substring(0, firstDot + 1) + filtered.substring(firstDot + 1).replace(".", "")
}
