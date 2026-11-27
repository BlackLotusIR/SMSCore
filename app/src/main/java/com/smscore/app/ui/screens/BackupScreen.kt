package com.smscore.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.BackupRepository
import com.smscore.app.ui.components.InfoCard
import com.smscore.app.ui.components.SectionHeader
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.fullTime
import com.smscore.backup.BackupCodec
import com.smscore.backup.BackupException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed class BackupUi {
    data object Idle : BackupUi()
    data class AskNewPassword(val error: Int? = null) : BackupUi()
    data class AskPassword(val source: Uri, val error: Int? = null) : BackupUi()
    data class Busy(val label: Int, val progress: String = "") : BackupUi()
    data class Created(val r: BackupRepository.BackupResult) : BackupUi()
    data class Preview(val p: BackupRepository.Preview) : BackupUi()
    data class Restored(val r: BackupRepository.RestoreResult) : BackupUi()
    data class Failed(val message: Int) : BackupUi()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ui by remember { mutableStateOf<BackupUi>(BackupUi.Idle) }
    var pendingPassword by remember { mutableStateOf<CharArray?>(null) }
    var refresh by remember { mutableStateOf(0) }
    val last = remember(refresh) { app.backup.lastBackup() }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupRepository.MIME)) { uri ->
        val pw = pendingPassword
        pendingPassword = null
        if (uri == null || pw == null) { pw?.fill(' '); ui = BackupUi.Idle; return@rememberLauncherForActivityResult }
        ui = BackupUi.Busy(R.string.backup_working)
        scope.launch {
            ui = try {
                val r = withContext(Dispatchers.IO) { app.backup.createBackup(uri, pw) }
                BackupUi.Created(r)
            } catch (e: Exception) {
                BackupUi.Failed(R.string.backup_failed)
            } finally {
                pw.fill(' ')
                refresh++
            }
        }
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        ui = if (uri == null) BackupUi.Idle else BackupUi.AskPassword(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_backup)) },
                navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            InfoCard(stringResource(R.string.backup_intro_title), stringResource(R.string.backup_intro_body))

            SectionHeader(stringResource(R.string.backup_create))
            Text(
                last?.let {
                    stringResource(
                        if (it.verified) R.string.backup_last_verified else R.string.backup_last_unverified,
                        fullTime(ctx, it.time), it.messages,
                    )
                } ?: stringResource(R.string.backup_never),
                style = MaterialTheme.typography.bodyMedium,
                color = if (last?.verified == true) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Button(onClick = { ui = BackupUi.AskNewPassword() }, modifier = Modifier.padding(16.dp)) {
                Text(stringResource(R.string.backup_create_button))
            }

            SectionHeader(stringResource(R.string.backup_restore))
            Text(stringResource(R.string.backup_restore_desc), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp))
            OutlinedButton(onClick = { openDoc.launch(arrayOf("*/*")) }, modifier = Modifier.padding(16.dp)) {
                Text(stringResource(R.string.backup_restore_button))
            }
            Text(stringResource(R.string.backup_mms_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }

    when (val s = ui) {
        BackupUi.Idle -> Unit
        is BackupUi.AskNewPassword -> PasswordDialog(
            title = stringResource(R.string.backup_set_password),
            note = stringResource(R.string.backup_password_note, BackupCodec.MIN_PASSWORD_LENGTH),
            confirm = true, error = s.error,
            onDismiss = { ui = BackupUi.Idle },
        ) { pw, again ->
            when {
                pw.size < BackupCodec.MIN_PASSWORD_LENGTH -> ui = BackupUi.AskNewPassword(R.string.backup_password_short)
                !pw.contentEquals(again) -> ui = BackupUi.AskNewPassword(R.string.backup_password_mismatch)
                else -> {
                    again.fill(' ')
                    pendingPassword = pw
                    ui = BackupUi.Busy(R.string.backup_choose_file)
                    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    createDoc.launch("SMSCore_backup_$day.${BackupRepository.EXTENSION}")
                }
            }
        }
        is BackupUi.AskPassword -> PasswordDialog(
            title = stringResource(R.string.backup_enter_password), note = null, confirm = false, error = s.error,
            onDismiss = { ui = BackupUi.Idle },
        ) { pw, _ ->
            ui = BackupUi.Busy(R.string.backup_reading)
            scope.launch {
                ui = try {
                    BackupUi.Preview(withContext(Dispatchers.IO) { app.backup.preview(s.source, pw) })
                } catch (e: BackupException) {
                    when (e.reason) {
                        BackupException.Reason.WRONG_PASSWORD_OR_DAMAGED -> BackupUi.AskPassword(s.source, R.string.backup_wrong_password)
                        BackupException.Reason.NOT_A_BACKUP -> BackupUi.Failed(R.string.backup_not_a_backup)
                        BackupException.Reason.UNSUPPORTED_VERSION -> BackupUi.Failed(R.string.backup_unsupported)
                        BackupException.Reason.DAMAGED -> BackupUi.Failed(R.string.backup_damaged)
                    }
                } catch (e: Exception) {
                    BackupUi.Failed(R.string.backup_read_failed)
                } finally {
                    pw.fill(' ')
                }
            }
        }
        is BackupUi.Busy -> AlertDialog(
            onDismissRequest = {},
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator()
                    Text(stringResource(s.label) + if (s.progress.isNotEmpty()) "\n${s.progress}" else "")
                }
            },
            confirmButton = {},
        )
        is BackupUi.Created -> ResultDialog(
            title = stringResource(if (s.r.verified) R.string.backup_done_title else R.string.backup_unverified_title),
            body = stringResource(if (s.r.verified) R.string.backup_done_body else R.string.backup_unverified_body, s.r.messages, s.r.rules) +
                if (s.r.skippedMms > 0) "\n\n" + stringResource(R.string.backup_mms_skipped, s.r.skippedMms) else "",
        ) { ui = BackupUi.Idle }
        is BackupUi.Preview -> RestorePreviewDialog(s.p, onDismiss = { ui = BackupUi.Idle }) { restoreSettings ->
            ui = BackupUi.Busy(R.string.backup_restoring)
            scope.launch {
                ui = try {
                    val r = withContext(Dispatchers.IO) {
                        app.backup.restore(s.p, restoreSettings) { done, total ->
                            ui = BackupUi.Busy(R.string.backup_restoring, "$done / $total")
                        }
                    }
                    BackupUi.Restored(r)
                } catch (e: Exception) {
                    BackupUi.Failed(R.string.backup_restore_failed)
                }
            }
        }
        is BackupUi.Restored -> ResultDialog(
            title = stringResource(R.string.backup_restored_title),
            body = stringResource(R.string.backup_restored_body, s.r.added, s.r.alreadyPresent, s.r.failed, s.r.rulesAdded) +
                if (s.r.settingsRestored) "\n" + stringResource(R.string.backup_restored_settings) else "",
        ) { ui = BackupUi.Idle }
        is BackupUi.Failed -> ResultDialog(stringResource(R.string.backup_error_title), stringResource(s.message)) { ui = BackupUi.Idle }
    }
}

@Composable
private fun PasswordDialog(
    title: String, note: String?, confirm: Boolean, error: Int?,
    onDismiss: () -> Unit, onOk: (CharArray, CharArray) -> Unit,
) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(a, { a = it }, label = { Text(stringResource(R.string.backup_password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                if (confirm) OutlinedTextField(b, { b = it }, label = { Text(stringResource(R.string.backup_password_again)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val pa = a.toCharArray(); val pb = b.toCharArray()
                a = ""; b = ""
                onOk(pa, pb)
            }, enabled = a.isNotEmpty()) { Text(stringResource(R.string.action_continue)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun RestorePreviewDialog(p: BackupRepository.Preview, onDismiss: () -> Unit, onRestore: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var settings by remember { mutableStateOf(false) }
    val isDefault = remember { app.isDefaultSmsApp() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.backup_preview_made, fullTime(ctx, p.content.createdAt), p.content.appVersion))
                Text(stringResource(R.string.backup_preview_counts, p.plan.total, p.plan.toInsert.size, p.plan.alreadyPresent))
                Text(stringResource(R.string.backup_preview_hidden, p.plan.toInsert.count { it.hidden }))
                Text(stringResource(R.string.backup_preview_rules, p.newRules.size))
                if (p.content.skippedMms > 0) Text(stringResource(R.string.backup_mms_skipped, p.content.skippedMms),
                    style = MaterialTheme.typography.bodySmall)
                if (p.hasSettings) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(settings, { settings = it })
                    Text(stringResource(R.string.backup_preview_settings))
                }
                Text(stringResource(R.string.backup_preview_safe), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!isDefault) Text(stringResource(R.string.backup_needs_default), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton({ onRestore(settings) }, enabled = isDefault && (p.plan.toInsert.isNotEmpty() || p.newRules.isNotEmpty() || settings)) {
                Text(stringResource(R.string.backup_restore_confirm))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun ResultDialog(title: String, body: String, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.action_close)) } },
    )
}
