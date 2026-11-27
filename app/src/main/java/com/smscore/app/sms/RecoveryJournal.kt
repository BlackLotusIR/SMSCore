package com.smscore.app.sms

import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Crash-safe recovery journal, compatible with V0.1: one AtomicFile JSON record
 * per incoming delivery. A record exists only while the message has not been
 * confirmed in the Android SMS store.
 *
 * Two instances exist (V0.3): the main journal in credential-encrypted storage
 * (files/recovery/, as in V0.1), and a Direct Boot journal in device-protected
 * storage used only before the first unlock. Records in the Direct Boot journal
 * are moved to the main journal as soon as the user unlocks.
 *
 * V0.1 fields: kind, address, body, sub_id, date, date_sent, pdus.
 * V0.2 adds: v, event_id, attempts. V0.3 adds: locked.
 */
class RecoveryJournal(val dir: File) {
    init { dir.mkdirs() }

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

    private fun files(): List<File> = dir.listFiles()?.filter { it.name.endsWith(".json") }.orEmpty()

    fun pending(): List<Record> = files()
        .sortedBy { it.lastModified() }
        .mapNotNull { f -> runCatching { Record(f, JSONObject(String(AtomicFile(f).readFully(), Charsets.UTF_8))) }.getOrNull() }

    /** Files that exist but cannot be parsed. They are kept, never deleted automatically. */
    fun unreadableCount(): Int = files().size - pending().size

    fun retire(record: Record): Boolean = retireFile(record.file)

    fun retireFile(file: File): Boolean {
        AtomicFile(file).delete()
        return !file.exists()
    }

    /**
     * Moves every record (readable or not, byte for byte) into [target]. A record is
     * deleted here only after its copy in [target] was written completely.
     * Returns the number of records moved.
     */
    fun moveAllTo(target: RecoveryJournal): Int {
        var moved = 0
        for (f in files()) {
            try {
                val bytes = AtomicFile(f).readFully()
                val dest = AtomicFile(File(target.dir, f.name))
                val s = dest.startWrite()
                try {
                    s.write(bytes)
                    dest.finishWrite(s)
                } catch (e: Exception) {
                    dest.failWrite(s)
                    throw e
                }
                if (retireFile(f)) moved++
            } catch (_: Exception) {
                // Leave the record where it is; the next unlock or boot tries again.
            }
        }
        return moved
    }
}
