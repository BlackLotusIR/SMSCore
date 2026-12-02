package com.smscore.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.smscore.guard.Combine
import com.smscore.guard.GuardAction
import com.smscore.guard.Rule
import com.smscore.guard.SenderHistory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App-private metadata. Message history itself stays in the Android SMS store;
 * this database only holds rules, quarantine flags (which hide, never delete),
 * per-conversation settings, per-part send state and an audit log without
 * message bodies.
 *
 * Schema changes must add a migration in [onUpgrade]. Never drop user tables.
 */
class AppDatabase(context: Context) : SQLiteOpenHelper(context, "smscore.db", null, VERSION) {

    private val _changes = MutableStateFlow(0L)
    /** Bumps on every write so screens can re-query. */
    val changes: StateFlow<Long> = _changes.asStateFlow()
    private fun changed() { _changes.value = _changes.value + 1 }

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
        db.execSQL("PRAGMA synchronous = FULL")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE rules (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                enabled INTEGER NOT NULL,
                priority INTEGER NOT NULL,
                combine TEXT NOT NULL,
                action TEXT NOT NULL,
                apply_new INTEGER NOT NULL,
                apply_history INTEGER NOT NULL,
                conditions TEXT NOT NULL,
                hits INTEGER NOT NULL DEFAULT 0,
                created INTEGER NOT NULL
            )"""
        )
        // One row per hidden SMS. sms_id + address + date identify the provider row.
        db.execSQL(
            """CREATE TABLE quarantine (
                sms_id INTEGER PRIMARY KEY,
                thread_id INTEGER NOT NULL,
                address TEXT NOT NULL,
                date INTEGER NOT NULL,
                reason TEXT NOT NULL,
                rule_id INTEGER,
                created INTEGER NOT NULL
            )"""
        )
        db.execSQL("CREATE INDEX quarantine_thread ON quarantine(thread_id)")
        db.execSQL(
            """CREATE TABLE thread_flags (
                thread_id INTEGER PRIMARY KEY,
                archived INTEGER NOT NULL DEFAULT 0,
                pinned INTEGER NOT NULL DEFAULT 0,
                muted INTEGER NOT NULL DEFAULT 0,
                pref_sub INTEGER NOT NULL DEFAULT -1,
                draft TEXT
            )"""
        )
        db.execSQL(
            """CREATE TABLE outgoing (
                uri TEXT PRIMARY KEY,
                parts_total INTEGER NOT NULL,
                parts_sent INTEGER NOT NULL DEFAULT 0,
                parts_failed INTEGER NOT NULL DEFAULT 0,
                parts_delivered INTEGER NOT NULL DEFAULT 0,
                last_error INTEGER NOT NULL DEFAULT 0,
                created INTEGER NOT NULL
            )"""
        )
        createTrash(db)
        createScheduled(db)
        addCategories(db)
        addTrashBatch(db)
        createNicknames(db)
        createSenderFeedback(db)
        createLearned(db)
        db.execSQL(
            """CREATE TABLE audit (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                time INTEGER NOT NULL,
                kind TEXT NOT NULL,
                detail TEXT NOT NULL
            )"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Stepwise, non-destructive migrations only.
        if (oldVersion < 2) createTrash(db)
        if (oldVersion < 3) createScheduled(db)
        if (oldVersion < 4) addCategories(db)
        if (oldVersion < 5) addTrashBatch(db)
        if (oldVersion < 6) createNicknames(db)
        if (oldVersion < 7) createSenderFeedback(db)
        if (oldVersion < 8) createLearned(db)
    }

    /**
     * V1.8: which SMS the smart filter already learned from, and as what, so the same message is
     * never counted twice. Only the SMS id, its receive time and the label; never text.
     */
    private fun createLearned(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS learned (sms_id INTEGER PRIMARY KEY, date INTEGER NOT NULL, spam INTEGER NOT NULL)")
    }

    /** sms id -> (receive time, learned as spam) for the given ids that were learned. */
    fun learnedLabels(ids: Collection<Long>): Map<Long, Pair<Long, Boolean>> {
        val out = HashMap<Long, Pair<Long, Boolean>>()
        ids.distinct().chunked(500).forEach { chunk ->
            readableDatabase.rawQuery("SELECT sms_id, date, spam FROM learned WHERE sms_id IN (${chunk.joinToString(",")})", null).use { c ->
                while (c.moveToNext()) out[c.getLong(0)] = c.getLong(1) to (c.getInt(2) != 0)
            }
        }
        return out
    }

    fun setLearned(smsId: Long, date: Long, spam: Boolean) {
        writableDatabase.insertWithOnConflict("learned", null, ContentValues().apply {
            put("sms_id", smsId); put("date", date); put("spam", if (spam) 1 else 0)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clearLearned() {
        writableDatabase.delete("learned", null, null)
    }

    /**
     * V1.7: the user's spam / not-spam answers per sender, used by the smart filter. Only counts
     * are kept, keyed like nicknames ([ContactsRepository.nicknameKey]); never message text.
     */
    private fun createSenderFeedback(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS sender_feedback (key TEXT PRIMARY KEY, spam INTEGER NOT NULL DEFAULT 0, " +
                "ham INTEGER NOT NULL DEFAULT 0, updated INTEGER NOT NULL)"
        )
    }

    fun senderHistory(address: String): SenderHistory = readableDatabase.rawQuery(
        "SELECT spam, ham FROM sender_feedback WHERE key = ?", arrayOf(ContactsRepository.nicknameKey(address))
    ).use { c -> if (c.moveToFirst()) SenderHistory(c.getInt(0), c.getInt(1)) else SenderHistory.NONE }

    /** Every sender with feedback, keyed by [ContactsRepository.nicknameKey]. */
    fun allSenderHistory(): Map<String, SenderHistory> = readableDatabase.rawQuery(
        "SELECT key, spam, ham FROM sender_feedback", null
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), SenderHistory(c.getInt(1), c.getInt(2))) } }

    /** Adds one answer for [address]: [spam] true for "spam", false for "not spam". */
    fun recordFeedback(address: String, spam: Boolean) {
        val key = ContactsRepository.nicknameKey(address)
        val col = if (spam) "spam" else "ham"
        val now = System.currentTimeMillis()
        // No UPSERT: Android 10 (minSdk 29) ships SQLite 3.22.
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR IGNORE INTO sender_feedback (key, spam, ham, updated) VALUES (?, 0, 0, ?)", arrayOf<Any>(key, now))
            db.execSQL("UPDATE sender_feedback SET $col = $col + 1, updated = ? WHERE key = ?", arrayOf<Any>(now, key))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    fun clearSenderFeedback() {
        writableDatabase.delete("sender_feedback", null, null)
        changed()
    }

    fun senderFeedbackCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM sender_feedback", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    /** V1.1: names the user gives to numbers that are not saved contacts. Keyed by a normalized number. */
    private fun createNicknames(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS nicknames (key TEXT PRIMARY KEY, number TEXT NOT NULL, name TEXT NOT NULL)")
    }

    fun nicknames(): Map<String, Pair<String, String>> = readableDatabase.rawQuery("SELECT key, number, name FROM nicknames", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1) to c.getString(2)) }
    }

    /** [name] null or blank removes the nickname. */
    fun setNickname(key: String, number: String, name: String?) {
        val n = name?.trim()?.take(ContactsRepository.MAX_NICKNAME)
        if (n.isNullOrEmpty()) writableDatabase.delete("nicknames", "key = ?", arrayOf(key))
        else writableDatabase.insertWithOnConflict("nicknames", null, ContentValues().apply {
            put("key", key); put("number", number); put("name", n)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        onNicknamesChanged()
        changed()
    }

    /** Set by the app so the contact name cache is refreshed before screens re-query. */
    @Volatile var onNicknamesChanged: () -> Unit = {}

    /** V0.9.1: messages deleted together from one conversation share a batch, shown as one item. */
    private fun addTrashBatch(db: SQLiteDatabase) {
        val has = db.rawQuery("PRAGMA table_info(trash)", null).use { c ->
            var found = false
            while (c.moveToNext()) if (c.getString(c.getColumnIndexOrThrow("name")) == "batch") found = true
            found
        }
        if (!has) db.execSQL("ALTER TABLE trash ADD COLUMN batch TEXT")
    }

    /** V0.8.1: user-made categories; a conversation belongs to at most one. */
    private fun addCategories(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS categories (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, position INTEGER NOT NULL)")
        val has = db.rawQuery("PRAGMA table_info(thread_flags)", null).use { c ->
            var found = false
            while (c.moveToNext()) if (c.getString(c.getColumnIndexOrThrow("name")) == "category") found = true
            found
        }
        if (!has) db.execSQL("ALTER TABLE thread_flags ADD COLUMN category INTEGER NOT NULL DEFAULT 0")
    }

    // ------------------------------------------------------------ categories

    data class Category(val id: Long, val name: String, val position: Int)

    fun categories(): List<Category> = readableDatabase.rawQuery("SELECT id, name, position FROM categories ORDER BY position, id", null).use { c ->
        val out = ArrayList<Category>()
        while (c.moveToNext()) out += Category(c.getLong(0), c.getString(1), c.getInt(2))
        out
    }

    fun addCategory(name: String): Long {
        val pos = readableDatabase.rawQuery("SELECT COALESCE(MAX(position), 0) + 1 FROM categories", null).use { if (it.moveToFirst()) it.getInt(0) else 1 }
        return writableDatabase.insertOrThrow("categories", null, ContentValues().apply { put("name", name.trim()); put("position", pos) })
            .also { changed() }
    }

    fun renameCategory(id: Long, name: String) {
        writableDatabase.update("categories", ContentValues().apply { put("name", name.trim()) }, "id = ?", arrayOf(id.toString()))
        changed()
    }

    /** Removes the category only; its conversations stay and simply have no category. */
    fun deleteCategory(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE thread_flags SET category = 0 WHERE category = ?", arrayOf<Any>(id))
            db.delete("categories", "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        changed()
    }

    fun setCategory(threadIds: Collection<Long>, categoryId: Long) = setThreadColumn(threadIds, "category", categoryId)

    /** V0.8: messages the user scheduled. Kept (with their final state) until the user removes them. */
    private fun createScheduled(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS scheduled (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                thread_id INTEGER NOT NULL,
                addresses TEXT NOT NULL,
                body TEXT NOT NULL,
                sub_id INTEGER NOT NULL,
                due INTEGER NOT NULL,
                created INTEGER NOT NULL,
                state TEXT NOT NULL,
                detail TEXT
            )"""
        )
    }

    // ------------------------------------------------------------ scheduled send

    data class Scheduled(
        val id: Long = 0, val threadId: Long, val addresses: List<String>, val body: String, val subId: Int,
        val due: Long, val created: Long, val state: String, val detail: String? = null,
    )

    fun addScheduled(m: Scheduled): Long = writableDatabase.insertOrThrow("scheduled", null, ContentValues().apply {
        put("thread_id", m.threadId); put("addresses", m.addresses.joinToString("\n")); put("body", m.body)
        put("sub_id", m.subId); put("due", m.due); put("created", m.created); put("state", m.state)
        if (m.detail != null) put("detail", m.detail) else putNull("detail")
    }).also { changed() }

    fun scheduled(where: String? = null, args: Array<String>? = null): List<Scheduled> =
        readableDatabase.query("scheduled", null, where, args, null, null, "due ASC, id ASC").use { c ->
            val out = ArrayList<Scheduled>(c.count)
            fun i(n: String) = c.getColumnIndexOrThrow(n)
            while (c.moveToNext()) out += Scheduled(
                id = c.getLong(i("id")), threadId = c.getLong(i("thread_id")),
                addresses = c.getString(i("addresses")).split('\n').filter { it.isNotBlank() },
                body = c.getString(i("body")), subId = c.getInt(i("sub_id")), due = c.getLong(i("due")),
                created = c.getLong(i("created")), state = c.getString(i("state")),
                detail = if (c.isNull(i("detail"))) null else c.getString(i("detail")),
            )
            out
        }

    /** Moves one item from [from] to [to] atomically; false if it was not in [from] (prevents double sends). */
    fun moveScheduledState(id: Long, from: String, to: String, detail: String? = null): Boolean {
        val n = writableDatabase.update("scheduled", ContentValues().apply {
            put("state", to); if (detail != null) put("detail", detail) else putNull("detail")
        }, "id = ? AND state = ?", arrayOf(id.toString(), from))
        if (n > 0) changed()
        return n > 0
    }

    fun setScheduledDue(id: Long, due: Long) {
        writableDatabase.update("scheduled", ContentValues().apply { put("due", due) }, "id = ?", arrayOf(id.toString()))
        changed()
    }

    fun removeScheduled(id: Long) {
        writableDatabase.delete("scheduled", "id = ?", arrayOf(id.toString()))
        changed()
    }

    /** V0.7: SMS the user deleted, kept until the user restores or empties them. */
    private fun createTrash(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS trash (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                origin TEXT NOT NULL,
                address TEXT NOT NULL,
                body TEXT NOT NULL,
                type INTEGER NOT NULL,
                date INTEGER NOT NULL,
                date_sent INTEGER NOT NULL,
                read INTEGER NOT NULL,
                seen INTEGER NOT NULL,
                status INTEGER NOT NULL,
                sub_id INTEGER NOT NULL,
                reason TEXT,
                deleted_at INTEGER NOT NULL
            )"""
        )
    }

    // ------------------------------------------------------------ trash

    data class TrashRow(
        val id: Long = 0, val origin: String, val address: String, val body: String, val type: Int,
        val date: Long, val dateSent: Long, val read: Boolean, val seen: Boolean, val status: Int,
        val subId: Int, val reason: String?, val deletedAt: Long, val batch: String? = null,
    )

    fun addTrash(r: TrashRow): Long = writableDatabase.insertOrThrow("trash", null, ContentValues().apply {
        put("origin", r.origin); put("address", r.address); put("body", r.body); put("type", r.type)
        put("date", r.date); put("date_sent", r.dateSent); put("read", if (r.read) 1 else 0); put("seen", if (r.seen) 1 else 0)
        put("status", r.status); put("sub_id", r.subId); if (r.reason != null) put("reason", r.reason) else putNull("reason")
        put("deleted_at", r.deletedAt)
        if (r.batch != null) put("batch", r.batch) else putNull("batch")
    }).also { changed() }

    fun trash(): List<TrashRow> = readableDatabase.query("trash", null, null, null, null, null, "deleted_at DESC, id DESC").use { c ->
        val out = ArrayList<TrashRow>(c.count)
        fun i(n: String) = c.getColumnIndexOrThrow(n)
        while (c.moveToNext()) out += TrashRow(
            id = c.getLong(i("id")), origin = c.getString(i("origin")), address = c.getString(i("address")),
            body = c.getString(i("body")), type = c.getInt(i("type")), date = c.getLong(i("date")),
            dateSent = c.getLong(i("date_sent")), read = c.getInt(i("read")) != 0, seen = c.getInt(i("seen")) != 0,
            status = c.getInt(i("status")), subId = c.getInt(i("sub_id")),
            reason = if (c.isNull(i("reason"))) null else c.getString(i("reason")), deletedAt = c.getLong(i("deleted_at")),
            batch = c.getColumnIndex("batch").takeIf { it >= 0 && !c.isNull(it) }?.let { c.getString(it) },
        )
        out
    }

    fun trashCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM trash", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun removeTrash(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        ids.chunked(500).forEach { writableDatabase.delete("trash", "id IN (${it.joinToString(",")})", null) }
        changed()
    }

    // ------------------------------------------------------------ rules

    fun rules(): List<Rule> = readableDatabase.query("rules", null, null, null, null, null, "priority ASC, id ASC").use { c ->
        val out = ArrayList<Rule>(c.count)
        while (c.moveToNext()) {
            runCatching {
                Rule(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    name = c.getString(c.getColumnIndexOrThrow("name")),
                    enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) != 0,
                    priority = c.getInt(c.getColumnIndexOrThrow("priority")),
                    conditions = RuleJson.conditionsFrom(c.getString(c.getColumnIndexOrThrow("conditions"))),
                    combine = Combine.valueOf(c.getString(c.getColumnIndexOrThrow("combine"))),
                    action = GuardAction.valueOf(c.getString(c.getColumnIndexOrThrow("action"))),
                    applyToNew = c.getInt(c.getColumnIndexOrThrow("apply_new")) != 0,
                    applyToHistory = c.getInt(c.getColumnIndexOrThrow("apply_history")) != 0,
                )
            }.getOrNull()?.let(out::add)
        }
        out
    }

    fun ruleHits(): Map<Long, Int> = readableDatabase.rawQuery("SELECT id, hits FROM rules", null).use { c ->
        val m = HashMap<Long, Int>()
        while (c.moveToNext()) m[c.getLong(0)] = c.getInt(1)
        m
    }

    fun upsertRule(rule: Rule): Long {
        val v = ContentValues().apply {
            put("name", rule.name.trim())
            put("enabled", if (rule.enabled) 1 else 0)
            put("priority", rule.priority)
            put("combine", rule.combine.name)
            put("action", rule.action.name)
            put("apply_new", if (rule.applyToNew) 1 else 0)
            put("apply_history", if (rule.applyToHistory) 1 else 0)
            put("conditions", RuleJson.conditionsTo(rule.conditions))
        }
        val id = if (rule.id == 0L) {
            v.put("created", System.currentTimeMillis())
            writableDatabase.insert("rules", null, v)
        } else {
            writableDatabase.update("rules", v, "id = ?", arrayOf(rule.id.toString()))
            rule.id
        }
        changed()
        return id
    }

    fun deleteRule(id: Long) {
        writableDatabase.delete("rules", "id = ?", arrayOf(id.toString()))
        changed()
    }

    /** Rewrites priorities 0..n in the given order. */
    fun reorderRules(idsInOrder: List<Long>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            idsInOrder.forEachIndexed { i, id ->
                db.execSQL("UPDATE rules SET priority = ? WHERE id = ?", arrayOf<Any>(i, id))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        changed()
    }

    fun nextPriority(): Int = readableDatabase.rawQuery("SELECT COALESCE(MAX(priority), -1) + 1 FROM rules", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    fun recordHit(ruleId: Long) {
        writableDatabase.execSQL("UPDATE rules SET hits = hits + 1 WHERE id = ?", arrayOf<Any>(ruleId))
    }

    // ------------------------------------------------------------ quarantine (hide only)

    data class QuarantineEntry(
        val smsId: Long, val threadId: Long, val address: String, val date: Long,
        val reason: String, val ruleId: Long?, val created: Long,
    )

    fun quarantine(entry: QuarantineEntry) {
        writableDatabase.insertWithOnConflict("quarantine", null, ContentValues().apply {
            put("sms_id", entry.smsId)
            put("thread_id", entry.threadId)
            put("address", entry.address)
            put("date", entry.date)
            put("reason", entry.reason)
            if (entry.ruleId != null) put("rule_id", entry.ruleId) else putNull("rule_id")
            put("created", entry.created)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }

    fun quarantined(): List<QuarantineEntry> = readableDatabase.query(
        "quarantine", null, null, null, null, null, "date DESC"
    ).use { c ->
        val out = ArrayList<QuarantineEntry>(c.count)
        while (c.moveToNext()) {
            out += QuarantineEntry(
                smsId = c.getLong(c.getColumnIndexOrThrow("sms_id")),
                threadId = c.getLong(c.getColumnIndexOrThrow("thread_id")),
                address = c.getString(c.getColumnIndexOrThrow("address")),
                date = c.getLong(c.getColumnIndexOrThrow("date")),
                reason = c.getString(c.getColumnIndexOrThrow("reason")),
                ruleId = c.getColumnIndexOrThrow("rule_id").let { if (c.isNull(it)) null else c.getLong(it) },
                created = c.getLong(c.getColumnIndexOrThrow("created")),
            )
        }
        out
    }

    fun quarantinedIds(): Set<Long> = readableDatabase.rawQuery("SELECT sms_id FROM quarantine", null).use { c ->
        val s = HashSet<Long>(c.count)
        while (c.moveToNext()) s += c.getLong(0)
        s
    }

    fun quarantineCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM quarantine", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    /** Un-hides messages. Nothing is deleted from the SMS store either way. */
    fun release(smsIds: Collection<Long>) {
        if (smsIds.isEmpty()) return
        writableDatabase.delete("quarantine", "sms_id IN (${smsIds.joinToString(",")})", null)
        changed()
    }

    // ------------------------------------------------------------ thread flags

    data class ThreadFlags(
        val archived: Boolean = false, val pinned: Boolean = false, val muted: Boolean = false,
        val preferredSub: Int = -1, val draft: String? = null, val category: Long = 0,
    )

    fun allThreadFlags(): Map<Long, ThreadFlags> = readableDatabase.query(
        "thread_flags", null, null, null, null, null, null
    ).use { c ->
        val m = HashMap<Long, ThreadFlags>()
        while (c.moveToNext()) {
            m[c.getLong(c.getColumnIndexOrThrow("thread_id"))] = ThreadFlags(
                archived = c.getInt(c.getColumnIndexOrThrow("archived")) != 0,
                pinned = c.getInt(c.getColumnIndexOrThrow("pinned")) != 0,
                muted = c.getInt(c.getColumnIndexOrThrow("muted")) != 0,
                preferredSub = c.getInt(c.getColumnIndexOrThrow("pref_sub")),
                draft = c.getString(c.getColumnIndexOrThrow("draft")),
                category = c.getColumnIndex("category").takeIf { it >= 0 }?.let { c.getLong(it) } ?: 0,
            )
        }
        m
    }

    fun threadFlags(threadId: Long): ThreadFlags = allThreadFlags()[threadId] ?: ThreadFlags()

    private fun setThreadColumn(threadIds: Collection<Long>, column: String, value: Any?) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (id in threadIds) {
                db.execSQL("INSERT OR IGNORE INTO thread_flags(thread_id) VALUES (?)", arrayOf<Any>(id))
                if (value == null) db.execSQL("UPDATE thread_flags SET $column = NULL WHERE thread_id = ?", arrayOf<Any>(id))
                else db.execSQL("UPDATE thread_flags SET $column = ? WHERE thread_id = ?", arrayOf(value, id))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        changed()
    }

    fun setArchived(ids: Collection<Long>, v: Boolean) = setThreadColumn(ids, "archived", if (v) 1 else 0)
    fun setPinned(ids: Collection<Long>, v: Boolean) = setThreadColumn(ids, "pinned", if (v) 1 else 0)
    fun setMuted(ids: Collection<Long>, v: Boolean) = setThreadColumn(ids, "muted", if (v) 1 else 0)
    fun setPreferredSub(threadId: Long, subId: Int) = setThreadColumn(listOf(threadId), "pref_sub", subId)
    fun setDraft(threadId: Long, draft: String?) =
        setThreadColumn(listOf(threadId), "draft", draft?.takeIf { it.isNotBlank() })

    fun forgetThreads(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        writableDatabase.delete("thread_flags", "thread_id IN (${ids.joinToString(",")})", null)
        changed()
    }

    // ------------------------------------------------------------ outgoing per-part state

    data class Outgoing(val partsTotal: Int, val sent: Int, val failed: Int, val delivered: Int, val lastError: Int) {
        val reported get() = sent + failed
    }

    fun startOutgoing(uri: String, parts: Int) {
        writableDatabase.insertWithOnConflict("outgoing", null, ContentValues().apply {
            put("uri", uri); put("parts_total", parts); put("parts_sent", 0); put("parts_failed", 0)
            put("parts_delivered", 0); put("last_error", 0); put("created", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Records one part result and returns the updated state (null if unknown). */
    fun partResult(uri: String, ok: Boolean, errorCode: Int): Outgoing? {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (ok) db.execSQL("UPDATE outgoing SET parts_sent = parts_sent + 1 WHERE uri = ?", arrayOf(uri))
            else db.execSQL("UPDATE outgoing SET parts_failed = parts_failed + 1, last_error = ? WHERE uri = ?", arrayOf<Any>(errorCode, uri))
            val r = outgoing(db, uri)
            db.setTransactionSuccessful()
            return r
        } finally { db.endTransaction() }
    }

    fun partDelivered(uri: String): Outgoing? {
        writableDatabase.execSQL("UPDATE outgoing SET parts_delivered = parts_delivered + 1 WHERE uri = ?", arrayOf(uri))
        return outgoing(readableDatabase, uri)
    }

    fun outgoing(uri: String): Outgoing? = outgoing(readableDatabase, uri)

    private fun outgoing(db: SQLiteDatabase, uri: String): Outgoing? = db.rawQuery(
        "SELECT parts_total, parts_sent, parts_failed, parts_delivered, last_error FROM outgoing WHERE uri = ?", arrayOf(uri)
    ).use { if (it.moveToFirst()) Outgoing(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3), it.getInt(4)) else null }

    fun allOutgoing(): Map<String, Outgoing> = readableDatabase.rawQuery(
        "SELECT uri, parts_total, parts_sent, parts_failed, parts_delivered, last_error FROM outgoing", null
    ).use { c ->
        val m = HashMap<String, Outgoing>()
        while (c.moveToNext()) m[c.getString(0)] = Outgoing(c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5))
        m
    }

    // ------------------------------------------------------------ audit (no message bodies)

    fun audit(kind: String, detail: String) {
        runCatching {
            writableDatabase.insert("audit", null, ContentValues().apply {
                put("time", System.currentTimeMillis()); put("kind", kind); put("detail", detail)
            })
            writableDatabase.execSQL("DELETE FROM audit WHERE id NOT IN (SELECT id FROM audit ORDER BY id DESC LIMIT 500)")
        }
    }

    data class AuditEntry(val time: Long, val kind: String, val detail: String)

    fun auditLog(limit: Int = 100): List<AuditEntry> = readableDatabase.rawQuery(
        "SELECT time, kind, detail FROM audit ORDER BY id DESC LIMIT $limit", null
    ).use { c ->
        val out = ArrayList<AuditEntry>()
        while (c.moveToNext()) out += AuditEntry(c.getLong(0), c.getString(1), c.getString(2))
        out
    }

    companion object {
        const val VERSION = 8
    }
}
