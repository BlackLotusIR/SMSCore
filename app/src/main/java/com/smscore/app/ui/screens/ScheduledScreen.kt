package com.smscore.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.AppDatabase
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.LargeTitleList
import com.smscore.app.ui.components.ScheduledCard
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live
import kotlinx.coroutines.launch

private data class ScheduledView(val item: AppDatabase.Scheduled, val name: String)

/** All scheduled messages, soonest first. */
@Composable
fun ScheduledScreen(nav: NavController) {
    val items by live<List<ScheduledView>?>(null) {
        app.scheduler.all().map { s -> ScheduledView(s, s.addresses.joinToString(", ") { app.contacts.lookup(it).displayName }) }
    }
    val list = items.orEmpty()
    LargeTitleList(title = stringResource(R.string.title_scheduled), onBack = { nav.popBackStack() }, bottomSpace = 32.dp) {
        if (items != null && list.isEmpty()) item {
            Text(stringResource(R.string.scheduled_empty), Modifier.fillMaxWidth().padding(32.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        items(list, key = { it.item.id }) { v ->
            ScheduledCard(
                v.item, title = v.name,
                onSendNow = { app.appScope.launch { app.scheduler.sendNow(v.item.id) } },
                onCancel = { app.appScope.launch { app.scheduler.cancel(v.item.id) } },
                modifier = Modifier.clickable { if (v.item.threadId > 0) nav.navigate(Routes.thread(v.item.threadId)) },
            )
        }
    }
}
