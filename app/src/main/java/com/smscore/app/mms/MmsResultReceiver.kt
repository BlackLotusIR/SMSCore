package com.smscore.app.mms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import com.smscore.app.SmsCoreApp
import com.smscore.app.sms.launchAndFinish

/** Results from the platform MMS service (download finished, send finished). Not exported. */
class MmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SmsCoreApp
        if (!app.ensureReady()) return
        val id = intent.getLongExtra(EXTRA_ID, -1)
        val file = intent.getStringExtra(EXTRA_FILE)
        val rc = resultCode
        val data = intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA)
        val pending = goAsync()
        app.appScope.launchAndFinish(pending) {
            when (intent.action) {
                ACTION_DOWNLOADED -> app.mms.onDownloaded(id, file, rc)
                ACTION_SENT -> app.mms.onSent(id, file, rc, data)
                ACTION_ACK_SENT -> file?.let { MmsFileProvider.file(context, it).delete() }
            }
        }
    }

    companion object {
        const val ACTION_DOWNLOADED = "com.smscore.app.MMS_DOWNLOADED"
        const val ACTION_SENT = "com.smscore.app.MMS_SENT"
        const val ACTION_ACK_SENT = "com.smscore.app.MMS_ACK_SENT"
        const val EXTRA_ID = "id"
        const val EXTRA_FILE = "file"
    }
}
