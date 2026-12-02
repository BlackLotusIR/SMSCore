package com.smscore.app.ui.screens

import com.smscore.app.ui.components.guardReason
import com.smscore.app.ui.components.oneLine
import com.smscore.app.ui.components.forContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.Message
import com.smscore.app.ui.components.InfoCard
import com.smscore.app.ui.components.SectionHeader
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.shortTime
import com.smscore.guard.SimulatedItem
import com.smscore.guard.SimulationReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dry run of all rules over existing messages. Running it writes nothing.
 * The user can then hide exactly the listed messages after a confirmation;
 * hiding is reversible from Spam and never deletes SMS.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimulationScreen(nav: NavController) {
    val ctx = LocalContext.current
    var report by remember { mutableStateOf<SimulationReport<Message>?>(null) }
    var run by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var applied by remember { mutableStateOf(false) }

    LaunchedEffect(run) {
        report = null
        report = withContext(Dispatchers.IO) { app.guard.simulate(LIMIT) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.simulate_title)) },
                navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
            )
        },
    ) { padding ->
        val r = report
        if (r == null) {
            Column(Modifier.fillMaxSize().padding(padding).padding(32.dp)) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                InfoCard(
                    stringResource(R.string.simulate_summary_title),
                    stringResource(R.string.simulate_summary, r.total, r.wouldQuarantine.size, r.protected.size, r.keptByAllowRule, r.errors),
                ) {
                    Text(stringResource(R.string.simulate_no_changes), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }
            if (applied) item { InfoCard(stringResource(R.string.simulate_applied_title), stringResource(R.string.simulate_applied_body)) }
            if (r.wouldQuarantine.isNotEmpty() && !applied) item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Button(onClick = { confirm = true }) {
                        Text(pluralStringResource(R.plurals.simulate_apply, r.wouldQuarantine.size, r.wouldQuarantine.size))
                    }
                    TextButton(onClick = { run++ }) { Text(stringResource(R.string.simulate_rerun)) }
                }
            }
            if (r.wouldQuarantine.isNotEmpty()) item { SectionHeader(stringResource(R.string.simulate_would_hide)) }
            items(r.wouldQuarantine, key = { "q" + it.item.id }) { SimRow(it, shortTime(ctx, it.item.date)) }
            if (r.protected.isNotEmpty()) item { SectionHeader(stringResource(R.string.simulate_protected)) }
            items(r.protected, key = { "p" + it.item.id }) { SimRow(it, shortTime(ctx, it.item.date)) }
        }
    }

    if (confirm) {
        val n = report?.wouldQuarantine?.size ?: 0
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(pluralStringResource(R.plurals.simulate_apply, n, n)) },
            text = { Text(stringResource(R.string.simulate_apply_body)) },
            confirmButton = {
                TextButton({
                    confirm = false
                    val items = report?.wouldQuarantine.orEmpty().map { it.item to it.decision }
                    app.appScope.launch { app.guard.applyHistorical(items) }
                    applied = true
                }) { Text(stringResource(R.string.action_hide)) }
            },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

private const val LIMIT = 2000

@Composable
private fun SimRow(s: SimulatedItem<Message>, time: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(app.contacts.lookup(s.item.address).displayName + " · " + time, style = MaterialTheme.typography.titleSmall)
        Text(s.item.body.oneLine(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.forContent(s.item.body))
        Text(guardReason(s.decision.reason), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
    HorizontalDivider()
}
