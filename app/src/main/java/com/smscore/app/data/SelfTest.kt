package com.smscore.app.data

import android.app.NotificationManager
import android.provider.Telephony
import com.smscore.app.SmsCoreApp
import com.smscore.backup.BackupCodec
import com.smscore.backup.BackupContent
import com.smscore.backup.SmsRecord
import com.smscore.guard.GuardEngine
import com.smscore.guard.GuardMessage
import com.smscore.guard.Mode

/**
 * V0.9 on-device self-test. Read-only and non-destructive: it never writes SMS,
 * never sends anything, and uses only made-up text for the checks that need data.
 * Results hold pass/fail and counts only, so they can go into the shared report.
 */
object SelfTest {
    data class Check(val name: String, val ok: Boolean, val detail: String)

    fun run(app: SmsCoreApp): List<Check> {
        val out = ArrayList<Check>()
        fun check(name: String, block: () -> Pair<Boolean, String>) {
            out += runCatching { block() }.fold(
                { Check(name, it.first, it.second) },
                { Check(name, false, it.javaClass.simpleName) },
            )
        }
        check("Database integrity") {
            val r = app.db.readableDatabase.rawQuery("PRAGMA quick_check", null).use { if (it.moveToFirst()) it.getString(0) else "?" }
            (r == "ok") to "quick_check=$r, schema ${app.db.readableDatabase.version}"
        }
        check("SMS store readable") {
            val n = app.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID), null, null, null)?.use { it.count }
            (n != null) to "${n ?: "no access"} SMS"
        }
        check("Default SMS app") { app.isDefaultSmsApp() to if (app.isDefaultSmsApp()) "yes" else "no" }
        check("Recovery journals") {
            val pending = app.recovery.pending().size
            val bad = app.recovery.unreadableCount()
            (bad == 0) to "pending $pending, unreadable $bad"
        }
        check("Guard rules evaluate") {
            val rules = app.db.rules()
            val engine = GuardEngine(rules, app.prefs.current.guard)
            engine.decide(GuardMessage("+10000000000", "self-test ۱۲۳ تخفیف OFF", false, -1), Mode.NEW)
            true to "${rules.size} rules, ${rules.count { it.enabled }} on"
        }
        check("Backup encryption round trip") {
            val content = BackupContent(
                System.currentTimeMillis(), "selftest",
                listOf(SmsRecord(1, "+10000000000", "سلام self-test 😀", 1L, 1L, true, true, -1, -1, false)),
            )
            val bytes = java.io.ByteArrayOutputStream().also {
                BackupCodec.encrypt(content, "selftest-password".toCharArray(), it, iterations = 1000)
            }.toByteArray()
            val back = BackupCodec.decrypt(bytes, "selftest-password".toCharArray())
            (back.messages == content.messages) to "${bytes.size} bytes"
        }
        check("Notifications") {
            val nm = app.getSystemService(NotificationManager::class.java)
            val on = nm?.areNotificationsEnabled() == true
            val channels = nm?.notificationChannels?.size ?: 0
            on to "enabled $on, $channels channels"
        }
        check("Scheduled messages") {
            val pending = app.db.scheduled("state = ?", arrayOf("pending")).size
            val exact = app.scheduler.canExact()
            (pending == 0 || exact) to "pending $pending, exact alarms ${if (exact) "allowed" else "not allowed (may be late)"}"
        }
        check("Trash") { true to "${app.db.trashCount()} messages" }
        check("Crashes recorded") {
            val n = app.health.get("crash")
            (n == 0) to if (n == 0) "none" else "$n, last: ${app.health.lastCrash() ?: "?"}"
        }
        return out
    }
}
