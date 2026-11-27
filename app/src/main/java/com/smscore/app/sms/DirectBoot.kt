package com.smscore.app.sms

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.UserManager
import com.smscore.app.MainActivity
import com.smscore.app.R
import com.smscore.app.notify.Notifications
import java.io.File

/**
 * Direct Boot support: what SMS Core may touch before the first unlock after a reboot.
 *
 * Before the first unlock, only device-protected storage is available. SMS Core keeps
 * the minimum there:
 *  - a Direct Boot recovery journal (recovery-locked/), only for messages whose save
 *    into the Android SMS store has not been confirmed yet;
 *  - the ids of messages saved while locked, so Guard can check them after unlock
 *    (ids only, no text or numbers);
 *  - diagnostic counters (see Health).
 * Rules, contacts, quarantine state and settings stay in credential-encrypted storage.
 *
 * Note: on most devices Android itself holds incoming SMS until the first unlock and
 * delivers them afterwards. SMS Core is ready either way; the "received while locked"
 * counter shows what actually happened on this device.
 */
object DirectBoot {
    private const val PREFS = "direct_boot"
    private const val KEY_SAVED = "saved_ids"
    const val ID_LOCKED_NEW = 9020

    fun isUnlocked(context: Context): Boolean =
        context.getSystemService(UserManager::class.java)?.isUserUnlocked != false

    private fun de(context: Context): Context = context.applicationContext.createDeviceProtectedStorageContext()

    fun journal(context: Context) = RecoveryJournal(File(de(context).filesDir, "recovery-locked"))

    private fun prefs(context: Context) = de(context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized fun addSaved(context: Context, smsId: Long) {
        val p = prefs(context)
        val set = HashSet(p.getStringSet(KEY_SAVED, emptySet()).orEmpty())
        set += smsId.toString()
        p.edit().putStringSet(KEY_SAVED, set).commit()
    }

    fun savedIds(context: Context): List<Long> =
        prefs(context).getStringSet(KEY_SAVED, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.sorted()

    @Synchronized fun removeSaved(context: Context, smsId: Long) {
        val p = prefs(context)
        val set = HashSet(p.getStringSet(KEY_SAVED, emptySet()).orEmpty())
        if (set.remove(smsId.toString())) p.edit().putStringSet(KEY_SAVED, set).commit()
    }

    /** Content-free "new message" notification, safe to show before unlock. */
    fun showLockedNewMessage(context: Context, count: Int) {
        notify(context, ID_LOCKED_NEW, Notifications.CH_MESSAGES,
            context.getString(R.string.notif_new_message),
            context.resources.getQuantityString(R.plurals.notif_locked_text, count, count))
    }

    fun cancelLockedNewMessage(context: Context) =
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(ID_LOCKED_NEW) }

    fun showLockedStorageWarning(context: Context, recoveryCopyKept: Boolean) = notify(
        context, Notifications.ID_STORAGE, Notifications.CH_ALERTS, context.getString(R.string.notif_storage_title),
        context.getString(if (recoveryCopyKept) R.string.notif_storage_kept else R.string.notif_storage_lost),
    )

    fun showLockedMms(context: Context) = notify(
        context, Notifications.ID_MMS, Notifications.CH_ALERTS,
        context.getString(R.string.notif_mms_title), context.getString(R.string.notif_mms_text),
    )

    private fun notify(context: Context, id: Int, channel: String, title: String, text: String) {
        runCatching {
            Notifications.createChannels(context)
            val open = PendingIntent.getActivity(
                context, id, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PUBLIC) // contains no message content
                .build()
            context.getSystemService(NotificationManager::class.java)?.notify(id, n)
        }
    }
}
