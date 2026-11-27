package com.smscore.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.smscore.app.SmsCoreApp

/**
 * Lifecycle events that can leave work behind (V0.3):
 *  - LOCKED_BOOT_COMPLETED: device rebooted, not unlocked yet (Direct Boot).
 *  - BOOT_COMPLETED: first unlock after a reboot. Moves the Direct Boot journal,
 *    replays anything pending and filters messages saved while locked.
 *  - MY_PACKAGE_REPLACED: SMS Core was updated; same catch-up pass.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SmsCoreApp
        when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> { app.health.count("boot_locked"); return }
            Intent.ACTION_BOOT_COMPLETED -> app.health.count("boot_completed")
            Intent.ACTION_MY_PACKAGE_REPLACED -> app.health.count("app_updated")
            else -> return
        }
        if (!app.ensureReady()) return
        val pending = goAsync()
        app.appScope.launchAndFinish(pending) { app.recovery.afterStartOrUnlock() }
    }
}

/** Follow-up recovery pass scheduled by [Recovery.scheduleFollowUp]. Not exported. */
class RecoveryAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SmsCoreApp
        if (!app.ensureReady()) return
        val pending = goAsync()
        app.appScope.launchAndFinish(pending) { app.recovery.afterStartOrUnlock() }
    }
}

/**
 * Android tells the previous and the new default SMS app when the default changes.
 * The extra is not trusted: the real role state is read from RoleManager.
 */
class DefaultSmsChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.ACTION_DEFAULT_SMS_PACKAGE_CHANGED) return
        val app = context.applicationContext as SmsCoreApp
        if (!app.ensureReady()) return
        if (app.isDefaultSmsApp()) {
            app.health.count("role_gained")
            val pending = goAsync()
            app.appScope.launchAndFinish(pending) { app.recovery.afterStartOrUnlock() }
        } else {
            app.health.count("role_lost")
            app.notifications.showRoleLost()
        }
    }
}
