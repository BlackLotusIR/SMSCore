package com.smscore.app.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import com.smscore.app.MainActivity
import com.smscore.app.R
import com.smscore.app.SmsCoreApp
import com.smscore.app.data.ContactsRepository
import com.smscore.app.data.Health
import com.smscore.app.data.NotificationPreview
import com.smscore.app.data.Prefs
import com.smscore.app.sms.SendError
import com.smscore.guard.Otp

class Notifications(
    private val context: Context,
    private val contacts: ContactsRepository,
    private val prefs: Prefs,
    private val health: Health,
) {
    private val nm: NotificationManager get() = requireNotNull(context.getSystemService(NotificationManager::class.java))

    fun createChannels() = createChannels(context)

    private fun canPost(): Boolean =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED ||
            android.os.Build.VERSION.SDK_INT < 33

    private fun post(id: Int, n: Notification) {
        if (!canPost()) { health.count("notification_error"); return }
        try { nm.notify(id, n) } catch (e: Exception) { health.error("notification_error", e.javaClass.simpleName) }
    }

    private fun openApp(threadId: Long = -1, screen: String? = null): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_THREAD_ID, threadId)
            .putExtra(MainActivity.EXTRA_SCREEN, screen)
            .putExtra(MainActivity.EXTRA_TOKEN, runCatching { MainActivity.launchToken(context) }.getOrNull()) // locked phone (Direct Boot): no token, opens plainly
        return PendingIntent.getActivity(
            context, (threadId.toInt() * 7) + (screen?.hashCode() ?: 0), i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun action(action: String, threadId: Long, extra: String? = null, mutable: Boolean = false): PendingIntent {
        val i = Intent(context, NotificationActionReceiver::class.java)
            .setAction(action)
            .putExtra(NotificationActionReceiver.EXTRA_THREAD_ID, threadId)
            .putExtra(NotificationActionReceiver.EXTRA_VALUE, extra)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, (action.hashCode() * 31 + threadId.toInt()), i, flags)
    }

    /** Shows (or refreshes) the notification for a conversation's unread, non-hidden messages. */
    fun showConversation(threadId: Long, silent: Boolean = false) {
        if (threadId <= 0) return
        val app = context.applicationContext as SmsCoreApp
        val unread = app.sms.messages(threadId, limit = 30).filter { it.box.isIncoming && !it.read && !it.quarantined }
        if (unread.isEmpty()) { cancel(threadId); return }
        val preview = prefs.current.preview
        val last = unread.last()
        val contact = contacts.lookup(last.address)
        val title = if (preview == NotificationPreview.HIDDEN) context.getString(R.string.notif_new_message) else contact.displayName
        val me = Person.Builder().setName(context.getString(R.string.notif_me)).build()

        val builder = Notification.Builder(context, CH_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openApp(threadId))
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(last.date)
            .setNumber(unread.size)
            .setOnlyAlertOnce(silent)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(
                Notification.Builder(context, CH_MESSAGES)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(context.getString(R.string.notif_new_message))
                    .setContentIntent(openApp(threadId))
                    .build()
            )

        if (preview == NotificationPreview.FULL) {
            val sender = Person.Builder().setName(contact.displayName).setKey(last.address).build()
            val style = Notification.MessagingStyle(me)
            unread.takeLast(6).forEach { style.addMessage(Notification.MessagingStyle.Message(displayText(it), it.date, sender)) }
            builder.setStyle(style).setContentTitle(title).setContentText(displayText(last))
        } else {
            val text = context.resources.getQuantityString(R.plurals.notif_unread_count, unread.size, unread.size)
            builder.setContentTitle(title).setContentText(text)
        }

        val reply = RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY)
            .setLabel(context.getString(R.string.notif_reply_hint)).build()
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_notification),
                context.getString(R.string.notif_reply),
                action(NotificationActionReceiver.ACTION_REPLY, threadId, mutable = true),
            ).addRemoteInput(reply).setAllowGeneratedReplies(false).build()
        )
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_notification),
                context.getString(R.string.notif_mark_read),
                action(NotificationActionReceiver.ACTION_MARK_READ, threadId),
            ).setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build()
        )
        Otp.extractCode(last.body)?.let { code ->
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_notification),
                    context.getString(R.string.notif_copy_code, code),
                    action(NotificationActionReceiver.ACTION_COPY_CODE, threadId, code),
                ).build()
            )
        }
        post(threadId.toInt(), builder.build())
    }

    private fun displayText(m: com.smscore.app.data.Message): String = when {
        m.body.isNotEmpty() -> m.body
        m.mmsPending != null -> context.getString(R.string.mms_title)
        m.isMms -> context.getString(R.string.notif_mms_picture)
        else -> ""
    }

    fun cancel(threadId: Long) = runCatching { nm.cancel(threadId.toInt()) }

    /**
     * V1.6: after messages are deleted. A conversation's notification is removed when nothing unread is
     * left, or quietly updated otherwise; one the user already dismissed is not shown again. The
     * launcher badge counts these notifications, so it clears with them. The Spam notice goes once
     * Spam is empty.
     */
    fun refreshAfterDelete(threadIds: Collection<Long>) {
        val active = runCatching { nm.activeNotifications.map { it.id }.toSet() }.getOrNull()
        for (id in threadIds) {
            if (active != null && id.toInt() !in active) continue
            runCatching { showConversation(id, silent = true) }.onFailure { cancel(id) }
        }
        val app = context.applicationContext as SmsCoreApp
        if (runCatching { app.db.quarantineCount() }.getOrDefault(-1) == 0) runCatching { nm.cancel(ID_GUARD) }
    }

    private fun simple(id: Int, channel: String, title: String, text: String, intent: PendingIntent = openApp()) {
        post(
            id,
            Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(intent)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .build()
        )
    }

    /** [channel] from [SpamNotice.channelFor]: the alert channel for "Hide in Spam + notify". */
    fun showQuarantined(channel: String = CH_GUARD) {
        val n = (context.applicationContext as SmsCoreApp).db.quarantineCount()
        simple(ID_GUARD, channel, context.getString(R.string.notif_guard_title),
            context.resources.getQuantityString(R.plurals.notif_guard_text, n, n), openApp(screen = MainActivity.SCREEN_SPAM))
    }

    fun showStorageWarning(recoveryCopyKept: Boolean) = simple(
        ID_STORAGE, CH_ALERTS, context.getString(R.string.notif_storage_title),
        context.getString(if (recoveryCopyKept) R.string.notif_storage_kept else R.string.notif_storage_lost),
        openApp(screen = MainActivity.SCREEN_DIAGNOSTICS)
    )

    fun showRecovered(count: Int) = simple(
        ID_RECOVERED, CH_ALERTS, context.getString(R.string.notif_recovered_title),
        context.resources.getQuantityString(R.plurals.notif_recovered_text, count, count),
        openApp(screen = MainActivity.SCREEN_DIAGNOSTICS)
    )

    fun showSendFailed(threadId: Long) = simple(
        ID_SEND_FAILED, CH_ALERTS, context.getString(R.string.notif_send_failed_title),
        context.getString(R.string.notif_send_failed_text), openApp(threadId)
    )

    fun showScheduledProblem(threadId: Long) = simple(
        ID_SCHEDULED, CH_ALERTS, context.getString(R.string.notif_scheduled_title),
        context.getString(R.string.notif_scheduled_text), openApp(threadId)
    )

    fun showMmsUnsupported() = simple(
        ID_MMS, CH_ALERTS, context.getString(R.string.notif_mms_title), context.getString(R.string.notif_mms_text),
        openApp(screen = MainActivity.SCREEN_DIAGNOSTICS)
    )

    fun showMmsDownloadFailed() = simple(
        ID_MMS, CH_ALERTS, context.getString(R.string.notif_mms_dl_failed_title), context.getString(R.string.notif_mms_dl_failed_text),
    )

    fun showQuickResponseRefused(error: SendError) = simple(
        ID_QUICK, CH_ALERTS, context.getString(R.string.notif_quick_refused_title),
        context.getString(
            when (error) {
                SendError.CHOOSE_SIM -> R.string.err_choose_sim
                SendError.SIM_NOT_ACTIVE -> R.string.err_sim_not_active
                SendError.NO_ACTIVE_SIM -> R.string.err_no_sim
                SendError.NOT_DEFAULT_APP -> R.string.err_not_default
                else -> R.string.err_send_generic
            }
        )
    )

    /** Opens SMS Core so the user can set it as the default SMS app again. */
    fun showRoleLost() = simple(
        ID_ROLE, CH_ALERTS, context.getString(R.string.notif_role_lost_title),
        context.getString(R.string.notif_role_lost_text),
    )

    companion object {
        /** Safe before the first unlock: needs only resources and the notification service. */
        fun createChannels(context: Context) {
            requireNotNull(context.getSystemService(NotificationManager::class.java)).createNotificationChannels(
                listOf(
                    NotificationChannel(CH_MESSAGES, context.getString(R.string.channel_messages), NotificationManager.IMPORTANCE_HIGH),
                    NotificationChannel(CH_GUARD, context.getString(R.string.channel_guard), NotificationManager.IMPORTANCE_LOW),
                    // V1.8: "Hide in Spam + notify" needs a visible notification (sound and status bar icon).
                    NotificationChannel(CH_SPAM_ALERT, context.getString(R.string.channel_spam_alert), NotificationManager.IMPORTANCE_DEFAULT),
                    NotificationChannel(CH_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH),
                )
            )
        }

        const val ID_ROLE = 9006
        const val CH_MESSAGES = "messages"
        const val CH_GUARD = SpamNotice.CH_GUARD
        const val CH_SPAM_ALERT = SpamNotice.CH_SPAM_ALERT
        const val CH_ALERTS = "alerts"
        const val ID_GUARD = 9010
        const val ID_STORAGE = 9001
        const val ID_MMS = 9002
        const val ID_SEND_FAILED = 9003
        const val ID_QUICK = 9004
        const val ID_RECOVERED = 9005
        const val ID_SCHEDULED = 9007
    }
}
