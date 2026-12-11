package com.tradeadvise.app.ui.journal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tradeadvise.app.domain.model.JournalStats
import com.tradeadvise.app.domain.model.TradePlanSession
import com.tradeadvise.app.domain.model.TradeStatus
import com.tradeadvise.app.domain.repository.TradePlanRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class JournalFilter(val label: String, val statuses: Set<TradeStatus>) {
    ACTIVE("Approved & Executed", setOf(TradeStatus.APPROVED, TradeStatus.EXECUTED)),
    ALL("All", TradeStatus.entries.toSet()),
    DRAFTS("Drafts", setOf(TradeStatus.DRAFT)),
    CANCELLED("Cancelled", setOf(TradeStatus.CANCELLED)),
}

data class JournalUiState(
    val isLoading: Boolean = true,
    val sessions: List<TradePlanSession> = emptyList(),
    val stats: JournalStats = JournalStats(0, null, null),
    val filter: JournalFilter = JournalFilter.ACTIVE,
    val expandedIds: Set<Long> = emptySet(),
)

@HiltViewModel
class JournalViewModel @Inject constructor(
    private val repository: TradePlanRepository,
) : ViewModel() {

    private val filter = MutableStateFlow(JournalFilter.ACTIVE)
    private val expanded = MutableStateFlow<Set<Long>>(emptySet())

    val uiState: StateFlow<JournalUiState> = combine(repository.observeSessions(), filter, expanded) { all, f, exp ->
        JournalUiState(
            isLoading = false,
            sessions = all.filter { it.status in f.statuses },
            // Stats cover every logged plan (drafts included) so the compliance rate is honest.
            stats = JournalStats.from(all.filter { it.status != TradeStatus.CANCELLED }),
            filter = f,
            expandedIds = exp,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), JournalUiState())

    fun onFilterSelected(f: JournalFilter) {
        filter.value = f
    }

    fun onToggleExpanded(id: Long) {
        expanded.value = expanded.value.let { if (id in it) it - id else it + id }
    }

    fun markExecuted(id: Long) = viewModelScope.launch { repository.updateStatus(id, TradeStatus.EXECUTED) }
    fun cancel(id: Long) = viewModelScope.launch { repository.updateStatus(id, TradeStatus.CANCELLED) }
    fun delete(id: Long) = viewModelScope.launch { repository.delete(id) }
}
