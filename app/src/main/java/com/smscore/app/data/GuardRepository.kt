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
        db.release(gone + ok.filter { it !in stillThere })
        trash.changed(emptyList()) // V1.6: Spam may be empty now, so its notice can go
        repeat(moved) { health.count("spam_deleted") }
        db.audit("spam_delete", "$moved message(s) moved from Spam to Trash by user")
        return moved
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
    /**
     * Templates, from the owner's keyword lists (high, medium, low likelihood). All hide matches
     * silently in Spam (owner's choice). Added switched off so they can be previewed first. Matching ignores Persian/Latin digit and ZWNJ
     * differences. Contacts and one-time codes stay protected by the global settings.
     */
    fun templates(): List<Rule> = listOf(
        Rule(
            name = "High priority: likely spam", enabled = false, action = GuardAction.QUARANTINE,
            combine = com.smscore.guard.Combine.ANY,
            conditions = HIGH_PROMO.map { Condition(value = it) },
        ),
        Rule(
            name = "Medium priority: possible spam", enabled = false, action = GuardAction.QUARANTINE,
            combine = com.smscore.guard.Combine.ANY,
            // "OFF" as a whole word only, so "office" does not match.
            conditions = MEDIUM_PROMO.map { Condition(op = if (it == "OFF") Operator.WHOLE_WORD else Operator.CONTAINS, value = it) },
        ),
        Rule(
            name = "Low priority: less likely spam", enabled = false, action = GuardAction.QUARANTINE,
            combine = com.smscore.guard.Combine.ANY,
            conditions = LOW_PROMO.map { Condition(value = it) },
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

    companion object {
        val HIGH_PROMO = listOf(
            "بلک فرایدی",
            "بلکفرایدی",
            "کد تخفیف",
            "تخفیف ویژه",
            "تخفیف استثنایی",
            "تخفیفات",
            "تخفیف بیشتر",
            "بزرگترین حراج",
            "حراج سال",
            "خرید با تخفیف",
            "فرصت خرید اقتصادی",
            "کف خرید",
            "حداقل سبد",
            "اعتبار خرید آنی",
            "مشاوره ارسال عدد",
            "برنده شدن جایزه",
            "امتیاز برای جایزه",
            "درصد تخفیف",
            "وارد سایت شو",
        )
        val MEDIUM_PROMO = listOf(
            "تخفیف",
            "حراج",
            "OFF",
            "حداقل خرید",
            "اعتبار هدیه",
            "اولین خرید",
            "ارسال رایگان",
            "اینترنت رایگان",
            "فقط امروز",
            "فقط تا امشب",
            "تا پایان امشب",
            "از دست نده",
            "از دست ندی",
            "روی لینک زیر بزن",
            "فرصت خرید",
            "خرید بالای",
            "قسطه",
            "اعتبار خرید",
            "جایزه",
            "منتظرته",
            "شانست",
        )
        val LOW_PROMO = listOf(
            "تا امشب",
            "تا شب",
            "همین حالا",
            "خرید حضوری",
            "خرید آنلاین",
            "سبد خرید",
            "فعالسازی اعتبار",
            "فعالسازی کیف پول",
            "هدیه",
            "آغاز شد",
            "شروع شد",
        )
    }
}
