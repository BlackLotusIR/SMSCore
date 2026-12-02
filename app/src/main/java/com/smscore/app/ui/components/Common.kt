package com.smscore.app.ui.components

import com.smscore.app.R
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import android.net.Uri
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smscore.app.SmsCoreApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import java.util.Date
import kotlin.math.absoluteValue

val app: SmsCoreApp get() = SmsCoreApp.instance

/** Emits whenever the SMS store, SMS Core's own data or the health counters change. */
@OptIn(FlowPreview::class)
fun changes(): Flow<Unit> = merge(
    app.sms.providerChanges(),
    app.db.changes.map { },
    app.health.version.map { },
    app.prefs.settings.map { },
).debounce(150)

/**
 * Runs [query] off the main thread now and again after every data change.
 * Event-driven: no polling.
 */
@Composable
fun <T> live(initial: T, vararg keys: Any?, query: () -> T): State<T> =
    produceState(initial, *keys) {
        changes().collect { value = withContext(Dispatchers.IO) { runCatching(query).getOrDefault(value) } }
    }

/** V1.3: soft pastel pairs (top, bottom) for a gentle vertical gradient behind white initials. */
private val avatarColors = listOf(
    Color(0xFF9DB8F2) to Color(0xFF7F9FE6), // blue
    Color(0xFFA6DDA0) to Color(0xFF86C97F), // green
    Color(0xFF8FD3E8) to Color(0xFF6FBBD6), // sky
    Color(0xFFF2B38F) to Color(0xFFE6976F), // peach
    Color(0xFFC6A8EE) to Color(0xFFAB89E0), // lavender
    Color(0xFFF0A3B8) to Color(0xFFE2849E), // rose
    Color(0xFF9FD9C6) to Color(0xFF7CC5AE), // mint
    Color(0xFFE6C98A) to Color(0xFFD6B06A), // sand
)

/**
 * "Soheil Tavakoli" -> "ST", "Atefe" -> "A", "مصطفی" -> "م". Two letters only for Latin names
 * (two Persian letters side by side read as a word, not as initials).
 */
internal fun initialsOf(name: String): String? {
    val words = name.trim().split(Regex("\\s+")).filter { w -> w.any { it.isLetter() } }
    val first = words.firstOrNull()?.firstOrNull { it.isLetter() } ?: return null
    val second = words.getOrNull(1)?.firstOrNull { it.isLetter() }
    val latin = { c: Char -> c in 'A'..'Z' || c in 'a'..'z' }
    return if (second != null && latin(first) && latin(second)) "${first.uppercaseChar()}${second.uppercaseChar()}"
    else first.uppercase()
}

/**
 * V1.6: the avatar of a selected row, like Samsung Messages: the whole avatar becomes a filled
 * circle in the accent color with a white check mark, instead of a small badge over the photo.
 */
@Composable
fun SelectedAvatar(size: Dp = 44.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.Filled.Check, null,
            tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(size * 0.55f),
        )
    }
}

/** A row's avatar that turns into [SelectedAvatar] while the row is selected. */
@Composable
fun SelectableAvatar(
    selected: Boolean, name: String, photo: Uri?, size: Dp = 44.dp,
    named: Boolean = true, group: Boolean = false,
) {
    androidx.compose.animation.Crossfade(selected, label = "avatar") { isSel ->
        if (isSel) SelectedAvatar(size) else Avatar(name, photo, size = size, named = named, group = group)
    }
}

@Composable
fun Avatar(
    name: String, photo: Uri?, size: Dp = 44.dp, modifier: Modifier = Modifier,
    /** False for numbers and sender IDs that are not saved contacts: a grey person, like Samsung Messages. */
    named: Boolean = true,
    group: Boolean = false,
) {
    val ctx = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, photo) {
        value = photo?.let { uri ->
            withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { stream: java.io.InputStream -> android.graphics.BitmapFactory.decodeStream(stream)?.asImageBitmap() }
                }.getOrNull()
            }
        }
    }
    val b = bitmap
    if (b != null) {
        Image(b, null, modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
        return
    }
    val initials = if (named && !group) initialsOf(name) else null
    if (initials == null) {
        // Unknown number, sender ID or group: a light grey circle with a soft grey figure.
        Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(
                if (group) androidx.compose.material.icons.Icons.Filled.Group else androidx.compose.material.icons.Icons.Filled.Person, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f), modifier = Modifier.size(size * 0.5f),
            )
        }
        return
    }
    val (top, bottom) = avatarColors[(name.hashCode().absoluteValue) % avatarColors.size]
    Box(
        modifier.size(size).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(top, bottom))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initials, color = Color.White, fontWeight = FontWeight.Medium,
            fontSize = (size.value * if (initials.length > 1) 0.36f else 0.42f).sp,
        )
    }
}

/**
 * V1.5: text for list previews. Line breaks, tabs and repeated spaces become one space, like Samsung Messages.
 * Only for previews; an opened message always shows the exact text as received.
 */
fun String.oneLine(): String = replace(Regex("[\\s\\u00A0\\u2028\\u2029]+"), " ").trim()

/** "14:05", "Tue", "3 Mar" or "3/3/2024" depending on age. */
fun shortTime(ctx: android.content.Context, millis: Long): String {
    if (millis <= 0) return ""
    val now = System.currentTimeMillis()
    return when {
        DateUtils.isToday(millis) -> DateFormat.getTimeFormat(ctx).format(Date(millis))
        now - millis < 6 * DateUtils.DAY_IN_MILLIS -> DateUtils.formatDateTime(ctx, millis, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)
        now - millis < 300 * DateUtils.DAY_IN_MILLIS -> DateUtils.formatDateTime(ctx, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_ABBREV_MONTH)
        else -> DateFormat.getDateFormat(ctx).format(Date(millis))
    }
}

fun fullTime(ctx: android.content.Context, millis: Long): String =
    DateUtils.formatDateTime(ctx, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR)

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

@Composable
fun InfoCard(title: String, body: String, modifier: Modifier = Modifier, warning: Boolean = false, content: @Composable () -> Unit = {}) {
    Surface(
        color = if (warning) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(26.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (body.isNotEmpty()) Text(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            content()
        }
    }
}

/** A small tinted label, e.g. "SIM 2". */
@Composable
fun Chip(text: String, color: Color = MaterialTheme.colorScheme.secondaryContainer, modifier: Modifier = Modifier) {
    Surface(color = color, shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** Small SIM-card outline with the top-right corner cut, like a physical SIM. */
private val SimCardShape = androidx.compose.foundation.shape.GenericShape { size, _ ->
    val cut = size.width * 0.32f
    moveTo(0f, 0f)
    lineTo(size.width - cut, 0f)
    lineTo(size.width, cut)
    lineTo(size.width, size.height)
    lineTo(0f, size.height)
    close()
}

/** Fallback SIM colors when the platform reports none (slot 1 teal, slot 2 orange). */
private val SimFallbackColors = listOf(Color(0xFF14866A), Color(0xFFE07A1F), Color(0xFF5B45D8), Color(0xFFC2185B))

fun simColor(sim: com.smscore.app.data.SimCard): Color {
    val tint = sim.color
    return if (tint != 0 && (tint ushr 24) != 0) Color(tint) else SimFallbackColors[sim.slotIndex.coerceAtLeast(0) % SimFallbackColors.size]
}

/**
 * Compact SIM indicator in the style of stock messengers: a tiny SIM card in the
 * SIM's color with its slot number (1 or 2). [height] sets the size.
 */
@Composable
fun SimBadge(sim: com.smscore.app.data.SimCard, height: Dp = 14.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(width = height * 0.8f, height = height).clip(SimCardShape).background(simColor(sim)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${sim.slotIndex + 1}",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = (height.value * 0.62f).sp,
            lineHeight = (height.value * 0.62f).sp,
        )
    }
}


/**
 * Paragraph direction from the text itself (first strong character), independent of the
 * app language: Persian, Arabic, Hebrew, Urdu etc. read right-to-left even in an English UI,
 * and English reads left-to-right in a Persian UI. Unicode bidi rules handle mixed text.
 */
fun isRtlText(text: CharSequence): Boolean {
    for (ch in text) when (Character.getDirectionality(ch)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
    }
    return false
}

/** This style, laid out in the direction of [text] and aligned to its start. */
fun androidx.compose.ui.text.TextStyle.forContent(text: CharSequence): androidx.compose.ui.text.TextStyle = merge(
    androidx.compose.ui.text.TextStyle(
        textDirection = if (isRtlText(text)) androidx.compose.ui.text.style.TextDirection.Rtl else androidx.compose.ui.text.style.TextDirection.Ltr,
        textAlign = androidx.compose.ui.text.style.TextAlign.Start,
    )
)

/** V1.6: Guard reasons are stored in English; show them in the app's language. Unknown text is shown as stored. */
@Composable
fun guardReason(reason: String): String {
    fun quoted(prefix: String) = if (reason.startsWith("$prefix \"") && reason.endsWith("\"")) reason.substring(prefix.length + 2, reason.length - 1) else null
    quoted("Matched rule")?.let { return stringResource(R.string.reason_matched_rule, it) }
    quoted("Kept by rule")?.let { return stringResource(R.string.reason_kept_by_rule, it) }
    quoted("Muted by rule")?.let { return stringResource(R.string.reason_muted_by_rule, it) }
    // V1.7: "Smart filter score 85: kw_high,link_short"
    if (reason.startsWith(com.smscore.guard.GuardEngine.SMART_PREFIX)) {
        val rest = reason.removePrefix(com.smscore.guard.GuardEngine.SMART_PREFIX)
        val score = rest.substringBefore(':').trim()
        val signals = rest.substringAfter(':', "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val labels = signals.map { smartSignalLabel(it) }.joinToString(stringResource(R.string.list_separator))
        return stringResource(R.string.reason_smart, score, labels)
    }
    return when (reason) {
        "No rule matched" -> stringResource(R.string.reason_no_match)
        "Guard is off" -> stringResource(R.string.reason_guard_off)
        "Kept because the filter failed" -> stringResource(R.string.reason_filter_failed)
        "Protected: looks like a one-time code" -> stringResource(R.string.reason_protected_otp)
        "Protected: saved contact" -> stringResource(R.string.reason_protected_contact)
        "Protected: bank transaction" -> stringResource(R.string.reason_protected_bank)
        com.smscore.app.data.GuardRepository.MARKED_BY_USER -> stringResource(R.string.reason_marked_by_user)
        else -> reason
    }
}

/** V1.7: readable name of a smart filter signal id. Unknown ids are shown as stored. */
@Composable
private fun smartSignalLabel(id: String): String = when (id) {
    "kw_high" -> stringResource(R.string.signal_kw_high)
    "kw_medium" -> stringResource(R.string.signal_kw_medium)
    "kw_low" -> stringResource(R.string.signal_kw_low)
    "link" -> stringResource(R.string.signal_link)
    "link_personal" -> stringResource(R.string.signal_link_personal)
    "link_short" -> stringResource(R.string.signal_link_short)
    "link_tld" -> stringResource(R.string.signal_link_tld)
    "link_ip" -> stringResource(R.string.signal_link_ip)
    "phishing_theme" -> stringResource(R.string.signal_phishing_theme)
    "bulk_sender" -> stringResource(R.string.signal_bulk_sender)
    "percent" -> stringResource(R.string.signal_percent)
    "emoji" -> stringResource(R.string.signal_emoji)
    "promo_personal" -> stringResource(R.string.signal_promo_personal)
    "sender_spam" -> stringResource(R.string.signal_sender_spam)
    "learned_spam" -> stringResource(R.string.signal_learned_spam)
    else -> id
}
