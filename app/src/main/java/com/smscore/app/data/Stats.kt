package com.smscore.app.data

import android.content.ContentResolver
import android.provider.Telephony
import java.util.Calendar

/** Counts only, computed on the phone. Nothing is sent anywhere. */
data class Stats(
    val totalSms: Int,
    val received: Int,
    val sent: Int,
    val failed: Int,
    val conversations: Int,
    val received30: Int,
    val sent30: Int,
    val hidden: Int,
    val inTrash: Int,
    val scheduledPending: Int,
    /** Oldest first: (year*12+month, received, sent) for the last 6 months. */
    val months: List<Triple<Int, Int, Int>>,
    val topRules: List<Pair<String, Int>>,
    val topSpamSenders: List<Pair<String, Int>>,
)

object StatsCalculator {
    fun compute(resolver: ContentResolver, db: AppDatabase, contacts: ContactsRepository, conversations: Int): Stats {
        val now = System.currentTimeMillis()
        val since30 = now - 30L * 24 * 3_600_000L
        val cal = Calendar.getInstance()
        val thisMonth = cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH)
        val monthKeys = (5 downTo 0).map { thisMonth - it }
        val recvByMonth = HashMap<Int, Int>(); val sentByMonth = HashMap<Int, Int>()
        var total = 0; var received = 0; var sent = 0; var failed = 0; var r30 = 0; var s30 = 0
        runCatching {
            resolver.query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.TYPE, Telephony.Sms.DATE), null, null, null)?.use { c ->
                val m = Calendar.getInstance()
                while (c.moveToNext()) {
                    total++
                    val type = c.getInt(0); val date = c.getLong(1)
                    m.timeInMillis = date
                    val key = m.get(Calendar.YEAR) * 12 + m.get(Calendar.MONTH)
                    when (type) {
                        Telephony.Sms.MESSAGE_TYPE_INBOX -> {
                            received++; if (date >= since30) r30++
                            if (key in monthKeys) recvByMonth[key] = (recvByMonth[key] ?: 0) + 1
                        }
                        Telephony.Sms.MESSAGE_TYPE_SENT -> {
                            sent++; if (date >= since30) s30++
                            if (key in monthKeys) sentByMonth[key] = (sentByMonth[key] ?: 0) + 1
                        }
                        Telephony.Sms.MESSAGE_TYPE_FAILED -> failed++
                    }
                }
            }
        }
        val hits = db.ruleHits()
        val topRules = db.rules().map { (it.name.ifBlank { "#" + it.id }) to (hits[it.id] ?: 0) }
            .filter { it.second > 0 }.sortedByDescending { it.second }.take(5)
        val quarantined = db.quarantined()
        val topSenders = quarantined.groupingBy { it.address }.eachCount().entries
            .sortedByDescending { it.value }.take(5).map { contacts.lookup(it.key).displayName to it.value }
        return Stats(
            totalSms = total, received = received, sent = sent, failed = failed, conversations = conversations,
            received30 = r30, sent30 = s30, hidden = quarantined.size, inTrash = db.trashCount(),
            scheduledPending = db.scheduled("state = ?", arrayOf("pending")).size,
            months = monthKeys.map { Triple(it, recvByMonth[it] ?: 0, sentByMonth[it] ?: 0) },
            topRules = topRules, topSpamSenders = topSenders,
        )
    }
}
