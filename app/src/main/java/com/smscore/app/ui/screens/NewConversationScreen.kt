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
    var scheduling by remember { mutableStateOf(false) }
    var attachments by remember { mutableStateOf(listOf<android.net.Uri>()) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) attachments = (attachments + uri).takeLast(3)
    }
    val sims by live(emptyList<SimCard>()) { app.sms.simCards() }
    val contacts by produceState(emptyList<Contact>()) { value = withContext(Dispatchers.IO) { app.contacts.allPhoneContacts() } }
    val q = TextNormalizer.normalize(query)
    val matches = if (q.isEmpty()) contacts else contacts.filter {
        TextNormalizer.normalize(it.name.orEmpty()).contains(q) || it.number.filter(Char::isDigit).contains(q.filter(Char::isDigit).ifEmpty { "\u0000" })
    }
    val effectiveSub = if (sims.size == 1) sims[0].subscriptionId else sub
    // V1.4: start with Android's default SMS SIM, or else the SIM used last from this screen. Still changeable.
    androidx.compose.runtime.LaunchedEffect(sims) {
        if (sub < 0 && sims.size > 1) {
            val ids = sims.map { it.subscriptionId }
            val system = android.telephony.SubscriptionManager.getDefaultSmsSubscriptionId()
            val last = ctx.getSharedPreferences("internal", android.content.Context.MODE_PRIVATE).getInt("last_new_message_sub", -1)
            sub = when { system in ids -> system; last in ids -> last; else -> -1 }
        }
    }
    var invalid by remember { mutableStateOf<String?>(null) }

    /** Adds the typed text as a recipient only if it is a phone number or service code. Returns false if not. */
    fun addTyped(): Boolean {
        val t = query.trim()
        if (t.isEmpty()) return true
        val clean = com.smscore.guard.PhoneNumbers.recipientOrNull(t)
        if (clean == null) { invalid = t; return false }
        if (clean !in recipients) recipients = recipients + clean
        query = ""; invalid = null
        return true
    }

    fun sendNow() {
        if (sending) return
        sending = true
        scope.launch {
            val images = attachments
            val r = withContext(Dispatchers.IO) { app.sender.send(recipients, body, effectiveSub, images) }
            sending = false
            when (r) {
                is SendResult.Submitted -> {
                    ctx.getSharedPreferences("internal", android.content.Context.MODE_PRIVATE).edit()
                        .putInt("last_new_message_sub", effectiveSub).apply()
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
            Composer(
                text = body, onText = { body = it }, sims = sims, sub = effectiveSub, onSub = { sub = it },
                multiSim = sims.size > 1, sending = sending,
                attachments = attachments,
                onAttach = { picker.launch("image/*") },
                onRemoveAttachment = { u -> attachments = attachments - u },
                onSchedule = {
                    if (!addTyped()) return@Composer
                    when {
                        recipients.isEmpty() -> Toast.makeText(ctx, R.string.schedule_add_recipient, Toast.LENGTH_LONG).show()
                        body.isBlank() -> Toast.makeText(ctx, R.string.schedule_write_first, Toast.LENGTH_LONG).show()
                        attachments.isNotEmpty() -> Toast.makeText(ctx, R.string.schedule_no_pictures, Toast.LENGTH_LONG).show()
                        sims.size > 1 && sub < 0 -> Toast.makeText(ctx, R.string.err_choose_sim, Toast.LENGTH_LONG).show()
                        else -> scheduling = true
                    }
                },
                onSend = {
                    if (!addTyped()) return@Composer
                    when {
                        recipients.isEmpty() -> Unit
                        sims.size > 1 && sub < 0 -> Toast.makeText(ctx, R.string.err_choose_sim, Toast.LENGTH_LONG).show()
                        recipients.size > 1 || app.prefs.current.confirmBeforeSend -> confirm = true
                        else -> sendNow()
                    }
                },
            )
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
                query, { query = it; invalid = null }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                placeholder = { Text(stringResource(R.string.compose_to_hint)) },
                singleLine = true,
                isError = invalid != null,
                supportingText = invalid?.let { bad -> { Text(stringResource(R.string.compose_invalid_recipient, bad)) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { addTyped() }),
            )
            LazyColumn(Modifier.weight(1f)) {
                // Offer "send to" only for text that is a number; names are picked from the contact list below.
                if (query.isNotBlank() && com.smscore.guard.PhoneNumbers.recipientOrNull(query) != null) item {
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

    if (scheduling) com.smscore.app.ui.components.ScheduleDialog(onDismiss = { scheduling = false }) { due ->
        scheduling = false
        val to = recipients
        val text = body
        val subId = effectiveSub
        scope.launch {
            val threadId = withContext(Dispatchers.IO) {
                // V1.6: only look up an existing one-to-one conversation; never create one here (see SmsSender).
                val t = if (to.size == 1) runCatching { app.sms.existingThreadFor(to[0]) }.getOrDefault(-1L) else -1L
                app.scheduler.schedule(t, to, text, subId, due)
                // A brand-new conversation has no messages yet, so open the Scheduled list instead.
                if (t > 0 && app.sms.conversation(t) != null) t else -1L
            }
            Toast.makeText(ctx, ctx.getString(R.string.scheduled_for, com.smscore.app.ui.components.fullTime(ctx, due)), Toast.LENGTH_LONG).show()
            nav.popBackStack()
            nav.navigate(if (threadId > 0) Routes.thread(threadId) else Routes.SCHEDULED)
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
