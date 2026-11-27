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
                        // Reason only (SIM slot + platform result code), never text or number.
                        val sub = app.sms.sms(android.content.ContentUris.parseId(uri))?.subscriptionId ?: -1
                        val slot = app.sms.simCards().firstOrNull { it.subscriptionId == sub }?.let { "SIM ${it.slotIndex + 1}" } ?: "SIM id $sub"
                        app.health.count("send_failed_sim_" + (if (sub < 0) "unknown" else "$sub"))
                        app.health.error("send_failed", "$slot ${resultName(rc)} (error code $errorCode)")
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
        /** Readable names for SmsManager send results (no content). */
        fun resultName(rc: Int): String = when (rc) {
            android.telephony.SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "GENERIC_FAILURE"
            android.telephony.SmsManager.RESULT_ERROR_RADIO_OFF -> "RADIO_OFF"
            android.telephony.SmsManager.RESULT_ERROR_NULL_PDU -> "NULL_PDU"
            android.telephony.SmsManager.RESULT_ERROR_NO_SERVICE -> "NO_SERVICE"
            android.telephony.SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "LIMIT_EXCEEDED"
            android.telephony.SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE -> "FDN_CHECK_FAILURE"
            android.telephony.SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED -> "SHORT_CODE_NOT_ALLOWED"
            android.telephony.SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> "SHORT_CODE_NEVER_ALLOWED"
            android.telephony.SmsManager.RESULT_RADIO_NOT_AVAILABLE -> "RADIO_NOT_AVAILABLE"
            android.telephony.SmsManager.RESULT_NETWORK_REJECT -> "NETWORK_REJECT"
            android.telephony.SmsManager.RESULT_INVALID_SMSC_ADDRESS -> "INVALID_SMSC_ADDRESS"
            android.telephony.SmsManager.RESULT_NETWORK_ERROR -> "NETWORK_ERROR"
            android.telephony.SmsManager.RESULT_INVALID_STATE -> "INVALID_STATE"
            android.telephony.SmsManager.RESULT_NO_DEFAULT_SMS_APP -> "NO_DEFAULT_SMS_APP"
            android.telephony.SmsManager.RESULT_RIL_SMS_SEND_FAIL_RETRY -> "RIL_SEND_FAIL_RETRY"
            android.telephony.SmsManager.RESULT_RIL_NETWORK_REJECT -> "RIL_NETWORK_REJECT"
            android.telephony.SmsManager.RESULT_RIL_INVALID_SMSC_ADDRESS -> "RIL_INVALID_SMSC_ADDRESS"
            android.telephony.SmsManager.RESULT_RIL_SIM_ABSENT -> "RIL_SIM_ABSENT"
            android.telephony.SmsManager.RESULT_RIL_MODEM_ERR -> "RIL_MODEM_ERROR"
            android.telephony.SmsManager.RESULT_RIL_NETWORK_ERR -> "RIL_NETWORK_ERROR"
            android.telephony.SmsManager.RESULT_RIL_RADIO_NOT_AVAILABLE -> "RIL_RADIO_NOT_AVAILABLE"
            else -> "result $rc"
        }

        const val ACTION_SENT = "com.smscore.app.SMS_SENT"
        const val ACTION_DELIVERED = "com.smscore.app.SMS_DELIVERED"
        const val EXTRA_URI = "uri"
        const val EXTRA_PART = "part"
    }
}
