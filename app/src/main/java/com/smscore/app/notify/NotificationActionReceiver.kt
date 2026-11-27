package com.smscore.app.notify

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import com.smscore.app.SmsCoreApp
import com.smscore.app.sms.SendResult
import com.smscore.app.sms.launchAndFinish

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SmsCoreApp
        val threadId = intent.getLongExtra(EXTRA_THREAD_ID, -1)
        when (intent.action) {
            ACTION_COPY_CODE -> {
                val code = intent.getStringExtra(EXTRA_VALUE) ?: return
                val clip = ClipData.newPlainText("code", code)
                // Mark as sensitive so the keyboard/clipboard preview does not show it (Android 13+).
                clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
            }
            ACTION_MARK_READ -> {
                val pending = goAsync()
                app.appScope.launchAndFinish(pending) {
                    app.sms.markThreadRead(threadId)
                    app.notifications.cancel(threadId)
                }
            }
            ACTION_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()
                if (text.isNullOrBlank() || threadId <= 0) return
                val pending = goAsync()
                app.appScope.launchAndFinish(pending) {
                    val conv = app.sms.conversation(threadId) ?: return@launchAndFinish
                    // SIM: the one this conversation last used, else the SIM of the last received message.
                    // If neither is known and there are two SIMs, the sender refuses (no guessing).
                    val flags = app.db.threadFlags(threadId)
                    val lastIncomingSub = app.sms.messages(threadId, limit = 20).lastOrNull { it.box.isIncoming }?.subscriptionId ?: -1
                    val sub = if (flags.preferredSub >= 0) flags.preferredSub else lastIncomingSub
                    when (val r = app.sender.send(conv.addresses, text, sub)) {
                        is SendResult.Submitted -> {
                            app.sms.markThreadRead(threadId)
                            app.notifications.cancel(threadId)
                        }
                        is SendResult.Failed -> app.notifications.showQuickResponseRefused(r.error)
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_REPLY = "com.smscore.app.REPLY"
        const val ACTION_MARK_READ = "com.smscore.app.MARK_READ"
        const val ACTION_COPY_CODE = "com.smscore.app.COPY_CODE"
        const val EXTRA_THREAD_ID = "thread_id"
        const val EXTRA_VALUE = "value"
        const val KEY_REPLY = "reply"
    }
}
