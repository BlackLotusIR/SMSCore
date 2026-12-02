package com.smscore.app.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import androidx.compose.material.icons.outlined.Science
import com.smscore.app.ui.components.CardGroup
import com.smscore.app.ui.components.CardItem
import com.smscore.app.ui.components.CardLabel
import com.smscore.app.ui.components.CardRow
import com.smscore.app.ui.components.LargeTitleList
import com.smscore.app.ui.components.PillNavClearance
import com.smscore.app.ui.components.RoundFab
import com.smscore.app.data.RuleJson
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.InfoCard
import com.smscore.app.ui.components.SectionHeader
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live
import com.smscore.guard.Combine
import com.smscore.guard.Condition
import com.smscore.guard.ConditionKind
import com.smscore.guard.Field
import com.smscore.guard.GuardAction
import com.smscore.guard.Operator
import com.smscore.guard.Rule
import com.smscore.guard.SmartMode
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuardScreen(nav: NavController) {
    val ctx = LocalContext.current
    val settings by live(app.prefs.current) { app.prefs.current }
    val rules by live(emptyList<Rule>()) { app.db.rules() }
    val hits by live(emptyMap<Long, Int>()) { app.db.ruleHits() }
    var menu by remember { mutableStateOf(false) }
    var templates by remember { mutableStateOf(false) }
    var protectionOff by remember { mutableStateOf<String?>(null) }
    var resetLearning by remember { mutableStateOf(false) }
    val learned by live(0) { app.guard.learnedSenders() }
    var modelStats by remember { mutableStateOf<com.smscore.app.data.GuardRepository.ModelStats?>(null) }
    var learning by remember { mutableStateOf(false) }
    LaunchedEffect(learned, learning) { if (!learning) modelStats = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.guard.modelStats() } }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) app.appScope.launch {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(RuleJson.export(app.db.rules()).toByteArray()) }
            }.onFailure { toastOnMain(ctx, R.string.rules_export_failed) }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.appScope.launch {
            runCatching {
                val text = ctx.contentResolver.openInputStream(uri)?.use { RuleJson.readBounded(it) } ?: error("empty")
                val imported = RuleJson.import(text)
                var p = app.db.nextPriority()
                imported.forEach { app.db.upsertRule(it.copy(priority = p++)) }
                imported.size
            }.onSuccess { toastOnMain(ctx, R.string.rules_imported) }
                .onFailure { toastOnMain(ctx, R.string.rules_import_failed) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        LargeTitleList(
            title = stringResource(R.string.tab_guard),
            subtitle = stringResource(if (settings.guard.enabled) R.string.guard_on_title else R.string.guard_off_title),
            bottomSpace = PillNavClearance + 72.dp,
            actions = {
                IconButton({ nav.navigate(Routes.SIMULATE) }) { Icon(Icons.Outlined.Science, stringResource(R.string.simulate_open)) }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.rules_templates)) }, onClick = { menu = false; templates = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.rules_import)) }, onClick = { menu = false; importer.launch(arrayOf("application/json", "text/plain", "*/*")) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.rules_export)) }, onClick = { menu = false; exporter.launch("smscore-rules.json") })
                        DropdownMenuItem(text = { Text(stringResource(R.string.tab_settings)) }, onClick = { menu = false; nav.navigate(Routes.SETTINGS) })
                    }
                }
            },
        ) {
            item {
                CardGroup {
                    CardRow(stringResource(R.string.guard_enable), stringResource(R.string.guard_explainer), onClick = {
                        val on = !settings.guard.enabled
                        app.prefs.update { it.copy(guard = it.guard.copy(enabled = on)) }
                    }) {
                        Switch(settings.guard.enabled, { on -> app.prefs.update { it.copy(guard = it.guard.copy(enabled = on)) } })
                    }
                }
            }
            item { CardLabel(stringResource(R.string.guard_protection)) }
            item {
                CardGroup {
                    ToggleRow(stringResource(R.string.protect_otp), stringResource(R.string.protect_otp_desc), settings.guard.protectOtp) { on ->
                        if (on) app.prefs.update { it.copy(guard = it.guard.copy(protectOtp = true)) } else protectionOff = "otp"
                    }
                    ToggleRow(stringResource(R.string.protect_bank), stringResource(R.string.protect_bank_desc), settings.guard.protectBank) { on ->
                        if (on) app.prefs.update { it.copy(guard = it.guard.copy(protectBank = true)) } else protectionOff = "bank"
                    }
                    ToggleRow(stringResource(R.string.protect_contacts), stringResource(R.string.protect_contacts_desc), settings.guard.protectContacts) { on ->
                        if (on) app.prefs.update { it.copy(guard = it.guard.copy(protectContacts = true)) } else protectionOff = "contacts"
                    }
                    ToggleRow(stringResource(R.string.notify_quarantined), stringResource(R.string.notify_quarantined_desc), settings.notifyQuarantined) { on ->
                        app.prefs.update { it.copy(notifyQuarantined = on) }
                    }
                    CardRow(stringResource(R.string.simulate_open), onClick = { nav.navigate(Routes.SIMULATE) }, titleColor = MaterialTheme.colorScheme.primary)
                }
            }
            // V1.7: smart filter. Runs only when no rule matched; protections always apply.
            item { CardLabel(stringResource(R.string.smart_title)) }
            item {
                CardGroup {
                    Text(stringResource(R.string.smart_explainer), Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf(
                        Triple(SmartMode.OFF, R.string.smart_off, R.string.smart_off_desc),
                        Triple(SmartMode.SHADOW, R.string.smart_shadow, R.string.smart_shadow_desc),
                        Triple(SmartMode.ON, R.string.smart_on, R.string.smart_on_desc),
                    ).forEach { (mode, title, desc) ->
                        val pick = { app.prefs.update { it.copy(guard = it.guard.copy(smartMode = mode)) } }
                        CardRow(stringResource(title), stringResource(desc), onClick = pick) {
                            androidx.compose.material3.RadioButton(selected = settings.guard.smartMode == mode, onClick = pick)
                        }
                    }
                    val ms = modelStats
                    CardRow(
                        stringResource(if (learning) R.string.smart_learning else R.string.smart_learn_history),
                        if (ms == null) null
                        else stringResource(if (ms.ready) R.string.smart_model_ready else R.string.smart_model_waiting, ms.spam, ms.ham),
                        onClick = if (learning) null else ({
                            learning = true
                            app.appScope.launch {
                                val (s, h) = runCatching { app.guard.learnFromHistory() }.getOrDefault(0 to 0)
                                learning = false
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    val text = if (s + h == 0) ctx.getString(R.string.smart_nothing_new) else ctx.getString(R.string.smart_learned_toast, s, h)
                                    Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
                                }
                            }
                        }),
                        titleColor = MaterialTheme.colorScheme.primary,
                    )
                    if (learned > 0 || (ms != null && ms.spam + ms.ham > 0)) CardRow(
                        stringResource(R.string.smart_reset),
                        pluralStringResource(R.plurals.smart_learned, learned, learned),
                        onClick = { resetLearning = true },
                        titleColor = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            item { CardLabel(stringResource(R.string.rules_title)) }
            if (rules.isEmpty()) item {
                CardGroup {
                    Text(stringResource(R.string.rules_empty), Modifier.padding(horizontal = 20.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { templates = true }, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { Text(stringResource(R.string.rules_templates)) }
                }
            }
            itemsIndexed(rules, key = { _, r -> r.id }) { i, r ->
                CardItem(i, rules.size, dividerStart = 20) {
                    RuleRow(
                        r, hits[r.id] ?: 0,
                        onOpen = { nav.navigate(Routes.rule(r.id)) },
                        onToggle = { on -> app.appScope.launch { app.db.upsertRule(r.copy(enabled = on)) } },
                        onUp = if (i > 0) ({ app.appScope.launch { app.db.reorderRules(rules.map { it.id }.toMutableList().apply { add(i - 1, removeAt(i)) }) } }) else null,
                        onDown = if (i < rules.size - 1) ({ app.appScope.launch { app.db.reorderRules(rules.map { it.id }.toMutableList().apply { add(i + 1, removeAt(i)) }) } }) else null,
                    )
                }
            }
        }
        RoundFab(Icons.Default.Add, stringResource(R.string.rules_add), { nav.navigate(Routes.rule(0)) },
            Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = PillNavClearance))
    }

    protectionOff?.let { which ->
        AlertDialog(
            onDismissRequest = { protectionOff = null },
            title = { Text(stringResource(R.string.protect_off_title)) },
            text = {
                Text(stringResource(when (which) {
                    "otp" -> R.string.protect_off_otp
                    "bank" -> R.string.protect_off_bank
                    else -> R.string.protect_off_contacts
                }))
            },
            confirmButton = {
                TextButton({
                    protectionOff = null
                    app.prefs.update {
                        when (which) {
                            "otp" -> it.copy(guard = it.guard.copy(protectOtp = false))
                            "bank" -> it.copy(guard = it.guard.copy(protectBank = false))
                            else -> it.copy(guard = it.guard.copy(protectContacts = false))
                        }
                    }
                }) { Text(stringResource(R.string.action_turn_off), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ protectionOff = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (resetLearning) {
        AlertDialog(
            onDismissRequest = { resetLearning = false },
            title = { Text(stringResource(R.string.smart_reset)) },
            text = { Text(stringResource(R.string.smart_reset_body)) },
            confirmButton = {
                TextButton({ resetLearning = false; app.appScope.launch { app.guard.resetLearning() } }) {
                    Text(stringResource(R.string.smart_reset_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ resetLearning = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (templates) {
        val list = remember { app.guard.templates() }
        AlertDialog(
            onDismissRequest = { templates = false },
            title = { Text(stringResource(R.string.rules_templates)) },
            text = {
                Column {
                    Text(stringResource(R.string.rules_templates_desc), style = MaterialTheme.typography.bodySmall)
                    list.forEach { t ->
                        TextButton(onClick = {
                            templates = false
                            app.appScope.launch { app.db.upsertRule(t.copy(priority = app.db.nextPriority())) }
                        }) { Text(t.name) }
                    }
                }
            },
            confirmButton = { TextButton({ templates = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
}

private fun toastOnMain(ctx: Context, res: Int) {
    android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(ctx, res, Toast.LENGTH_LONG).show() }
}

@Composable
fun ToggleRow(title: String, desc: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!desc.isNullOrEmpty()) Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun RuleRow(r: Rule, hits: Int, onOpen: () -> Unit, onToggle: (Boolean) -> Unit, onUp: (() -> Unit)?, onDown: (() -> Unit)?) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.name.ifBlank { stringResource(R.string.rule_unnamed) }, style = MaterialTheme.typography.bodyLarge)
            Text(describeRule(ctx, r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                actionLabel(ctx, r.action) + " · " + pluralStringResource(R.plurals.rule_hits, hits, hits),
                style = MaterialTheme.typography.labelSmall,
                color = if (r.action.keeps) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            )
        }
        Column {
            IconButton(onClick = { onUp?.invoke() }, enabled = onUp != null, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.action_move_up)) }
            IconButton(onClick = { onDown?.invoke() }, enabled = onDown != null, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.action_move_down)) }
        }
        Switch(r.enabled, onToggle)
    }
}

fun actionLabel(ctx: Context, a: GuardAction): String = ctx.getString(
    when (a) {
        GuardAction.KEEP -> R.string.action_keep
        GuardAction.KEEP_SILENT -> R.string.action_keep_silent
        GuardAction.QUARANTINE -> R.string.action_quarantine
        GuardAction.QUARANTINE_NOTIFY -> R.string.action_quarantine_notify
        GuardAction.MUTE -> R.string.action_keep_inbox_silent
    }
)

fun operatorLabel(ctx: Context, op: Operator): String = ctx.getString(
    when (op) {
        Operator.CONTAINS -> R.string.op_contains
        Operator.EXACT -> R.string.op_exact
        Operator.STARTS_WITH -> R.string.op_starts
        Operator.ENDS_WITH -> R.string.op_ends
        Operator.WHOLE_WORD -> R.string.op_word
        Operator.WILDCARD -> R.string.op_wildcard
        Operator.REGEX -> R.string.op_regex
    }
)

fun kindLabel(ctx: Context, k: ConditionKind): String = ctx.getString(
    when (k) {
        ConditionKind.TEXT -> R.string.kind_text
        ConditionKind.SENDER_IS_CONTACT -> R.string.kind_contact
        ConditionKind.SENDER_IS_SHORT_CODE -> R.string.kind_short_code
        ConditionKind.SENDER_IS_ALPHANUMERIC -> R.string.kind_alpha
        ConditionKind.LOOKS_LIKE_OTP -> R.string.kind_otp
        ConditionKind.HAS_LINK -> R.string.kind_link
        ConditionKind.SIM -> R.string.kind_sim
    }
)

fun describeCondition(ctx: Context, c: Condition): String {
    val core = when (c.kind) {
        ConditionKind.TEXT -> ctx.getString(if (c.field == Field.BODY) R.string.field_body else R.string.field_sender) + " " +
            operatorLabel(ctx, c.op) + " “" + c.value + "”" + if (c.caseSensitive) " (Aa)" else ""
        ConditionKind.SIM -> kindLabel(ctx, c.kind) + " #" + c.value
        else -> kindLabel(ctx, c.kind)
    }
    return if (c.negate) ctx.getString(R.string.cond_not, core) else core
}

fun describeRule(ctx: Context, r: Rule): String =
    r.conditions.joinToString(if (r.combine == Combine.ALL) ctx.getString(R.string.combine_and_sep) else ctx.getString(R.string.combine_or_sep)) { describeCondition(ctx, it) }
