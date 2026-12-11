package com.tradeadvise.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tradeadvise.app.domain.model.AssetClass
import com.tradeadvise.app.domain.model.ChecklistRule
import com.tradeadvise.app.domain.model.RuleCategory
import com.tradeadvise.app.domain.repository.ChecklistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class RuleScope(val label: String, val assetClass: AssetClass?) {
    UNIVERSAL("All assets", null),
    MY("Bursa", AssetClass.MY_STOCK),
    US("US", AssetClass.US_STOCK),
    CRYPTO("Crypto", AssetClass.CRYPTO),
}

data class RuleEditorState(
    val id: Long = 0,
    val scope: RuleScope,
    val category: RuleCategory = RuleCategory.RISK,
    val title: String = "",
    val description: String = "",
    val isMandatory: Boolean = true,
    val orderIndex: Int = 0,
) {
    val isNew: Boolean get() = id == 0L
    val canSave: Boolean get() = title.isNotBlank()
}

data class SettingsUiState(
    val scope: RuleScope = RuleScope.UNIVERSAL,
    val rulesByCategory: Map<RuleCategory, List<ChecklistRule>> = emptyMap(),
    val editor: RuleEditorState? = null,
    val showResetConfirm: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: ChecklistRepository,
) : ViewModel() {

    private val scope = MutableStateFlow(RuleScope.UNIVERSAL)
    private val editor = MutableStateFlow<RuleEditorState?>(null)
    private val showResetConfirm = MutableStateFlow(false)

    private val rules = scope.flatMapLatest { repository.observeRulesInScope(it.assetClass) }

    val uiState: StateFlow<SettingsUiState> = combine(scope, rules, editor, showResetConfirm) { s, r, e, reset ->
        SettingsUiState(
            scope = s,
            rulesByCategory = RuleCategory.entries.associateWith { cat -> r.filter { it.category == cat } },
            editor = e,
            showResetConfirm = reset,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun onScopeSelected(s: RuleScope) {
        scope.value = s
    }

    fun onAddRule(category: RuleCategory = RuleCategory.RISK) {
        editor.value = RuleEditorState(scope = scope.value, category = category)
    }

    fun onEditRule(rule: ChecklistRule) {
        editor.value = RuleEditorState(
            id = rule.id,
            scope = RuleScope.entries.first { it.assetClass == rule.assetClass },
            category = rule.category,
            title = rule.title,
            description = rule.description,
            isMandatory = rule.isMandatory,
            orderIndex = rule.orderIndex,
        )
    }

    fun onEditorTitleChange(v: String) = editor.update { it?.copy(title = v) }
    fun onEditorDescriptionChange(v: String) = editor.update { it?.copy(description = v) }
    fun onEditorCategoryChange(c: RuleCategory) = editor.update { it?.copy(category = c) }
    fun onEditorMandatoryChange(m: Boolean) = editor.update { it?.copy(isMandatory = m) }
    fun onEditorScopeChange(s: RuleScope) = editor.update { it?.copy(scope = s) }
    fun onEditorDismiss() {
        editor.value = null
    }

    fun onEditorSave() {
        val e = editor.value ?: return
        if (!e.canSave) return
        viewModelScope.launch {
            repository.upsert(
                ChecklistRule(
                    id = e.id,
                    assetClass = e.scope.assetClass,
                    category = e.category,
                    title = e.title.trim(),
                    description = e.description.trim(),
                    isMandatory = e.isMandatory,
                    orderIndex = e.orderIndex,
                ),
            )
            editor.value = null
        }
    }

    fun onToggleMandatory(rule: ChecklistRule) = viewModelScope.launch { repository.setMandatory(rule, !rule.isMandatory) }
    fun onMoveUp(rule: ChecklistRule) = viewModelScope.launch { repository.move(rule, -1) }
    fun onMoveDown(rule: ChecklistRule) = viewModelScope.launch { repository.move(rule, +1) }
    fun onDelete(rule: ChecklistRule) = viewModelScope.launch { repository.delete(rule) }

    fun onResetRequested() {
        showResetConfirm.value = true
    }

    fun onResetDismissed() {
        showResetConfirm.value = false
    }

    fun onResetConfirmed() {
        showResetConfirm.value = false
        viewModelScope.launch { repository.resetToDefaults() }
    }
}
