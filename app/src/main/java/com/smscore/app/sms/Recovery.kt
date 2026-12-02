package com.smscore.app.sms

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.smscore.app.data.AppDatabase
import com.smscore.app.data.GuardRepository
import com.smscore.app.data.Health
import com.smscore.app.data.Prefs
import com.smscore.app.data.SmsRepository
import com.smscore.app.notify.Notifications

/**
 * Replays journal records that were never confirmed in the SMS store
 * (process death, provider error) and retires records whose message is
 * already there (crash between insert and cleanup).
 *
 * Matching uses address + receive time (milliseconds, set by SMS Core) + exact
 * text, never text alone, so identical legitimate messages are not merged.
 * After [MAX_AUTO_ATTEMPTS] failures a record waits for a manual retry from
 * Diagnostics. Records are never discarded without being saved or matched.
 *
 * V0.3: also moves the Direct Boot journal into the main journal after unlock,
 * runs Guard on messages saved while locked, and schedules a follow-up pass
 * when records are too fresh to replay safely, so nothing waits for the next
 * app start.
 */
class Recovery(
    private val context: Context,
    private val journal: RecoveryJournal,
    private val lockedJournal: RecoveryJournal,
    private val sms: SmsRepository,
    private val guard: GuardRepository,
    private val health: Health,
    private val notifications: Notifications,
    private val prefs: Prefs,
    private val db: AppDatabase,
) {
    data class Result(val recovered: Int, val reconciled: Int, val failed: Int, val waiting: Int)

    private fun isDefault() = runCatching {
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true
    }.getOrDefault(false)

    /** Everything that should happen when the app starts, the user unlocks, the device boots or the app is updated. */
    fun afterStartOrUnlock() {
        runCatching { reconcile() }
        runCatching { filterLockedSaves() }
        runCatching { (context.applicationContext as com.smscore.app.SmsCoreApp).mms.downloadPending() }
        // Alarms do not survive a reboot; this also sends what came due while the phone was locked.
        runCatching { (context.applicationContext as com.smscore.app.SmsCoreApp).scheduler.runDue() }
    }

    /** Pending records in both journals (the Direct Boot one is normally empty once unlocked). */
    fun pending(): List<RecoveryJournal.Record> = journal.pending() + lockedJournal.pending()
    fun unreadableCount(): Int = journal.unreadableCount() + lockedJournal.unreadableCount()

    @Synchronized
    fun reconcile(manual: Boolean = false): Result {
        lockedJournal.moveAllTo(journal)
        var recovered = 0; var reconciled = 0; var failed = 0; var waiting = 0; var tooFresh = false
        if (!isDefault()) return Result(0, 0, 0, journal.pending().size)
        for (r in journal.pending()) {
            if (r.kind == MmsWapPushReceiver.KIND) {
                // V0.5: MMS notifications journaled earlier (also by V0.1-V0.4) are saved as placeholders now.
                if (!manual && r.ageMillis < MIN_AGE_MILLIS) { waiting++; tooFresh = true; continue }
                try {
                    val bytes = android.util.Base64.decode(r.json.optString("data"), android.util.Base64.NO_WRAP)
                    MmsWapPushReceiver.saveNotification(context, bytes, r.subId, r.date)
                    if (journal.retire(r)) { recovered++; health.count("mms_recovered") }
                } catch (e: com.smscore.mms.PduException) {
                    waiting++ // unreadable push: keep the record for inspection, never discard it
                } catch (e: Exception) {
                    failed++
                    health.error("recovery_failed", e.javaClass.simpleName)
                }
                continue
            }
            if (r.kind != "SMS") { waiting++; continue }
            if (!manual && r.attempts >= MAX_AUTO_ATTEMPTS) { waiting++; continue }
            if (!manual && r.ageMillis < MIN_AGE_MILLIS) { waiting++; tooFresh = true; continue }
            try {
                val existing = sms.findIncoming(r.address, r.date, r.body)
                if (existing.isNotEmpty()) {
                    if (journal.retire(r)) { reconciled++; health.count("journal_reconciled") }
                    continue
                }
                val uri = sms.insertIncoming(r.address, r.body, r.date, r.dateSent, r.subId) ?: error("Provider returned null")
                val id = ContentUris.parseId(uri)
                health.count("recovered")
                journal.retire(r)
                recovered++
                val threadId = sms.sms(id)?.threadId ?: -1L
                val d = guard.decideNew(r.address, r.body, r.subId)
                guard.apply(id, threadId, r.address, r.date, d)
            } catch (e: Exception) {
                failed++
                health.error("recovery_failed", e.javaClass.simpleName)
                runCatching { r.json.put("attempts", r.attempts + 1); journal.update(r) }
            }
        }
        if (recovered > 0) notifications.showRecovered(recovered)
        if (tooFresh || (failed > 0 && !manual)) scheduleFollowUp(context)
        return Result(recovered, reconciled, failed, waiting)
    }

    /**
     * Guard runs on messages saved before the first unlock only now, because rules,
     * contacts and settings are in credential-encrypted storage. Until then those
     * messages are simply kept (save first, filter later).
     */
    @Synchronized
    fun filterLockedSaves() {
        val ids = DirectBoot.savedIds(context)
        if (ids.isEmpty()) return
        val threads = LinkedHashSet<Long>()
        var hidden: String? = null
        for (id in ids) {
            val m = sms.sms(id)
            if (m != null) {
                val d = guard.decideNew(m.address, m.body, m.subscriptionId)
                guard.apply(m.id, m.threadId, m.address, m.date, d)
                if (d.quarantined) hidden = com.smscore.app.notify.SpamNotice.strongest(hidden, com.smscore.app.notify.SpamNotice.channelFor(d.action.notifies, prefs.current.notifyQuarantined))
                else if (d.action.notifies && !db.threadFlags(m.threadId).muted) threads += m.threadId
                health.count("locked_filtered")
            }
            // Gone (deleted by the user or another app) or handled: either way nothing is left to do.
            DirectBoot.removeSaved(context, id)
        }
        DirectBoot.cancelLockedNewMessage(context)
        runCatching {
            threads.forEach { notifications.showConversation(it) }
            hidden?.let { notifications.showQuarantined(it) }
        }
    }

    companion object {
        const val MIN_AGE_MILLIS = 30_000L
        const val MAX_AUTO_ATTEMPTS = 5

        /** Inexact alarm (no special permission) that runs another recovery pass. */
        fun scheduleFollowUp(context: Context) {
            runCatching {
                val pi = PendingIntent.getBroadcast(
                    context, 0, Intent(context, RecoveryAlarmReceiver::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                context.getSystemService(AlarmManager::class.java)?.set(
                    AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + MIN_AGE_MILLIS + 15_000L, pi,
                )
            }
        }
    }
}
