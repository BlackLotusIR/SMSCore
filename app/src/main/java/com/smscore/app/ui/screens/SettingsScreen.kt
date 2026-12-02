package com.smscore.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.BuildConfig
import com.smscore.app.R
import com.smscore.app.ui.components.CardGroup
import com.smscore.app.ui.components.CardLabel
import com.smscore.app.ui.components.CardRow
import com.smscore.app.ui.components.LargeTitleList
import com.smscore.app.data.NotificationPreview
import com.smscore.app.data.SimCard
import com.smscore.app.data.ThemeMode
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.DefaultAppCard
import com.smscore.app.ui.components.SectionHeader
import com.smscore.app.ui.components.SwitchBackButton
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live
import com.smscore.app.update.AppUpdater
import com.smscore.app.update.AutoUpdateStatus
import com.smscore.app.update.UpdateDialog
import com.smscore.app.update.UpdatePolicy
import com.smscore.app.update.UpdateStatus
import com.smscore.app.update.startUpdate
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val s by live(app.prefs.current) { app.prefs.current }
    val sims by live(emptyList<SimCard>()) { app.sms.simCards() }
    val isDefault by live(app.isDefaultSmsApp()) { app.isDefaultSmsApp() }

    LargeTitleList(title = stringResource(R.string.tab_settings), onBack = { nav.popBackStack() }, bottomSpace = 32.dp) {
        item { DefaultAppCard() }
        item {
            CardLabel(stringResource(R.string.settings_default_app))
            CardGroup {
                CardRow(stringResource(if (isDefault) R.string.settings_is_default else R.string.settings_not_default), stringResource(R.string.settings_switch_back_desc))
                SwitchBackButton(Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
        }
        item {
            CardLabel(stringResource(R.string.settings_sims))
            CardGroup {
                if (sims.isEmpty()) CardRow(stringResource(R.string.err_no_sim))
                sims.forEach { CardRow("${it.shortLabel} · ${it.label}" + if (it.isEmbedded) " · eSIM" else "") }
                Text(stringResource(R.string.settings_sims_desc), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
        }
        item {
            CardLabel(stringResource(R.string.settings_sending))
            CardGroup {
                ToggleRow(stringResource(R.string.settings_confirm_send), stringResource(R.string.settings_confirm_send_desc), s.confirmBeforeSend) { on ->
                    app.prefs.update { it.copy(confirmBeforeSend = on) }
                }
                ToggleRow(stringResource(R.string.settings_delivery_reports), stringResource(R.string.settings_delivery_reports_desc), s.deliveryReports) { on ->
                    app.prefs.update { it.copy(deliveryReports = on) }
                }
            }
        }
        item {
            CardLabel(stringResource(R.string.settings_mms))
            CardGroup {
                ToggleRow(stringResource(R.string.settings_mms_auto), stringResource(R.string.settings_mms_auto_desc), s.autoDownloadMms) { on ->
                    app.prefs.update { it.copy(autoDownloadMms = on) }
                }
                ToggleRow(stringResource(R.string.settings_group_mms), stringResource(R.string.settings_group_mms_desc), s.groupMms) { on ->
                    app.prefs.update { it.copy(groupMms = on) }
                }
            }
        }
        item {
            CardLabel(stringResource(R.string.settings_privacy))
            CardGroup {
                ToggleRow(stringResource(R.string.settings_app_lock), stringResource(R.string.settings_app_lock_desc), s.appLock) { on ->
                    if (!on) app.prefs.update { it.copy(appLock = false) }
                    else {
                        val km = ctx.getSystemService(android.app.KeyguardManager::class.java)
                        if (km?.isDeviceSecure != true) android.widget.Toast.makeText(ctx, R.string.settings_app_lock_no_screen_lock, android.widget.Toast.LENGTH_LONG).show()
                        else (ctx as? com.smscore.app.MainActivity)?.authenticate { ok ->
                            if (ok) app.prefs.update { it.copy(appLock = true) }
                            else android.widget.Toast.makeText(ctx, R.string.settings_app_lock_failed, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
                if (s.appLock) {
                    Text(stringResource(R.string.settings_lock_after), style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp))
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        com.smscore.app.data.LOCK_CHOICES.forEach { secs ->
                            FilterChip(s.lockAfterSeconds == secs, { app.prefs.update { it.copy(lockAfterSeconds = secs) } }, label = {
                                Text(if (secs < 60) stringResource(R.string.lock_after_seconds, secs) else stringResource(R.string.lock_after_minutes, secs / 60))
                            })
                        }
                    }
                }
            }
        }
        item {
            CardLabel(stringResource(R.string.settings_notifications))
            CardGroup {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NotificationPreview.entries.forEach { p ->
                        FilterChip(s.preview == p, { app.prefs.update { it.copy(preview = p) } }, label = {
                            Text(stringResource(when (p) {
                                NotificationPreview.FULL -> R.string.preview_full
                                NotificationPreview.SENDER_ONLY -> R.string.preview_sender
                                NotificationPreview.HIDDEN -> R.string.preview_hidden
                            }))
                        })
                    }
                }
                Text(stringResource(R.string.settings_lockscreen_desc), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                SettingLink(stringResource(R.string.settings_system_notifications)) {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                }
            }
        }
        item {
            CardLabel(stringResource(R.string.settings_appearance))
            CardGroup {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemeMode.entries.forEach { m ->
                        FilterChip(s.themeMode == m, { app.prefs.update { it.copy(themeMode = m) } }, label = {
                            Text(stringResource(when (m) {
                                ThemeMode.SYSTEM -> R.string.theme_system
                                ThemeMode.LIGHT -> R.string.theme_light
                                ThemeMode.DARK -> R.string.theme_dark
                            }))
                        })
                    }
                }
                if (Build.VERSION.SDK_INT >= 31) ToggleRow(stringResource(R.string.settings_dynamic_color), null, s.dynamicColor) { on ->
                    app.prefs.update { it.copy(dynamicColor = on) }
                }
                SettingLink(stringResource(R.string.settings_language)) {
                    val i = if (Build.VERSION.SDK_INT >= 33) Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                    else Intent(Settings.ACTION_LOCALE_SETTINGS)
                    ctx.startActivity(i)
                }
            }
        }
        item { UpdatesCard(s.checkUpdates) }
        item {
            CardLabel(stringResource(R.string.settings_advanced))
            CardGroup {
                SettingLink(stringResource(R.string.title_backup)) { nav.navigate(Routes.BACKUP) }
                SettingLink(stringResource(R.string.title_audit)) { nav.navigate(Routes.AUDIT) }
                SettingLink(stringResource(R.string.title_diagnostics)) { nav.navigate(Routes.DIAGNOSTICS) }
            }
            Text(
                stringResource(R.string.settings_about, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(20.dp),
            )
        }
    }
}

/** In-app updates through Bazaar. Only shows the update controls when Bazaar is installed. */
@Composable
private fun UpdatesCard(checkOnStart: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasBazaar = remember { AppUpdater.isBazaarInstalled(ctx) }
    var checking by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<UpdateStatus?>(null) }
    var auto by remember { mutableStateOf<AutoUpdateStatus?>(null) }
    // Re-read when the screen comes back, e.g. after turning on auto-update in Bazaar.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(hasBazaar) {
        if (!hasBazaar) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { auto = AppUpdater.autoUpdateStatus(ctx) }
    }

    CardLabel(stringResource(R.string.settings_updates))
    CardGroup {
        if (!hasBazaar) {
            CardRow(stringResource(R.string.settings_updates_no_bazaar), stringResource(R.string.settings_updates_desc))
        } else {
            SettingLink(stringResource(if (checking) R.string.settings_update_checking else R.string.settings_update_check)) {
                if (checking) return@SettingLink
                checking = true
                scope.launch {
                    val st = AppUpdater.check(ctx)
                    checking = false
                    if (UpdatePolicy.shouldPrompt(st)) found = st
                    else android.widget.Toast.makeText(ctx, when (st) {
                        UpdateStatus.UP_TO_DATE -> R.string.update_up_to_date
                        UpdateStatus.NO_BAZAAR -> R.string.settings_updates_no_bazaar
                        else -> R.string.update_check_failed
                    }, android.widget.Toast.LENGTH_LONG).show()
                }
            }
            ToggleRow(stringResource(R.string.settings_update_on_start), stringResource(R.string.settings_updates_desc), checkOnStart) { on ->
                app.prefs.update { it.copy(checkUpdates = on) }
            }
            when (auto) {
                AutoUpdateStatus.ENABLED -> CardRow(stringResource(R.string.settings_auto_update), stringResource(R.string.settings_auto_update_on))
                AutoUpdateStatus.DISABLED -> SettingLink(stringResource(R.string.settings_auto_update_enable)) {
                    if (!AppUpdater.enableAutoUpdate(ctx)) android.widget.Toast.makeText(ctx, R.string.update_open_failed, android.widget.Toast.LENGTH_LONG).show()
                }
                AutoUpdateStatus.NOT_SUPPORTED -> CardRow(stringResource(R.string.settings_auto_update), stringResource(R.string.settings_auto_update_unsupported))
                null -> Unit
            }
        }
    }
    found?.let { st -> UpdateDialog(st, onUpdate = { found = null; startUpdate(ctx, st) }, onLater = { found = null }) }
}

@Composable
fun SettingLink(title: String, onClick: () -> Unit) {
    Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp))
}
