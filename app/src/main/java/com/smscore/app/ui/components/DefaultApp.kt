package com.smscore.app.ui.components

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.smscore.app.R

val runtimePermissions: List<String> = buildList {
    add(Manifest.permission.READ_SMS)
    add(Manifest.permission.SEND_SMS)
    add(Manifest.permission.RECEIVE_SMS)
    add(Manifest.permission.READ_PHONE_STATE)
    add(Manifest.permission.READ_CONTACTS)
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}

/** Hard-restricted for sideloaded apps on Android 13+ ("restricted settings"). */
val smsPermissions = setOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)

fun Context.openAppInfo() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

fun Context.missingPermissions(): List<String> =
    runtimePermissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

/** Bumps whenever the role or permissions might have changed, so callers re-read them. */
class RoleState { var version by mutableIntStateOf(0) }

/**
 * Shows default-app status and the steps to become the default SMS app.
 * Never changes the default silently: the system role dialog always asks the user.
 * (V1.3: the lab-build warning from the test phase was removed.)
 */
@Composable
fun DefaultAppCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val state = remember { RoleState() }
    var restrictedHelp by remember { mutableStateOf(false) }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        state.version++
        // Android 13+ blocks SMS permissions for apps installed from an APK file
        // ("App was denied access"). If the role did not stick, explain the way out.
        if (!app.isDefaultSmsApp()) restrictedHelp = true
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        state.version++
        val smsDenied = result.filterKeys { it in smsPermissions }.any { !it.value }
        if (smsDenied) restrictedHelp = true
    }

    // Re-check when returning from system settings (the role can change outside the app).
    LifecycleResumeEffect(Unit) {
        state.version++
        onPauseOrDispose { }
    }
    val isDefault = remember(state.version) { app.isDefaultSmsApp() }
    val missing = remember(state.version) { ctx.missingPermissions() }

    if (!isDefault) {
        InfoCard(stringResource(R.string.default_title), stringResource(R.string.default_body), modifier, warning = true) {
            Row(Modifier.padding(top = 12.dp)) {
                Button(onClick = {
                    val rm = ctx.getSystemService(RoleManager::class.java)
                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS)) roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_SMS))
                }) { Text(stringResource(R.string.default_set)) }
            }
            TextButton(onClick = { restrictedHelp = true }) { Text(stringResource(R.string.restricted_link)) }
        }
    } else if (missing.isNotEmpty()) {
        InfoCard(stringResource(R.string.perm_title), stringResource(R.string.perm_body), modifier, warning = true) {
            Row(Modifier.padding(top = 12.dp)) {
                Button(onClick = { permLauncher.launch(missing.toTypedArray()) }) { Text(stringResource(R.string.perm_grant)) }
            }
            TextButton(onClick = { restrictedHelp = true }) { Text(stringResource(R.string.restricted_link)) }
        }
    }

    if (restrictedHelp) {
        AlertDialog(
            onDismissRequest = { restrictedHelp = false },
            title = { Text(stringResource(R.string.restricted_title)) },
            text = { Text(stringResource(R.string.restricted_body)) },
            confirmButton = {
                TextButton(onClick = {
                    restrictedHelp = false
                    ctx.openAppInfo()
                }) { Text(stringResource(R.string.restricted_open)) }
            },
            dismissButton = { TextButton(onClick = { restrictedHelp = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
}

@Composable
fun SwitchBackButton(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    OutlinedButton(
        onClick = { ctx.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
        modifier = modifier,
    ) { Text(stringResource(R.string.default_switch_back)) }
}
