package com.smscore.app.ui.components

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

private val avatarColors = listOf(
    Color(0xFF1F6F5C), Color(0xFF5B5FA8), Color(0xFFB4690E), Color(0xFF8A4F7D),
    Color(0xFF2F6E9E), Color(0xFF6E7B2F), Color(0xFFA34A3F), Color(0xFF4A6B63),
)

@Composable
fun Avatar(name: String, photo: Uri?, size: Dp = 44.dp, modifier: Modifier = Modifier) {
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
    } else {
        val initial = name.trim().firstOrNull { it.isLetter() }?.uppercase()
        if (initial == null) {
            // Unknown number: neutral grey circle with a person, like stock messengers.
            Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.Filled.Person, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.size(size * 0.55f),
                )
            }
            return
        }
        Box(
            modifier.size(size).clip(CircleShape).background(avatarColors[(name.hashCode().absoluteValue) % avatarColors.size]),
            contentAlignment = Alignment.Center,
        ) { Text(initial, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.42f).sp) }
    }
}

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
