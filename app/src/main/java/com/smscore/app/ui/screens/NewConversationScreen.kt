package com.smscore.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.Contact
import com.smscore.app.data.SimCard
import com.smscore.app.sms.SendResult
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.Avatar
import com.smscore.app.ui.components.SimBadge
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live
import com.smscore.guard.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewConversationScreen(nav: NavController, initialTo: List<String>, initialBody: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var recipients by remember { mutableStateOf(initialTo) }
    var query by remember { mutableStateOf("") }
    var body by remember { mutableStateOf(initialBody) }
    var sub by remember { mutableStateOf(-1) }
    var simMenu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val sims by live(emptyList<SimCard>()) { app.sms.simCards() }
    val contacts by produceState(emptyList<Contact>()) { value = withContext(Dispatchers.IO) { app.contacts.allPhoneContacts() } }
    val q = TextNormalizer.normalize(query)
    val matches = if (q.isEmpty()) contacts else contacts.filter {
        TextNormalizer.normalize(it.name.orEmpty()).contains(q) || it.number.filter(Char::isDigit).contains(q.filter(Char::isDigit).ifEmpty { "\u0000" })
    }
    val effectiveSub = if (sims.size == 1) sims[0].subscriptionId else sub

    fun addTyped() {
        val t = query.trim()
        if (t.isNotEmpty() && t.length <= 40 && t !in recipients) recipients = recipients + t
        query = ""
    }

    fun sendNow() {
        if (sending) return
        sending = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { app.sender.send(recipients, body, effectiveSub) }
            sending = false
            when (r) {
                is SendResult.Submitted -> {
                    nav.popBackStack()
                    if (r.threadId > 0) nav.navigate(Routes.thread(r.threadId))
                }
                is SendResult.Failed -> Toast.makeText(ctx, sendErrorText(ctx, r.error), Toast.LENGTH_LONG).show()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.action_new_message)) },
                navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Row(Modifier.navigationBarsPadding().imePadding().padding(8.dp), verticalAlignment = Alignment.Bottom) {
                    if (sims.size > 1) Column {
                        TextButton({ simMenu = true }) {
                            val cur = sims.firstOrNull { it.subscriptionId == sub }
                            if (cur != null) { SimBadge(cur, height = 18.dp); Text("  " + cur.label) } else Text(stringResource(R.string.sim_choose))
                        }
                        DropdownMenu(simMenu, { simMenu = false }) {
                            sims.forEach { s -> DropdownMenuItem(leadingIcon = { SimBadge(s, height = 18.dp) }, text = { Text(s.label) }, onClick = { simMenu = false; sub = s.subscriptionId }) }
                        }
                    }
                    OutlinedTextField(body, { body = it }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.compose_hint)) }, shape = RoundedCornerShape(24.dp))
                    Spacer(Modifier.size(8.dp))
                    FilledIconButton(
                        onClick = {
                            addTyped()
                            when {
                                recipients.isEmpty() -> Unit
                                sims.size > 1 && sub < 0 -> Toast.makeText(ctx, R.string.err_choose_sim, Toast.LENGTH_LONG).show()
                                recipients.size > 1 || app.prefs.current.confirmBeforeSend -> confirm = true
                                else -> sendNow()
                            }
                        },
                        enabled = body.isNotBlank() && (recipients.isNotEmpty() || query.isNotBlank()) && !sending,
                        modifier = Modifier.size(52.dp),
                    ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.action_send)) }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (recipients.isNotEmpty()) LazyRow(Modifier.padding(horizontal = 12.dp)) {
                items(recipients) { r ->
                    InputChip(
                        selected = false, onClick = { recipients = recipients - r },
                        label = { Text(app.contacts.lookup(r).displayName) },
                        trailingIcon = { Icon(Icons.Default.Close, stringResource(R.string.action_remove), Modifier.size(16.dp)) },
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
            }
            TextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                placeholder = { Text(stringResource(R.string.compose_to_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { addTyped() }),
            )
            LazyColumn(Modifier.weight(1f)) {
                if (query.isNotBlank()) item {
                    Row(Modifier.fillMaxWidth().clickable { addTyped() }.padding(16.dp)) {
                        Text(stringResource(R.string.compose_use_number, query.trim()), color = MaterialTheme.colorScheme.primary)
                    }
                }
                items(matches.take(200), key = { it.name + it.number }) { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (c.number !in recipients) recipients = recipients + c.number
                            query = ""
                        }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(c.displayName, c.photoUri, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(c.displayName, style = MaterialTheme.typography.bodyLarge)
                            Text(c.number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.confirm_send_title)) },
            text = {
                val sim = sims.firstOrNull { it.subscriptionId == effectiveSub }
                Text(
                    (if (recipients.size > 1) (if (app.prefs.current.groupMms) pluralStringResource(R.plurals.confirm_send_group_mms, recipients.size, recipients.size) else pluralStringResource(R.plurals.confirm_send_group, recipients.size, recipients.size)) + "\n\n" else "") +
                        stringResource(R.string.confirm_send_to, recipients.joinToString(", ")) +
                        (sim?.let { "\n${it.shortLabel} · ${it.label}" } ?: "") + "\n" + stringResource(R.string.confirm_send_charges)
                )
            },
            confirmButton = { TextButton({ confirm = false; sendNow() }) { Text(stringResource(R.string.action_send)) } },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
