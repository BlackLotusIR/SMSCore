package com.smscore.app.update

import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.smscore.app.R
import com.smscore.app.ui.components.app

/**
 * Checks Bazaar for a newer SMS Core once when the app opens (at most every few hours, not
 * after "Later" for a day, and never if turned off in Settings or Bazaar is not installed),
 * and offers the update in a dialog.
 */
@Composable
fun UpdateCheckOnStart() {
    val ctx = LocalContext.current
    var found by remember { mutableStateOf<UpdateStatus?>(null) }
    LaunchedEffect(Unit) {
        if (AppUpdater.checkedThisProcess) return@LaunchedEffect
        AppUpdater.checkedThisProcess = true
        val now = System.currentTimeMillis()
        if (!UpdatePolicy.shouldCheckOnStart(app.prefs.current.checkUpdates, now, AppUpdater.lastCheckAt(ctx), AppUpdater.snoozedUntil(ctx))) return@LaunchedEffect
        if (!AppUpdater.isBazaarInstalled(ctx)) return@LaunchedEffect
        val status = AppUpdater.check(ctx)
        if (status != UpdateStatus.UNKNOWN) AppUpdater.markChecked(ctx, now)
        if (UpdatePolicy.shouldPrompt(status)) found = status
    }
    found?.let { status ->
        UpdateDialog(status,
            onUpdate = { found = null; startUpdate(ctx, status) },
            onLater = { found = null; AppUpdater.snooze(ctx, System.currentTimeMillis()) })
    }
}

@Composable
fun UpdateDialog(status: UpdateStatus, onUpdate: () -> Unit, onLater: () -> Unit) {
    val downloaded = status == UpdateStatus.DOWNLOADED
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text(stringResource(R.string.update_title)) },
        text = { Text(stringResource(if (downloaded) R.string.update_downloaded_body else R.string.update_available_body)) },
        confirmButton = { TextButton(onUpdate) { Text(stringResource(if (downloaded) R.string.update_install else R.string.update_now)) } },
        dismissButton = { TextButton(onLater) { Text(stringResource(R.string.update_later)) } },
    )
}

/** Downloaded already: finish the install. Otherwise open Bazaar's update flow. */
fun startUpdate(ctx: android.content.Context, status: UpdateStatus) {
    val failed = { Toast.makeText(ctx, R.string.update_open_failed, Toast.LENGTH_LONG).show() }
    if (status == UpdateStatus.DOWNLOADED) AppUpdater.installDownloaded(ctx, failed)
    else if (!AppUpdater.update(ctx)) failed()
}
