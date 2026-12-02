package com.smscore.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/**
 * Reads and writes the system SMS/MMS store (android.provider.Telephony).
 * As the default SMS app we are the only app allowed to write there, and we
 * are responsible for storing both incoming and sent messages.
 */
class SmsRepository(
    private val context: Context,
    private val contacts: ContactsRepository,
    private val db: AppDatabase,
) {
    private val resolver get() = context.contentResolver

    private fun canRead() =
        context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /** Emits whenever anything in the SMS/MMS store changes. */
    fun providerChanges(): Flow<Unit> = callbackFlow {
        trySend(Unit)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        resolver.registerContentObserver(MMS_SMS, true, observer)
        resolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.conflate()

    // ---------------------------------------------------------------- reading

    fun conversations(): List<Conversation> {
        if (!canRead()) return emptyList()
        val flags = db.allThreadFlags()
        val hidden = db.quarantined().groupBy { it.threadId }
        val hiddenIds = hidden.values.flatten().mapTo(HashSet()) { it.smsId }
        val addresses = canonicalAddresses()
        val unread = unreadCounts(hiddenIds)
        val out = ArrayList<Conversation>()
        val cursor = runCatching {
            resolver.query(
                THREADS_SIMPLE,
                arrayOf("_id", "date", "message_count", "recipient_ids", "snippet", "read"),
                null, null, "date DESC"
            )
        }.onFailure { Log.w(TAG, "threads query failed: ${it.javaClass.simpleName}") }.getOrNull() ?: return emptyList()
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val count = c.getInt(2)
                if (count == 0) continue
                val hiddenHere = hidden[id].orEmpty()
                var snippet = c.getString(4) ?: ""
                var date = c.getLong(1)
                if (hiddenHere.isNotEmpty()) {
                    // Do not show a hidden spam text as the snippet.
                    val visible = messages(id, limit = 30).lastOrNull { !it.quarantined }
                    if (visible == null) {
                        if (hiddenHere.size >= count) continue // the whole thread is quarantined
                    } else {
                        snippet = visible.body.ifEmpty { "Attachment" }
                        date = visible.date
                    }
                }
                var recipientAddresses = (c.getString(3) ?: "")
                    .split(' ')
                    .mapNotNull { it.toLongOrNull()?.let(addresses::get) }
                    .filter { it.isNotBlank() }
                // V1.4: some phones leave recipient_ids unresolved; fall back to the messages' own addresses
                // instead of showing "Unknown".
                if (recipientAddresses.isEmpty()) recipientAddresses = addressesInThread(id)
                val recipients = recipientAddresses.map(contacts::lookup)
                val f = flags[id]
                out += Conversation(
                    threadId = id,
                    recipients = recipients,
                    snippet = snippet,
                    date = date,
                    unreadCount = unread[id] ?: 0,
                    messageCount = count,
                    pinned = f?.pinned == true,
                    archived = f?.archived == true,
                    muted = f?.muted == true,
                    hasDraft = !f?.draft.isNullOrBlank(),
                    category = f?.category ?: 0,
                )
            }
        }
        out.sortWith(compareByDescending<Conversation> { it.pinned }.thenByDescending { it.date })
        return out
    }

    private fun addressesInThread(threadId: Long): List<String> = runCatching {
        resolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS),
            "${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString()), "${Telephony.Sms.DATE} DESC LIMIT 200"
        )?.use { c -> buildList { while (c.moveToNext()) c.getString(0)?.takeIf { it.isNotBlank() }?.let(::add) } }.orEmpty()
            .distinctBy { ContactsRepository.nicknameKey(it) }
    }.getOrDefault(emptyList())

    fun conversation(threadId: Long): Conversation? = conversations().firstOrNull { it.threadId == threadId }

    private fun canonicalAddresses(): Map<Long, String> {
        val map = HashMap<Long, String>()
        runCatching {
            resolver.query(CANONICAL_ADDRESSES, arrayOf("_id", "address"), null, null, null)?.use { c ->
                while (c.moveToNext()) map[c.getLong(0)] = c.getString(1) ?: ""
            }
        }.onFailure { Log.w(TAG, "canonical addresses failed: ${it.javaClass.simpleName}") }
        return map
    }

    private fun unreadCounts(hiddenIds: Set<Long>): Map<Long, Int> {
        val map = HashMap<Long, Int>()
        runCatching {
            resolver.query(
                Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms._ID),
                "${Telephony.Sms.READ} = 0", null, null
            )?.use { c -> while (c.moveToNext()) if (c.getLong(1) !in hiddenIds) map.merge(c.getLong(0), 1, Int::plus) }
            resolver.query(
                Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms.THREAD_ID),
                "${Telephony.Mms.READ} = 0", null, null
            )?.use { c -> while (c.moveToNext()) map.merge(c.getLong(0), 1, Int::plus) }
        }
        return map
    }

    fun messages(threadId: Long, limit: Int = 1000): List<Message> {
        if (!canRead()) return emptyList()
        val list = ArrayList<Message>()
        val hiddenIds = db.quarantinedIds()
        val outgoing = db.allOutgoing()
        querySorted(
            Telephony.Sms.CONTENT_URI, SMS_PROJECTION,
            "${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString()), limit
        )?.use { c ->
            while (c.moveToNext()) {
                val m = smsFrom(c)
                val o = outgoing[smsUri(m.id).toString()]
                list += m.copy(
                    quarantined = m.id in hiddenIds,
                    partsTotal = o?.partsTotal ?: 0,
                    partsFailed = o?.failed ?: 0,
                )
            }
        }
        querySorted(
            Telephony.Mms.CONTENT_URI, MMS_PROJECTION,
            "${Telephony.Mms.THREAD_ID} = ?", arrayOf(threadId.toString()), limit
        )?.use { c -> while (c.moveToNext()) list += mmsFrom(c) }
        list.sortBy { it.date }
        return if (list.size > limit) list.takeLast(limit) else list
    }

    fun search(query: String, limit: Int = 200): List<SearchResult> {
        if (!canRead() || query.isBlank()) return emptyList()
        val titles = HashMap<Long, String>()
        val hiddenIds = db.quarantinedIds()
        val out = ArrayList<SearchResult>()
        val escaped = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        querySorted(
            Telephony.Sms.CONTENT_URI, SMS_PROJECTION,
            "${Telephony.Sms.BODY} LIKE ? ESCAPE '\\'", arrayOf("%$escaped%"), limit
        )?.use { c ->
            while (c.moveToNext()) {
                val m = smsFrom(c)
                if (m.id in hiddenIds) continue
                val title = titles.getOrPut(m.threadId) { contacts.lookup(m.address).displayName }
                out += SearchResult(m, title)
            }
        }
        return out
    }

    /** Sorted newest first with a LIMIT; falls back to no LIMIT on providers that reject it. */
    private fun querySorted(uri: Uri, projection: Array<String>, sel: String?, args: Array<String>?, limit: Int): Cursor? =
        runCatching { resolver.query(uri, projection, sel, args, "date DESC LIMIT $limit") }
            .recoverCatching { resolver.query(uri, projection, sel, args, "date DESC") }
            .onFailure { Log.w(TAG, "query failed: ${it.javaClass.simpleName}") }
            .getOrNull()

    private fun smsFrom(c: Cursor): Message {
        val type = c.getInt(c.getColumnIndexOrThrow(Telephony.Sms.TYPE))
        val status = c.getInt(c.getColumnIndexOrThrow(Telephony.Sms.STATUS))
        val date = c.getLong(c.getColumnIndexOrThrow(Telephony.Sms.DATE))
        val box = MessageBox.fromSmsType(type)
        return Message(
            id = c.getLong(c.getColumnIndexOrThrow(Telephony.Sms._ID)),
            threadId = c.getLong(c.getColumnIndexOrThrow(Telephony.Sms.THREAD_ID)),
            address = c.getString(c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)) ?: "",
            body = c.getString(c.getColumnIndexOrThrow(Telephony.Sms.BODY)) ?: "",
            date = date,
            box = box,
            read = c.getInt(c.getColumnIndexOrThrow(Telephony.Sms.READ)) != 0,
            delivery = when (box) {
                MessageBox.INBOX, MessageBox.DRAFT -> DeliveryStatus.NONE
                MessageBox.FAILED -> DeliveryStatus.FAILED
                MessageBox.OUTBOX, MessageBox.QUEUED ->
                    // No callback after 10 minutes: the app may have been killed mid-send.
                    if (System.currentTimeMillis() - date > 10 * 60_000L) DeliveryStatus.UNKNOWN else DeliveryStatus.QUEUED
                MessageBox.SENT -> when (status) {
                    Telephony.Sms.STATUS_COMPLETE -> DeliveryStatus.DELIVERED
                    Telephony.Sms.STATUS_FAILED -> DeliveryStatus.FAILED
                    else -> DeliveryStatus.SENT
                }
            },
            subscriptionId = c.getInt(c.getColumnIndexOrThrow(Telephony.Sms.SUBSCRIPTION_ID)),
            errorCode = c.getInt(c.getColumnIndexOrThrow(Telephony.Sms.ERROR_CODE)),
        )
    }

    private fun mmsFrom(c: Cursor): Message {
        val id = c.getLong(c.getColumnIndexOrThrow(Telephony.Mms._ID))
        val box = MessageBox.fromMmsBox(c.getInt(c.getColumnIndexOrThrow(Telephony.Mms.MESSAGE_BOX)))
        val isNotification = c.getInt(c.getColumnIndexOrThrow(Telephony.Mms.MESSAGE_TYPE)) == 130
        val parts = if (isNotification) emptyList() else mmsParts(id)
        val app = context.applicationContext as com.smscore.app.SmsCoreApp
        val pending = if (!isNotification) null else {
            val st = runCatching { app.mms.downloadState(id) }.getOrNull()
            MmsPending(
                sizeBytes = c.getLong(c.getColumnIndexOrThrow(Telephony.Mms.MESSAGE_SIZE)),
                expiresAt = c.getLong(c.getColumnIndexOrThrow(Telephony.Mms.EXPIRY)) * 1000L,
                downloading = st == com.smscore.app.mms.MmsManager.DownloadState.RUNNING,
                failed = st == com.smscore.app.mms.MmsManager.DownloadState.FAILED,
            )
        }
        return Message(
            id = id,
            threadId = c.getLong(c.getColumnIndexOrThrow(Telephony.Mms.THREAD_ID)),
            address = mmsSender(id, box) ?: "",
            body = parts.mapNotNull { it.text }.joinToString("\n"),
            // MMS dates are stored in seconds.
            date = c.getLong(c.getColumnIndexOrThrow(Telephony.Mms.DATE)) * 1000L,
            box = box,
            read = c.getInt(c.getColumnIndexOrThrow(Telephony.Mms.READ)) != 0,
            delivery = when (box) {
                MessageBox.SENT -> DeliveryStatus.SENT
                MessageBox.OUTBOX -> DeliveryStatus.QUEUED
                MessageBox.FAILED -> DeliveryStatus.FAILED
                else -> DeliveryStatus.NONE
            },
            subscriptionId = c.getInt(c.getColumnIndexOrThrow(Telephony.Mms.SUBSCRIPTION_ID)),
            isMms = true,
            mmsPending = pending,
            parts = parts.filter { it.text == null || it.contentType != "text/plain" || it.text.isNotEmpty() },
        )
    }

    private fun mmsSender(id: Long, box: MessageBox): String? {
        val uri = Uri.parse("content://mms/$id/addr")
        // 137 = PduHeaders.FROM, 151 = PduHeaders.TO
        val type = if (box.isIncoming) 137 else 151
        return runCatching {
            resolver.query(uri, arrayOf("address"), "type = ?", arrayOf(type.toString()), null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun mmsParts(id: Long): List<MmsPart> {
        val out = ArrayList<MmsPart>()
        runCatching {
            resolver.query(
                MMS_PART, arrayOf("_id", "ct", "text"), "mid = ?", arrayOf(id.toString()), null
            )?.use { c ->
                while (c.moveToNext()) {
                    val ct = c.getString(1) ?: continue
                    if (ct == "application/smil") continue
                    val partUri = ContentUris.withAppendedId(MMS_PART, c.getLong(0))
                    out += MmsPart(partUri, ct, if (ct.startsWith("text/")) c.getString(2) ?: "" else null)
                }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- writing

    /**
     * V1.6: the existing one-to-one conversation with [address], or -1. Never creates one: on the owner's
     * phone getOrCreateThreadId gave two different new numbers the same conversation.
     */
    fun existingThreadFor(address: String): Long =
        conversations().firstOrNull { c -> c.addresses.isNotEmpty() && com.smscore.guard.ThreadSplit.onlyNumber(c.addresses, address) }
            ?.threadId ?: -1L

    /** V1.6: the addresses of every SMS in a conversation (one entry per message). */
    fun smsAddresses(threadId: Long): List<String> = runCatching {
        resolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS),
            "${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString()), null
        )?.use { c -> buildList { while (c.moveToNext()) add(c.getString(0).orEmpty()) } }.orEmpty()
    }.getOrDefault(emptyList())

    private fun hasMms(threadId: Long): Boolean = runCatching {
        resolver.query(
            Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID),
            "${Telephony.Mms.THREAD_ID} = ?", arrayOf(threadId.toString()), null
        )?.use { it.count > 0 } ?: false
    }.getOrDefault(true) // unsure: treat as a group, never offer to separate

    /** V1.6: the different numbers of a one-to-one conversation that holds messages of several numbers, else empty. */
    fun mixedNumbers(threadId: Long): List<String> {
        if (!canRead() || threadId <= 0) return emptyList()
        val addresses = smsAddresses(threadId)
        return if (com.smscore.guard.ThreadSplit.isMixed(addresses, hasMms(threadId))) com.smscore.guard.ThreadSplit.distinctNumbers(addresses) else emptyList()
    }

    /** Result of [separateByNumber]: [moved] SMS now sit in [conversations] one-to-one conversations. */
    data class SeparateResult(val moved: Int, val conversations: Int, val complete: Boolean)

    /**
     * V1.6: repairs a conversation that mixes several numbers (see [mixedNumbers]). Each SMS is copied
     * without a conversation id, so the SMS store files it under its own number, and the original is
     * deleted only after its copy is saved (save first, delete second). Messages hidden by Guard
     * ([skipIds]) stay where they are. Stops, removing the copy it just made, if the store puts two
     * numbers into the same conversation again.
     */
    fun separateByNumber(threadId: Long, skipIds: Set<Long>): SeparateResult {
        val numbers = mixedNumbers(threadId)
        if (numbers.size < 2) return SeparateResult(0, 0, true)
        data class Row(val id: Long, val values: ContentValues, val group: Int)
        val rows = ArrayList<Row>()
        runCatching {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.TYPE, Telephony.Sms.DATE,
                    Telephony.Sms.DATE_SENT, Telephony.Sms.READ, Telephony.Sms.SEEN, Telephony.Sms.STATUS,
                    Telephony.Sms.SUBSCRIPTION_ID, Telephony.Sms.ERROR_CODE,
                ),
                "${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString()), "${Telephony.Sms.DATE} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    if (id in skipIds) continue
                    val address = c.getString(1).orEmpty()
                    val sub = c.getInt(9)
                    rows += Row(id, ContentValues().apply {
                        put(Telephony.Sms.ADDRESS, address)
                        put(Telephony.Sms.BODY, c.getString(2).orEmpty())
                        put(Telephony.Sms.TYPE, c.getInt(3))
                        put(Telephony.Sms.DATE, c.getLong(4))
                        put(Telephony.Sms.DATE_SENT, c.getLong(5))
                        put(Telephony.Sms.READ, c.getInt(6))
                        put(Telephony.Sms.SEEN, c.getInt(7))
                        put(Telephony.Sms.STATUS, c.getInt(8))
                        if (sub >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, sub)
                        put(Telephony.Sms.ERROR_CODE, c.getInt(10))
                    }, com.smscore.guard.ThreadSplit.groupOf(address, numbers))
                }
            }
        }.onFailure { Log.w(TAG, "separate read failed: ${it.javaClass.simpleName}") }
        val landing = HashMap<Int, Long>() // number index -> conversation its copies went to
        var moved = 0
        for (row in rows) {
            if (row.group < 0) continue
            val copy = runCatching { resolver.insert(Telephony.Sms.CONTENT_URI, row.values) }.getOrNull() ?: break
            val landed = sms(ContentUris.parseId(copy))?.threadId ?: -1L
            val other = landing.entries.firstOrNull { it.key != row.group && it.value == landed }
            if (landed <= 0 || other != null) {
                // The store merged two numbers again (or lost the copy): undo this copy and stop.
                runCatching { resolver.delete(copy, null, null) }
                Log.w(TAG, "separate stopped: numbers share a conversation")
                return SeparateResult(moved, landing.values.toSet().size, false)
            }
            landing[row.group] = landed
            if (landed == threadId) { // the store kept this number here: the copy is a duplicate, drop it
                runCatching { resolver.delete(copy, null, null) }
                continue
            }
            if (deleteSms(row.id)) moved++ else { runCatching { resolver.delete(copy, null, null) }; break }
        }
        val complete = com.smscore.guard.ThreadSplit.landedSeparately(landing.mapKeys { numbers[it.key] }) && landing.size == numbers.size
        return SeparateResult(moved, landing.values.toSet().size, complete && mixedNumbers(threadId).isEmpty())
    }

    fun insertIncoming(address: String, body: String, date: Long, dateSent: Long, subId: Int, read: Boolean = false): Uri? =
        insertIncoming(resolver, address, body, date, dateSent, subId, read)

    /** Finds an incoming row written from a journal record (same address, receive time and text). */
    fun findIncoming(address: String, date: Long, body: String): List<Long> {
        val out = ArrayList<Long>()
        resolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY),
            "${Telephony.Sms.ADDRESS} = ? AND ${Telephony.Sms.DATE} = ? AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}",
            arrayOf(address, date.toString()), null
        )?.use { c -> while (c.moveToNext()) if (c.getString(1) == body) out += c.getLong(0) }
        return out
    }

    /** One SMS row by id, or null if it no longer exists. */
    fun sms(id: Long): Message? = runCatching {
        resolver.query(smsUri(id), SMS_PROJECTION, null, null, null)?.use { c -> if (c.moveToFirst()) smsFrom(c) else null }
    }.getOrNull()

    /** Many SMS rows by id. */
    fun smsByIds(ids: Collection<Long>): Map<Long, Message> {
        val out = HashMap<Long, Message>()
        ids.chunked(500).forEach { chunk ->
            runCatching {
                resolver.query(
                    Telephony.Sms.CONTENT_URI, SMS_PROJECTION,
                    "${Telephony.Sms._ID} IN (${chunk.joinToString(",")})", null, null
                )?.use { c -> while (c.moveToNext()) smsFrom(c).let { out[it.id] = it } }
            }
        }
        return out
    }

    /** Newest incoming SMS, for Guard simulation. */
    fun recentIncoming(limit: Int): List<Message> {
        if (!canRead()) return emptyList()
        val out = ArrayList<Message>()
        querySorted(
            Telephony.Sms.CONTENT_URI, SMS_PROJECTION,
            "${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}", null, limit
        )?.use { c -> while (c.moveToNext() && out.size < limit) out += smsFrom(c) }
        return out
    }

    fun markRead(smsId: Long) = update(smsUri(smsId), ContentValues().apply {
        put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1)
    })

    /** Puts a failed message back into the outbox before a user-initiated retry. */
    fun markQueued(uri: Uri, subId: Int) = update(uri, ContentValues().apply {
        put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
        put(Telephony.Sms.SUBSCRIPTION_ID, subId)
        put(Telephony.Sms.ERROR_CODE, 0)
        put(Telephony.Sms.DATE, System.currentTimeMillis())
    })

    fun insertOutgoing(address: String, body: String, subId: Int, threadId: Long, expectDelivery: Boolean): Uri? {
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
            put(Telephony.Sms.STATUS, if (expectDelivery) Telephony.Sms.STATUS_PENDING else Telephony.Sms.STATUS_NONE)
            if (subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
            if (threadId > 0) put(Telephony.Sms.THREAD_ID, threadId)
        }
        return runCatching { resolver.insert(Telephony.Sms.CONTENT_URI, values) }
            .onFailure { Log.e(TAG, "insert outgoing failed: ${it.javaClass.simpleName}") }
            .getOrNull()
    }

    fun markSent(uri: Uri) = update(uri, ContentValues().apply {
        put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
    })

    fun markFailed(uri: Uri, errorCode: Int) = update(uri, ContentValues().apply {
        put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_FAILED)
        put(Telephony.Sms.ERROR_CODE, errorCode)
    })

    fun markDelivered(uri: Uri, delivered: Boolean) = update(uri, ContentValues().apply {
        put(Telephony.Sms.STATUS, if (delivered) Telephony.Sms.STATUS_COMPLETE else Telephony.Sms.STATUS_FAILED)
    })

    fun markThreadRead(threadId: Long) {
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        update(Telephony.Sms.CONTENT_URI, values, "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0", arrayOf(threadId.toString()))
        val mms = ContentValues().apply {
            put(Telephony.Mms.READ, 1)
            put(Telephony.Mms.SEEN, 1)
        }
        update(Telephony.Mms.CONTENT_URI, mms, "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.READ} = 0", arrayOf(threadId.toString()))
    }

    fun markThreadUnread(threadId: Long) {
        // Mark the newest incoming message unread so the thread shows as unread.
        resolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID),
            "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX}",
            arrayOf(threadId.toString()), "date DESC"
        )?.use { c ->
            if (c.moveToFirst()) {
                update(
                    ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, c.getLong(0)),
                    ContentValues().apply { put(Telephony.Sms.READ, 0) }
                )
            }
        }
    }

    fun deleteThreads(threadIds: Collection<Long>) {
        for (id in threadIds) {
            runCatching { resolver.delete(ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, id), null, null) }
                .onFailure { Log.w(TAG, "delete thread failed: ${it.javaClass.simpleName}") }
        }
        db.forgetThreads(threadIds)
    }

    fun deleteMessage(message: Message) {
        val base = if (message.isMms) Telephony.Mms.CONTENT_URI else Telephony.Sms.CONTENT_URI
        runCatching { resolver.delete(ContentUris.withAppendedId(base, message.id), null, null) }
    }

    /** An SMS row with this address, time and text, in any box. */
    fun findSms(address: String, date: Long, body: String): Long? = runCatching {
        resolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY),
            "${Telephony.Sms.ADDRESS} = ? AND ${Telephony.Sms.DATE} = ?", arrayOf(address, date.toString()), null
        )?.use { c -> var r: Long? = null; while (c.moveToNext() && r == null) if (c.getString(1) == body) r = c.getLong(0); r }
    }.getOrNull()

    /** Deletes one SMS row. True only when the provider reports a deleted row. */
    fun deleteSms(id: Long): Boolean = runCatching {
        resolver.delete(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id), null, null) > 0
    }.onFailure { Log.w(TAG, "delete sms failed: ${it.javaClass.simpleName}") }.getOrDefault(false)

    fun smsUri(id: Long): Uri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id)

    private fun update(uri: Uri, values: ContentValues, sel: String? = null, args: Array<String>? = null) {
        runCatching { resolver.update(uri, values, sel, args) }
            .onFailure { Log.w(TAG, "update failed: ${it.javaClass.simpleName}") }
    }

    // ---------------------------------------------------------------- SIMs

    @SuppressLint("MissingPermission")
    fun simCards(): List<SimCard> {
        if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val sm = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        return runCatching {
            sm.activeSubscriptionInfoList.orEmpty().map {
                SimCard(
                    subscriptionId = it.subscriptionId,
                    label = it.displayName?.toString()?.takeIf { n -> n.isNotBlank() } ?: "SIM ${it.simSlotIndex + 1}",
                    slotIndex = it.simSlotIndex,
                    isEmbedded = it.isEmbedded,
                    color = it.iconTint,
                    number = null, // not shown: needs READ_PHONE_NUMBERS, which SMS Core does not request
                )
            }.sortedBy { it.slotIndex }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val TAG = "SmsRepository"
        val MMS_SMS: Uri = Uri.parse("content://mms-sms/")
        val THREADS_SIMPLE: Uri = Uri.parse("content://mms-sms/conversations?simple=true")
        val CANONICAL_ADDRESSES: Uri = Uri.parse("content://mms-sms/canonical-addresses")
        val MMS_PART: Uri = Uri.parse("content://mms/part")

        private val SMS_PROJECTION = arrayOf(
            Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
            Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ, Telephony.Sms.STATUS,
            Telephony.Sms.SUBSCRIPTION_ID, Telephony.Sms.ERROR_CODE,
        )
        private val MMS_PROJECTION = arrayOf(
            Telephony.Mms._ID, Telephony.Mms.THREAD_ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX,
            Telephony.Mms.READ, Telephony.Mms.SUBSCRIPTION_ID, Telephony.Mms.MESSAGE_TYPE, Telephony.Mms.MESSAGE_SIZE,
            Telephony.Mms.EXPIRY,
        )

        /** Usable before the first unlock: needs only a ContentResolver. */
        fun insertIncoming(
            resolver: android.content.ContentResolver, address: String, body: String,
            date: Long, dateSent: Long, subId: Int, read: Boolean = false,
        ): Uri? {
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, date)
                put(Telephony.Sms.DATE_SENT, dateSent)
                put(Telephony.Sms.READ, if (read) 1 else 0)
                put(Telephony.Sms.SEEN, if (read) 1 else 0)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
                // Unknown SIM stays unknown: never guess a subscription.
                if (subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
            }
            // Exceptions propagate: the caller must know the message was not saved.
            return resolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
        }
    }
}
