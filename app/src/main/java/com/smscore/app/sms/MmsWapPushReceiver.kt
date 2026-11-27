package com.smscore.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Base64
import com.smscore.app.SmsCoreApp
import org.json.JSONObject

/**
 * Required for the default SMS role. MMS download is not implemented yet (planned
 * for V0.5). As in V0.1, the raw WAP push payload is journaled so it is not
 * silently dropped, and the user is warned that the MMS may not be retrievable.
 */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val app = context.applicationContext as SmsCoreApp
        try {
            val data = intent.getByteArrayExtra("data") ?: error("No WAP payload")
            app.journal.write(
                JSONObject().put("kind", "MMS_WAP_ONLY")
                    .put("data", Base64.encodeToString(data, Base64.NO_WRAP))
                    .put("sub_id", SmsDeliverReceiver.subscriptionFrom(intent))
                    .put("date", System.currentTimeMillis())
            )
            app.health.count("mms_unsupported")
        } catch (e: Exception) {
            app.health.error("mms_error", e.javaClass.simpleName)
        }
        app.notifications.showMmsUnsupported()
    }
}
