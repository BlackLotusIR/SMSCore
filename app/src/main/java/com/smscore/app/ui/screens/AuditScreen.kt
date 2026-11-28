package com.smscore.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.AppDatabase
import com.smscore.app.ui.components.CardItem
import com.smscore.app.ui.components.InfoCard
import com.smscore.app.ui.components.LargeTitleList
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.fullTime
import com.smscore.app.ui.components.live

/** Read-only list of the audit log (kinds and counts; never message text). */
@Composable
fun AuditScreen(nav: NavController) {
    val ctx = LocalContext.current
    val entries by live<List<AppDatabase.AuditEntry>?>(null) { app.db.auditLog(500) }
    val list = entries.orEmpty()
    LargeTitleList(title = stringResource(R.string.title_audit), onBack = { nav.popBackStack() }, bottomSpace = 32.dp) {
        item { InfoCard(stringResource(R.string.title_audit), stringResource(R.string.audit_info)) }
        if (entries != null && list.isEmpty()) item {
            Text(stringResource(R.string.audit_empty), Modifier.fillMaxWidth().padding(32.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        itemsIndexed(list) { i, e ->
            CardItem(i, list.size, dividerStart = 20) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(e.detail, style = MaterialTheme.typography.bodyMedium)
                    Text(e.kind + " · " + fullTime(ctx, e.time), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
