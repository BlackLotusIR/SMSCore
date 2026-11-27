package com.smscore.app.sms

import android.content.ContentUris
import android.content.Context
import com.smscore.app.data.GuardRepository
import com.smscore.app.data.Health
import com.smscore.app.data.SmsRepository
import com.smscore.app.notify.Notifications
import android.app.role.RoleManager

/**
 * Replays journal records that were never confirmed in the SMS store
 * (process death, provider error) and retires records whose message is
 * already there (crash between insert and cleanup).
 *
 * Matching uses address + receive time (milliseconds, set by SMS Core) + exact
 * text, never text alone, so identical legitimate messages are not merged.
 * After [MAX_AUTO_ATTEMPTS] failures a record waits for a manual retry from
 * Diagnostics. Records are never discarded without being saved or matched.
 */
class Recovery(
    private val context: Context,
    private val journal: RecoveryJournal,
    private val sms: SmsRepository,
    private val guard: GuardRepository,
    private val health: Health,
    private val notifications: Notifications,
) {
    data class Result(val recovered: Int, val reconciled: Int, val failed: Int, val waiting: Int)

    private fun isDefault() = runCatching {
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true
    }.getOrDefault(false)

    @Synchronized
    fun reconcile(manual: Boolean = false): Result {
        var recovered = 0; var reconciled = 0; var failed = 0; var waiting = 0
        if (!isDefault()) return Result(0, 0, 0, journal.pending().size)
        for (r in journal.pending()) {
            if (r.kind != "SMS") { waiting++; continue } // e.g. MMS_WAP_ONLY: cannot be replayed yet
            if (!manual && (r.ageMillis < MIN_AGE_MILLIS || r.attempts >= MAX_AUTO_ATTEMPTS)) { waiting++; continue }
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
        return Result(recovered, reconciled, failed, waiting)
    }

    companion object {
        const val MIN_AGE_MILLIS = 30_000L
        const val MAX_AUTO_ATTEMPTS = 5
    }
}
