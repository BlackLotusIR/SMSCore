package com.smscore.app.sms

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import com.smscore.app.SmsCoreApp
import kotlinx.coroutines.launch

/**
 * "Respond via message" from the incoming-call screen. Required for the default SMS role.
 * Sends only when the SIM is unambiguous: the subscription in the intent if it is
 * active, or the only active SIM. Otherwise it refuses and tells the user, rather
 * than guessing a SIM.
 */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as SmsCoreApp
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        val recipients = intent?.data?.let(::recipientsFrom).orEmpty()
        if (intent == null || text.isNullOrBlank() || recipients.isEmpty()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val sub = SmsDeliverReceiver.subscriptionFrom(intent)
        app.appScope.launch {
            when (val r = app.sender.send(recipients, text, sub)) {
                is SendResult.Submitted -> Unit
                is SendResult.Failed -> app.notifications.showQuickResponseRefused(r.error)
            }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    companion object {
        /** Parses sms:, smsto:, mms:, mmsto: URIs, which may hold several comma- or semicolon-separated numbers. */
        fun recipientsFrom(uri: Uri): List<String> {
            val raw = Uri.decode(uri.schemeSpecificPart ?: return emptyList()).substringBefore('?')
            return raw.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        }
    }
}
