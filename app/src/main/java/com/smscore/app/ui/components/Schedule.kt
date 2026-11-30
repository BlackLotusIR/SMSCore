package com.smscore.app.ui.components

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smscore.app.R
import com.smscore.app.data.AppDatabase
import com.smscore.app.sms.ScheduledSender
import java.util.Calendar
import java.util.TimeZone

private fun at(daysAhead: Int, hour: Int): Long = Calendar.getInstance().apply {
    add(Calendar.DAY_OF_YEAR, daysAhead); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Quick choices plus a full date and time picker. Calls [onPick] with a time in the future. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleDialog(onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf(0) } // 0 quick, 1 date, 2 time
    var dayStart by remember { mutableStateOf(0L) }
    val exact = remember { app.scheduler.canExact() }
    when (step) {
        0 -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.schedule_title)) },
            text = {
                Column {
                    val now = System.currentTimeMillis()
                    TextButton({ onPick(now + 60 * 60_000L) }) { Text(stringResource(R.string.schedule_in_hour)) }
                    if (at(0, 20) > now + 5 * 60_000L) TextButton({ onPick(at(0, 20)) }) { Text(stringResource(R.string.schedule_tonight)) }
                    TextButton({ onPick(at(1, 9)) }) { Text(stringResource(R.string.schedule_tomorrow)) }
                    TextButton({ step = 1 }) { Text(stringResource(R.string.schedule_pick)) }
                    if (!exact) {
                        Text(stringResource(R.string.schedule_inexact), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                        if (Build.VERSION.SDK_INT >= 31) TextButton({
                            runCatching {
                                ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", ctx.packageName, null)))
                            }
                        }) { Text(stringResource(R.string.schedule_allow_exact)) }
                    }
                }
            },
            confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        )
        1 -> {
            val state = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
            DatePickerDialog(
                onDismissRequest = onDismiss,
                confirmButton = {
                    TextButton({
                        // The picker returns UTC midnight of the chosen day; convert to local midnight.
                        val utc = state.selectedDateMillis ?: return@TextButton
                        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utc }
                        dayStart = Calendar.getInstance().apply {
                            clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
                        }.timeInMillis
                        step = 2
                    }) { Text(stringResource(R.string.action_continue)) }
                },
                dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
            ) { DatePicker(state) }
        }
        else -> {
            val t = rememberTimePickerState(initialHour = 9, initialMinute = 0)
            AlertDialog(
                onDismissRequest = onDismiss,
                text = { TimePicker(t) },
                confirmButton = {
                    TextButton({
                        val due = dayStart + t.hour * 3_600_000L + t.minute * 60_000L
                        if (due > System.currentTimeMillis() + 30_000L) onPick(due)
                        else android.widget.Toast.makeText(ctx, R.string.schedule_in_past, android.widget.Toast.LENGTH_LONG).show()
                    }) { Text(stringResource(R.string.schedule_confirm)) }
                },
                dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
            )
        }
    }
}

/** One scheduled message with its state and actions. */
@Composable
fun ScheduledCard(item: AppDatabase.Scheduled, onSendNow: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier, title: String? = null) {
    val ctx = LocalContext.current
    val problem = item.state == ScheduledSender.FAILED || item.state == ScheduledSender.MISSED
    Surface(
        color = if (problem) MaterialTheme.colorScheme.errorContainer else cardColor,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when (item.state) {
                    ScheduledSender.FAILED -> stringResource(R.string.scheduled_failed)
                    ScheduledSender.MISSED -> stringResource(R.string.scheduled_missed)
                    ScheduledSender.SENDING -> stringResource(R.string.scheduled_sending)
                    ScheduledSender.SENT -> stringResource(R.string.scheduled_sent)
                    else -> stringResource(R.string.scheduled_for, fullTime(ctx, item.due))
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (problem) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary,
            )
            Text(item.body.oneLine(), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.forContent(item.body),
                modifier = Modifier.padding(top = 2.dp))
            if (item.state != ScheduledSender.SENDING) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onCancel) { Text(stringResource(if (item.state == ScheduledSender.SENT) R.string.action_remove else R.string.action_cancel_scheduled), color = if (problem) MaterialTheme.colorScheme.onErrorContainer else Color.Unspecified) }
                if (item.state != ScheduledSender.SENT) TextButton(onSendNow) { Text(stringResource(R.string.action_send_now)) }
            }
        }
    }
}
