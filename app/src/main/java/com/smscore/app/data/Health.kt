package com.smscore.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local diagnostic counters (same key names as V0.1).
 *
 * Since V0.3 the counters live in device-protected storage so they also work
 * before the first unlock after a reboot (Direct Boot). They hold numbers and
 * error kinds only, never message content or phone numbers.
 *
 * Counts logical events observed by this app only: it cannot see SMS that never
 * reached the app, so equal "received" and "saved" counts do not prove nothing was missed.
 */
class Health(context: Context) {
    private val p: SharedPreferences = context.createDeviceProtectedStorageContext()
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    @Synchronized fun count(key: String) {
        p.edit().putInt(key, p.getInt(key, 0) + 1).putLong("last_activity", System.currentTimeMillis()).commit()
        _version.value++
    }

    /** Stores the last error kind (never message content). */
    @Synchronized fun error(key: String, what: String) {
        p.edit().putInt(key, p.getInt(key, 0) + 1)
            .putString("last_error", "$key: $what").putLong("last_error_time", System.currentTimeMillis()).commit()
        _version.value++
    }

    /**
     * V0.9: records an uncaught crash as exception type and the first SMS Core stack frame.
     * Never the exception message, which could contain message text or numbers.
     */
    @Synchronized fun crash(e: Throwable) {
        val frame = e.stackTrace.firstOrNull { it.className.startsWith("com.smscore") }
            ?.let { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } ?: "?"
        p.edit().putInt("crash", p.getInt("crash", 0) + 1)
            .putString("last_crash", "${e.javaClass.simpleName} at $frame")
            .putLong("last_crash_time", System.currentTimeMillis()).commit()
    }

    fun lastCrash(): String? = p.getString("last_crash", null)
    fun lastCrashTime(): Long = p.getLong("last_crash_time", 0)

    /**
     * One-time merge of the V0.1/V0.2 counters, which were kept in credential-encrypted
     * storage. Call only when the user is unlocked. Counts are added, never overwritten.
     */
    @Synchronized fun mergeLegacy(context: Context) {
        val old = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val all = old.all
        if (all.isEmpty()) return
        val e = p.edit()
        for ((k, v) in all) when {
            v is Int -> e.putInt(k, p.getInt(k, 0) + v)
            k == "last_error" && old.getLong("last_error_time", 0) > p.getLong("last_error_time", 0) -> {
                e.putString("last_error", v as? String).putLong("last_error_time", old.getLong("last_error_time", 0))
            }
            k == "last_activity" && v is Long && v > p.getLong("last_activity", 0) -> e.putLong(k, v)
        }
        if (e.commit()) {
            old.edit().clear().commit()
            context.deleteSharedPreferences(FILE)
        }
        _version.value++
    }

    fun get(key: String): Int = p.getInt(key, 0)
    fun lastError(): String? = p.getString("last_error", null)
    fun lastErrorTime(): Long = p.getLong("last_error_time", 0)
    fun lastActivity(): Long = p.getLong("last_activity", 0)

    fun simKey(subId: Int) = if (subId < 0) "received_sim_unknown" else "received_sim_$subId"

    /** Per-SIM counters: received_sim_X, sent_sim_X, send_failed_sim_X (X = subscription id). */
    fun allPerSim(): Map<String, Int> = p.all
        .filterKeys { it.startsWith("received_sim_") || it.startsWith("sent_sim_") || it.startsWith("send_failed_sim_") }
        .mapValues { (it.value as? Int) ?: 0 }.toSortedMap()

    companion object {
        private const val FILE = "health"

        /** Counter keys shown on the diagnostics screen, in display order. */
        val KEYS = listOf(
            "received", "saved", "receive_error", "journal_error", "journal_cleanup_error",
            "received_locked", "saved_locked", "locked_filtered",
            "recovered", "journal_reconciled", "recovery_failed",
            "guard_quarantined", "guard_kept", "guard_protected", "guard_error", "smart_quarantined", "smart_muted", "smart_would_hide", "marked_spam", "smart_model_error", "restored", "spam_deleted", "trashed", "trash_restored", "trash_purged", "trash_restore_failed",
            "scheduled_created", "scheduled_sent", "scheduled_failed", "scheduled_missed", "app_unlocked", "crash",
            "send_requested", "send_confirmed", "send_failed", "send_partial_failed", "send_error",
            "send_status_error", "delivered", "delivery_failed",
            "notification_error", "mms_unsupported", "mms_error",
            "mms_received", "mms_download_started", "mms_downloaded", "mms_download_failed", "mms_recovered",
            "mms_send_requested", "mms_sent", "mms_send_failed",
            "boot_locked", "boot_completed", "app_updated", "role_gained", "role_lost",
            "backup_verified", "backup_unverified", "restored_sms", "restore_failed",
        )
    }
}
