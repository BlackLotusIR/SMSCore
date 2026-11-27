package com.smscore.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local diagnostic counters (same "health" preferences file and key names as V0.1).
 * Counts logical events observed by this app only: it cannot see SMS that never
 * reached the app, so equal "received" and "saved" counts do not prove nothing was missed.
 */
class Health(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("health", Context.MODE_PRIVATE)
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

    fun get(key: String): Int = p.getInt(key, 0)
    fun lastError(): String? = p.getString("last_error", null)
    fun lastErrorTime(): Long = p.getLong("last_error_time", 0)
    fun lastActivity(): Long = p.getLong("last_activity", 0)

    fun simKey(subId: Int) = if (subId < 0) "received_sim_unknown" else "received_sim_$subId"

    fun allPerSim(): Map<String, Int> = p.all.filterKeys { it.startsWith("received_sim_") }
        .mapValues { (it.value as? Int) ?: 0 }

    companion object {
        /** Counter keys shown on the diagnostics screen, in display order. */
        val KEYS = listOf(
            "received", "saved", "receive_error", "journal_error", "journal_cleanup_error",
            "recovered", "journal_reconciled", "recovery_failed",
            "guard_quarantined", "guard_kept", "guard_protected", "guard_error", "restored",
            "send_requested", "send_confirmed", "send_failed", "send_partial_failed", "send_error",
            "send_status_error", "delivered", "delivery_failed",
            "notification_error", "mms_unsupported", "mms_error",
        )
    }
}
