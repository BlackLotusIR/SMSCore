package com.smscore.app.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.SmsMessage
import com.smscore.app.SmsCoreApp

/**
 * Per-part "sent" and "delivered" callbacks. A message is SENT only when every
 * part was accepted; if any part failed it is FAILED and the UI explains how
 * many parts failed. SENT means submitted to the network, not received.
 */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val uriString = intent.getStringExtra(EXTRA_URI) ?: return
        val uri = Uri.parse(uriString)
        val app = context.applicationContext as SmsCoreApp
        val rc = resultCode
        val errorCode = intent.getIntExtra("errorCode", rc)
        val pending = goAsync()
        app.appScope.launchAndFinish(pending) {
            when (intent.action) {
                ACTION_SENT -> {
                    val ok = rc == Activity.RESULT_OK
                    val state = app.db.partResult(uriString, ok, errorCode)
                    if (state == null) { app.health.count("send_status_error"); return@launchAndFinish }
                    if (state.reported < state.partsTotal) return@launchAndFinish
                    if (state.failed == 0) {
                        app.sms.markSent(uri)
                        app.health.count("send_confirmed")
                    } else {
                        app.sms.markFailed(uri, state.lastError)
                        app.health.count(if (state.sent > 0) "send_partial_failed" else "send_failed")
                        app.notifications.showSendFailed(app.sms.sms(android.content.ContentUris.parseId(uri))?.threadId ?: -1L)
                    }
                }
                ACTION_DELIVERED -> {
                    val pdu = intent.getByteArrayExtra("pdu")
                    val format = intent.getStringExtra("format")
                    val status = runCatching { pdu?.let { SmsMessage.createFromPdu(it, format)?.status } }.getOrNull() ?: return@launchAndFinish
                    // GSM TP-Status: 0x00-0x1F delivered, 0x20-0x3F still trying, >= 0x40 failed.
                    when {
                        status >= 0x40 -> { app.sms.markDelivered(uri, delivered = false); app.health.count("delivery_failed") }
                        status < 0x20 -> {
                            val s = app.db.partDelivered(uriString)
                            if (s != null && s.delivered >= s.partsTotal) { app.sms.markDelivered(uri, delivered = true); app.health.count("delivered") }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_SENT = "com.smscore.app.SMS_SENT"
        const val ACTION_DELIVERED = "com.smscore.app.SMS_DELIVERED"
        const val EXTRA_URI = "uri"
        const val EXTRA_PART = "part"
    }
}
