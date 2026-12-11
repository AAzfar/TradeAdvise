package com.tradeadvise.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradeadvise.app.domain.model.ChecklistRule
import com.tradeadvise.app.domain.model.RuleCategory
import com.tradeadvise.app.ui.components.MetaBadge
import com.tradeadvise.app.ui.theme.LossRed
import com.tradeadvise.app.ui.theme.WarningAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoute(viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Checklist Rules") },
                actions = { TextButton(onClick = viewModel::onResetRequested) { Text("Reset") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { viewModel.onAddRule() }) {
                Icon(Icons.Default.Add, contentDescription = "Add rule")
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            TabRow(selectedTabIndex = state.scope.ordinal) {
                RuleScope.entries.forEach { scope ->
                    Tab(
                        selected = state.scope == scope,
                        onClick = { viewModel.onScopeSelected(scope) },
                        text = { Text(scope.label) },
                    )
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "hint") {
                    Text(
                        if (state.scope.assetClass == null) {
                            "Universal rules appear on every checklist. Asset-specific rules are added on top for that market."
                        } else {
                            "These rules are added on top of the universal rules for ${state.scope.assetClass!!.label}."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.rulesByCategory.forEach { (category, rules) ->
                    item(key = "header-${category.name}") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                            Text(category.displayName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                            TextButton(onClick = { viewModel.onAddRule(category) }) { Text("+ Add") }
                        }
                    }
                    if (rules.isEmpty()) {
                        item(key = "empty-${category.name}") {
                            Text("No rules in this category.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    itemsIndexed(rules, key = { _, r -> r.id }) { index, rule ->
                        RuleRow(
                            rule = rule,
                            canMoveUp = index > 0,
                            canMoveDown = index < rules.lastIndex,
                            onToggleMandatory = { viewModel.onToggleMandatory(rule) },
                            onMoveUp = { viewModel.onMoveUp(rule) },
                            onMoveDown = { viewModel.onMoveDown(rule) },
                            onEdit = { viewModel.onEditRule(rule) },
                            onDelete = { viewModel.onDelete(rule) },
                        )
                    }
                }
            }
        }
    }

    state.editor?.let { editor ->
        RuleEditorDialog(
            state = editor,
            onTitleChange = viewModel::onEditorTitleChange,
            onDescriptionChange = viewModel::onEditorDescriptionChange,
            onCategoryChange = viewModel::onEditorCategoryChange,
            onScopeChange = viewModel::onEditorScopeChange,
            onMandatoryChange = viewModel::onEditorMandatoryChange,
            onSave = viewModel::onEditorSave,
            onDismiss = viewModel::onEditorDismiss,
        )
    }

    if (state.showResetConfirm) {
        AlertDialog(
            onDismissRequest = viewModel::onResetDismissed,
            title = { Text("Reset checklist rules?") },
            text = { Text("All custom rules, edits, and ordering will be replaced by the built-in defaults for every market.") },
            confirmButton = { TextButton(onClick = viewModel::onResetConfirmed) { Text("Reset", color = LossRed) } },
            dismissButton = { TextButton(onClick = viewModel::onResetDismissed) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RuleRow(
    rule: ChecklistRule,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggleMandatory: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(rule.title, style = MaterialTheme.typography.bodyMedium)
                    if (rule.description.isNotBlank()) {
                        Text(rule.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(start = 8.dp)) {
                    Switch(checked = rule.isMandatory, onCheckedChange = { onToggleMandatory() })
                    Text("Mandatory", style = MaterialTheme.typography.labelSmall)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (rule.isMandatory) MetaBadge("Required to approve", WarningAmber)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = onMoveUp, enabled = canMoveUp) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up") }
                    IconButton(onClick = onMoveDown, enabled = canMoveDown) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down") }
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit rule") }
                    IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Delete rule", tint = LossRed) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditorDialog(
    state: RuleEditorState,
    onTitleChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onCategoryChange: (RuleCategory) -> Unit,
    onScopeChange: (RuleScope) -> Unit,
    onMandatoryChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (state.isNew) "Add checklist rule" else "Edit checklist rule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.title,
                    onValueChange = onTitleChange,
                    label = { Text("Rule") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.description,
                    onValueChange = onDescriptionChange,
                    label = { Text("Why it matters (optional)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Applies to", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RuleScope.entries.forEach { s ->
                        FilterChip(selected = state.scope == s, onClick = { onScopeChange(s) }, label = { Text(s.label) })
                    }
                }
                Text("Category", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RuleCategory.entries.forEach { c ->
                        FilterChip(selected = state.category == c, onClick = { onCategoryChange(c) }, label = { Text(c.displayName) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Mandatory", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Locks the Approve button until ticked.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.isMandatory, onCheckedChange = onMandatoryChange)
                }
            }
        },
        confirmButton = { TextButton(onClick = onSave, enabled = state.canSave) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
