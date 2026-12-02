package com.smscore.app.data

import com.smscore.guard.Condition
import com.smscore.guard.ConditionKind
import com.smscore.guard.Decision
import com.smscore.guard.Field
import com.smscore.guard.GuardAction
import com.smscore.guard.GuardEngine
import com.smscore.guard.GuardMessage
import com.smscore.guard.Mode
import com.smscore.guard.Operator
import com.smscore.guard.PhoneNumbers
import com.smscore.guard.Rule
import com.smscore.guard.SenderHistory
import com.smscore.guard.SimulationReport
import com.smscore.guard.SmartMode
import com.smscore.guard.SpamKeywords
import com.smscore.guard.NaiveBayes
import com.smscore.guard.SpamScorer
import java.io.File
import com.smscore.guard.simulate

/**
 * Glue between the pure Guard engine and Android storage.
 * Quarantine is metadata only: messages stay in the Android SMS store and are
 * hidden inside SMS Core. Restoring removes the metadata. SMS rows leave the SMS store only
 * through [deleteSpam], after the user confirms it, and then go to Trash.
 */
class GuardRepository(
    private val db: AppDatabase,
    private val prefs: Prefs,
    private val contacts: ContactsRepository,
    private val sms: SmsRepository,
    private val health: Health,
    private val trash: TrashRepository,
    /** App-private files folder; holds the learned model (never in Google backup, see backup rules). */
    private val filesDir: File,
) {
    private fun engine() = GuardEngine(db.rules(), prefs.current.guard, scorer = scorer())

    private fun scorer() = SpamScorer(learner = model())

    // ------------------------------------------------------------ V1.8 learned model

    private val modelFile get() = File(filesDir, "smart_model.bin")
    @Volatile private var cachedModel: NaiveBayes? = null

    /** The learned model, loaded once. Never null; empty until the user gives answers. */
    @Synchronized
    fun model(): NaiveBayes = cachedModel ?: (runCatching { modelFile.takeIf { it.exists() }?.inputStream()?.use { NaiveBayes.read(it) } }.getOrNull()
        ?: NaiveBayes()).also { cachedModel = it }

    @Synchronized
    private fun saveModel() {
        val m = cachedModel ?: return
        runCatching {
            val tmp = File(filesDir, "smart_model.tmp")
            tmp.outputStream().use { m.write(it) }
            if (!tmp.renameTo(modelFile)) { modelFile.delete(); tmp.renameTo(modelFile) }
        }.onFailure { health.error("smart_model_error", it.javaClass.simpleName) }
    }

    /** One message to learn from. [id] and [date] identify the SMS so it is never counted twice. */
    private data class Example(val id: Long, val date: Long, val body: String)

    /**
     * The user's answer for these messages: each text is reduced to hashed counts, then dropped.
     * A message already learned with the same answer is skipped; one learned with the other answer
     * is moved (unlearned, then learned again). Returns how many messages were newly counted.
     */
    @Synchronized
    private fun learn(examples: Collection<Example>, spam: Boolean): Int {
        val list = examples.filter { it.body.isNotBlank() }.distinctBy { it.id }
        if (list.isEmpty()) return 0
        val m = model()
        val before = db.learnedLabels(list.map { it.id })
        var n = 0
        for (e in list) {
            val prev = before[e.id]
            if (prev != null && prev.first == e.date) {
                if (prev.second == spam) continue
                m.unlearn(e.body, prev.second)
            }
            m.learn(e.body, spam)
            db.setLearned(e.id, e.date, spam)
            n++
        }
        if (n > 0) saveModel()
        return n
    }

    data class ModelStats(val spam: Int, val ham: Int, val ready: Boolean)

    fun modelStats(): ModelStats = model().let { ModelStats(it.spamDocs, it.hamDocs, it.ready) }

    /**
     * Teaches the model from what is already on the phone, only when the user asks:
     * messages now in Spam count as spam, and received messages from saved contacts count as
     * not spam. Returns (spam, notSpam) counts. Nothing leaves the phone.
     */
    fun learnFromHistory(): Pair<Int, Int> {
        val spam = quarantinedMessages().filter { it.present }.map { Example(it.smsId, it.date, it.body) }.take(LEARN_LIMIT)
        val already = db.quarantinedIds()
        val ham = sms.recentIncoming(2000).filter { it.id !in already && !it.isMms && contacts.isContact(it.address) }
            .map { Example(it.id, it.date, it.body) }.take(LEARN_LIMIT)
        // Only messages not learned before are counted, so tapping again adds nothing new.
        val s = learn(spam, spam = true)
        val h = learn(ham, spam = false)
        db.audit("smart_learn_history", "learned from $s new spam and $h new not-spam messages")
        return s to h
    }

    private fun toGuard(address: String, body: String, subId: Int, history: SenderHistory = db.senderHistory(address)) =
        GuardMessage(address, body, contacts.isContact(address), subId, history)

    /** Decides for a newly received message. Never throws (fails open). */
    fun decideNew(address: String, body: String, subId: Int): Decision = try {
        engine().decide(toGuard(address, body, subId), Mode.NEW)
    } catch (t: Throwable) {
        Decision(GuardAction.KEEP, "Kept because the filter failed", error = t.javaClass.simpleName)
    }

    /** Records a decision for a message that is already saved in the SMS store. */
    fun apply(smsId: Long, threadId: Long, address: String, date: Long, decision: Decision) {
        when {
            decision.error != null -> health.error("guard_error", decision.error ?: "")
            decision.quarantined -> {
                db.quarantine(AppDatabase.QuarantineEntry(smsId, threadId, address, date, decision.reason, decision.ruleId, System.currentTimeMillis()))
                // Read in the SMS store so a hidden message does not keep an unread badge.
                sms.markRead(smsId)
                health.count("guard_quarantined")
                db.audit("quarantine", "sms #$smsId: ${decision.reason}")
            }
            decision.protectedBy != null -> health.count("guard_protected")
            else -> health.count("guard_kept")
        }
        // Smart filter counters (no message text): what it hid, muted, or would hide in preview mode.
        if (decision.bySmartFilter) health.count("smart_quarantined")
        if (decision.score != null && decision.action == GuardAction.MUTE) health.count("smart_muted")
        if (decision.wouldHide) health.count("smart_would_hide")
        if (decision.ruleId != null && decision.protectedBy == null) db.recordHit(decision.ruleId!!)
    }

    /**
     * Dry run over the newest [limit] incoming SMS. Changes nothing. V1.7: in preview mode the
     * smart filter runs as if it were on, so the preview lists what it would hide.
     */
    fun simulate(limit: Int = 2000, onlyRule: Rule? = null): SimulationReport<Message> {
        val rules = onlyRule?.let { listOf(it.copy(enabled = true)) } ?: db.rules()
        val g = prefs.current.guard
        val settings = when {
            onlyRule != null -> g.copy(smartMode = SmartMode.OFF)
            g.smartMode == SmartMode.SHADOW -> g.copy(smartMode = SmartMode.ON)
            else -> g
        }
        val engine = GuardEngine(rules, settings, scorer = scorer())
        val already = db.quarantinedIds()
        val history = db.allSenderHistory()
        val items = sms.recentIncoming(limit).filter { it.id !in already }
        return simulate(engine, items) {
            toGuard(it.address, it.body, it.subscriptionId, history[ContactsRepository.nicknameKey(it.address)] ?: SenderHistory.NONE)
        }
    }

    /** Applies a reviewed simulation: hides exactly the listed messages. */
    fun applyHistorical(items: List<Pair<Message, Decision>>) {
        for ((m, d) in items) {
            if (!d.quarantined) continue
            db.quarantine(AppDatabase.QuarantineEntry(m.id, m.threadId, m.address, m.date, d.reason, d.ruleId, System.currentTimeMillis()))
            health.count("guard_quarantined")
        }
        db.audit("quarantine_history", "${items.size} existing messages hidden after preview")
    }

    fun quarantinedMessages(): List<QuarantinedMessage> {
        val entries = db.quarantined()
        val rows = sms.smsByIds(entries.map { it.smsId })
        return entries.map { e ->
            // The id must still point at the same message (same receive time).
            val row = rows[e.smsId]?.takeIf { it.date == e.date }
            QuarantinedMessage(
                smsId = e.smsId,
                threadId = e.threadId,
                address = e.address,
                displayName = contacts.lookup(e.address).displayName,
                body = row?.body ?: "",
                date = e.date,
                subscriptionId = row?.subscriptionId ?: -1,
                reason = e.reason,
                ruleId = e.ruleId,
                present = row != null,
            )
        }
    }

    /** "Not spam": shows the messages again. Optionally adds an allow rule for each sender. */
    fun restore(messages: Collection<QuarantinedMessage>, allowSenders: Boolean) {
        db.release(messages.map { it.smsId })
        messages.forEach { health.count("restored"); db.recordFeedback(it.address, spam = false) }
        learn(messages.filter { it.present }.map { Example(it.smsId, it.date, it.body) }, spam = false)
        db.audit("restore", "${messages.size} message(s) restored")
        if (allowSenders) messages.map { it.address }.distinct().forEach(::allowSender)
    }

    /**
     * User-confirmed delete of quarantined messages: they move to Trash. Each row is re-checked
     * first: it must still exist with the same receive time and sender, so a reused id can never
     * move an unrelated message. Returns how many moved.
     */
    fun deleteSpam(messages: Collection<QuarantinedMessage>): Int {
        val wanted = messages.associateBy { it.smsId }
        val rows = sms.smsByIds(wanted.keys)
        val ok = ArrayList<Long>()
        val gone = ArrayList<Long>()
        for ((id, q) in wanted) {
            val row = rows[id]
            if (row == null) { gone += id; continue } // already gone: only forget the entry
            if (row.date == q.date && PhoneNumbers.same(row.address, q.address)) ok += id
        }
        val moved = trash.moveSms(ok, TrashRepository.ORIGIN_SPAM, ok.associateWith { wanted.getValue(it).reason })
        val stillThere = sms.smsByIds(ok).keys
        // V1.7: deleting from Spam confirms it was spam.
        val confirmed = ok.filter { it !in stillThere }.map { wanted.getValue(it) }
        confirmed.forEach { db.recordFeedback(it.address, spam = true) }
        learn(confirmed.map { Example(it.smsId, it.date, it.body) }, spam = true)
        db.release(gone + ok.filter { it !in stillThere })
        trash.changed(emptyList()) // V1.6: Spam may be empty now, so its notice can go
        repeat(moved) { health.count("spam_deleted") }
        db.audit("spam_delete", "$moved message(s) moved from Spam to Trash by user")
        return moved
    }

    /**
     * V1.7 "Mark as spam" on a message in a conversation: hides it in Spam (nothing is deleted)
     * and tells the smart filter that this sender sends spam.
     */
    fun markSpam(m: Message) {
        if (m.isMms || !m.box.isIncoming) return
        db.quarantine(AppDatabase.QuarantineEntry(m.id, m.threadId, m.address, m.date, MARKED_BY_USER, null, System.currentTimeMillis()))
        sms.markRead(m.id)
        db.recordFeedback(m.address, spam = true)
        learn(listOf(Example(m.id, m.date, m.body)), spam = true)
        health.count("marked_spam")
        db.audit("mark_spam", "sms #${m.id} marked as spam by user")
    }

    /** "Not spam" on a hidden message inside a conversation. */
    fun notSpam(m: Message) {
        db.release(listOf(m.id))
        db.recordFeedback(m.address, spam = false)
        learn(listOf(Example(m.id, m.date, m.body)), spam = false)
        health.count("restored")
        db.audit("restore", "1 message(s) restored")
    }

    /** Forgets every spam / not-spam answer. Rules and hidden messages are not touched. */
    fun resetLearning() {
        db.clearSenderFeedback()
        synchronized(this) { cachedModel = NaiveBayes(); modelFile.delete(); db.clearLearned() }
        db.audit("smart_reset", "smart filter feedback cleared")
    }

    fun learnedSenders(): Int = db.senderFeedbackCount()

    /** Clears only the learned model (not the per-sender answers). */
    fun resetModelOnly() {
        synchronized(this) { cachedModel = NaiveBayes(); modelFile.delete(); db.clearLearned() }
    }

    /** Removes quarantine entries whose SMS row no longer exists. */
    fun forgetMissing(messages: Collection<QuarantinedMessage>) {
        db.release(messages.filter { !it.present }.map { it.smsId })
    }

    fun allowSender(address: String) {
        val exists = db.rules().any { r ->
            r.action.keeps && r.conditions.size == 1 && r.conditions[0].let {
                it.kind == ConditionKind.TEXT && it.field == Field.SENDER && it.op == Operator.EXACT && !it.negate && PhoneNumbers.same(it.value, address)
            }
        }
        if (!exists) db.upsertRule(
            Rule(
                name = "Allow $address", priority = 0, action = GuardAction.KEEP,
                conditions = listOf(Condition(ConditionKind.TEXT, Field.SENDER, Operator.EXACT, address)),
            )
        )
    }

    fun blockSender(address: String) {
        if (isBlocked(address)) return
        db.upsertRule(
            Rule(
                name = "Block $address", priority = db.nextPriority(), action = GuardAction.QUARANTINE,
                conditions = listOf(Condition(ConditionKind.TEXT, Field.SENDER, Operator.EXACT, address)),
            )
        )
        db.audit("block_sender", "sender rule added")
    }

    fun unblockSender(address: String) {
        db.rules().filter { isBlockRuleFor(it, address) }.forEach { db.deleteRule(it.id) }
    }

    fun isBlocked(address: String): Boolean = db.rules().any { it.enabled && isBlockRuleFor(it, address) }

    private fun isBlockRuleFor(r: Rule, address: String) =
        !r.action.keeps && r.conditions.size == 1 && r.conditions[0].let {
            it.kind == ConditionKind.TEXT && it.field == Field.SENDER && it.op == Operator.EXACT && !it.negate && PhoneNumbers.same(it.value, address)
        }

    /**
     * Templates, from the owner's keyword lists. V1.8 levels (owner's choice): High hides silently in
     * Spam, Medium hides and notifies. There is no Low template: keeping Low messages in the inbox
     * silently is done by the smart filter. Added switched off so they can be previewed first. Matching
     * ignores Persian/Latin digit and ZWNJ differences. Contacts, one-time codes and bank messages stay protected.
     */
    fun templates(): List<Rule> = listOf(
        Rule(
            name = "High priority: likely spam", enabled = false, action = GuardAction.QUARANTINE,
            combine = com.smscore.guard.Combine.ANY,
            conditions = SpamKeywords.HIGH.map { Condition(value = it) },
        ),
        Rule(
            name = "Medium priority: possible spam", enabled = false, action = GuardAction.QUARANTINE_NOTIFY,
            combine = com.smscore.guard.Combine.ANY,
            // "OFF" as a whole word only, so "office" does not match.
            conditions = SpamKeywords.MEDIUM.map { Condition(op = if (it == "OFF") Operator.WHOLE_WORD else Operator.CONTAINS, value = it) },
        ),
    )

    /**
     * One-time V0.8.1 change: rules added from the earlier medium/low templates notified on
     * every hidden message. The owner asked for all priorities to be silent.
     */
    fun makeTemplateRulesSilent() {
        val names = setOf("Medium priority: possible spam", "Low priority: less likely spam", "Promotional keywords (medium likelihood)")
        db.rules().filter { it.name in names && it.action == GuardAction.QUARANTINE_NOTIFY }
            .forEach { db.upsertRule(it.copy(action = GuardAction.QUARANTINE)) }
    }

    /**
     * One-time V1.8 change: rules added from the templates take the owner's levels
     * (High: hide silently, Medium: hide and notify, Low: keep in the inbox silently) and the
     * owner's reclassified keyword lists. Name, on/off switch and order are kept.
     */
    fun applyKeywordTiers() {
        val byName = templates().associateBy { it.name }
        db.rules().forEach { r ->
            val t = byName[r.name] ?: return@forEach
            db.upsertRule(r.copy(action = t.action, conditions = t.conditions, combine = t.combine))
        }
    }

    /**
     * V1.8: "keep in the inbox without a notification" is no longer a rule action users pick; the
     * smart filter's Low level does it (owner: Low stays in the inbox). The Low template rule, and any
     * rule that used that action in test builds, is switched off so it no longer hides Low words, and
     * set to hide silently so turning it on again does what it did before 1.8. Returns how many changed.
     */
    fun retireMuteRules(): Int {
        val muted = db.rules().filter { it.action == GuardAction.MUTE || it.name == LOW_TEMPLATE }
        muted.forEach { db.upsertRule(it.copy(enabled = false, action = GuardAction.QUARANTINE)) }
        if (muted.isNotEmpty()) db.audit("rules_migrated", "${muted.size} silent-keep rule(s) switched off")
        return muted.size
    }

    companion object {
        private const val LEARN_LIMIT = 1000
        private const val LOW_TEMPLATE = "Low priority: less likely spam"

        /** Reason stored for messages the user hid with "Mark as spam". */
        const val MARKED_BY_USER = "Marked as spam by you"
    }
}
