package com.smscore.app.ui.screens

import com.smscore.app.ui.components.oneLine
import com.smscore.app.ui.components.forContent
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
import androidx.compose.material.icons.outlined.DeleteForever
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
import com.smscore.app.data.AppDatabase.TrashRow
import com.smscore.app.data.TrashRepository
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

/** One Trash item: a single message, or all messages deleted together from one conversation. */
private data class TrashView(val key: String, val rows: List<TrashRow>, val name: String) {
    val row: TrashRow get() = rows.maxBy { it.date }
}

/** Deleted SMS. Only the user's confirmed Restore, Delete permanently or Empty Trash take them out. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrashScreen(nav: NavController) {
    val ctx = LocalContext.current
    val items by live<List<TrashView>?>(null) {
        app.trash.items().groupBy { it.batch ?: "r${it.id}" }.map { (key, rows) ->
            TrashView(key, rows, rows.map { it.address }.distinct().joinToString(", ") { app.contacts.lookup(it).displayName })
        }
    }
    val list = items.orEmpty()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var actionAsk by remember { mutableStateOf<TrashView?>(null) }
    var restoreAsk by remember { mutableStateOf<List<TrashRow>?>(null) }
    var purgeAsk by remember { mutableStateOf<List<TrashRow>?>(null) }
    var menu by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }
    fun chosen() = list.filter { it.key in selected }.flatMap { it.rows }
    fun toast(text: String) = android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() }

    LargeTitleList(
        title = if (selecting) pluralStringResource(R.plurals.n_selected, selected.size, selected.size) else stringResource(R.string.title_trash),
        subtitle = if (!selecting && list.isNotEmpty()) "${list.size}" else null,
        onBack = if (selecting) null else ({ nav.popBackStack() }),
        bottomSpace = 32.dp,
        actions = {
            if (list.isNotEmpty()) Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_empty_trash), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Outlined.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; purgeAsk = list.flatMap { it.rows } },
                    )
                }
            }
        },
        header = if (!selecting) null else ({
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.action_cancel)) }
                TextButton({ selected = if (selected.size == list.size) emptySet() else list.map { it.key }.toSet() }) {
                    Text(stringResource(R.string.action_select_all))
                }
                Spacer(Modifier.weight(1f))
                TextButton({ restoreAsk = chosen() }) {
                    Icon(Icons.Outlined.RestoreFromTrash, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_restore))
                }
                IconButton({ purgeAsk = chosen() }) {
                    Icon(Icons.Outlined.DeleteForever, stringResource(R.string.action_delete_forever), tint = MaterialTheme.colorScheme.error)
                }
            }
        }),
    ) {
        if (!selecting) item { InfoCard(stringResource(R.string.trash_info_title), stringResource(R.string.trash_info_body)) }
        if (items != null && list.isEmpty()) item {
            Text(stringResource(R.string.trash_empty), Modifier.fillMaxWidth().padding(32.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        itemsIndexed(list, key = { _, t -> t.key }) { i, t ->
            val isSel = t.key in selected
            CardItem(i, list.size) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (isSel) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                        .combinedClickable(
                            onClick = { if (selecting) toggle(t.key) else actionAsk = t },
                            onLongClick = { toggle(t.key) },
                        )
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box {
                        Avatar(t.name, null, size = 46.dp)
                        if (isSel) Icon(
                            Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.BottomEnd).size(20.dp).background(cardColor, CircleShape),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(shortTime(ctx, t.row.date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (t.rows.size > 1) Text(pluralStringResource(R.plurals.trash_group_count, t.rows.size, t.rows.size),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(t.row.body.oneLine(), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.forContent(t.row.body),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            stringResource(if (t.row.origin == TrashRepository.ORIGIN_SPAM) R.string.trash_from_spam else R.string.trash_from_conversation) +
                                " · " + stringResource(R.string.trash_deleted_at, fullTime(ctx, t.row.deletedAt)),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }

    actionAsk?.let { t ->
        AlertDialog(
            onDismissRequest = { actionAsk = null },
            title = { Text(t.name) },
            text = {
                Column {
                    if (t.rows.size > 1) Text(pluralStringResource(R.plurals.trash_group_count, t.rows.size, t.rows.size),
                        style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 6.dp))
                    Text(t.row.body, maxLines = 8, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.forContent(t.row.body))
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton({ actionAsk = null; restoreAsk = t.rows }) { Text(stringResource(R.string.action_restore)) }
                    TextButton({ actionAsk = null; purgeAsk = t.rows }) {
                        Text(stringResource(R.string.action_delete_forever), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton({ actionAsk = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        )
    }

    restoreAsk?.let { rows ->
        AlertDialog(
            onDismissRequest = { restoreAsk = null },
            icon = { Icon(Icons.Outlined.RestoreFromTrash, null) },
            title = { Text(pluralStringResource(R.plurals.trash_restore_title, rows.size, rows.size)) },
            text = { Text(stringResource(R.string.trash_restore_body)) },
            confirmButton = {
                TextButton({
                    restoreAsk = null; selected = emptySet()
                    app.appScope.launch { val n = app.trash.restore(rows); toast(ctx.getString(R.string.trash_restored_toast, n)) }
                }) { Text(stringResource(R.string.action_restore)) }
            },
            dismissButton = { TextButton({ restoreAsk = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    purgeAsk?.let { rows ->
        val last = remember { app.backup.lastBackup() }
        AlertDialog(
            onDismissRequest = { purgeAsk = null },
            icon = { Icon(Icons.Outlined.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(pluralStringResource(R.plurals.trash_purge_title, rows.size, rows.size)) },
            text = {
                Column {
                    Text(stringResource(R.string.trash_purge_body))
                    Text(
                        last?.let { stringResource(R.string.spam_last_backup, fullTime(ctx, it.time)) } ?: stringResource(R.string.spam_no_backup),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            },
            confirmButton = {
                TextButton({
                    purgeAsk = null; selected = emptySet()
                    app.appScope.launch { app.trash.purge(rows) }
                }) { Text(stringResource(R.string.action_delete_forever), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                Row {
                    TextButton({ purgeAsk = null; nav.navigate(Routes.BACKUP) }) { Text(stringResource(R.string.spam_open_backup)) }
                    TextButton({ purgeAsk = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        )
    }
}
