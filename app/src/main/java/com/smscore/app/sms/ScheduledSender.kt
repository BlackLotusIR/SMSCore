package com.smscore.app.sms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.smscore.app.SmsCoreApp
import com.smscore.app.data.AppDatabase
import com.smscore.app.data.Health

/**
 * Scheduled text messages (V0.8).
 *
 * - The message is stored in SMS Core's database; one alarm is armed for the earliest one.
 * - When due, the item moves pending -> sending atomically, so it can never be sent twice.
 *   An item left in "sending" by a crash is marked failed and is not retried automatically.
 * - If the phone was off or locked and the message is more than [MAX_LATE_MILLIS] late,
 *   it is not sent: it is marked "missed" and the user decides (Send now or Cancel).
 * - Exact timing needs "Alarms and reminders" access; without it Android may delay the alarm.
 */
class ScheduledSender(private val context: Context, private val db: AppDatabase, private val health: Health) {

    fun schedule(threadId: Long, addresses: List<String>, body: String, subId: Int, due: Long): Long {
        val id = db.addScheduled(AppDatabase.Scheduled(
            threadId = threadId, addresses = addresses, body = body, subId = subId,
            due = due, created = System.currentTimeMillis(), state = PENDING,
        ))
        health.count("scheduled_created")
        db.audit("schedule", "message scheduled")
        arm()
        return id
    }

    fun forThread(threadId: Long) = db.scheduled("thread_id = ? AND state != ?", arrayOf(threadId.toString(), SENT))
    fun all() = db.scheduled()

    fun cancel(id: Long) {
        db.removeScheduled(id)
        db.audit("schedule_cancel", "scheduled message cancelled by user")
        arm()
    }

    fun reschedule(id: Long, due: Long) {
        val item = db.scheduled("id = ?", arrayOf(id.toString())).firstOrNull() ?: return
        if (item.state != PENDING) db.moveScheduledState(id, item.state, PENDING)
        db.setScheduledDue(id, due)
        arm()
    }

    /** User pressed "Send now". */
    fun sendNow(id: Long): Boolean {
        val item = db.scheduled("id = ?", arrayOf(id.toString())).firstOrNull() ?: return false
        if (item.state == SENDING || item.state == SENT) return false
        if (!db.moveScheduledState(id, item.state, SENDING)) return false
        return deliver(item)
    }

    /** Sends what is due. Runs from the alarm and after every start or unlock. */
    @Synchronized
    fun runDue() {
        val now = System.currentTimeMillis()
        // Interrupted earlier: never resend automatically.
        db.scheduled("state = ?", arrayOf(SENDING)).forEach {
            if (now - it.due > 10 * 60_000L) db.moveScheduledState(it.id, SENDING, FAILED, "interrupted")
        }
        for (item in db.scheduled("state = ? AND due <= ?", arrayOf(PENDING, (now + 30_000L).toString()))) {
            if (now - item.due > MAX_LATE_MILLIS) {
                if (db.moveScheduledState(item.id, PENDING, MISSED)) {
                    health.count("scheduled_missed")
                    notifyProblem(item.threadId)
                }
                continue
            }
            if (!db.moveScheduledState(item.id, PENDING, SENDING)) continue
            deliver(item)
        }
        arm()
    }

    private fun deliver(item: AppDatabase.Scheduled): Boolean {
        val app = context.applicationContext as SmsCoreApp
        val r = runCatching { app.sender.send(item.addresses, item.body, item.subId) }.getOrNull()
        return if (r is SendResult.Submitted) {
            db.moveScheduledState(item.id, SENDING, SENT)
            health.count("scheduled_sent")
            true
        } else {
            val why = (r as? SendResult.Failed)?.error?.name ?: "error"
            db.moveScheduledState(item.id, SENDING, FAILED, why)
            health.count("scheduled_failed")
            notifyProblem(item.threadId)
            false
        }
    }

    private fun notifyProblem(threadId: Long) {
        runCatching { (context.applicationContext as SmsCoreApp).notifications.showScheduledProblem(threadId) }
    }

    fun canExact(): Boolean = context.getSystemService(AlarmManager::class.java)?.let {
        android.os.Build.VERSION.SDK_INT < 31 || it.canScheduleExactAlarms()
    } ?: false

    /** One alarm for the earliest pending message. */
    fun arm() {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, 7, Intent(context, ScheduledSendReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val next = db.scheduled("state = ?", arrayOf(PENDING)).minOfOrNull { it.due }
        if (next == null) { am.cancel(pi); return }
        runCatching {
            if (canExact()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        }.onFailure { runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi) } }
    }

    companion object {
        const val PENDING = "pending"
        const val SENDING = "sending"
        const val SENT = "sent"
        const val FAILED = "failed"
        const val MISSED = "missed"
        const val MAX_LATE_MILLIS = 6 * 60 * 60_000L
    }
}

/** Alarm for scheduled messages. Not exported. Messages are in credential storage, so it waits for unlock. */
class ScheduledSendReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SmsCoreApp
        if (!app.ensureReady()) return // after unlock, afterStartOrUnlock() runs the due messages
        val pending = goAsync()
        app.appScope.launchAndFinish(pending) { app.scheduler.runDue() }
    }
}
