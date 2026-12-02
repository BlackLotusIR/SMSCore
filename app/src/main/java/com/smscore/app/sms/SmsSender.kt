package com.smscore.app.sms

import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import com.smscore.app.data.AppDatabase
import com.smscore.app.data.Health
import com.smscore.app.data.Message
import com.smscore.app.data.Prefs
import com.smscore.app.data.SmsRepository

enum class SendError { NOT_DEFAULT_APP, EMPTY, NO_ACTIVE_SIM, CHOOSE_SIM, SIM_NOT_ACTIVE, STORAGE, PLATFORM, TOO_LARGE }

sealed class SendResult {
    data class Submitted(val threadId: Long, val count: Int) : SendResult()
    data class Failed(val error: SendError) : SendResult()
}

/**
 * Sends SMS on an explicitly chosen subscription.
 *
 * - The chosen SIM is checked immediately before sending; if it is no longer
 *   active the send is refused. There is never a silent fallback to another SIM.
 * - With exactly one active SIM, that SIM is used.
 * - The message is written to the outbox first; if that fails, nothing is sent.
 * - Never resends automatically. Retry is a user action.
 */
class SmsSender(
    private val context: Context,
    private val sms: SmsRepository,
    private val db: AppDatabase,
    private val prefs: Prefs,
    private val health: Health,
) {
    private fun isDefault() = runCatching {
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true
    }.getOrDefault(false)

    /** Returns the subscription to use, or the reason none can be used. */
    fun resolveSubscription(requested: Int): Pair<Int?, SendError?> {
        val active = sms.simCards()
        if (active.isEmpty()) return null to SendError.NO_ACTIVE_SIM
        if (requested >= 0) {
            return if (active.any { it.subscriptionId == requested }) requested to null else null to SendError.SIM_NOT_ACTIVE
        }
        return if (active.size == 1) active[0].subscriptionId to null else null to SendError.CHOOSE_SIM
    }

    private fun manager(subId: Int): SmsManager =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) requireNotNull(context.getSystemService(SmsManager::class.java)) { "No SmsManager" }.createForSubscriptionId(subId)
        else @Suppress("DEPRECATION") SmsManager.getSmsManagerForSubscriptionId(subId)

    /**
     * Sends [body] to every address on [requestedSub]. Several recipients are sent as
     * separate SMS (fan-out), stored in the shared conversation. This is not group MMS.
     */
    @Synchronized
    fun send(addresses: List<String>, body: String, requestedSub: Int, images: List<Uri> = emptyList()): SendResult {
        if (!isDefault()) return SendResult.Failed(SendError.NOT_DEFAULT_APP)
        val recipients = addresses.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if ((body.isBlank() && images.isEmpty()) || recipients.isEmpty()) return SendResult.Failed(SendError.EMPTY)
        val (sub, err) = resolveSubscription(requestedSub)
        if (sub == null) return SendResult.Failed(err ?: SendError.NO_ACTIVE_SIM)

        // MMS: a picture is attached, or several recipients with group messaging turned on.
        if (images.isNotEmpty() || (recipients.size > 1 && prefs.current.groupMms)) {
            return try {
                val mms = (context.applicationContext as com.smscore.app.SmsCoreApp).mms
                val out = mms.send(recipients, body, images, sub)
                if (out.threadId > 0) db.setPreferredSub(out.threadId, sub)
                SendResult.Submitted(out.threadId, 1)
            } catch (e: Exception) {
                health.error("mms_send_failed", e.javaClass.simpleName)
                SendResult.Failed(if (e.message == "Image too large for MMS") SendError.TOO_LARGE else SendError.PLATFORM)
            }
        }

        // V1.4: each recipient gets the SMS in its own one-to-one conversation (replies arrive there too).
        // V1.3 and older filed every copy under one shared multi-recipient thread, shown as "Unknown".
        // V1.6: no conversation id is passed. The SMS store files the message by its address, exactly as
        // it files received SMS. Up to V1.5 the id came from getOrCreateThreadId, which on the owner's
        // phone gave two different new numbers the same conversation, so a second "new message" was
        // merged with the first and every later reply went to both.
        var submitted = 0
        var lastError: SendError? = null
        var lastThread = -1L
        for (address in recipients) {
            val uri = sms.insertOutgoing(address, body, sub, threadId = -1L, expectDelivery = prefs.current.deliveryReports)
            if (uri == null) { lastError = SendError.STORAGE; health.error("send_error", "outbox insert failed"); continue }
            val threadId = sms.sms(android.content.ContentUris.parseId(uri))?.threadId ?: -1L
            if (threadId > 0 && !com.smscore.guard.ThreadSplit.onlyNumber(sms.smsAddresses(threadId), address)) {
                health.error("thread_mixed", "store filed a new SMS with another number") // shown in Diagnostics, no numbers
            }
            if (submit(uri, address, body, sub)) submitted++ else lastError = SendError.PLATFORM
            if (threadId > 0) { db.setPreferredSub(threadId, sub); lastThread = threadId }
        }
        // Open the conversation only for a single recipient; several go back to the list.
        val open = if (recipients.size == 1) lastThread else -1L
        return if (submitted > 0) SendResult.Submitted(open, submitted) else SendResult.Failed(lastError ?: SendError.PLATFORM)
    }

    /** User-initiated retry of a failed (or stuck) message, on an explicitly chosen SIM. */
    @Synchronized
    fun retry(message: Message, requestedSub: Int): SendResult {
        if (!isDefault()) return SendResult.Failed(SendError.NOT_DEFAULT_APP)
        val (sub, err) = resolveSubscription(requestedSub)
        if (sub == null) return SendResult.Failed(err ?: SendError.NO_ACTIVE_SIM)
        if (message.isMms) {
            val ok = (context.applicationContext as com.smscore.app.SmsCoreApp).mms.retrySend(message.id, sub)
            return if (ok) SendResult.Submitted(message.threadId, 1) else SendResult.Failed(SendError.PLATFORM)
        }
        val uri = sms.smsUri(message.id)
        sms.markQueued(uri, sub)
        return if (submit(uri, message.address, message.body, sub)) SendResult.Submitted(message.threadId, 1)
        else SendResult.Failed(SendError.PLATFORM)
    }

    private fun submit(uri: Uri, address: String, body: String, sub: Int): Boolean {
        return try {
            val mgr = manager(sub)
            val parts = mgr.divideMessage(body)
            val wantDelivery = prefs.current.deliveryReports
            db.startOutgoing(uri.toString(), parts.size)
            val sent = ArrayList<PendingIntent>()
            val delivered = ArrayList<PendingIntent>()
            for (i in parts.indices) {
                sent += statusIntent(SmsStatusReceiver.ACTION_SENT, uri, i)
                if (wantDelivery) delivered += statusIntent(SmsStatusReceiver.ACTION_DELIVERED, uri, i)
            }
            if (parts.size == 1) mgr.sendTextMessage(address, null, body, sent[0], delivered.firstOrNull())
            else mgr.sendMultipartTextMessage(address, null, parts, sent, if (wantDelivery) delivered else null)
            health.count("send_requested")
            health.count("sent_sim_$sub")
            true
        } catch (e: Exception) {
            sms.markFailed(uri, -1)
            health.error("send_error", e.javaClass.simpleName)
            false
        }
    }

    /** One PendingIntent per part, made unique by its data URI (as in V0.1). */
    private fun statusIntent(action: String, uri: Uri, part: Int): PendingIntent {
        val i = Intent(context, SmsStatusReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("smscore://$action/${Uri.encode(uri.toString())}/$part"))
            .putExtra(SmsStatusReceiver.EXTRA_URI, uri.toString())
            .putExtra(SmsStatusReceiver.EXTRA_PART, part)
        // Mutable: the platform adds the error code / delivery PDU. The intent is explicit.
        return PendingIntent.getBroadcast(context, 0, i, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
