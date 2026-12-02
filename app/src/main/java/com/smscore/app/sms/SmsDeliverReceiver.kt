package com.smscore.app.sms

import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Base64
import com.smscore.app.SmsCoreApp
import com.smscore.app.data.SmsRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Incoming SMS while SMS Core is the default SMS app.
 *
 * Save first, filter later:
 *  1. Write a recovery journal record (V0.1 format) when possible.
 *  2. Insert into the Android SMS store, synchronously, inside onReceive.
 *  3. Retire the journal record once the insert returned a row.
 *  4. Only then run Guard and post notifications, in bounded async work.
 * Guard can only hide a saved message; it can never stop it being saved.
 *
 * Direct Boot (V0.3): if the delivery arrives before the first unlock, the journal
 * record goes to device-protected storage, the message is still saved into the
 * Android SMS store, and Guard runs after unlock. The notification shows no content.
 */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val app = context.applicationContext as SmsCoreApp
        val health = app.health
        health.count("received")
        val unlocked = app.ensureReady()
        if (!unlocked) health.count("received_locked")
        val journal = if (unlocked) app.journal else app.lockedJournal

        var record: File? = null
        val address: String
        val body: String
        val now = System.currentTimeMillis()
        val sub = subscriptionFrom(intent)
        val dateSent: Long
        val smsId: Long
        try {
            val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty()
            require(parts.isNotEmpty()) { "Empty SMS delivery" }
            val first = parts.first()
            address = first.originatingAddress ?: first.displayOriginatingAddress ?: ""
            // Multipart: the platform delivers the parts of one message in order.
            body = parts.joinToString("") { it.messageBody ?: it.displayMessageBody ?: "" }
            dateSent = first.timestampMillis
            health.count(health.simKey(sub))

            val data = JSONObject().put("kind", "SMS").put("address", address).put("body", body)
                .put("sub_id", sub).put("date", now).put("date_sent", dateSent)
            @Suppress("DEPRECATION")
            val pdus = intent.extras?.get("pdus") as? Array<*>
            data.put("pdus", JSONArray().apply { pdus?.forEach { if (it is ByteArray) put(Base64.encodeToString(it, Base64.NO_WRAP)) } })
            data.put("format", intent.getStringExtra("format") ?: "")
            try {
                if (!unlocked) data.put("locked", true)
                record = journal.write(data)
            } catch (e: Exception) {
                health.error("journal_error", e.javaClass.simpleName)
            }

            val uri = SmsRepository.insertIncoming(context.contentResolver, address, body, now, dateSent, sub)
                ?: error("Provider returned null")
            smsId = ContentUris.parseId(uri)
            health.count("saved")
            if (!unlocked) {
                health.count("saved_locked")
                DirectBoot.addSaved(context, smsId) // id only, so Guard can check it after unlock
            }
            if (record != null && !journal.retireFile(record)) {
                health.count("journal_cleanup_error")
                if (unlocked) Recovery.scheduleFollowUp(context)
            }
        } catch (e: Exception) {
            health.error("receive_error", e.javaClass.simpleName)
            if (unlocked) {
                app.notifications.showStorageWarning(recoveryCopyKept = record != null)
                if (record != null) Recovery.scheduleFollowUp(context)
            } else {
                DirectBoot.showLockedStorageWarning(context, recoveryCopyKept = record != null)
            }
            return
        }

        if (!unlocked) {
            // Rules, contacts and settings are not readable yet. Keep the message and
            // show a content-free notification; Guard runs after unlock.
            DirectBoot.showLockedNewMessage(context, DirectBoot.savedIds(context).size)
            return
        }

        // The message is now durable. Filtering and notifications cannot lose it.
        val pending = goAsync()
        app.appScope.launchAndFinish(pending) {
            val threadId = app.sms.sms(smsId)?.threadId ?: -1L
            val decision = app.guard.decideNew(address, body, sub)
            app.guard.apply(smsId, threadId, address, now, decision)
            try {
                if (decision.quarantined) {
                    com.smscore.app.notify.SpamNotice.channelFor(decision.action.notifies, app.prefs.current.notifyQuarantined)
                        ?.let { app.notifications.showQuarantined(it) }
                } else if (decision.action.notifies && !app.db.threadFlags(threadId).muted) {
                    app.notifications.showConversation(threadId)
                }
            } catch (e: Exception) {
                health.error("notification_error", e.javaClass.simpleName)
            }
            app.recovery.reconcile()
        }
    }

    companion object {
        /** Incoming subscription id, or -1 when the platform did not say. Never guessed. */
        fun subscriptionFrom(i: Intent): Int {
            val b = i.extras ?: return -1
            @Suppress("DEPRECATION")
            val v = (b.get(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX) as? Number ?: b.get("subscription") as? Number)?.toInt()
            return if (v == null || v == SubscriptionManager.INVALID_SUBSCRIPTION_ID) -1 else v
        }
    }
}
