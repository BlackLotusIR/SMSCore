package com.smscore.app.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.provider.Telephony
import android.util.Log

/**
 * Trash for SMS the user deletes. A copy is written to SMS Core's private database first,
 * then the row is removed from the Android SMS store (save first, delete second).
 * Nothing is ever removed from Trash automatically: only Restore, Delete permanently or
 * Empty Trash, each confirmed by the user, take messages out.
 * MMS are not kept in Trash (only their text could be kept); they are deleted directly.
 */
class TrashRepository(
    private val resolver: ContentResolver,
    private val db: AppDatabase,
    private val sms: SmsRepository,
    private val health: Health,
) {
    private data class Raw(val id: Long, val row: AppDatabase.TrashRow, val threadId: Long = -1)

    /**
     * V1.6: called after messages leave these conversations, so their notification (and the launcher
     * badge that counts it) is refreshed or removed. Deleting an unread message used to leave both.
     */
    @Volatile var onConversationsChanged: ((Collection<Long>) -> Unit)? = null

    fun changed(threadIds: Collection<Long>) {
        val ids = threadIds.filter { it > 0 }.distinct()
        runCatching { onConversationsChanged?.invoke(ids) }.onFailure { Log.w(TAG, "refresh after delete failed: ${it.javaClass.simpleName}") }
    }

    private fun rawRows(selection: String, args: Array<String>?, origin: String, reasons: Map<Long, String>): List<Raw> {
        val out = ArrayList<Raw>()
        runCatching {
            resolver.query(Telephony.Sms.CONTENT_URI, PROJECTION, selection, args, null)?.use { c ->
                fun i(n: String) = c.getColumnIndexOrThrow(n)
                val now = System.currentTimeMillis()
                while (c.moveToNext()) {
                    val id = c.getLong(i(Telephony.Sms._ID))
                    val threadId = c.getLong(i(Telephony.Sms.THREAD_ID))
                    out += Raw(id, threadId = threadId, row = AppDatabase.TrashRow(
                        origin = origin,
                        address = c.getString(i(Telephony.Sms.ADDRESS)) ?: "",
                        body = c.getString(i(Telephony.Sms.BODY)) ?: "",
                        type = c.getInt(i(Telephony.Sms.TYPE)),
                        date = c.getLong(i(Telephony.Sms.DATE)),
                        dateSent = c.getLong(i(Telephony.Sms.DATE_SENT)),
                        read = c.getInt(i(Telephony.Sms.READ)) != 0,
                        seen = c.getInt(i(Telephony.Sms.SEEN)) != 0,
                        status = c.getInt(i(Telephony.Sms.STATUS)),
                        subId = c.getInt(i(Telephony.Sms.SUBSCRIPTION_ID)),
                        reason = reasons[id],
                        deletedAt = now,
                    ))
                }
            }
        }.onFailure { Log.w(TAG, "trash read failed: ${it.javaClass.simpleName}") }
        return out
    }

    /** Copies each row to Trash, then deletes it from the SMS store. Returns how many moved. */
    private fun move(rows: List<Raw>): Int {
        var moved = 0
        for (r in rows) {
            val trashId = runCatching { db.addTrash(r.row) }.getOrNull() ?: continue // not saved: do not delete
            if (sms.deleteSms(r.id)) moved++ else db.removeTrash(listOf(trashId))
        }
        repeat(moved) { health.count("trashed") }
        if (moved > 0) changed(rows.map { it.threadId })
        return moved
    }

    /** Selected Spam messages, already re-verified by the caller. */
    fun moveSms(ids: Collection<Long>, origin: String, reasons: Map<Long, String> = emptyMap()): Int {
        if (ids.isEmpty()) return 0
        var n = 0
        ids.chunked(500).forEach { chunk ->
            n += move(rawRows("${Telephony.Sms._ID} IN (${chunk.joinToString(",")})", null, origin, reasons))
        }
        return n
    }

    /** All SMS of a conversation go to Trash. Returns how many moved. */
    fun moveThread(threadId: Long): Int {
        val hidden = db.quarantinedIds()
        // Messages that were in Spam keep that origin, so Restore puts them back into Spam.
        val batch = "t$threadId-${System.currentTimeMillis()}"
        val rows = rawRows("${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString()), ORIGIN_CONVERSATION, emptyMap())
            .map { if (it.id in hidden) it.copy(row = it.row.copy(origin = ORIGIN_SPAM)) else it }
            .map { it.copy(row = it.row.copy(batch = batch)) }
        val n = move(rows)
        val hiddenHere = rows.map { it.id }.filter { it in hidden }
        val still = sms.smsByIds(hiddenHere).keys
        db.release(hiddenHere.filter { it !in still })
        return n
    }

    /** Conversation delete: SMS go to Trash first, then the thread (and any MMS in it) is removed. */
    fun deleteThreads(threadIds: Collection<Long>) {
        var moved = 0
        for (id in threadIds) moved += moveThread(id)
        sms.deleteThreads(threadIds)
        changed(threadIds)
        db.audit("delete_threads", "${threadIds.size} conversation(s) deleted, $moved SMS moved to Trash")
    }

    /** Single message delete: SMS go to Trash; MMS are deleted directly. */
    fun deleteMessage(m: Message) {
        if (m.isMms) { sms.deleteMessage(m); changed(listOf(m.threadId)) } else moveSms(listOf(m.id), ORIGIN_CONVERSATION)
    }

    fun items(): List<AppDatabase.TrashRow> = db.trash()

    /**
     * Puts messages back into the SMS store (and back into Spam if they came from there).
     * A message that is already in the store again (e.g. from a backup) is not duplicated.
     */
    fun restore(items: Collection<AppDatabase.TrashRow>): Int {
        var restored = 0
        val done = ArrayList<Long>()
        for (t in items) {
            try {
                val existing = sms.findSms(t.address, t.date, t.body)
                val id = existing ?: resolver.insert(Telephony.Sms.CONTENT_URI, ContentValues().apply {
                    put(Telephony.Sms.TYPE, t.type)
                    put(Telephony.Sms.ADDRESS, t.address)
                    put(Telephony.Sms.BODY, t.body)
                    put(Telephony.Sms.DATE, t.date)
                    put(Telephony.Sms.DATE_SENT, t.dateSent)
                    put(Telephony.Sms.READ, if (t.read) 1 else 0)
                    put(Telephony.Sms.SEEN, if (t.seen) 1 else 0)
                    put(Telephony.Sms.STATUS, t.status)
                    if (t.subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, t.subId)
                })?.let(ContentUris::parseId) ?: error("Provider returned null")
                if (t.origin == ORIGIN_SPAM) {
                    val threadId = sms.sms(id)?.threadId ?: -1L
                    db.quarantine(AppDatabase.QuarantineEntry(id, threadId, t.address, t.date, t.reason ?: "restored from Trash", null, System.currentTimeMillis()))
                }
                done += t.id
                restored++
            } catch (e: Exception) {
                health.error("trash_restore_failed", e.javaClass.simpleName)
            }
        }
        db.removeTrash(done)
        repeat(restored) { health.count("trash_restored") }
        db.audit("trash_restore", "$restored message(s) restored from Trash")
        return restored
    }

    /** User-confirmed permanent removal from Trash. */
    fun purge(items: Collection<AppDatabase.TrashRow>) {
        db.removeTrash(items.map { it.id })
        repeat(items.size) { health.count("trash_purged") }
        db.audit("trash_purge", "${items.size} message(s) permanently deleted from Trash by user")
    }

    companion object {
        private const val TAG = "SmsCoreTrash"
        const val ORIGIN_SPAM = "spam"
        const val ORIGIN_CONVERSATION = "conversation"
        private val PROJECTION = arrayOf(
            Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.TYPE, Telephony.Sms.DATE,
            Telephony.Sms.DATE_SENT, Telephony.Sms.READ, Telephony.Sms.SEEN, Telephony.Sms.STATUS, Telephony.Sms.SUBSCRIPTION_ID,
            Telephony.Sms.THREAD_ID,
        )
    }
}
