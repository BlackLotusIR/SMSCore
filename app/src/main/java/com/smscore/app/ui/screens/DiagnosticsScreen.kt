package com.smscore.app.ui.screens

import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.BuildConfig
import com.smscore.app.R
import com.smscore.app.SmsCoreApp
import com.smscore.app.data.Health
import com.smscore.app.ui.components.InfoCard
import com.smscore.app.ui.components.SectionHeader
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.fullTime
import com.smscore.app.ui.components.live
import com.smscore.app.ui.components.missingPermissions
import com.smscore.app.ui.components.openAppInfo
import com.smscore.app.ui.components.runtimePermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Diag(
    val isDefault: Boolean,
    val missing: List<String>,
    val notificationsOn: Boolean,
    val sims: List<String>,
    val counters: List<Pair<String, Int>>,
    val perSim: Map<String, Int>,
    val pendingSms: Int,
    val pendingMms: Int,
    val unreadable: Int,
    val quarantined: Int,
    val lastError: String?,
    val lastErrorTime: Long,
    val lastActivity: Long,
    val audit: List<String>,
    val batteryUnrestricted: Boolean,
    val backgroundRestricted: Boolean,
    val standbyBucket: String,
    val lockedWaiting: Int,
) {
    /** Healthy only when nothing critical is unresolved. */
    val healthy get() = isDefault && missing.isEmpty() && notificationsOn && pendingSms == 0 && pendingMms == 0 && unreadable == 0 &&
        !backgroundRestricted
}

private fun collect(ctx: android.content.Context): Diag {
    val a = SmsCoreApp.instance
    val pending = a.recovery.pending()
    val pm = ctx.getSystemService(android.os.PowerManager::class.java)
    val am = ctx.getSystemService(android.app.ActivityManager::class.java)
    val usm = ctx.getSystemService(android.app.usage.UsageStatsManager::class.java)
    val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
    return Diag(
        isDefault = a.isDefaultSmsApp(),
        missing = ctx.missingPermissions(),
        notificationsOn = nm?.areNotificationsEnabled() == true,
        sims = a.sms.simCards().map { "${it.shortLabel} · ${it.label} · id ${it.subscriptionId}" + if (it.isEmbedded) " · eSIM" else "" },
        counters = Health.KEYS.map { it to a.health.get(it) },
        perSim = a.health.allPerSim(),
        pendingSms = pending.count { it.kind == "SMS" },
        pendingMms = pending.count { it.kind != "SMS" },
        unreadable = a.recovery.unreadableCount(),
        quarantined = a.db.quarantineCount(),
        lastError = a.health.lastError(),
        lastErrorTime = a.health.lastErrorTime(),
        lastActivity = a.health.lastActivity(),
        audit = a.db.auditLog(30).map { "${it.kind}: ${it.detail}" },
        batteryUnrestricted = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true,
        backgroundRestricted = am?.isBackgroundRestricted == true,
        standbyBucket = bucketName(usm?.appStandbyBucket ?: -1),
        lockedWaiting = com.smscore.app.sms.DirectBoot.savedIds(ctx).size,
    )
}

private fun bucketName(b: Int): String = when (b) {
    android.app.usage.UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "active"
    android.app.usage.UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "working set"
    android.app.usage.UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "frequent"
    android.app.usage.UsageStatsManager.STANDBY_BUCKET_RARE -> "rare"
    45 -> "restricted"
    else -> "unknown ($b)"
}

/** Sanitized report: counters and states only, never message text or phone numbers. */
private fun report(ctx: android.content.Context, d: Diag, selfTest: List<com.smscore.app.data.SelfTest.Check>?): String = buildString {
    appendLine("SMS Core diagnostics")
    appendLine("App ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), ${BuildConfig.BUILD_TYPE}")
    appendLine("Device ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
    appendLine("Generated ${fullTime(ctx, System.currentTimeMillis())}")
    appendLine("Default SMS app: ${d.isDefault}")
    appendLine("Missing permissions: ${d.missing.joinToString { it.substringAfterLast('.') }.ifEmpty { "none" }}")
    appendLine("Notifications enabled: ${d.notificationsOn}")
    appendLine("Active SIMs: ${d.sims.size}")
    appendLine("Pending recovery: SMS ${d.pendingSms}, MMS payloads ${d.pendingMms}, unreadable ${d.unreadable}")
    appendLine("Hidden by Guard: ${d.quarantined}")
    appendLine("In Trash: " + runCatching { app.db.trashCount() }.getOrDefault(-1))
    appendLine("Last backup: " + (app.backup.lastBackup()?.let { "${fullTime(ctx, it.time)}, ${it.messages} SMS, verified ${it.verified}" } ?: "none"))
    appendLine("Saved before unlock, waiting for Guard: ${d.lockedWaiting}")
    appendLine("Battery: ${if (d.batteryUnrestricted) "unrestricted" else "optimized"}, background restricted: ${d.backgroundRestricted}, standby bucket: ${d.standbyBucket}")
    d.counters.forEach { (k, v) -> appendLine("$k: $v") }
    d.perSim.forEach { (k, v) -> appendLine("$k: $v") }
    appendLine("Last error: ${d.lastError ?: "none"}")
    SmsCoreApp.instance.health.lastCrash()?.let { appendLine("Last crash: $it · ${fullTime(ctx, SmsCoreApp.instance.health.lastCrashTime())}") }
    if (selfTest != null) {
        appendLine("Self-test: ${selfTest.count { it.ok }}/${selfTest.size} passed")
        selfTest.forEach { appendLine("  ${if (it.ok) "PASS" else "FAIL"} ${it.name}: ${it.detail}") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val d by live<Diag?>(null) { collect(ctx) }
    var selfTest by remember { mutableStateOf<List<com.smscore.app.data.SelfTest.Check>?>(null) }
    var testing by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_diagnostics)) },
                navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
            )
        },
    ) { padding ->
        val x = d ?: return@Scaffold
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            InfoCard(
                stringResource(if (x.healthy) R.string.diag_ok_title else R.string.diag_attention_title),
                stringResource(R.string.diag_scope_note),
                warning = !x.healthy,
            )
            SectionHeader(stringResource(R.string.diag_status))
            Line(stringResource(R.string.diag_role), stringResource(if (x.isDefault) R.string.yes else R.string.no))
            runtimePermissions.forEach { p -> Line(p.substringAfterLast('.'), stringResource(if (p in x.missing) R.string.diag_not_granted else R.string.diag_granted)) }
            Line(stringResource(R.string.diag_notifications), stringResource(if (x.notificationsOn) R.string.yes else R.string.no))
            Line(stringResource(R.string.diag_last_activity), if (x.lastActivity > 0) fullTime(ctx, x.lastActivity) else "—")
            Line(stringResource(R.string.diag_last_error), x.lastError?.let { it + " · " + fullTime(ctx, x.lastErrorTime) } ?: "—")

            SectionHeader(stringResource(R.string.diag_selftest))
            Text(stringResource(R.string.diag_selftest_desc), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
            selfTest?.forEach { c ->
                Line((if (c.ok) "✓ " else "✗ ") + c.name, c.detail)
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Button(enabled = !testing, onClick = {
                    testing = true
                    scope.launch {
                        selfTest = withContext(Dispatchers.IO) { com.smscore.app.data.SelfTest.run(SmsCoreApp.instance) }
                        testing = false
                    }
                }) { Text(stringResource(if (testing) R.string.diag_selftest_running else R.string.diag_selftest_run)) }
            }

            SectionHeader(stringResource(R.string.settings_sims))
            if (x.sims.isEmpty()) Line(stringResource(R.string.err_no_sim), "")
            x.sims.forEach { Line(it, "") }
            x.perSim.forEach { (k, v) -> Line(k.replace('_', ' '), "$v") }

            SectionHeader(stringResource(R.string.diag_recovery))
            Line(stringResource(R.string.diag_pending_sms), "${x.pendingSms}")
            Line(stringResource(R.string.diag_pending_mms), "${x.pendingMms}")
            if (x.unreadable > 0) Line(stringResource(R.string.diag_unreadable), "${x.unreadable}")
            if (x.pendingSms > 0 || x.pendingMms > 0) Text(stringResource(R.string.diag_recovery_warning),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Button(onClick = {
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { app.recovery.reconcile(manual = true) }
                        Toast.makeText(ctx, ctx.getString(R.string.diag_retry_result, r.recovered, r.reconciled, r.failed, r.waiting), Toast.LENGTH_LONG).show()
                    }
                }) { Text(stringResource(R.string.diag_retry)) }
            }

            SectionHeader(stringResource(R.string.diag_background))
            Line(stringResource(R.string.diag_battery), stringResource(if (x.batteryUnrestricted) R.string.diag_battery_unrestricted else R.string.diag_battery_optimized))
            Line(stringResource(R.string.diag_bg_restricted), stringResource(if (x.backgroundRestricted) R.string.yes else R.string.no))
            Line(stringResource(R.string.diag_standby), x.standbyBucket)
            Line(stringResource(R.string.diag_locked_waiting), "${x.lockedWaiting}")
            if (x.backgroundRestricted || x.standbyBucket == "restricted") Text(stringResource(R.string.diag_background_warning),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
            Text(stringResource(R.string.diag_background_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
            OutlinedButton(
                onClick = { ctx.openAppInfo() },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text(stringResource(R.string.diag_open_app_info)) }

            SectionHeader(stringResource(R.string.diag_counters))
            x.counters.forEach { (k, v) -> Line(k.replace('_', ' '), "$v") }
            Line(stringResource(R.string.diag_hidden), "${x.quarantined}")

            if (x.audit.isNotEmpty()) {
                SectionHeader(stringResource(R.string.diag_audit))
                x.audit.forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) }
            }

            OutlinedButton(
                onClick = {
                    val text = report(ctx, x, selfTest)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                },
                modifier = Modifier.padding(16.dp),
            ) { Text(stringResource(R.string.diag_share)) }
            Text(stringResource(R.string.diag_share_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    // Both sides are weighted: a long value (e.g. the last error) used to squeeze the label to
    // zero width, which then wrapped one letter per line and left a tall blank area (V0.8 report).
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f, fill = false).padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}
