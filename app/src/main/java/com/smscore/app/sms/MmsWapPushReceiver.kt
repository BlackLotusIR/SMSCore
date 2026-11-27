package com.smscore.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Base64
import com.smscore.app.SmsCoreApp
import com.smscore.app.mms.MmsStore
import com.smscore.mms.MessageType
import com.smscore.mms.PduParser
import org.json.JSONObject

/**
 * Incoming MMS notification (WAP push), required for the default SMS role.
 *
 * Save first: the raw push is journaled, then the MMS notification is saved in the
 * Android MMS store as a placeholder (it shows in the conversation with a Download
 * button), then the journal record is retired. Downloading happens afterwards and
 * never decides whether the MMS is kept.
 */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val app = context.applicationContext as SmsCoreApp
        val unlocked = app.ensureReady()
        val journal = if (unlocked) app.journal else app.lockedJournal
        val sub = SmsDeliverReceiver.subscriptionFrom(intent)
        val now = System.currentTimeMillis()
        app.health.count("mms_received")
        val data = intent.getByteArrayExtra("data")
        if (data == null) { app.health.error("mms_error", "No WAP payload"); return }

        val record = try {
            journal.write(
                JSONObject().put("kind", KIND)
                    .put("data", Base64.encodeToString(data, Base64.NO_WRAP))
                    .put("sub_id", sub).put("date", now).apply { if (!unlocked) put("locked", true) }
            )
        } catch (e: Exception) {
            app.health.error("journal_error", e.javaClass.simpleName); null
        }

        val id = try {
            saveNotification(context, data, sub, now)
        } catch (e: Exception) {
            app.health.error("mms_error", e.javaClass.simpleName)
            null
        }
        if (id != null && record != null) journal.retireFile(record)

        if (!unlocked) {
            if (id != null) DirectBoot.showLockedNewMessage(context, 1) else DirectBoot.showLockedMms(context)
            return
        }
        if (id == null) { app.notifications.showMmsUnsupported(); return }
        if (id > 0) {
            val pending = goAsync()
            app.appScope.launchAndFinish(pending) {
                app.mms.downloadPending()
                // Show the conversation now; the picture appears when the download completes.
                app.mms.threadOfPublic(id).takeIf { it > 0 }?.let { runCatching { app.notifications.showConversation(it) } }
            }
        }
    }

    companion object {
        const val KIND = "MMS_WAP_ONLY"

        /**
         * Parses the push and stores the notification placeholder. Returns its row id,
         * 0 when this push was a repeat or not a new-MMS notification (nothing to do),
         * and throws when it could not be saved.
         */
        fun saveNotification(context: Context, data: ByteArray, sub: Int, receivedMillis: Long): Long {
            val pdu = PduParser.parse(data)
            if (pdu.messageType != MessageType.NOTIFICATION_IND) return 0 // e.g. delivery reports: not stored yet
            if (MmsStore.findByLocationOrTransaction(context.contentResolver, pdu.contentLocation, pdu.transactionId) != null) return 0
            return MmsStore.insertNotification(context, pdu, sub, receivedMillis)
        }
    }
}
