package com.smscore.app.ui.screens

import com.smscore.app.ui.components.NicknameDialog
import com.smscore.app.ui.components.forContent
import com.smscore.app.ui.components.ScheduledCard
import com.smscore.app.ui.components.ScheduleDialog
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Image
import com.smscore.app.ui.components.cardColor
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material.icons.filled.Add
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.telephony.SmsMessage
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.DeliveryStatus
import com.smscore.app.data.Message
import com.smscore.app.data.SimCard
import com.smscore.app.sms.SendResult
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.Avatar
import com.smscore.app.ui.components.SimBadge
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.fullTime
import com.smscore.app.ui.components.live
import com.smscore.app.ui.components.shortTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(nav: NavController, threadId: Long) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val conversation by live(null, threadId) { app.sms.conversation(threadId) }
    val messages by live(emptyList<Message>(), threadId) { app.sms.messages(threadId) }
    val sims by live(emptyList<SimCard>()) { app.sms.simCards() }
    val flags by live(app.db.threadFlags(threadId), threadId) { app.db.threadFlags(threadId) }
    val settings by live(app.prefs.current) { app.prefs.current }

    var text by remember(threadId) { mutableStateOf(app.db.threadFlags(threadId).draft.orEmpty()) }
    var chosenSub by remember(threadId) { mutableStateOf<Int?>(null) }
    var showHidden by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<Message?>(null) }
    var confirmSend by remember { mutableStateOf(false) }
    var confirmDeleteThread by remember { mutableStateOf(false) }
    var editingName by remember { mutableStateOf(false) }
    var confirmDeleteMsg by remember { mutableStateOf<Message?>(null) }
    var retryFor by remember { mutableStateOf<Message?>(null) }
    var details by remember { mutableStateOf<Message?>(null) }
    var sending by remember { mutableStateOf(false) }
    var attachments by remember(threadId) { mutableStateOf(listOf<Uri>()) }
    var viewing by remember { mutableStateOf<Uri?>(null) }
    var scheduling by remember { mutableStateOf(false) }
    var linkAsk by remember { mutableStateOf<com.smscore.guard.TextLinks.Span?>(null) }
    // V1.6: a one-to-one conversation that wrongly holds messages of several numbers (see SmsSender).
    val mixed by live(emptyList<String>(), threadId) { app.sms.mixedNumbers(threadId) }
    var confirmSeparate by remember { mutableStateOf(false) }
    var separating by remember { mutableStateOf(false) }
    val scheduled by live(emptyList<com.smscore.app.data.AppDatabase.Scheduled>(), threadId) { app.scheduler.forThread(threadId) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) attachments = (attachments + uri).takeLast(MAX_ATTACHMENTS)
    }

    val addresses = conversation?.addresses ?: messages.map { it.address }.distinct()
    val title = conversation?.title ?: addresses.joinToString(", ")
    val single = addresses.size == 1
    val visible = messages.filter { showHidden || !it.quarantined }
    val hiddenCount = messages.count { it.quarantined }
    val multiSim = sims.size > 1

    // Preselect a SIM: this conversation's last used, else the SIM of the last received message.
    val activeIds = sims.map { it.subscriptionId }.toSet()
    val defaultSub = listOf(flags.preferredSub, messages.lastOrNull { it.box.isIncoming }?.subscriptionId ?: -1)
        .firstOrNull { it in activeIds } ?: if (sims.size == 1) sims[0].subscriptionId else -1
    val sub = chosenSub?.takeIf { it in activeIds } ?: defaultSub

    LaunchedEffect(threadId, messages.size) {
        withContext(Dispatchers.IO) {
            app.sms.markThreadRead(threadId)
            app.notifications.cancel(threadId)
        }
    }
    DisposableEffect(threadId) {
        onDispose { val d = text; app.appScope.launch { app.db.setDraft(threadId, d) } }
    }

    fun sendNow() {
        if (sending) return
        sending = true
        val body = text
        val images = attachments
        scope.launch {
            val r = withContext(Dispatchers.IO) { app.sender.send(addresses, body, sub, images) }
            sending = false
            when (r) {
                is SendResult.Submitted -> { text = ""; attachments = emptyList(); app.appScope.launch { app.db.setDraft(threadId, null) } }
                is SendResult.Failed -> Toast.makeText(ctx, sendErrorText(ctx, r.error), Toast.LENGTH_LONG).show()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(title, conversation?.recipients?.firstOrNull()?.photoUri.takeIf { single }, size = 36.dp,
                            named = conversation?.recipients?.firstOrNull()?.hasName == true, group = !single)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            val subtitle = conversation?.recipients?.singleOrNull()?.takeIf { it.hasName }?.number
                            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    if (single) IconButton({
                        ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", addresses[0], null)))
                    }) { Icon(Icons.Default.Call, stringResource(R.string.action_call)) }
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(if (flags.muted) R.string.action_unmute else R.string.action_mute)) },
                            onClick = { menu = false; app.appScope.launch { app.db.setMuted(listOf(threadId), !flags.muted) } })
                        DropdownMenuItem(text = { Text(stringResource(if (conversation?.archived == true) R.string.action_unarchive else R.string.action_archive)) },
                            onClick = { menu = false; app.appScope.launch { app.db.setArchived(listOf(threadId), conversation?.archived != true) } })
                        val person = conversation?.recipients?.singleOrNull()
                        if (single && person != null && person.name == null) {
                            // V1.1: not a saved contact. Name it inside SMS Core, or add it to Contacts.
                            DropdownMenuItem(text = { Text(stringResource(if (person.nickname != null) R.string.action_edit_name else R.string.action_add_name)) },
                                onClick = { menu = false; editingName = true })
                            if (person.number.any(Char::isDigit) && person.number.none(Char::isLetter)) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.action_add_to_contacts)) },
                                    onClick = {
                                        menu = false
                                        runCatching {
                                            ctx.startActivity(Intent(Intent.ACTION_INSERT, android.provider.ContactsContract.Contacts.CONTENT_URI)
                                                .putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, person.number)
                                                .apply { person.nickname?.let { putExtra(android.provider.ContactsContract.Intents.Insert.NAME, it) } })
                                        }
                                    })
                            }
                        }
                        if (single) {
                            val blocked = remember(addresses, flags) { app.guard.isBlocked(addresses[0]) }
                            DropdownMenuItem(text = { Text(stringResource(if (blocked) R.string.action_unblock else R.string.action_block)) },
                                onClick = {
                                    menu = false
                                    app.appScope.launch { if (blocked) app.guard.unblockSender(addresses[0]) else app.guard.blockSender(addresses[0]) }
                                })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_delete_conversation)) },
                            onClick = { menu = false; confirmDeleteThread = true })
                    }
                },
            )
        },
        bottomBar = {
            Composer(
                text = text, onText = { text = it }, sims = sims, sub = sub, onSub = { chosenSub = it },
                multiSim = multiSim, sending = sending,
                attachments = attachments,
                onAttach = { picker.launch("image/*") },
                onRemoveAttachment = { u -> attachments = attachments - u },
                onSchedule = {
                    when {
                        text.isBlank() -> Toast.makeText(ctx, R.string.schedule_write_first, Toast.LENGTH_LONG).show()
                        attachments.isNotEmpty() -> Toast.makeText(ctx, R.string.schedule_no_pictures, Toast.LENGTH_LONG).show()
                        multiSim && sub < 0 -> Toast.makeText(ctx, R.string.err_choose_sim, Toast.LENGTH_LONG).show()
                        else -> scheduling = true
                    }
                },
                onSend = {
                    when {
                        multiSim && sub < 0 -> Toast.makeText(ctx, R.string.err_choose_sim, Toast.LENGTH_LONG).show()
                        addresses.size > 1 || settings.confirmBeforeSend -> confirmSend = true
                        else -> sendNow()
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            reverseLayout = true,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
        ) {
            if (mixed.size > 1) item(key = "mixed") {
                com.smscore.app.ui.components.InfoCard(
                    stringResource(R.string.thread_mixed_title),
                    stringResource(R.string.thread_mixed_body, mixed.size),
                    warning = true,
                ) {
                    TextButton({ confirmSeparate = true }, enabled = !separating) { Text(stringResource(R.string.action_separate)) }
                }
            }
            items(scheduled.asReversed(), key = { "sch" + it.id }) { item ->
                ScheduledCard(
                    item,
                    onSendNow = { app.appScope.launch { app.scheduler.sendNow(item.id) } },
                    onCancel = { app.appScope.launch { app.scheduler.cancel(item.id) } },
                )
            }
            items(visible.asReversed(), key = { it.key }) { m ->
                Bubble(
                    m, sim = if (multiSim) sims.firstOrNull { it.subscriptionId == m.subscriptionId } else null,
                    onLongClick = { actionsFor = m },
                    onRetry = { retryFor = m },
                    onRestore = { app.appScope.launch { app.guard.notSpam(m) } },
                    onDownload = {
                        app.appScope.launch {
                            if (!app.mms.download(m.id)) withContext(Dispatchers.Main) {
                                Toast.makeText(ctx, R.string.mms_download_cannot_start, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onOpenImage = { viewing = it },
                    onLink = if (m.quarantined) null else ({ linkAsk = it }),
                )
            }
            if (hiddenCount > 0) item {
                TextButton(onClick = { showHidden = !showHidden }, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (showHidden) stringResource(R.string.thread_hide_hidden)
                        else pluralStringResource(R.plurals.thread_hidden, hiddenCount, hiddenCount)
                    )
                }
            }
        }
    }

    actionsFor?.let { m ->
        MessageActionsDialog(
            m,
            onDismiss = { actionsFor = null },
            onCopy = {
                ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("sms", m.body))
                actionsFor = null
            },
            onForward = { actionsFor = null; nav.navigate(Routes.compose(body = m.body)) },
            onShare = {
                actionsFor = null
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.body), null))
            },
            onDetails = { actionsFor = null; details = m },
            onRetry = if (!m.box.isIncoming && (m.delivery == DeliveryStatus.FAILED || m.delivery == DeliveryStatus.UNKNOWN)) {
                { actionsFor = null; retryFor = m }
            } else null,
            onDelete = { actionsFor = null; confirmDeleteMsg = m },
            // V1.7: hides the message in Spam and teaches the smart filter about this sender.
            onMarkSpam = if (m.box.isIncoming && !m.isMms && !m.quarantined) {
                {
                    actionsFor = null
                    app.appScope.launch { app.guard.markSpam(m) }
                    Toast.makeText(ctx, R.string.marked_spam_toast, Toast.LENGTH_SHORT).show()
                }
            } else null,
        )
    }

    details?.let { m ->
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text(stringResource(R.string.msg_details)) },
            text = {
                val sim = sims.firstOrNull { it.subscriptionId == m.subscriptionId }
                Text(buildString {
                    appendLine(stringResource(if (m.box.isIncoming) R.string.detail_from else R.string.detail_to) + ": " + m.address)
                    appendLine(stringResource(R.string.detail_time) + ": " + fullTime(ctx, m.date))
                    appendLine(stringResource(R.string.detail_sim) + ": " + (sim?.let { "${it.shortLabel} · ${it.label}" } ?: if (m.subscriptionId >= 0) "#${m.subscriptionId}" else stringResource(R.string.unknown)))
                    if (!m.box.isIncoming) appendLine(stringResource(R.string.detail_status) + ": " + statusText(ctx, m))
                    if (m.errorCode != 0) appendLine(stringResource(R.string.detail_error) + ": ${m.errorCode}")
                    if (m.quarantined) appendLine(stringResource(R.string.detail_hidden))
                })
            },
            confirmButton = { TextButton({ details = null }) { Text(stringResource(R.string.action_close)) } },
        )
    }

    if (confirmSend) {
        AlertDialog(
            onDismissRequest = { confirmSend = false },
            title = { Text(stringResource(R.string.confirm_send_title)) },
            text = {
                val sim = sims.firstOrNull { it.subscriptionId == sub }
                Text(
                    (if (addresses.size > 1) (if (app.prefs.current.groupMms) pluralStringResource(R.plurals.confirm_send_group_mms, addresses.size, addresses.size) else pluralStringResource(R.plurals.confirm_send_group, addresses.size, addresses.size)) + "\n\n" else "") +
                        stringResource(R.string.confirm_send_to, addresses.joinToString(", ")) +
                        (sim?.let { "\n" + it.shortLabel + " · " + it.label } ?: "") + "\n" + stringResource(R.string.confirm_send_charges)
                )
            },
            confirmButton = { TextButton({ confirmSend = false; sendNow() }) { Text(stringResource(R.string.action_send)) } },
            dismissButton = { TextButton({ confirmSend = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    viewing?.let { uri -> ImageViewer(uri) { viewing = null } }
    retryFor?.let { m ->
        RetryDialog(m, sims, defaultSub = if (m.subscriptionId in activeIds) m.subscriptionId else sub, onDismiss = { retryFor = null }) { chosen ->
            retryFor = null
            scope.launch {
                val r = withContext(Dispatchers.IO) { app.sender.retry(m, chosen) }
                if (r is SendResult.Failed) Toast.makeText(ctx, sendErrorText(ctx, r.error), Toast.LENGTH_LONG).show()
            }
        }
    }

    if (scheduling) ScheduleDialog(onDismiss = { scheduling = false }) { due ->
        scheduling = false
        val body = text
        text = ""
        app.appScope.launch {
            app.scheduler.schedule(threadId, addresses, body, sub, due)
            app.db.setDraft(threadId, null)
        }
        Toast.makeText(ctx, ctx.getString(R.string.scheduled_for, fullTime(ctx, due)), Toast.LENGTH_LONG).show()
    }

    linkAsk?.let { sp ->
        val isUrl = sp.kind == com.smscore.guard.TextLinks.Kind.URL
        fun copy() {
            ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(if (isUrl) "link" else "number", sp.target))
        }
        AlertDialog(
            onDismissRequest = { linkAsk = null },
            title = { Text(stringResource(if (isUrl) R.string.link_title else R.string.phone_title)) },
            text = {
                Column {
                    Text(sp.target, style = MaterialTheme.typography.bodyLarge.forContent(sp.target), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    if (isUrl) Text(stringResource(R.string.link_warning), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (isUrl) TextButton({
                        linkAsk = null
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sp.target)).addCategory(Intent.CATEGORY_BROWSABLE)) }
                            .onFailure { Toast.makeText(ctx, R.string.link_no_app, Toast.LENGTH_LONG).show() }
                    }) { Text(stringResource(R.string.link_open)) }
                    else {
                        TextButton({
                            linkAsk = null
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", sp.target, null))) }
                        }) { Text(stringResource(R.string.action_call)) }
                        TextButton({ linkAsk = null; nav.navigate(Routes.compose(listOf(sp.target))) }) { Text(stringResource(R.string.phone_message)) }
                    }
                    TextButton({ copy(); linkAsk = null; Toast.makeText(ctx, R.string.copied, Toast.LENGTH_SHORT).show() }) { Text(stringResource(R.string.action_copy)) }
                    TextButton({ linkAsk = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        )
    }

    confirmDeleteMsg?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmDeleteMsg = null },
            title = { Text(stringResource(R.string.delete_message_title)) },
            text = { Text(stringResource(R.string.delete_message_body)) },
            confirmButton = {
                TextButton({ confirmDeleteMsg = null; app.appScope.launch { app.trash.deleteMessage(m) } }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ confirmDeleteMsg = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    val namePerson = conversation?.recipients?.singleOrNull()
    if (editingName && namePerson != null) {
        NicknameDialog(namePerson.number, namePerson.nickname, onDismiss = { editingName = false }) { name ->
            editingName = false
            app.appScope.launch {
                app.db.setNickname(com.smscore.app.data.ContactsRepository.nicknameKey(namePerson.number), namePerson.number, name)
            }
        }
    }
    if (confirmSeparate) {
        AlertDialog(
            onDismissRequest = { confirmSeparate = false },
            title = { Text(stringResource(R.string.separate_title)) },
            text = { Text(stringResource(R.string.separate_body, mixed.size)) },
            confirmButton = {
                TextButton({
                    confirmSeparate = false
                    separating = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { app.sms.separateByNumber(threadId, app.db.quarantinedIds()) }.getOrNull()?.also {
                                app.db.audit("separate_thread", "${it.moved} SMS separated into ${it.conversations} conversations")
                                if (!it.complete) app.health.error("separate_failed", "moved ${it.moved}")
                            }
                        }
                        separating = false
                        if (result != null && result.complete) {
                            Toast.makeText(ctx, ctx.getString(R.string.separate_done, result.conversations), Toast.LENGTH_LONG).show()
                            nav.popBackStack()
                        } else {
                            Toast.makeText(ctx, R.string.separate_failed, Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text(stringResource(R.string.action_separate)) }
            },
            dismissButton = { TextButton({ confirmSeparate = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (confirmDeleteThread) {
        AlertDialog(
            onDismissRequest = { confirmDeleteThread = false },
            title = { Text(pluralStringResource(R.plurals.delete_threads_title, 1, 1)) },
            text = { Text(stringResource(R.string.delete_threads_body)) },
            confirmButton = {
                TextButton({
                    confirmDeleteThread = false
                    app.appScope.launch { app.trash.deleteThreads(listOf(threadId)) }
                    nav.popBackStack()
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ confirmDeleteThread = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

fun sendErrorText(ctx: android.content.Context, e: com.smscore.app.sms.SendError): String = ctx.getString(
    when (e) {
        com.smscore.app.sms.SendError.NOT_DEFAULT_APP -> R.string.err_not_default
        com.smscore.app.sms.SendError.EMPTY -> R.string.err_empty
        com.smscore.app.sms.SendError.NO_ACTIVE_SIM -> R.string.err_no_sim
        com.smscore.app.sms.SendError.CHOOSE_SIM -> R.string.err_choose_sim
        com.smscore.app.sms.SendError.SIM_NOT_ACTIVE -> R.string.err_sim_not_active
        com.smscore.app.sms.SendError.STORAGE -> R.string.err_storage
        com.smscore.app.sms.SendError.PLATFORM -> R.string.err_send_generic
        com.smscore.app.sms.SendError.TOO_LARGE -> R.string.err_too_large
    }
)

fun statusText(ctx: android.content.Context, m: Message): String = when (m.delivery) {
    DeliveryStatus.NONE -> ""
    DeliveryStatus.QUEUED -> ctx.getString(R.string.status_sending)
    DeliveryStatus.SENT -> ctx.getString(R.string.status_sent)
    DeliveryStatus.DELIVERED -> ctx.getString(R.string.status_delivered)
    DeliveryStatus.UNKNOWN -> ctx.getString(R.string.status_unknown)
    DeliveryStatus.FAILED ->
        if (m.partsTotal > 1 && m.partsFailed in 1 until m.partsTotal)
            ctx.getString(R.string.status_partial_failed, m.partsFailed, m.partsTotal)
        else ctx.getString(R.string.status_failed)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
    m: Message, sim: SimCard?, onLongClick: () -> Unit, onRetry: () -> Unit, onRestore: () -> Unit,
    onDownload: () -> Unit = {}, onOpenImage: (Uri) -> Unit = {},
    onLink: ((com.smscore.guard.TextLinks.Span) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val incoming = m.box.isIncoming
    val failed = m.delivery == DeliveryStatus.FAILED || m.delivery == DeliveryStatus.UNKNOWN
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).alpha(if (m.quarantined) 0.6f else 1f),
        horizontalAlignment = if (incoming) Alignment.Start else Alignment.End,
    ) {
        Surface(
            color = when {
                failed -> MaterialTheme.colorScheme.errorContainer
                incoming -> MaterialTheme.colorScheme.surfaceContainerHigh
                else -> MaterialTheme.colorScheme.primaryContainer
            },
            shape = RoundedCornerShape(
                topStart = 18.dp, topEnd = 18.dp,
                bottomStart = if (incoming) 4.dp else 18.dp, bottomEnd = if (incoming) 18.dp else 4.dp,
            ),
            modifier = Modifier.widthIn(max = 320.dp).combinedClickable(onClick = { if (failed) onRetry() }, onLongClick = onLongClick),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                m.mmsPending?.let { MmsPendingContent(it, onDownload) }
                m.parts.filter { it.contentType.startsWith("image/") }.forEach { p -> MmsImage(p.uri) { onOpenImage(p.uri) } }
                if (m.body.isNotEmpty()) {
                    // Links and phone numbers are tappable only outside Spam; a tap always asks first.
                    val spans = remember(m.body, onLink != null) { if (onLink != null && !m.quarantined) com.smscore.guard.TextLinks.find(m.body) else emptyList() }
                    if (spans.isEmpty()) Text(m.body, style = MaterialTheme.typography.bodyLarge.forContent(m.body))
                    else {
                        val linkStyle = androidx.compose.ui.text.TextLinkStyles(
                            androidx.compose.ui.text.SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
                        )
                        val annotated = androidx.compose.ui.text.buildAnnotatedString {
                            append(m.body)
                            spans.forEach { sp ->
                                addLink(androidx.compose.ui.text.LinkAnnotation.Clickable(sp.kind.name, linkStyle) { onLink?.invoke(sp) }, sp.start, sp.end)
                            }
                        }
                        Text(annotated, style = MaterialTheme.typography.bodyLarge.forContent(m.body))
                    }
                }
                else if (m.isMms && m.mmsPending == null && m.parts.none { it.contentType.startsWith("image/") }) Text(stringResource(R.string.label_attachment), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            val status = statusText(ctx, m)
            Text(
                shortTime(ctx, m.date) + if (status.isNotEmpty()) " · $status" else "",
                style = MaterialTheme.typography.labelSmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Samsung-style: a tiny SIM icon with the slot number, next to the time.
            if (sim != null) SimBadge(sim, height = 13.dp)
            if (failed) TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
            if (m.quarantined) TextButton(onClick = onRestore) { Text(stringResource(R.string.action_not_spam)) }
        }
    }
}

@Composable
private fun MmsImage(uri: Uri, onClick: () -> Unit = {}) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                // Decode at reduced size to bound memory for large attachments.
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                ctx.contentResolver.openInputStream(uri)?.use { stream: java.io.InputStream -> android.graphics.BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    bmp?.let {
        Image(it, stringResource(R.string.label_attachment),
            Modifier.widthIn(max = 280.dp).heightIn(max = 320.dp).padding(bottom = 6.dp).clickable(onClick = onClick),
            contentScale = ContentScale.Fit)
    }
}

@Composable
internal fun Composer(
    text: String, onText: (String) -> Unit, sims: List<SimCard>, sub: Int, onSub: (Int) -> Unit,
    multiSim: Boolean, sending: Boolean, onSend: () -> Unit,
    attachments: List<Uri> = emptyList(), onAttach: () -> Unit = {}, onRemoveAttachment: (Uri) -> Unit = {},
    onSchedule: () -> Unit = {},
) {
    var simMenu by remember { mutableStateOf(false) }
    var plusMenu by remember { mutableStateOf(false) }
    // Samsung-like composer: no tinted bar, a filled rounded field, round send button.
    // Only the system bars / keyboard insets are added here (no extra blank band).
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding().imePadding().padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)
    ) {
        if (attachments.isNotEmpty()) Row(Modifier.padding(start = 8.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            attachments.forEach { u ->
                Box {
                    AttachmentThumb(u)
                    IconButton(onClick = { onRemoveAttachment(u) }, modifier = Modifier.size(28.dp).align(Alignment.TopEnd)) {
                        Icon(Icons.Default.Close, stringResource(R.string.action_remove), tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Text(stringResource(R.string.mms_will_send), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterVertically))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Box {
                IconButton(onClick = { plusMenu = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Add, stringResource(R.string.action_more_options), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
                }
                DropdownMenu(plusMenu, { plusMenu = false }) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Outlined.Image, null) },
                        text = { Text(stringResource(R.string.action_attach_picture)) },
                        onClick = { plusMenu = false; onAttach() },
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Outlined.Schedule, null) },
                        text = { Text(stringResource(R.string.action_schedule)) },
                        onClick = { plusMenu = false; onSchedule() },
                    )
                }
            }
            Surface(
                color = cardColor, shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    TextField(
                        value = text, onValueChange = onText,
                        placeholder = { Text(stringResource(R.string.compose_hint), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp, max = 180.dp),
                        textStyle = MaterialTheme.typography.bodyLarge.forContent(text),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            disabledContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                        ),
                    )
                    if (multiSim) Box {
                        val current = sims.firstOrNull { it.subscriptionId == sub }
                        TextButton(onClick = { simMenu = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                            if (current != null) SimBadge(current, height = 22.dp) else Text(stringResource(R.string.sim_choose))
                        }
                        DropdownMenu(simMenu, { simMenu = false }) {
                            sims.forEach { s ->
                                DropdownMenuItem(
                                    leadingIcon = { SimBadge(s, height = 18.dp) },
                                    text = { Text(s.label + if (s.isEmbedded) " (eSIM)" else "") },
                                    onClick = { simMenu = false; onSub(s.subscriptionId) },
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.size(6.dp))
            val canSend = (text.isNotBlank() || attachments.isNotEmpty()) && !sending
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .background(if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(enabled = canSend, onClick = onSend),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.action_send),
                    tint = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp))
            }
        }
        if (text.isNotEmpty()) {
            // [message count, code units used, remaining in current part, code unit size]
            val len = remember(text) { runCatching { SmsMessage.calculateLength(text, false) }.getOrNull() }
            if (len != null) Text(
                stringResource(R.string.compose_counter, len[2], len[0]),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 60.dp, top = 2.dp),
            )
        }
    }
}

@Composable
private fun MessageActionsDialog(
    m: Message, onDismiss: () -> Unit, onCopy: () -> Unit, onForward: () -> Unit, onShare: () -> Unit,
    onDetails: () -> Unit, onRetry: (() -> Unit)?, onDelete: () -> Unit, onMarkSpam: (() -> Unit)?,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column {
                Text(m.body, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.forContent(m.body),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                TextButton(onCopy) { Text(stringResource(R.string.action_copy)) }
                TextButton(onForward) { Text(stringResource(R.string.action_forward)) }
                TextButton(onShare) { Text(stringResource(R.string.action_share)) }
                TextButton(onDetails) { Text(stringResource(R.string.msg_details)) }
                if (onRetry != null) TextButton(onRetry) { Text(stringResource(R.string.action_retry)) }
                if (onMarkSpam != null) TextButton(onMarkSpam) { Text(stringResource(R.string.action_mark_spam)) }
                TextButton(onDelete) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun RetryDialog(m: Message, sims: List<SimCard>, defaultSub: Int, onDismiss: () -> Unit, onRetry: (Int) -> Unit) {
    var sub by remember { mutableStateOf(defaultSub) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.retry_title)) },
        text = {
            Column {
                Text(stringResource(R.string.retry_body))
                if (sims.size > 1) sims.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(selected = sub == s.subscriptionId, onClick = { sub = s.subscriptionId })
                        Text("${s.shortLabel} · ${s.label}")
                    }
                }
            }
        },
        confirmButton = { TextButton({ onRetry(sub) }, enabled = sims.size <= 1 || sub >= 0) { Text(stringResource(R.string.action_retry)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private const val MAX_ATTACHMENTS = 3

@Composable
private fun AttachmentThumb(uri: Uri) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
                ctx.contentResolver.openInputStream(uri)?.use { stream: java.io.InputStream -> android.graphics.BitmapFactory.decodeStream(stream, null, o)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    Surface(shape = RoundedCornerShape(10.dp), modifier = Modifier.size(64.dp)) {
        bmp?.let { Image(it, null, contentScale = ContentScale.Crop) }
    }
}

/** Placeholder for an MMS that is announced but not downloaded yet. */
@Composable
private fun MmsPendingContent(p: com.smscore.app.data.MmsPending, onDownload: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.padding(bottom = 4.dp)) {
        Text(stringResource(R.string.mms_title), style = MaterialTheme.typography.titleSmall)
        val size = if (p.sizeBytes > 0) android.text.format.Formatter.formatShortFileSize(ctx, p.sizeBytes) else ""
        Text(
            when {
                p.expired -> stringResource(R.string.mms_expired)
                p.downloading -> stringResource(R.string.mms_downloading)
                p.failed -> stringResource(R.string.mms_failed)
                else -> stringResource(R.string.mms_not_downloaded)
            } + if (size.isNotEmpty()) " · $size" else "",
            style = MaterialTheme.typography.bodySmall,
            color = if (p.failed || p.expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (p.downloading) LinearProgressIndicator(Modifier.padding(top = 6.dp).widthIn(min = 120.dp))
        else if (!p.expired) TextButton(onClick = onDownload) { Text(stringResource(if (p.failed) R.string.action_retry else R.string.mms_download)) }
    }
}

/** Full-screen picture with a Save button (copies the file to a place the user picks). */
@Composable
private fun ImageViewer(uri: Uri, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { target ->
        if (target != null) app.appScope.launch {
            val ok = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { i -> ctx.contentResolver.openOutputStream(target)?.use { o -> i.copyTo(o) } }
            }.isSuccess
            withContext(Dispatchers.Main) { Toast.makeText(ctx, if (ok) R.string.mms_saved else R.string.mms_save_failed, Toast.LENGTH_SHORT).show() }
        }
    }
    val bmp by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { stream: java.io.InputStream -> android.graphics.BitmapFactory.decodeStream(stream)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        text = { bmp?.let { Image(it, stringResource(R.string.label_attachment), Modifier.fillMaxWidth(), contentScale = ContentScale.Fit) } },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.action_close)) } },
        dismissButton = { TextButton({ saver.launch("SMSCore_${System.currentTimeMillis()}.jpg") }) { Text(stringResource(R.string.mms_save)) } },
    )
}
