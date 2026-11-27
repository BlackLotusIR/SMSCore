package com.smscore.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import com.smscore.app.data.QuarantinedMessage
import com.smscore.app.ui.components.InfoCard
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live
import com.smscore.app.ui.components.shortTime
import kotlinx.coroutines.launch

/** Messages hidden by Guard. They remain in the Android SMS store; nothing here deletes SMS. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SpamScreen(nav: NavController) {
    val ctx = LocalContext.current
    val items by live<List<QuarantinedMessage>?>(null) { app.guard.quarantinedMessages() }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var restoreAsk by remember { mutableStateOf<List<QuarantinedMessage>?>(null) }
    val list = items.orEmpty()
    val selecting = selected.isNotEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (selecting) "${selected.size}" else stringResource(R.string.tab_spam)) },
                navigationIcon = { if (selecting) IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.action_cancel)) } },
                actions = {
                    if (selecting) {
                        TextButton({ restoreAsk = list.filter { it.smsId in selected } }) { Text(stringResource(R.string.action_not_spam)) }
                    } else if (list.isNotEmpty()) {
                        TextButton({ selected = list.map { it.smsId }.toSet() }) { Text(stringResource(R.string.action_select_all)) }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item { InfoCard(stringResource(R.string.spam_info_title), stringResource(R.string.spam_info_body)) }
            if (items != null && list.isEmpty()) item {
                Text(stringResource(R.string.spam_empty), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val missing = list.filter { !it.present }
            if (missing.isNotEmpty()) item {
                InfoCard(stringResource(R.string.spam_missing_title), pluralStringResource(R.plurals.spam_missing_body, missing.size, missing.size), warning = true) {
                    TextButton({ app.appScope.launch { app.guard.forgetMissing(missing) } }) { Text(stringResource(R.string.spam_missing_clear)) }
                }
            }
            items(list.filter { it.present }, key = { it.smsId }) { m ->
                val isSel = m.smsId in selected
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (isSel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                        .combinedClickable(
                            onClick = { if (selecting) selected = if (isSel) selected - m.smsId else selected + m.smsId else restoreAsk = listOf(m) },
                            onLongClick = { selected = if (isSel) selected - m.smsId else selected + m.smsId },
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selecting) Checkbox(isSel, { selected = if (isSel) selected - m.smsId else selected + m.smsId })
                    Column(Modifier.weight(1f)) {
                        Text(m.displayName + " · " + shortTime(ctx, m.date), style = MaterialTheme.typography.titleSmall)
                        Text(m.body, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(m.reason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
                HorizontalDivider()
            }
        }
    }

    restoreAsk?.let { msgs ->
        AlertDialog(
            onDismissRequest = { restoreAsk = null },
            title = { Text(pluralStringResource(R.plurals.restore_title, msgs.size, msgs.size)) },
            text = { Text(stringResource(R.string.restore_body)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton({ restoreAsk = null; selected = emptySet(); app.appScope.launch { app.guard.restore(msgs, allowSenders = false) } }) {
                        Text(stringResource(R.string.restore_only))
                    }
                    TextButton({ restoreAsk = null; selected = emptySet(); app.appScope.launch { app.guard.restore(msgs, allowSenders = true) } }) {
                        Text(stringResource(R.string.restore_and_allow))
                    }
                    TextButton({ restoreAsk = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        )
    }
}
