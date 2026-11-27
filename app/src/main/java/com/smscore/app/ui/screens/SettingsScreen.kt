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
import com.smscore.app.data.NotificationPreview
import com.smscore.app.data.SimCard
import com.smscore.app.data.ThemeMode
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.DefaultAppCard
import com.smscore.app.ui.components.SectionHeader
import com.smscore.app.ui.components.SwitchBackButton
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val s by live(app.prefs.current) { app.prefs.current }
    val sims by live(emptyList<SimCard>()) { app.sms.simCards() }
    val isDefault by live(app.isDefaultSmsApp()) { app.isDefaultSmsApp() }

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.tab_settings)) }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            DefaultAppCard()
            SectionHeader(stringResource(R.string.settings_default_app))
            Text(
                stringResource(if (isDefault) R.string.settings_is_default else R.string.settings_not_default),
                Modifier.padding(horizontal = 16.dp),
            )
            Text(stringResource(R.string.settings_switch_back_desc), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            SwitchBackButton(Modifier.padding(horizontal = 16.dp))

            SectionHeader(stringResource(R.string.settings_sims))
            if (sims.isEmpty()) Text(stringResource(R.string.err_no_sim), Modifier.padding(horizontal = 16.dp))
            sims.forEach {
                Text("${it.shortLabel} · ${it.label}" + if (it.isEmbedded) " · eSIM" else "", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Text(stringResource(R.string.settings_sims_desc), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

            SectionHeader(stringResource(R.string.settings_sending))
            ToggleRow(stringResource(R.string.settings_confirm_send), stringResource(R.string.settings_confirm_send_desc), s.confirmBeforeSend) { on ->
                app.prefs.update { it.copy(confirmBeforeSend = on) }
            }
            ToggleRow(stringResource(R.string.settings_delivery_reports), stringResource(R.string.settings_delivery_reports_desc), s.deliveryReports) { on ->
                app.prefs.update { it.copy(deliveryReports = on) }
            }

            SectionHeader(stringResource(R.string.settings_mms))
            ToggleRow(stringResource(R.string.settings_mms_auto), stringResource(R.string.settings_mms_auto_desc), s.autoDownloadMms) { on ->
                app.prefs.update { it.copy(autoDownloadMms = on) }
            }
            ToggleRow(stringResource(R.string.settings_group_mms), stringResource(R.string.settings_group_mms_desc), s.groupMms) { on ->
                app.prefs.update { it.copy(groupMms = on) }
            }

            SectionHeader(stringResource(R.string.settings_notifications))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            SettingLink(stringResource(R.string.settings_system_notifications)) {
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }

            SectionHeader(stringResource(R.string.settings_appearance))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

            SectionHeader(stringResource(R.string.settings_advanced))
            SettingLink(stringResource(R.string.title_backup)) { nav.navigate(Routes.BACKUP) }
            SettingLink(stringResource(R.string.title_diagnostics)) { nav.navigate(Routes.DIAGNOSTICS) }
            Text(
                stringResource(R.string.settings_about, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
fun SettingLink(title: String, onClick: () -> Unit) {
    Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp))
}
