package com.smscore.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.QuarantinedMessage
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.Avatar
import com.smscore.app.ui.components.CardItem
import com.smscore.app.ui.components.InfoCard
import com.smscore.app.ui.components.LargeTitleList
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.cardColor
import com.smscore.app.ui.components.fullTime
import com.smscore.app.ui.components.live
import com.smscore.app.ui.components.shortTime
import kotlinx.coroutines.launch

/**
 * Messages hidden by Guard. They remain in the Android SMS store. The only way they are
 * deleted is the user choosing Delete or Empty Spam and confirming the dialog.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpamScreen(nav: NavController) {
    val ctx = LocalContext.current
    val items by live<List<QuarantinedMessage>?>(null) { app.guard.quarantinedMessages() }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var restoreAsk by remember { mutableStateOf<List<QuarantinedMessage>?>(null) }
    var deleteAsk by remember { mutableStateOf<List<QuarantinedMessage>?>(null) }
    var menu by remember { mutableStateOf(false) }
    val list = items.orEmpty()
    val present = list.filter { it.present }
    val selecting = selected.isNotEmpty()
    fun toggle(id: Long) { selected = if (id in selected) selected - id else selected + id }

    LargeTitleList(
        title = if (selecting) pluralStringResource(R.plurals.n_selected, selected.size, selected.size) else stringResource(R.string.tab_spam),
        subtitle = if (!selecting && present.isNotEmpty()) stringResource(R.string.spam_header_count) + " · " + present.size else null,
        actions = {
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                DropdownMenu(menu, { menu = false }) {
                    if (present.isNotEmpty()) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_select_all)) },
                            onClick = { menu = false; selected = present.map { it.smsId }.toSet() })
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_empty_spam), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; deleteAsk = present },
                        )
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.tab_settings)) },
                        onClick = { menu = false; nav.navigate(Routes.SETTINGS) })
                }
            }
        },
        header = if (!selecting) null else ({
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.action_cancel)) }
                TextButton({ selected = if (selected.size == present.size) emptySet() else present.map { it.smsId }.toSet() }) {
                    Text(stringResource(R.string.action_select_all))
                }
                Spacer(Modifier.weight(1f))
                TextButton({ restoreAsk = present.filter { it.smsId in selected } }) {
                    Icon(Icons.Outlined.RestoreFromTrash, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_not_spam))
                }
                IconButton({ deleteAsk = present.filter { it.smsId in selected } }) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.error)
                }
            }
        }),
    ) {
        if (!selecting) item { InfoCard(stringResource(R.string.spam_info_title), stringResource(R.string.spam_info_body2)) }
        if (items != null && list.isEmpty()) item {
            Text(stringResource(R.string.spam_empty), Modifier.fillMaxWidth().padding(32.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        val missing = list.filter { !it.present }
        if (missing.isNotEmpty()) item {
            InfoCard(stringResource(R.string.spam_missing_title), pluralStringResource(R.plurals.spam_missing_body, missing.size, missing.size), warning = true) {
                TextButton({ app.appScope.launch { app.guard.forgetMissing(missing) } }) { Text(stringResource(R.string.spam_missing_clear)) }
            }
        }
        itemsIndexed(present, key = { _, m -> m.smsId }) { i, m ->
            val isSel = m.smsId in selected
            CardItem(i, present.size) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (isSel) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                        .combinedClickable(
                            onClick = { if (selecting) toggle(m.smsId) else restoreAsk = listOf(m) },
                            onLongClick = { toggle(m.smsId) },
                        )
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box {
                        Avatar(m.displayName, null, size = 50.dp)
                        if (isSel) Icon(
                            Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.BottomEnd).size(20.dp).background(cardColor, CircleShape),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(shortTime(ctx, m.date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(m.body, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(m.reason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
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
                    if (msgs.size == 1) TextButton({ restoreAsk = null; deleteAsk = msgs }) {
                        Text(stringResource(R.string.action_delete_forever), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton({ restoreAsk = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        )
    }

    deleteAsk?.let { msgs ->
        val last = remember { app.backup.lastBackup() }
        AlertDialog(
            onDismissRequest = { deleteAsk = null },
            icon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(pluralStringResource(R.plurals.spam_delete_title, msgs.size, msgs.size)) },
            text = {
                Column {
                    Text(stringResource(R.string.spam_delete_body))
                    Text(
                        last?.let { stringResource(R.string.spam_last_backup, fullTime(ctx, it.time)) } ?: stringResource(R.string.spam_no_backup),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            },
            confirmButton = {
                TextButton({
                    deleteAsk = null; selected = emptySet()
                    app.appScope.launch {
                        val n = app.guard.deleteSpam(msgs)
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            Toast.makeText(ctx, ctx.getString(R.string.spam_deleted_toast, n), Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text(stringResource(R.string.action_delete_forever), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                Row {
                    TextButton({ deleteAsk = null; nav.navigate(Routes.BACKUP) }) { Text(stringResource(R.string.spam_open_backup)) }
                    TextButton({ deleteAsk = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        )
    }
}
