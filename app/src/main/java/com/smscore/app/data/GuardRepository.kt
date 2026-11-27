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
import com.smscore.guard.SimulationReport
import com.smscore.guard.simulate

/**
 * Glue between the pure Guard engine and Android storage.
 * Quarantine is metadata only: messages stay in the Android SMS store and are
 * hidden inside SMS Core. Restoring removes the metadata. SMS rows are deleted only by
 * [deleteSpam], which runs solely after the user confirms it on the Spam screen.
 */
class GuardRepository(
    private val db: AppDatabase,
    private val prefs: Prefs,
    private val contacts: ContactsRepository,
    private val sms: SmsRepository,
    private val health: Health,
) {
    private fun engine() = GuardEngine(db.rules(), prefs.current.guard)

    private fun toGuard(address: String, body: String, subId: Int) =
        GuardMessage(address, body, contacts.isContact(address), subId)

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
        if (decision.ruleId != null && decision.protectedBy == null) db.recordHit(decision.ruleId!!)
    }

    /** Dry run over the newest [limit] incoming SMS. Changes nothing. */
    fun simulate(limit: Int = 2000, onlyRule: Rule? = null): SimulationReport<Message> {
        val rules = onlyRule?.let { listOf(it.copy(enabled = true)) } ?: db.rules()
        val engine = GuardEngine(rules, prefs.current.guard)
        val already = db.quarantinedIds()
        val items = sms.recentIncoming(limit).filter { it.id !in already }
        return simulate(engine, items) { toGuard(it.address, it.body, it.subscriptionId) }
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
        messages.forEach { health.count("restored") }
        db.audit("restore", "${messages.size} message(s) restored")
        if (allowSenders) messages.map { it.address }.distinct().forEach(::allowSender)
    }

    /**
     * User-confirmed permanent delete of quarantined messages. Each row is re-checked first:
     * it must still exist with the same receive time and sender, so a reused id can never
     * delete an unrelated message. Returns how many SMS rows were deleted.
     */
    fun deleteSpam(messages: Collection<QuarantinedMessage>): Int {
        val wanted = messages.associateBy { it.smsId }
        val rows = sms.smsByIds(wanted.keys)
        var deleted = 0
        val released = ArrayList<Long>()
        for ((id, q) in wanted) {
            val row = rows[id]
            if (row == null) { released += id; continue } // already gone: only forget the entry
            if (row.date != q.date || !PhoneNumbers.same(row.address, q.address)) continue
            if (sms.deleteSms(id)) { deleted++; released += id }
        }
        db.release(released)
        repeat(deleted) { health.count("spam_deleted") }
        db.audit("spam_delete", "$deleted message(s) permanently deleted by user")
        return deleted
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

    /** Suggested starting rules (from the spec's examples). Added disabled so the user reviews them first. */
    fun templates(): List<Rule> = listOf(
        Rule(
            name = "Persian sales ads", enabled = false, action = GuardAction.QUARANTINE, combine = com.smscore.guard.Combine.ANY,
            conditions = listOf("فروش ویژه", "تخفیف استثنایی", "جشنواره فروش").map { Condition(value = it) },
        ),
        Rule(
            name = "Instant loan offers", enabled = false, action = GuardAction.QUARANTINE,
            conditions = listOf(Condition(value = "وام فوری")),
        ),
        Rule(
            name = "Unsubscribe footer (لغو11)", enabled = false, action = GuardAction.QUARANTINE,
            conditions = listOf(Condition(op = Operator.REGEX, value = "لغو\\s*[0-9۰-۹]+\\s*$")),
        ),
        Rule(
            name = "Links from unknown senders", enabled = false, action = GuardAction.QUARANTINE,
            conditions = listOf(Condition(ConditionKind.HAS_LINK), Condition(ConditionKind.SENDER_IS_CONTACT, negate = true)),
        ),
    )
}
