package com.smscore.app.mms

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony
import com.smscore.mms.Charsets2
import com.smscore.mms.MessageType
import com.smscore.mms.Pdu
import com.smscore.mms.PduPart
import com.smscore.mms.cleanAddress

/**
 * Writes MMS into the Android MMS store (android.provider.Telephony.Mms) using only
 * documented content-provider columns. Needs only a ContentResolver, so it also
 * works before the first unlock (Direct Boot).
 */
object MmsStore {
    const val ADDR_FROM = 137
    const val ADDR_TO = 151
    const val ADDR_CC = 130
    const val BOX_INBOX = 1
    const val BOX_SENT = 2
    const val BOX_OUTBOX = 4
    const val BOX_FAILED = 5

    private fun addrUri(id: Long) = Uri.parse("content://mms/$id/addr")
    private fun partUri(id: Long) = Uri.parse("content://mms/$id/part")

    /** An existing row for this MMS notification (carriers sometimes repeat the push). */
    fun findByLocationOrTransaction(resolver: ContentResolver, contentLocation: String?, transactionId: String?): Long? {
        val sel = ArrayList<String>(); val args = ArrayList<String>()
        if (!contentLocation.isNullOrEmpty()) { sel += "${Telephony.Mms.CONTENT_LOCATION} = ?"; args += contentLocation }
        if (!transactionId.isNullOrEmpty()) { sel += "${Telephony.Mms.TRANSACTION_ID} = ?"; args += transactionId }
        if (sel.isEmpty()) return null
        return resolver.query(Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID), sel.joinToString(" OR "), args.toTypedArray(), null)
            ?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    }

    /**
     * Saves an M-Notification.ind as an inbox row (message type 130). This is the
     * durable record that an MMS exists, before anything is downloaded. Shows in the
     * conversation with a Download button until the full message is stored.
     */
    fun insertNotification(context: Context, n: Pdu, subId: Int, receivedMillis: Long): Long {
        val resolver = context.contentResolver
        val from = n.from?.let(::cleanAddress)?.takeIf { it.isNotBlank() } ?: "unknown"
        val threadId = Telephony.Threads.getOrCreateThreadId(context, setOf(from))
        val v = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, threadId)
            put(Telephony.Mms.DATE, receivedMillis / 1000)
            put(Telephony.Mms.MESSAGE_BOX, BOX_INBOX)
            put(Telephony.Mms.READ, 0)
            put(Telephony.Mms.SEEN, 0)
            put(Telephony.Mms.MESSAGE_TYPE, MessageType.NOTIFICATION_IND)
            put(Telephony.Mms.MMS_VERSION, n.version ?: 0x12)
            n.transactionId?.let { put(Telephony.Mms.TRANSACTION_ID, it) }
            n.contentLocation?.let { put(Telephony.Mms.CONTENT_LOCATION, it) }
            n.messageSize?.let { put(Telephony.Mms.MESSAGE_SIZE, it) }
            n.expiryEpochSeconds(receivedMillis / 1000)?.let { put(Telephony.Mms.EXPIRY, it) }
            n.subject?.let { put(Telephony.Mms.SUBJECT, it); put(Telephony.Mms.SUBJECT_CHARSET, Charsets2.UTF_8) }
            n.messageClass?.let { put(Telephony.Mms.MESSAGE_CLASS, it) }
            if (subId >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, subId)
        }
        val uri = resolver.insert(Telephony.Mms.Inbox.CONTENT_URI, v) ?: error("MMS store returned null")
        val id = ContentUris.parseId(uri)
        insertAddr(resolver, id, from, ADDR_FROM)
        return id
    }

    /**
     * Stores a downloaded M-Retrieve.conf as a complete inbox MMS. [participants] are
     * the other people in the conversation (sender plus other recipients, without us).
     * Returns the new row id. The caller removes the notification placeholder after this succeeds.
     */
    fun insertRetrieved(context: Context, r: Pdu, notificationRow: NotificationRow, participants: Set<String>): Long {
        val resolver = context.contentResolver
        val threadId = Telephony.Threads.getOrCreateThreadId(context, participants.ifEmpty { setOf(notificationRow.from) })
        val media = r.parts.any { !it.isText && !it.isSmil }
        val v = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, threadId)
            put(Telephony.Mms.DATE, notificationRow.dateSeconds)
            r.dateSeconds?.let { put(Telephony.Mms.DATE_SENT, it) }
            put(Telephony.Mms.MESSAGE_BOX, BOX_INBOX)
            put(Telephony.Mms.READ, 0)
            put(Telephony.Mms.SEEN, 0)
            put(Telephony.Mms.MESSAGE_TYPE, MessageType.RETRIEVE_CONF)
            put(Telephony.Mms.MMS_VERSION, r.version ?: 0x12)
            put(Telephony.Mms.CONTENT_TYPE, r.contentType?.mediaType ?: "application/vnd.wap.multipart.related")
            r.messageId?.let { put(Telephony.Mms.MESSAGE_ID, it) }
            (r.transactionId ?: notificationRow.transactionId)?.let { put(Telephony.Mms.TRANSACTION_ID, it) }
            notificationRow.contentLocation?.let { put(Telephony.Mms.CONTENT_LOCATION, it) }
            (r.subject ?: notificationRow.subject)?.let { put(Telephony.Mms.SUBJECT, it); put(Telephony.Mms.SUBJECT_CHARSET, Charsets2.UTF_8) }
            put(Telephony.Mms.MESSAGE_CLASS, r.messageClass ?: "personal")
            put(Telephony.Mms.MESSAGE_SIZE, r.parts.sumOf { it.data.size })
            put(Telephony.Mms.TEXT_ONLY, if (media) 0 else 1)
            if (notificationRow.subId >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, notificationRow.subId)
        }
        val uri = resolver.insert(Telephony.Mms.Inbox.CONTENT_URI, v) ?: error("MMS store returned null")
        val id = ContentUris.parseId(uri)
        try {
            insertAddr(resolver, id, r.from?.let(::cleanAddress) ?: notificationRow.from, ADDR_FROM)
            r.to.forEach { insertAddr(resolver, id, cleanAddress(it), ADDR_TO) }
            r.cc.forEach { insertAddr(resolver, id, cleanAddress(it), ADDR_CC) }
            r.parts.forEach { insertPart(resolver, id, it) }
        } catch (e: Exception) {
            // Incomplete copy: remove it so the placeholder (which still exists) stays the only record.
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return id
    }

    /** Outgoing MMS, stored in the outbox before sending. */
    fun insertOutgoing(context: Context, recipients: List<String>, parts: List<PduPart>, subId: Int, transactionId: String, nowMillis: Long): Long {
        val resolver = context.contentResolver
        val threadId = Telephony.Threads.getOrCreateThreadId(context, recipients.toSet())
        val media = parts.any { !it.isText && !it.isSmil }
        val v = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, threadId)
            put(Telephony.Mms.DATE, nowMillis / 1000)
            put(Telephony.Mms.DATE_SENT, nowMillis / 1000)
            put(Telephony.Mms.MESSAGE_BOX, BOX_OUTBOX)
            put(Telephony.Mms.READ, 1)
            put(Telephony.Mms.SEEN, 1)
            put(Telephony.Mms.MESSAGE_TYPE, MessageType.SEND_REQ)
            put(Telephony.Mms.MMS_VERSION, 0x12)
            put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related")
            put(Telephony.Mms.TRANSACTION_ID, transactionId)
            put(Telephony.Mms.MESSAGE_CLASS, "personal")
            put(Telephony.Mms.MESSAGE_SIZE, parts.sumOf { it.data.size })
            put(Telephony.Mms.TEXT_ONLY, if (media) 0 else 1)
            if (subId >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, subId)
        }
        val uri = resolver.insert(Telephony.Mms.Outbox.CONTENT_URI, v) ?: error("MMS store returned null")
        val id = ContentUris.parseId(uri)
        try {
            insertAddr(resolver, id, "insert-address-token", ADDR_FROM)
            recipients.forEach { insertAddr(resolver, id, it, ADDR_TO) }
            parts.forEach { insertPart(resolver, id, it) }
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return id
    }

    fun setBox(resolver: ContentResolver, id: Long, box: Int, messageId: String? = null, responseStatus: Int? = null) {
        resolver.update(ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, id), ContentValues().apply {
            put(Telephony.Mms.MESSAGE_BOX, box)
            messageId?.let { put(Telephony.Mms.MESSAGE_ID, it) }
            responseStatus?.let { put(Telephony.Mms.RESPONSE_STATUS, it) }
        }, null, null)
    }

    fun delete(resolver: ContentResolver, id: Long) =
        resolver.delete(ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, id), null, null)

    data class NotificationRow(
        val id: Long, val from: String, val dateSeconds: Long, val subId: Int,
        val contentLocation: String?, val transactionId: String?, val expirySeconds: Long, val subject: String?,
    )

    /** Notification placeholders (type 130) that have not been downloaded yet. */
    fun notificationRows(resolver: ContentResolver, onlyId: Long? = null): List<NotificationRow> {
        val sel = "${Telephony.Mms.MESSAGE_TYPE} = ${MessageType.NOTIFICATION_IND}" + if (onlyId != null) " AND ${Telephony.Mms._ID} = $onlyId" else ""
        val out = ArrayList<NotificationRow>()
        resolver.query(
            Telephony.Mms.CONTENT_URI,
            arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.SUBSCRIPTION_ID, Telephony.Mms.CONTENT_LOCATION,
                Telephony.Mms.TRANSACTION_ID, Telephony.Mms.EXPIRY, Telephony.Mms.SUBJECT),
            sel, null, "${Telephony.Mms.DATE} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                out += NotificationRow(
                    id = id, from = sender(resolver, id) ?: "unknown", dateSeconds = c.getLong(1),
                    subId = if (c.isNull(2)) -1 else c.getInt(2), contentLocation = c.getString(3), transactionId = c.getString(4),
                    expirySeconds = if (c.isNull(5)) 0 else c.getLong(5), subject = c.getString(6),
                )
            }
        }
        return out
    }

    fun sender(resolver: ContentResolver, id: Long): String? =
        resolver.query(addrUri(id), arrayOf("address"), "type = $ADDR_FROM", null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun insertAddr(resolver: ContentResolver, id: Long, address: String, type: Int) {
        resolver.insert(addrUri(id), ContentValues().apply {
            put("address", address); put("type", type); put("charset", Charsets2.UTF_8)
        })
    }

    private fun insertPart(resolver: ContentResolver, id: Long, p: PduPart) {
        val v = ContentValues().apply {
            put("ct", p.contentType)
            p.contentId?.let { put("cid", it) }
            p.contentLocation?.let { put("cl", it) }
            p.name?.let { put("name", it) }
            if (p.isText || p.isSmil) {
                put("chset", p.charset ?: Charsets2.UTF_8)
                put("text", p.text())
            }
        }
        val uri = resolver.insert(partUri(id), v) ?: error("Part insert failed")
        if (!p.isText && !p.isSmil) {
            resolver.openOutputStream(uri)?.use { it.write(p.data) } ?: error("Part data write failed")
        }
    }
}
