package com.smscore.app.ui.screens

import com.smscore.app.ui.components.forContent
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MarkChatRead
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.Conversation
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.Avatar
import com.smscore.app.ui.components.CardItem
import com.smscore.app.ui.components.CategoryManageDialog
import com.smscore.app.ui.components.CategoryNameDialog
import com.smscore.app.ui.components.MoveToCategoryDialog
import com.smscore.app.ui.components.CountBadge
import com.smscore.app.ui.components.LargeTitleList
import com.smscore.app.ui.components.PillChip
import com.smscore.app.ui.components.PillIconChip
import com.smscore.app.ui.components.PillNavClearance
import com.smscore.app.ui.components.RoundFab
import com.smscore.app.ui.components.cardColor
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
    val list = all.orEmpty().filter { it.archived == archived }
    val archivedCount = all.orEmpty().count { it.archived }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    val chosen = list.filter { it.threadId in selected }

    // Capture the selection now: the block runs later, after the selection is cleared.
    fun io(block: (Set<Long>) -> Unit) { val ids = selected; scope.launch(Dispatchers.IO) { block(ids) }; selected = emptySet() }

    // -1 = all, -2 = unread, > 0 = a category id
    var filter by remember { mutableStateOf(-1L) }
    val categories by live(emptyList<com.smscore.app.data.AppDatabase.Category>()) { app.db.categories() }
    if (filter > 0 && categories.none { it.id == filter }) filter = -1L
    var newCategoryFor by remember { mutableStateOf<Set<Long>?>(null) } // threads to put in the new category
    var managing by remember { mutableStateOf<com.smscore.app.data.AppDatabase.Category?>(null) }
    var renaming by remember { mutableStateOf<com.smscore.app.data.AppDatabase.Category?>(null) }
    var moving by remember { mutableStateOf<Set<Long>?>(null) }
    // V1.1: in "All", pinned conversations sit in their own card at the top (where the Guard notice was).
    val pinned = if (!archived && filter == -1L) list.filter { it.pinned } else emptyList()
    val shown = when {
        filter == -2L -> list.filter { it.unreadCount > 0 }
        filter > 0 -> list.filter { it.category == filter }
        else -> list.filter { !it.pinned || archived }
    }
    val title = when {
        selecting -> pluralStringResource(R.plurals.n_selected, selected.size, selected.size)
        archived -> stringResource(R.string.title_archived)
        else -> stringResource(R.string.tab_messages)
    }
    val unreadTotal = list.sumOf { it.unreadCount }

    Box(Modifier.fillMaxSize()) {
        LargeTitleList(
            title = title,
            subtitle = if (!selecting && !archived && unreadTotal > 0) pluralStringResource(R.plurals.notif_unread_count, unreadTotal, unreadTotal) else null,
            onBack = if (archived && !selecting) ({ nav.popBackStack() }) else null,
            bottomSpace = if (archived) 24.dp else PillNavClearance + 72.dp,
            chips = {
                if (!archived) {
                    PillChip(stringResource(R.string.filter_all), filter == -1L) { filter = -1L }
                    PillChip(stringResource(R.string.filter_unread), filter == -2L) { filter = -2L }
                    categories.forEach { c ->
                        PillChip(c.name, filter == c.id, onLongClick = { managing = c }) { filter = c.id }
                    }
                    PillIconChip(Icons.Default.Add, stringResource(R.string.category_new)) { newCategoryFor = emptySet() }
                }
            },
            actions = {
                IconButton({ nav.navigate(Routes.SEARCH) }) { Icon(Icons.Default.Search, stringResource(R.string.action_search), Modifier.size(28.dp)) }
                if (!archived) Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.title_archived) + if (archivedCount > 0) " ($archivedCount)" else "") },
                            onClick = { menu = false; nav.navigate(Routes.ARCHIVED) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.title_scheduled)) },
                            onClick = { menu = false; nav.navigate(Routes.SCHEDULED) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.title_trash)) },
                            onClick = { menu = false; nav.navigate(Routes.TRASH) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.title_stats)) },
                            onClick = { menu = false; nav.navigate(Routes.STATS) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.tab_settings)) },
                            onClick = { menu = false; nav.navigate(Routes.SETTINGS) })
                    }
                }
            },
            header = if (!selecting) null else ({
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.action_cancel)) }
                    TextButton({ val everyone = (pinned + shown).map { it.threadId }.toSet(); selected = if (selected == everyone) emptySet() else everyone }) {
                        Text(stringResource(R.string.action_select_all))
                    }
                    Spacer(Modifier.weight(1f))
                    val allPinned = chosen.all { it.pinned }
                    IconButton({ io { app.db.setPinned(it, !allPinned) } }) {
                        Icon(if (allPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, stringResource(if (allPinned) R.string.action_unpin else R.string.action_pin))
                    }
                    IconButton({ io { app.db.setArchived(it, !archived) } }) {
                        Icon(if (archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, stringResource(if (archived) R.string.action_unarchive else R.string.action_archive))
                    }
                    IconButton({ confirmDelete = true }) { Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete)) }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                        DropdownMenu(menu, { menu = false }) {
                            val allMuted = chosen.all { it.muted }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_mark_read)) },
                                leadingIcon = { Icon(Icons.Outlined.MarkChatRead, null) },
                                onClick = { menu = false; io { it.forEach(app.sms::markThreadRead) } },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_mark_unread)) },
                                leadingIcon = { Icon(Icons.Outlined.MarkChatUnread, null) },
                                onClick = { menu = false; io { it.forEach(app.sms::markThreadUnread) } },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(if (allMuted) R.string.action_unmute else R.string.action_mute)) },
                                leadingIcon = { Icon(Icons.Outlined.NotificationsOff, null) },
                                onClick = { menu = false; io { app.db.setMuted(it, !allMuted) } },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.category_move)) },
                                leadingIcon = { Icon(Icons.Outlined.Category, null) },
                                onClick = { menu = false; moving = selected },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_block)) },
                                leadingIcon = { Icon(Icons.Outlined.Block, null) },
                                onClick = { menu = false; confirmBlock = true },
                            )
                        }
                    }
                }
            }),
        ) {
            if (!archived) {
                item { DefaultAppCard() }
                if (pinned.isNotEmpty()) item(key = "pinned") {
                    PinnedCard(
                        pinned, selected,
                        onClick = { c -> if (selecting) selected = selected.toggle(c.threadId) else nav.navigate(Routes.thread(c.threadId)) },
                        onLongClick = { c -> selected = selected.toggle(c.threadId) },
                    )
                }
            }
            if (all != null && shown.isEmpty() && pinned.isEmpty()) item {
                Text(
                    stringResource(if (archived) R.string.empty_archived else R.string.empty_conversations),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
            itemsIndexed(shown, key = { _, c -> c.threadId }) { i, c ->
                CardItem(i, shown.size) {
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
            }
        }
        if (!archived && !selecting) RoundFab(
            Icons.AutoMirrored.Outlined.Message, stringResource(R.string.action_new_message), { nav.navigate(Routes.compose()) },
            Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = PillNavClearance),
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(pluralStringResource(R.plurals.delete_threads_title, selected.size, selected.size)) },
            text = { Text(stringResource(R.string.delete_threads_body)) },
            confirmButton = {
                TextButton({ confirmDelete = false; io { app.trash.deleteThreads(it) } }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    moving?.let { ids ->
        val current = list.filter { it.threadId in ids }.map { it.category }.distinct().singleOrNull()
        MoveToCategoryDialog(categories, current, onDismiss = { moving = null }) { id ->
            moving = null
            if (id == -1L) newCategoryFor = ids
            else { selected = emptySet(); scope.launch(Dispatchers.IO) { app.db.setCategory(ids, id) } }
        }
    }
    newCategoryFor?.let { ids ->
        CategoryNameDialog(onDismiss = { newCategoryFor = null }) { name ->
            newCategoryFor = null
            selected = emptySet()
            scope.launch(Dispatchers.IO) {
                val id = app.db.categories().firstOrNull { it.name == name }?.id ?: app.db.addCategory(name)
                if (ids.isNotEmpty()) app.db.setCategory(ids, id)
            }
        }
    }
    managing?.let { c ->
        CategoryManageDialog(c, onDismiss = { managing = null },
            onRename = { managing = null; renaming = c },
            onDelete = { managing = null; scope.launch(Dispatchers.IO) { app.db.deleteCategory(c.id) } })
    }
    renaming?.let { c ->
        CategoryNameDialog(initial = c.name, onDismiss = { renaming = null }) { name ->
            renaming = null
            scope.launch(Dispatchers.IO) { app.db.renameCategory(c.id, name) }
        }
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

/** V1.1: pinned conversations as large avatars in one card, like the phone's own Messages app. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedCard(pinned: List<Conversation>, selected: Set<Long>, onClick: (Conversation) -> Unit, onLongClick: (Conversation) -> Unit) {
    com.smscore.app.ui.components.CardGroup {
        Text(
            stringResource(R.string.pinned_title), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp),
        )
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(pinned.size, key = { pinned[it].threadId }) { i ->
                val c = pinned[i]
                Column(
                    Modifier
                        .width(84.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                        .background(if (c.threadId in selected) MaterialTheme.colorScheme.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent)
                        .combinedClickable(onClick = { onClick(c) }, onLongClick = { onLongClick(c) })
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        Avatar(c.title, c.recipients.firstOrNull()?.photoUri.takeIf { !c.isGroup }, size = 56.dp)
                        if (c.unreadCount > 0) CountBadge(c.unreadCount, Modifier.align(Alignment.TopEnd))
                        if (c.threadId in selected) Icon(
                            Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.BottomEnd).size(20.dp).background(cardColor, shape = androidx.compose.foundation.shape.CircleShape),
                        )
                    }
                    Text(
                        c.title, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (c.unreadCount > 0) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(c: Conversation, selected: Boolean, time: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val unread = c.unreadCount > 0
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Avatar(c.title, c.recipients.firstOrNull()?.photoUri.takeIf { !c.isGroup }, size = 50.dp)
            if (selected) Icon(
                Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.BottomEnd).size(20.dp).background(cardColor, shape = androidx.compose.foundation.shape.CircleShape),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // V1.2: the name gets all the width except the time (V1.1 shared it half-and-half with an
                // empty spacer, so short names wrapped). One line, like Samsung Messages.
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        c.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (unread) FontWeight.Bold else FontWeight.SemiBold,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (c.pinned) Icon(Icons.Filled.PushPin, stringResource(R.string.label_pinned), Modifier.padding(start = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (c.muted) Icon(Icons.Outlined.NotificationsOff, stringResource(R.string.label_muted), Modifier.padding(start = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(time, maxLines = 1, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val draft = if (c.hasDraft) stringResource(R.string.label_draft) + " " else ""
                Text(
                    draft + c.snippet, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium.forContent(c.snippet),
                    color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (unread) CountBadge(c.unreadCount)
            }
        }
    }
}
