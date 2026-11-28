package com.smscore.app.sms

import android.content.BroadcastReceiver
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Runs [block] off the main thread and finishes the receiver's async result afterwards. */
internal fun CoroutineScope.launchAndFinish(pending: BroadcastReceiver.PendingResult, block: suspend () -> Unit) {
    launch {
        try {
            block()
        } catch (e: Exception) {
            Log.e("Receiver", "receiver work failed: ${e.javaClass.simpleName}") // no stack trace: messages could hold content
        } finally {
            pending.finish()
        }
    }
}
