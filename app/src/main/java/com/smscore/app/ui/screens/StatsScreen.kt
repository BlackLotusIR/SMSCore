package com.smscore.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.Stats
import com.smscore.app.data.StatsCalculator
import com.smscore.app.ui.components.CardGroup
import com.smscore.app.ui.components.CardLabel
import com.smscore.app.ui.components.LargeTitleList
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live
import java.text.DateFormatSymbols

/** On-device statistics: counts only. */
@Composable
fun StatsScreen(nav: NavController) {
    val stats by live<Stats?>(null) {
        StatsCalculator.compute(app.contentResolver, app.db, app.contacts, app.sms.conversations().size)
    }
    LargeTitleList(title = stringResource(R.string.title_stats), onBack = { nav.popBackStack() }, bottomSpace = 32.dp) {
        val s = stats ?: return@LargeTitleList
        item {
            CardLabel(stringResource(R.string.stats_messages))
            CardGroup {
                StatRow(stringResource(R.string.stats_total), s.totalSms)
                StatRow(stringResource(R.string.stats_received), s.received)
                StatRow(stringResource(R.string.stats_sent), s.sent)
                StatRow(stringResource(R.string.stats_failed), s.failed)
                StatRow(stringResource(R.string.stats_conversations), s.conversations)
            }
        }
        item {
            CardLabel(stringResource(R.string.stats_last30))
            CardGroup {
                StatRow(stringResource(R.string.stats_received), s.received30)
                StatRow(stringResource(R.string.stats_sent), s.sent30)
            }
        }
        item {
            CardLabel(stringResource(R.string.stats_months))
            CardGroup {
                val max = s.months.maxOfOrNull { maxOf(it.second, it.third) }?.coerceAtLeast(1) ?: 1
                val names = DateFormatSymbols.getInstance().shortMonths
                s.months.forEach { (key, r, snt) ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(names[key % 12], Modifier.width(48.dp), style = MaterialTheme.typography.bodyMedium)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Bar(r.toFloat() / max, MaterialTheme.colorScheme.primary, r)
                            Bar(snt.toFloat() / max, MaterialTheme.colorScheme.tertiary, snt)
                        }
                    }
                }
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Legend(MaterialTheme.colorScheme.primary, stringResource(R.string.stats_received))
                    Legend(MaterialTheme.colorScheme.tertiary, stringResource(R.string.stats_sent))
                }
            }
        }
        item {
            CardLabel(stringResource(R.string.tab_guard))
            CardGroup {
                StatRow(stringResource(R.string.stats_hidden), s.hidden)
                StatRow(stringResource(R.string.title_trash), s.inTrash)
                StatRow(stringResource(R.string.title_scheduled), s.scheduledPending)
            }
        }
        if (s.topRules.isNotEmpty()) item {
            CardLabel(stringResource(R.string.stats_top_rules))
            CardGroup { s.topRules.forEach { StatRow(it.first, it.second) } }
        }
        if (s.topSpamSenders.isNotEmpty()) item {
            CardLabel(stringResource(R.string.stats_top_spam_senders))
            CardGroup { s.topSpamSenders.forEach { StatRow(it.first, it.second) } }
        }
    }
}

@Composable
private fun StatRow(label: String, value: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text("$value", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Bar(fraction: Float, color: androidx.compose.ui.graphics.Color, value: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(fraction.coerceIn(0.01f, 1f)).height(10.dp).clip(RoundedCornerShape(5.dp)).background(color))
        if (fraction < 1f) Box(Modifier.weight((1f - fraction).coerceAtLeast(0.01f)))
        Text("$value", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 6.dp).width(36.dp))
    }
}

@Composable
private fun Legend(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(12.dp).height(12.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
    }
}
