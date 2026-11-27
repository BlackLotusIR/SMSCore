package com.smscore.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MarkChatRead
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.Conversation
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.Avatar
import com.smscore.app.ui.components.DefaultAppCard
import com.smscore.app.ui.components.InfoCard
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live
import com.smscore.app.ui.components.shortTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ConversationsScreen(nav: NavController, archived: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by live<List<Conversation>?>(null) { app.sms.conversations() }
    val hiddenCount by live(0) { app.db.quarantineCount() }
    val list = all.orEmpty().filter { it.archived == archived }
    val archivedCount = all.orEmpty().count { it.archived }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    val chosen = list.filter { it.threadId in selected }

    fun io(block: () -> Unit) { scope.launch(Dispatchers.IO) { block() }; selected = emptySet() }

    Scaffold(
        topBar = {
            if (selecting) {
                TopAppBar(
                    title = { Text("${selected.size}") },
                    navigationIcon = { IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.action_cancel)) } },
                    actions = {
                        val allPinned = chosen.all { it.pinned }
                        IconButton({ io { app.db.setPinned(selected, !allPinned) } }) {
                            Icon(if (allPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, stringResource(if (allPinned) R.string.action_unpin else R.string.action_pin))
                        }
                        IconButton({ io { app.db.setArchived(selected, !archived) } }) {
                            Icon(if (archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, stringResource(if (archived) R.string.action_unarchive else R.string.action_archive))
                        }
                        IconButton({ io { selected.forEach(app.sms::markThreadRead) } }) {
                            Icon(Icons.Outlined.MarkChatRead, stringResource(R.string.action_mark_read))
                        }
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                            DropdownMenu(menu, { menu = false }) {
                                val allMuted = chosen.all { it.muted }
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (allMuted) R.string.action_unmute else R.string.action_mute)) },
                                    leadingIcon = { Icon(Icons.Outlined.NotificationsOff, null) },
                                    onClick = { menu = false; io { app.db.setMuted(selected, !allMuted) } },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_mark_unread)) },
                                    onClick = { menu = false; io { selected.forEach(app.sms::markThreadUnread) } },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_block)) },
                                    leadingIcon = { Icon(Icons.Outlined.Block, null) },
                                    onClick = { menu = false; confirmBlock = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_delete)) },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                    onClick = { menu = false; confirmDelete = true },
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(if (archived) R.string.title_archived else R.string.app_name)) },
                    navigationIcon = {
                        if (archived) IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                    },
                    actions = {
                        IconButton({ nav.navigate(Routes.SEARCH) }) { Icon(Icons.Default.Search, stringResource(R.string.action_search)) }
                        if (!archived) Box {
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.title_archived) + if (archivedCount > 0) " ($archivedCount)" else "") },
                                    onClick = { menu = false; nav.navigate(Routes.ARCHIVED) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.title_diagnostics)) },
                                    onClick = { menu = false; nav.navigate(Routes.DIAGNOSTICS) })
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (!archived && !selecting) ExtendedFloatingActionButton(
                onClick = { nav.navigate(Routes.compose()) },
                icon = { Icon(Icons.Default.Edit, null) },
                text = { Text(stringResource(R.string.action_new_message)) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (!archived) {
                item { DefaultAppCard() }
                if (hiddenCount > 0) item {
                    InfoCard(
                        stringResource(R.string.guard_hidden_title),
                        pluralStringResource(R.plurals.guard_hidden_body, hiddenCount, hiddenCount),
                    ) {
                        TextButton(onClick = { nav.navigate(Routes.SPAM) }) { Text(stringResource(R.string.action_review)) }
                    }
                }
            }
            if (all != null && list.isEmpty()) item {
                Text(
                    stringResource(if (archived) R.string.empty_archived else R.string.empty_conversations),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
            items(list, key = { it.threadId }) { c ->
                ConversationRow(
                    c, selected = c.threadId in selected,
                    time = shortTime(ctx, c.date),
                    onClick = {
                        if (selecting) selected = selected.toggle(c.threadId)
                        else nav.navigate(Routes.thread(c.threadId))
                    },
                    onLongClick = { selected = selected.toggle(c.threadId) },
                )
            }
            item { Spacer(Modifier.size(96.dp)) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(pluralStringResource(R.plurals.delete_threads_title, selected.size, selected.size)) },
            text = { Text(stringResource(R.string.delete_threads_body)) },
            confirmButton = {
                TextButton({ confirmDelete = false; val ids = selected; io { app.sms.deleteThreads(ids) } }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (confirmBlock) {
        AlertDialog(
            onDismissRequest = { confirmBlock = false },
            title = { Text(stringResource(R.string.block_title)) },
            text = { Text(stringResource(R.string.block_body)) },
            confirmButton = {
                TextButton({
                    confirmBlock = false
                    val addresses = chosen.flatMap { it.addresses }
                    io { addresses.forEach(app.guard::blockSender) }
                }) { Text(stringResource(R.string.action_block)) }
            },
            dismissButton = { TextButton({ confirmBlock = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

private fun Set<Long>.toggle(id: Long) = if (id in this) this - id else this + id

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(c: Conversation, selected: Boolean, time: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val unread = c.unreadCount > 0
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Avatar(c.title, c.recipients.firstOrNull()?.photoUri.takeIf { !c.isGroup })
            if (selected) Icon(
                Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.BottomEnd).size(18.dp).background(MaterialTheme.colorScheme.surface, shape = androidx.compose.foundation.shape.CircleShape),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (c.pinned) Icon(Icons.Filled.PushPin, stringResource(R.string.label_pinned), Modifier.padding(start = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
                if (c.muted) Icon(Icons.Outlined.NotificationsOff, stringResource(R.string.label_muted), Modifier.padding(start = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(time, style = MaterialTheme.typography.labelMedium,
                    color = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val draft = if (c.hasDraft) stringResource(R.string.label_draft) + " " else ""
                Text(
                    draft + c.snippet, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (unread) Badge(containerColor = MaterialTheme.colorScheme.primary) { Text("${c.unreadCount}") }
            }
        }
    }
}
