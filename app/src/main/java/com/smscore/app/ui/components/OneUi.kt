package com.smscore.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.IconButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.smscore.app.R
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Layout pieces in the spirit of stock Samsung/One UI apps: a large centered title
 * with empty space above the content (easy to reach one-handed), a compact action row,
 * rounded "card" groups on a light grey background, a round compose button and a
 * floating pill-shaped bottom bar. Drawn with SMS Core's own icons and colors.
 */

/** Orange used for unread counts, as in stock messengers. */
val UnreadBadge = Color(0xFFE8601C)

val cardColor: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerLowest

/** Big centered screen title with generous top space. */
@Composable
fun LargeTitle(title: String, subtitle: String? = null) {
    Column(
        Modifier.fillMaxWidth().height(220.dp).padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, fontSize = 36.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 42.sp)
        if (subtitle != null) Text(
            subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Row under the title: filter chips on the start side, icon actions on the end side. */
@Composable
fun ActionRow(chips: @Composable RowScope.() -> Unit = {}, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { chips() }
        actions()
    }
}

/** Rounded grey "pill" filter chip. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PillChip(text: String, selected: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Round chip with an icon (e.g. "+" to add a category). */
@Composable
fun PillIconChip(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Shape for item [index] of [count] items forming one rounded card. */
fun cardShape(index: Int, count: Int, radius: Int = 26): Shape = when {
    count <= 1 -> RoundedCornerShape(radius.dp)
    index == 0 -> RoundedCornerShape(topStart = radius.dp, topEnd = radius.dp)
    index == count - 1 -> RoundedCornerShape(bottomStart = radius.dp, bottomEnd = radius.dp)
    else -> RoundedCornerShape(0.dp)
}

/** Wraps one list row as part of a rounded card group, with an inset divider between rows. */
@Composable
fun CardItem(index: Int, count: Int, dividerStart: Int = 80, content: @Composable () -> Unit) {
    Column(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(cardShape(index, count)).background(cardColor),
    ) {
        if (index == 0) Spacer(Modifier.height(6.dp))
        content()
        if (index < count - 1) HorizontalDivider(Modifier.padding(start = dividerStart.dp, end = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        else Spacer(Modifier.height(6.dp))
    }
}

/** A whole card around arbitrary content (settings groups, info). */
@Composable
fun CardGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(color = cardColor, shape = RoundedCornerShape(26.dp), modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(Modifier.padding(vertical = 6.dp)) { content() }
    }
}

/** Small orange count badge. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).clip(CircleShape).background(UnreadBadge).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) "99+" else "$count", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Round, softly shadowed compose button. */
@Composable
fun RoundFab(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick, shape = CircleShape, color = cardColor, shadowElevation = 6.dp, tonalElevation = 0.dp,
        modifier = modifier.navigationBarsPadding().size(64.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, description, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(30.dp))
        }
    }
}

data class PillTab(val key: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector, val badge: Int = 0)

/** Floating pill-shaped bottom bar; the selected tab sits in a grey pill. */
@Composable
fun PillNavBar(tabs: List<PillTab>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(percent = 50), color = cardColor, shadowElevation = 8.dp, modifier = modifier) {
        Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            tabs.forEach { t ->
                val isSel = t.key == selected
                Column(
                    Modifier.clip(RoundedCornerShape(percent = 50))
                        .background(if (isSel) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                        .clickable { onSelect(t.key) }
                        .padding(horizontal = 22.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        Icon(if (isSel) t.selectedIcon else t.icon, null, Modifier.size(26.dp),
                            tint = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (t.badge > 0) CountBadge(t.badge, Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-6).dp))
                    }
                    Text(t.label, fontSize = 12.sp,
                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Room the floating pill bar needs at the bottom of tab screens. */
val PillNavClearance: Dp = 104.dp

/**
 * Screen frame: large title that scrolls away, then a sticky action row that shows the
 * small title once the large one is gone. [header] replaces the action row (selection mode).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LargeTitleList(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    bottomSpace: Dp = PillNavClearance,
    chips: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val collapsed by remember(state) { derivedStateOf { state.firstVisibleItemIndex > 0 } }
    LazyColumn(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding(), state = state) {
        item(key = "__title") { LargeTitle(title, subtitle) }
        stickyHeader(key = "__actions") {
            if (header != null) Box(Modifier.background(MaterialTheme.colorScheme.background)) { header() }
            else Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = if (onBack != null) 0.dp else 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (collapsed) Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else chips()
                }
                Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
            }
        }
        content()
        item(key = "__bottom") { Spacer(Modifier.navigationBarsPadding().height(bottomSpace)) }
    }
}

/** Plain row for use inside a card: title, optional summary, optional trailing content. */
@Composable
fun CardRow(
    title: String,
    summary: String? = null,
    onClick: (() -> Unit)? = null,
    titleColor: Color = Color.Unspecified,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            if (!summary.isNullOrEmpty()) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

/** Small grey group label above a card, inset like stock settings screens. */
@Composable
fun CardLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 18.dp, bottom = 2.dp),
    )
}

/** Shown instead of the app while it is locked. */
@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(androidx.compose.material.icons.Icons.Filled.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.lock_title), fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
        Text(stringResource(R.string.lock_subtitle), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        androidx.compose.material3.Button(onClick = onUnlock, modifier = Modifier.padding(top = 24.dp)) { Text(stringResource(R.string.lock_unlock)) }
    }
}
