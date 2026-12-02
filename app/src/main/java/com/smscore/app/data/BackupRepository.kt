package com.smscore.app.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony
import com.smscore.app.BuildConfig
import com.smscore.backup.BackupCodec
import com.smscore.backup.BackupContent
import com.smscore.backup.RestorePlanner
import com.smscore.backup.SmsKey
import com.smscore.backup.SmsRecord
import com.smscore.guard.Combine
import com.smscore.guard.GuardAction
import com.smscore.guard.SmartMode
import com.smscore.guard.Rule
import org.json.JSONArray
import org.json.JSONObject

/**
 * Encrypted backup and restore of SMS and SMS Core's own data (V0.4).
 *
 * - The backup is written only to a file the user picks (Storage Access Framework).
 *   SMS Core keeps no copy, so nothing is lost with the app, and nothing is uploaded.
 * - Every backup is verified right after writing by reading the file back,
 *   decrypting it and comparing it with what was meant to be saved.
 * - Restore never overwrites or deletes anything. It shows a preview first and adds
 *   only messages that are not already on the phone (see RestorePlanner).
 * - MMS are not included yet (MMS support is planned for V0.5); their number is
 *   recorded in the backup and shown to the user.
 */
class BackupRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val prefs: Prefs,
    private val sms: SmsRepository,
    private val health: Health,
) {
    private val resolver get() = context.contentResolver
    private val state = context.getSharedPreferences("backup", Context.MODE_PRIVATE)

    data class LastBackup(val time: Long, val messages: Int, val verified: Boolean)

    fun lastBackup(): LastBackup? = state.getLong("time", 0).takeIf { it > 0 }?.let {
        LastBackup(it, state.getInt("messages", 0), state.getBoolean("verified", false))
    }

    data class BackupResult(val messages: Int, val rules: Int, val skippedMms: Int, val verified: Boolean)

    /** Builds the backup, writes it to [target], then reads it back to verify it. */
    fun createBackup(target: Uri, password: CharArray, onProgress: (String) -> Unit = {}): BackupResult {
        onProgress("read")
        val content = collect()
        onProgress("encrypt")
        val out = resolver.openOutputStream(target, "wt") ?: error("Cannot open the chosen file")
        out.use { BackupCodec.encrypt(content, password, it) }
        onProgress("verify")
        val verified = runCatching {
            val back = resolver.openInputStream(target)?.use { BackupCodec.decrypt(it, password) }
            back == content
        }.getOrDefault(false)
        state.edit().putLong("time", System.currentTimeMillis()).putInt("messages", content.messages.size)
            .putBoolean("verified", verified).commit()
        health.count(if (verified) "backup_verified" else "backup_unverified")
        db.audit("backup", "${content.messages.size} SMS, verified=$verified")
        return BackupResult(content.messages.size, db.rules().size, content.skippedMms, verified)
    }

    private fun collect(): BackupContent {
        val hidden = db.quarantinedIds()
        val messages = ArrayList<SmsRecord>()
        resolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(
                Telephony.Sms._ID, Telephony.Sms.TYPE, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE,
                Telephony.Sms.DATE_SENT, Telephony.Sms.READ, Telephony.Sms.SEEN, Telephony.Sms.STATUS, Telephony.Sms.SUBSCRIPTION_ID,
            ),
            null, null, "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                messages += SmsRecord(
                    type = normalizeType(c.getInt(1)),
                    address = c.getString(2) ?: "",
                    body = c.getString(3) ?: "",
                    date = c.getLong(4),
                    dateSent = c.getLong(5),
                    read = c.getInt(6) != 0,
                    seen = c.getInt(7) != 0,
                    status = c.getInt(8),
                    subId = if (c.isNull(9)) -1 else c.getInt(9),
                    hidden = c.getLong(0) in hidden,
                )
            }
        } ?: error("Cannot read the SMS store")
        val mms = runCatching {
            resolver.query(Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID), null, null, null)?.use { it.count }
        }.getOrNull() ?: 0
        return BackupContent(
            createdAt = System.currentTimeMillis(),
            appVersion = BuildConfig.VERSION_NAME,
            messages = messages,
            blobs = mapOf(
                BLOB_RULES to RuleJson.export(db.rules()),
                BLOB_SETTINGS to settingsJson(prefs.current),
                BLOB_THREADS to threadFlagsJson(),
                BLOB_NICKNAMES to nicknamesJson(),
            ),
            skippedMms = mms,
        )
    }

    /** Outbox and queued messages are restored as failed, so restoring can never send anything. */
    private fun normalizeType(t: Int) = when (t) {
        Telephony.Sms.MESSAGE_TYPE_OUTBOX, Telephony.Sms.MESSAGE_TYPE_QUEUED -> Telephony.Sms.MESSAGE_TYPE_FAILED
        else -> t
    }

    // ------------------------------------------------------------------ restore

    data class Preview(
        val content: BackupContent,
        val plan: RestorePlanner.Plan,
        val newRules: List<Rule>,
        val hasSettings: Boolean,
    )

    /** Decrypts and plans; changes nothing. Throws BackupException for a wrong password or damaged file. */
    fun preview(source: Uri, password: CharArray): Preview {
        val content = resolver.openInputStream(source)?.use { BackupCodec.decrypt(it, password) }
            ?: error("Cannot open the chosen file")
        val plan = RestorePlanner.plan(content.messages, existingKeys())
        val existingRules = db.rules().map { ruleSignature(it) }.toSet()
        val rules = content.blobs[BLOB_RULES]?.let { runCatching { parseRules(it) }.getOrDefault(emptyList()) }.orEmpty()
            .filter { ruleSignature(it) !in existingRules }
        return Preview(content, plan, rules, content.blobs.containsKey(BLOB_SETTINGS))
    }

    private fun existingKeys(): Map<SmsKey, Int> {
        val m = HashMap<SmsKey, Int>()
        resolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms.TYPE, Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.BODY),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val k = SmsKey(normalizeType(c.getInt(0)), c.getString(1) ?: "", c.getLong(2), c.getString(3) ?: "")
                m[k] = (m[k] ?: 0) + 1
            }
        } ?: error("Cannot read the SMS store")
        return m
    }

    data class RestoreResult(val added: Int, val alreadyPresent: Int, val failed: Int, val rulesAdded: Int, val settingsRestored: Boolean)

    /**
     * Adds the planned messages, then new rules, conversation flags and (if asked) settings.
     * Requires SMS Core to be the default SMS app. Never deletes or overwrites messages.
     */
    fun restore(preview: Preview, restoreSettings: Boolean, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): RestoreResult {
        val toAdd = preview.plan.toInsert
        var added = 0
        var failed = 0
        toAdd.forEachIndexed { i, m ->
            try {
                val uri = resolver.insert(Telephony.Sms.CONTENT_URI, ContentValues().apply {
                    put(Telephony.Sms.TYPE, m.type)
                    put(Telephony.Sms.ADDRESS, m.address)
                    put(Telephony.Sms.BODY, m.body)
                    put(Telephony.Sms.DATE, m.date)
                    put(Telephony.Sms.DATE_SENT, m.dateSent)
                    put(Telephony.Sms.READ, if (m.read) 1 else 0)
                    put(Telephony.Sms.SEEN, if (m.seen) 1 else 0)
                    put(Telephony.Sms.STATUS, m.status)
                    if (m.subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, m.subId)
                }) ?: error("Provider returned null")
                added++
                if (m.hidden) {
                    val id = android.content.ContentUris.parseId(uri)
                    val threadId = sms.sms(id)?.threadId ?: -1L
                    db.quarantine(AppDatabase.QuarantineEntry(id, threadId, m.address, m.date, "restored", null, System.currentTimeMillis()))
                }
            } catch (e: Exception) {
                failed++
                health.error("restore_failed", e.javaClass.simpleName)
            }
            if (i % 25 == 0 || i == toAdd.lastIndex) onProgress(i + 1, toAdd.size)
        }

        var nextPriority = db.nextPriority()
        for (r in preview.newRules) db.upsertRule(r.copy(id = 0, priority = nextPriority++))
        preview.content.blobs[BLOB_THREADS]?.let { runCatching { restoreThreadFlags(it) } }
        preview.content.blobs[BLOB_NICKNAMES]?.let { runCatching { restoreNicknames(it) } }
        val settingsDone = restoreSettings && preview.content.blobs[BLOB_SETTINGS]?.let { s ->
            runCatching { prefs.update { cur -> settingsFrom(s, cur) } }.isSuccess
        } == true

        repeat(added) { health.count("restored_sms") }
        db.audit("restore", "added=$added present=${preview.plan.alreadyPresent} failed=$failed rules=${preview.newRules.size}")
        return RestoreResult(added, preview.plan.alreadyPresent, failed, preview.newRules.size, settingsDone)
    }

    // --------------------------------------------------------------- blobs

    private fun settingsJson(s: AppSettings) = JSONObject()
        .put("guard_enabled", s.guard.enabled).put("protect_contacts", s.guard.protectContacts).put("protect_otp", s.guard.protectOtp)
        .put("protect_bank", s.guard.protectBank).put("smart_mode", s.guard.smartMode.name)
        .put("notify_quarantined", s.notifyQuarantined).put("delivery_reports", s.deliveryReports)
        .put("preview", s.preview.name).put("theme", s.themeMode.name).put("dynamic_color", s.dynamicColor)
        .put("confirm_send", s.confirmBeforeSend)
        .put("mms_auto_download", s.autoDownloadMms).put("group_mms", s.groupMms).toString()

    private fun settingsFrom(json: String, cur: AppSettings): AppSettings {
        val o = JSONObject(json)
        return cur.copy(
            guard = cur.guard.copy(
                enabled = o.optBoolean("guard_enabled", cur.guard.enabled),
                protectContacts = o.optBoolean("protect_contacts", cur.guard.protectContacts),
                protectOtp = o.optBoolean("protect_otp", cur.guard.protectOtp),
                protectBank = o.optBoolean("protect_bank", cur.guard.protectBank),
                smartMode = SmartMode.entries.firstOrNull { it.name == o.optString("smart_mode") } ?: cur.guard.smartMode,
            ),
            notifyQuarantined = o.optBoolean("notify_quarantined", cur.notifyQuarantined),
            deliveryReports = o.optBoolean("delivery_reports", cur.deliveryReports),
            preview = NotificationPreview.entries.firstOrNull { it.name == o.optString("preview") } ?: cur.preview,
            themeMode = ThemeMode.entries.firstOrNull { it.name == o.optString("theme") } ?: cur.themeMode,
            dynamicColor = o.optBoolean("dynamic_color", cur.dynamicColor),
            confirmBeforeSend = o.optBoolean("confirm_send", cur.confirmBeforeSend),
            autoDownloadMms = o.optBoolean("mms_auto_download", cur.autoDownloadMms),
            groupMms = o.optBoolean("group_mms", cur.groupMms),
        )
    }

    private fun nicknamesJson(): String = JSONArray().apply {
        db.nicknames().values.forEach { (number, name) -> put(JSONObject().put("number", number).put("name", name)) }
    }.toString()

    /** Adds names that this phone does not have yet; never overwrites a name set here. */
    private fun restoreNicknames(json: String) {
        val a = JSONArray(json)
        val existing = db.nicknames()
        for (i in 0 until minOf(a.length(), 5_000)) {
            val o = a.getJSONObject(i)
            val number = o.optString("number").take(64)
            val key = ContactsRepository.nicknameKey(number)
            if (number.isNotBlank() && key !in existing) db.setNickname(key, number, o.optString("name"))
        }
    }

    /** Conversation flags are keyed by participants, because thread ids differ between phones. */
    private fun threadFlagsJson(): String {
        val flags = db.allThreadFlags()
        val categoryNames = db.categories().associate { it.id to it.name }
        val a = JSONArray()
        for (c in sms.conversations()) {
            val f = flags[c.threadId] ?: continue
            val category = categoryNames[f.category]
            if (!f.archived && !f.pinned && !f.muted && category == null) continue
            a.put(JSONObject().put("numbers", JSONArray(c.recipients.map { it.number }.sorted()))
                .put("archived", f.archived).put("pinned", f.pinned).put("muted", f.muted)
                .apply { if (category != null) put("category", category) })
        }
        return a.toString()
    }

    /** Only turns flags on; never turns off something the user set on this phone. */
    private fun restoreThreadFlags(json: String) {
        val a = JSONArray(json)
        if (a.length() == 0) return
        val byNumbers = sms.conversations().associateBy { c -> c.recipients.map { it.number }.sorted() }
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val nums = o.getJSONArray("numbers").let { n -> (0 until n.length()).map { n.getString(it) } }.sorted()
            val t = byNumbers[nums]?.threadId ?: continue
            if (o.optBoolean("archived")) db.setArchived(listOf(t), true)
            if (o.optBoolean("pinned")) db.setPinned(listOf(t), true)
            if (o.optBoolean("muted")) db.setMuted(listOf(t), true)
            // Categories are matched by name; a missing one is created. An existing assignment is kept.
            val cat = o.optString("category", "").trim()
            if (cat.isNotEmpty() && db.threadFlags(t).category == 0L) {
                val id = db.categories().firstOrNull { it.name == cat }?.id ?: db.addCategory(cat)
                db.setCategory(listOf(t), id)
            }
        }
    }

    /** Rules from the user's own backup keep their on/off state (unlike imported rule files). */
    private fun parseRules(json: String): List<Rule> {
        val root = JSONObject(json)
        val a = root.getJSONArray("rules")
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Rule(
                name = o.optString("name"),
                enabled = o.optBoolean("enabled", false),
                priority = o.optInt("priority", i),
                combine = Combine.valueOf(o.optString("combine", "ALL")),
                action = GuardAction.valueOf(o.optString("action", "QUARANTINE")),
                applyToNew = o.optBoolean("applyToNew", true),
                applyToHistory = o.optBoolean("applyToHistory", true),
                conditions = RuleJson.conditionsFrom(o.getJSONArray("conditions").toString()),
            )
        }
    }

    private fun ruleSignature(r: Rule) = listOf(r.name.trim(), r.combine.name, r.action.name, RuleJson.conditionsTo(r.conditions)).joinToString("\u0001")

    companion object {
        const val BLOB_RULES = "rules"
        const val BLOB_SETTINGS = "settings"
        const val BLOB_THREADS = "thread_flags"
        const val BLOB_NICKNAMES = "nicknames"
        const val MIME = "application/octet-stream"
        const val EXTENSION = "smscore"
    }
}
