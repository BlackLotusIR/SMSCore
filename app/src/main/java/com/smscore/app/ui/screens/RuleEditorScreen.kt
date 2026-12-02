package com.smscore.app.ui.screens

import com.smscore.app.ui.components.guardReason
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.SimCard
import com.smscore.app.ui.components.SectionHeader
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live
import com.smscore.guard.Combine
import com.smscore.guard.Condition
import com.smscore.guard.ConditionKind
import com.smscore.guard.Decision
import com.smscore.guard.Field
import com.smscore.guard.GuardAction
import com.smscore.guard.GuardEngine
import com.smscore.guard.GuardMessage
import com.smscore.guard.Mode
import com.smscore.guard.Operator
import com.smscore.guard.Rule
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleEditorScreen(nav: NavController, ruleId: Long) {
    val ctx = LocalContext.current
    val existing = remember(ruleId) { if (ruleId > 0) app.db.rules().firstOrNull { it.id == ruleId } else null }
    var rule by remember(ruleId) {
        mutableStateOf(existing ?: Rule(name = "", priority = app.db.nextPriority(), conditions = listOf(Condition())))
    }
    val sims by live(emptyList<SimCard>()) { app.sms.simCards() }
    var confirmDelete by remember { mutableStateOf(false) }
    var testSender by remember { mutableStateOf("") }
    var testBody by remember { mutableStateOf("") }
    var testResult by remember { mutableStateOf<Decision?>(null) }

    val regexErrors = rule.conditions.mapNotNull { c ->
        if (c.kind == ConditionKind.TEXT && c.op == Operator.REGEX) GuardEngine.validateRegex(c.value) else null
    }
    val valid = rule.conditions.isNotEmpty() && regexErrors.isEmpty() &&
        rule.conditions.all { it.kind != ConditionKind.TEXT || it.value.isNotBlank() } &&
        rule.conditions.all { it.kind != ConditionKind.SIM || it.value.toIntOrNull() != null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (existing == null) R.string.rule_new else R.string.rule_edit)) },
                navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = {
                    if (existing != null) IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.action_delete)) }
                    TextButton(enabled = valid, onClick = {
                        val r = rule
                        app.appScope.launch { app.db.upsertRule(r) }
                        nav.popBackStack()
                    }) { Text(stringResource(R.string.action_save)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            OutlinedTextField(
                rule.name, { rule = rule.copy(name = it) }, Modifier.fillMaxWidth().padding(16.dp),
                label = { Text(stringResource(R.string.rule_name)) }, singleLine = true,
            )

            SectionHeader(stringResource(R.string.rule_action))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(GuardAction.QUARANTINE, GuardAction.QUARANTINE_NOTIFY).forEach { a ->
                    FilterChip(rule.action == a, { rule = rule.copy(action = a) }, label = { Text(actionLabel(ctx, a)) })
                }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(GuardAction.KEEP, GuardAction.KEEP_SILENT).forEach { a ->
                    FilterChip(rule.action == a, { rule = rule.copy(action = a) }, label = { Text(actionLabel(ctx, a)) })
                }
            }
            Text(
                stringResource(if (rule.action.keeps) R.string.rule_action_keep_desc else R.string.rule_action_quarantine_desc),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            SectionHeader(stringResource(R.string.rule_conditions))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(rule.combine == Combine.ALL, { rule = rule.copy(combine = Combine.ALL) }, label = { Text(stringResource(R.string.combine_all)) })
                FilterChip(rule.combine == Combine.ANY, { rule = rule.copy(combine = Combine.ANY) }, label = { Text(stringResource(R.string.combine_any)) })
            }
            rule.conditions.forEachIndexed { i, c ->
                ConditionEditor(
                    c, sims,
                    onChange = { nc -> rule = rule.copy(conditions = rule.conditions.toMutableList().also { it[i] = nc }) },
                    onRemove = if (rule.conditions.size > 1) ({ rule = rule.copy(conditions = rule.conditions.filterIndexed { j, _ -> j != i }) }) else null,
                )
            }
            OutlinedButton(onClick = { rule = rule.copy(conditions = rule.conditions + Condition()) }, modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(stringResource(R.string.rule_add_condition))
            }
            regexErrors.forEach { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }

            SectionHeader(stringResource(R.string.rule_scope))
            ToggleRow(stringResource(R.string.rule_apply_new), null, rule.applyToNew) { rule = rule.copy(applyToNew = it) }
            ToggleRow(stringResource(R.string.rule_apply_history), stringResource(R.string.rule_apply_history_desc), rule.applyToHistory) { rule = rule.copy(applyToHistory = it) }
            ToggleRow(stringResource(R.string.rule_enabled), null, rule.enabled) { rule = rule.copy(enabled = it) }

            SectionHeader(stringResource(R.string.rule_test))
            Text(stringResource(R.string.rule_test_desc), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
            OutlinedTextField(testSender, { testSender = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), label = { Text(stringResource(R.string.field_sender)) }, singleLine = true)
            OutlinedTextField(testBody, { testBody = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), label = { Text(stringResource(R.string.field_body)) })
            Button(
                enabled = valid,
                onClick = {
                    // Test only this rule, with the user's protection settings. Changes nothing.
                    val engine = GuardEngine(listOf(rule.copy(enabled = true, id = if (rule.id == 0L) -1 else rule.id)), app.prefs.current.guard.copy(enabled = true, smartMode = com.smscore.guard.SmartMode.OFF))
                    testResult = engine.decide(GuardMessage(testSender, testBody, app.contacts.isContact(testSender)), Mode.NEW)
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            ) { Text(stringResource(R.string.rule_test_run)) }
            testResult?.let { d ->
                Text(
                    (if (d.quarantined) stringResource(R.string.result_would_hide) else stringResource(R.string.result_would_keep)) + " — " + guardReason(d.reason),
                    color = if (d.quarantined) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.rule_delete_title)) },
            text = { Text(stringResource(R.string.rule_delete_body)) },
            confirmButton = {
                TextButton({ confirmDelete = false; app.appScope.launch { app.db.deleteRule(ruleId) }; nav.popBackStack() }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun ConditionEditor(c: Condition, sims: List<SimCard>, onChange: (Condition) -> Unit, onRemove: (() -> Unit)?) {
    val ctx = LocalContext.current
    var kindMenu by remember { mutableStateOf(false) }
    var opMenu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    TextButton({ kindMenu = true }) { Text(kindLabel(ctx, c.kind)) }
                    DropdownMenu(kindMenu, { kindMenu = false }) {
                        ConditionKind.entries.forEach { k ->
                            DropdownMenuItem(text = { Text(kindLabel(ctx, k)) }, onClick = { kindMenu = false; onChange(c.copy(kind = k, value = if (k == c.kind) c.value else "")) })
                        }
                    }
                }
                if (onRemove != null) IconButton(onRemove) { Icon(Icons.Default.Delete, stringResource(R.string.action_remove)) }
            }
            when (c.kind) {
                ConditionKind.TEXT -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(c.field == Field.BODY, { onChange(c.copy(field = Field.BODY)) }, label = { Text(stringResource(R.string.field_body)) })
                        FilterChip(c.field == Field.SENDER, { onChange(c.copy(field = Field.SENDER)) }, label = { Text(stringResource(R.string.field_sender)) })
                    }
                    Column {
                        TextButton({ opMenu = true }) { Text(operatorLabel(ctx, c.op)) }
                        DropdownMenu(opMenu, { opMenu = false }) {
                            Operator.entries.forEach { op ->
                                DropdownMenuItem(text = { Text(operatorLabel(ctx, op)) }, onClick = { opMenu = false; onChange(c.copy(op = op)) })
                            }
                        }
                    }
                    OutlinedTextField(
                        c.value, { onChange(c.copy(value = it.take(GuardEngine.MAX_PATTERN_LENGTH))) }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(if (c.op == Operator.REGEX) R.string.cond_regex else R.string.cond_value)) },
                    )
                    if (c.op == Operator.WILDCARD) Text(stringResource(R.string.cond_wildcard_help), style = MaterialTheme.typography.bodySmall)
                    if (c.op == Operator.REGEX) Text(stringResource(R.string.cond_regex_help), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(c.caseSensitive, { onChange(c.copy(caseSensitive = it)) })
                        Text(stringResource(R.string.cond_case))
                    }
                }
                ConditionKind.SIM -> {
                    if (sims.isEmpty()) Text(stringResource(R.string.err_no_sim))
                    sims.forEach { s ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(c.value == s.subscriptionId.toString(), { onChange(c.copy(value = s.subscriptionId.toString())) })
                            Text("${s.shortLabel} · ${s.label}")
                        }
                    }
                    Text(stringResource(R.string.cond_sim_help), style = MaterialTheme.typography.bodySmall)
                }
                else -> Unit
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(c.negate, { onChange(c.copy(negate = it)) })
                Text(stringResource(R.string.cond_negate))
                Spacer(Modifier.size(4.dp))
            }
        }
    }
}
