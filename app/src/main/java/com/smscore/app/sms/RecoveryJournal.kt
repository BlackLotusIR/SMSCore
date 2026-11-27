package com.smscore.app.sms

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Crash-safe recovery journal, compatible with V0.1: one AtomicFile JSON record
 * per incoming delivery in files/recovery/. A record exists only while the
 * message has not been confirmed in the Android SMS store.
 *
 * V0.1 fields: kind, address, body, sub_id, date, date_sent, pdus.
 * V0.2 adds: v, event_id, attempts.
 */
class RecoveryJournal(context: Context) {
    val dir: File = File(context.filesDir, "recovery").apply { mkdirs() }

    data class Record(val file: File, val json: JSONObject) {
        val kind: String get() = json.optString("kind")
        val address: String get() = json.optString("address")
        val body: String get() = json.optString("body")
        val subId: Int get() = json.optInt("sub_id", -1)
        val date: Long get() = json.optLong("date")
        val dateSent: Long get() = json.optLong("date_sent")
        val attempts: Int get() = json.optInt("attempts", 0)
        val ageMillis: Long get() = System.currentTimeMillis() - file.lastModified()
    }

    fun write(data: JSONObject): File {
        data.put("v", 2)
        if (!data.has("event_id")) data.put("event_id", UUID.randomUUID().toString())
        val f = File(dir, data.getString("event_id") + ".json")
        writeAtomic(f, data)
        return f
    }

    fun update(record: Record) = writeAtomic(record.file, record.json)

    private fun writeAtomic(f: File, data: JSONObject) {
        val a = AtomicFile(f)
        val s = a.startWrite()
        try {
            s.write(data.toString().toByteArray(Charsets.UTF_8))
            a.finishWrite(s)
        } catch (e: Exception) {
            a.failWrite(s)
            throw e
        }
    }

    fun pending(): List<Record> = dir.listFiles()
        ?.filter { it.name.endsWith(".json") }
        ?.sortedBy { it.lastModified() }
        ?.mapNotNull { f -> runCatching { Record(f, JSONObject(String(AtomicFile(f).readFully(), Charsets.UTF_8))) }.getOrNull() }
        .orEmpty()

    /** Files that exist but cannot be parsed. They are kept, never deleted automatically. */
    fun unreadableCount(): Int = (dir.listFiles()?.count { it.name.endsWith(".json") } ?: 0) - pending().size

    fun retire(record: Record): Boolean = retireFile(record.file)

    fun retireFile(file: File): Boolean {
        AtomicFile(file).delete()
        return !file.exists()
    }
}
