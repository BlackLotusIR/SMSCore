package com.smscore.app.update

import android.content.Context
import android.content.pm.PackageManager
import com.farsitel.bazaar.updater.AutoUpdateState
import com.farsitel.bazaar.updater.BazaarAutoUpdater
import com.farsitel.bazaar.updater.BazaarIsNotInstalledException
import com.farsitel.bazaar.updater.BazaarIsNotUpdate
import com.farsitel.bazaar.updater.BazaarUpdater
import com.farsitel.bazaar.updater.InstallDownloadedUpdateException
import com.farsitel.bazaar.updater.NewVersionState
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * in-app updates through Cafe Bazaar's BazaarUpdater SDK.
 *
 * SMS Core still has no INTERNET permission: the SDK only talks to the Bazaar app on the
 * phone (a bound service and deep links), and Bazaar does any downloading. When Bazaar is
 * not installed every call here answers [UpdateStatus.NO_BAZAAR] and nothing is shown.
 *
 * Pass an Activity as the context: the update and install screens are opened on top of it,
 * and the SDK ties its callbacks to the Activity's lifecycle.
 */
object AppUpdater {
    const val BAZAAR_PACKAGE = "com.farsitel.bazaar"
    private const val TIMEOUT_MS = 15_000L

    /** Set once a start-up check ran in this process, so a rotation does not check again. */
    @Volatile var checkedThisProcess = false

    fun isBazaarInstalled(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(BAZAAR_PACKAGE, 0); true
    } catch (e: PackageManager.NameNotFoundException) { false }

    /** Asks Bazaar whether a newer SMS Core exists. Never throws. */
    suspend fun check(ctx: Context): UpdateStatus {
        if (!isBazaarInstalled(ctx)) return UpdateStatus.NO_BAZAAR
        val state = withTimeoutOrNull(TIMEOUT_MS) { newVersionState(ctx) } ?: return UpdateStatus.UNKNOWN
        return state
    }

    private suspend fun newVersionState(ctx: Context): UpdateStatus = suspendCancellableCoroutine { cont ->
        val done = AtomicBoolean(false)
        fun finish(s: UpdateStatus) { if (done.compareAndSet(false, true) && cont.isActive) cont.resume(s) }
        runCatching {
            BazaarUpdater.getNewVersionState(ctx) { result ->
                val error = result.getError()
                when {
                    // Bazaar older than 30.1.0 cannot report the downloaded state: use the older check.
                    error is BazaarIsNotUpdate -> legacyState(ctx) { finish(it) }
                    error is BazaarIsNotInstalledException -> finish(UpdateStatus.NO_BAZAAR)
                    else -> finish(map(result.getState()))
                }
            }
        }.onFailure { finish(UpdateStatus.UNKNOWN) }
    }

    private fun legacyState(ctx: Context, onDone: (UpdateStatus) -> Unit) {
        runCatching {
            BazaarUpdater.getLastUpdateState(ctx) { r ->
                onDone(when {
                    r.isUpdateNeeded() -> UpdateStatus.AVAILABLE
                    r.isAlreadyUpdated() -> UpdateStatus.UP_TO_DATE
                    r.getError() is BazaarIsNotInstalledException -> UpdateStatus.NO_BAZAAR
                    else -> UpdateStatus.UNKNOWN
                })
            }
        }.onFailure { onDone(UpdateStatus.UNKNOWN) }
    }

    private fun map(s: NewVersionState): UpdateStatus = when (s) {
        NewVersionState.NEW_VERSION_DOWNLOADED -> UpdateStatus.DOWNLOADED
        NewVersionState.NEW_VERSION_AVAILABLE -> UpdateStatus.AVAILABLE
        NewVersionState.NO_NEW_VERSION -> UpdateStatus.UP_TO_DATE
        NewVersionState.UNKNOWN -> UpdateStatus.UNKNOWN
    }

    /** Opens Bazaar's update flow for SMS Core. Returns false if it could not be opened. */
    fun update(ctx: Context): Boolean {
        if (!isBazaarInstalled(ctx)) return false
        return runCatching { BazaarUpdater.updateApplication(ctx) }.isSuccess
    }

    /**
     * Finishes an update Bazaar downloaded but could not install (seen on some Xiaomi phones).
     * Call while SMS Core is on screen. If Bazaar refuses the download it holds, falls back to
     * the normal update flow. [onFailed] runs when nothing could be opened.
     */
    fun installDownloaded(ctx: Context, onFailed: () -> Unit) {
        runCatching {
            BazaarUpdater.installDownloadedUpdate(ctx) { result ->
                if (result.isSuccess()) return@installDownloadedUpdate
                if (result.getError() is InstallDownloadedUpdateException) { if (!update(ctx)) onFailed() }
                else onFailed()
            }
        }.onFailure { if (!update(ctx)) onFailed() }
    }

    /** Whether Bazaar updates SMS Core automatically every day (needs Bazaar 26.2.0+). Never throws. */
    suspend fun autoUpdateStatus(ctx: Context): AutoUpdateStatus {
        if (!isBazaarInstalled(ctx)) return AutoUpdateStatus.NOT_SUPPORTED
        return withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val done = AtomicBoolean(false)
                fun finish(s: AutoUpdateStatus) { if (done.compareAndSet(false, true) && cont.isActive) cont.resume(s) }
                runCatching {
                    BazaarAutoUpdater.getLastAutoUpdateState(ctx) { r ->
                        finish(when (r.getState()) {
                            AutoUpdateState.ENABLED -> AutoUpdateStatus.ENABLED
                            AutoUpdateState.DISABLED -> AutoUpdateStatus.DISABLED
                            AutoUpdateState.NOT_SUPPORTED -> AutoUpdateStatus.NOT_SUPPORTED
                        })
                    }
                }.onFailure { finish(AutoUpdateStatus.NOT_SUPPORTED) }
            }
        } ?: AutoUpdateStatus.NOT_SUPPORTED
    }

    /** Opens Bazaar's page where the user turns on automatic updates for SMS Core. */
    fun enableAutoUpdate(ctx: Context): Boolean =
        isBazaarInstalled(ctx) && runCatching { BazaarAutoUpdater.enableAutoUpdate(ctx) }.isSuccess

    // Start-up prompt bookkeeping, kept apart from user settings (and out of backups, like all prefs).
    private fun sp(ctx: Context) = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)
    fun lastCheckAt(ctx: Context) = sp(ctx).getLong("last_check_at", 0L)
    fun snoozedUntil(ctx: Context) = sp(ctx).getLong("snoozed_until", 0L)
    fun markChecked(ctx: Context, now: Long) = sp(ctx).edit().putLong("last_check_at", now).apply()
    fun snooze(ctx: Context, now: Long) = sp(ctx).edit().putLong("snoozed_until", now + UpdatePolicy.SNOOZE_MS).apply()
}
