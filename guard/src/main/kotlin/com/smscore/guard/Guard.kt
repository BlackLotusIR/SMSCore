package com.smscore.guard

/** Which part of the message a text condition looks at. */
enum class Field { BODY, SENDER }

enum class Operator { CONTAINS, EXACT, STARTS_WITH, ENDS_WITH, WHOLE_WORD, WILDCARD, REGEX }

enum class ConditionKind {
    /** Compare [Condition.field] using [Condition.op] and [Condition.value]. */
    TEXT,
    /** Sender is a saved contact. */
    SENDER_IS_CONTACT,
    /** Sender is a short code / service number (3-8 digits). */
    SENDER_IS_SHORT_CODE,
    /** Sender is an alphanumeric ID such as "MyBank". */
    SENDER_IS_ALPHANUMERIC,
    /** Body looks like a one-time code. */
    LOOKS_LIKE_OTP,
    /** Body contains a link. */
    HAS_LINK,
    /** Message arrived on the subscription whose id is [Condition.value]. */
    SIM,
}

data class Condition(
    val kind: ConditionKind = ConditionKind.TEXT,
    val field: Field = Field.BODY,
    val op: Operator = Operator.CONTAINS,
    val value: String = "",
    val caseSensitive: Boolean = false,
    /** NOT: the condition is true when the test does not match. */
    val negate: Boolean = false,
)

enum class Combine { ALL, ANY }

/**
 * What happens to a matching message. None of these delete anything:
 * quarantine only hides the message inside SMS Core; it stays in the
 * Android SMS store.
 */
enum class GuardAction(val keeps: Boolean, val notifies: Boolean) {
    /** Allowlist: keep and notify. Wins over every quarantine rule. */
    KEEP(true, true),
    /** Keep in the inbox without a notification. Also wins over quarantine rules. */
    KEEP_SILENT(true, false),
    /** Hide in Spam, no notification. */
    QUARANTINE(false, false),
    /** Hide in Spam, with a quiet notification. */
    QUARANTINE_NOTIFY(false, true),
}

data class Rule(
    val id: Long = 0,
    val name: String = "",
    val enabled: Boolean = true,
    /** Lower runs first. Ties break by id. */
    val priority: Int = 0,
    val conditions: List<Condition>,
    val combine: Combine = Combine.ALL,
    val action: GuardAction = GuardAction.QUARANTINE,
    /** Applies to newly arriving messages. */
    val applyToNew: Boolean = true,
    /** Applies when simulating / cleaning existing history. */
    val applyToHistory: Boolean = true,
)

data class GuardSettings(
    val enabled: Boolean = true,
    /** Saved contacts are never quarantined. */
    val protectContacts: Boolean = true,
    /** Messages that look like one-time codes are never quarantined. */
    val protectOtp: Boolean = true,
)

data class GuardMessage(
    val sender: String,
    val body: String,
    val senderIsContact: Boolean = false,
    /** -1 when unknown. */
    val subscriptionId: Int = -1,
)

enum class Mode { NEW, HISTORY }

data class Decision(
    val action: GuardAction,
    val reason: String,
    val ruleId: Long? = null,
    /** True when a quarantine rule matched but protection kept the message. */
    val protectedBy: String? = null,
    /** Set when the engine failed; the message is then kept (fail open). */
    val error: String? = null,
) {
    val quarantined: Boolean get() = !action.keeps
}

/**
 * Deterministic, Android-free rules engine ("Guard").
 *
 * Conflict resolution, in order:
 *  1. Guard off -> keep.
 *  2. Any matching KEEP / KEEP_SILENT rule wins (lowest priority number first).
 *  3. Otherwise the first matching quarantine rule is a candidate, but protection
 *     (one-time codes, saved contacts) keeps the message.
 *  4. Nothing matched -> keep.
 * Any exception keeps the message and reports the error (fail open).
 */
class GuardEngine(
    rules: List<Rule>,
    private val settings: GuardSettings,
    private val regexBudgetMillis: Long = 50,
) {
    private val ordered = rules.filter { it.enabled && it.conditions.isNotEmpty() }
        .sortedWith(compareBy<Rule> { it.priority }.thenBy { it.id })
    private val regexCache = HashMap<String, Regex?>()

    fun decide(message: GuardMessage, mode: Mode = Mode.NEW): Decision = try {
        decideUnsafe(message, mode)
    } catch (t: Throwable) {
        Decision(GuardAction.KEEP, "Kept because the filter failed", error = t.javaClass.simpleName + ": " + (t.message ?: ""))
    }

    private fun decideUnsafe(message: GuardMessage, mode: Mode): Decision {
        if (!settings.enabled) return Decision(GuardAction.KEEP, "Guard is off")
        val applicable = ordered.filter { if (mode == Mode.NEW) it.applyToNew else it.applyToHistory }
        val ctx = Ctx(message)

        applicable.firstOrNull { it.action.keeps && matches(it, ctx) }?.let {
            return Decision(it.action, "Kept by rule \"${it.label()}\"", it.id)
        }
        val hit = applicable.firstOrNull { !it.action.keeps && matches(it, ctx) }
            ?: return Decision(GuardAction.KEEP, "No rule matched")

        if (settings.protectOtp && ctx.looksLikeOtp) {
            return Decision(GuardAction.KEEP, "Protected: looks like a one-time code", hit.id, protectedBy = "otp")
        }
        if (settings.protectContacts && message.senderIsContact) {
            return Decision(GuardAction.KEEP, "Protected: saved contact", hit.id, protectedBy = "contact")
        }
        return Decision(hit.action, "Matched rule \"${hit.label()}\"", hit.id)
    }

    fun matches(rule: Rule, message: GuardMessage): Boolean = matches(rule, Ctx(message))

    private fun matches(rule: Rule, ctx: Ctx): Boolean = when (rule.combine) {
        Combine.ALL -> rule.conditions.all { test(it, ctx) }
        Combine.ANY -> rule.conditions.any { test(it, ctx) }
    }

    private fun test(c: Condition, ctx: Ctx): Boolean {
        val raw = when (c.kind) {
            ConditionKind.TEXT -> textMatch(c, ctx)
            ConditionKind.SENDER_IS_CONTACT -> ctx.message.senderIsContact
            ConditionKind.SENDER_IS_SHORT_CODE -> PhoneNumbers.isShortCode(ctx.message.sender)
            ConditionKind.SENDER_IS_ALPHANUMERIC -> PhoneNumbers.isAlphanumeric(ctx.message.sender)
            ConditionKind.LOOKS_LIKE_OTP -> ctx.looksLikeOtp
            ConditionKind.HAS_LINK -> LINK.containsMatchIn(ctx.message.body)
            ConditionKind.SIM -> c.value.trim().toIntOrNull()?.let { it == ctx.message.subscriptionId } ?: false
        }
        return raw != c.negate
    }

    private fun textMatch(c: Condition, ctx: Ctx): Boolean {
        val value = c.value
        if (value.isBlank()) return false
        if (c.field == Field.SENDER) {
            val sender = ctx.message.sender
            when (c.op) {
                Operator.EXACT -> return PhoneNumbers.same(sender, value)
                Operator.STARTS_WITH -> return PhoneNumbers.startsWith(sender, value)
                else -> Unit
            }
        }
        if (c.op == Operator.REGEX) {
            val target = if (c.field == Field.BODY) ctx.message.body else ctx.message.sender
            return regexFind(value, c.caseSensitive, target)
        }
        val text = ctx.normalized(c.field, c.caseSensitive)
        val needle = TextNormalizer.normalize(value, c.caseSensitive)
        if (needle.isEmpty()) return false
        return when (c.op) {
            Operator.CONTAINS -> text.contains(needle)
            Operator.EXACT -> text == needle
            Operator.STARTS_WITH -> text.startsWith(needle)
            Operator.ENDS_WITH -> text.endsWith(needle)
            Operator.WHOLE_WORD -> Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(needle) + "(?![\\p{L}\\p{N}])").containsMatchIn(text)
            Operator.WILDCARD -> wildcard(needle).let { boundedFind(it, text) }
            Operator.REGEX -> false
        }
    }

    private fun wildcard(pattern: String): Regex {
        val sb = StringBuilder()
        for (ch in pattern) when (ch) {
            '*' -> sb.append(".*")
            '?' -> sb.append('.')
            else -> sb.append(Regex.escape(ch.toString()))
        }
        return Regex(sb.toString(), RegexOption.DOT_MATCHES_ALL)
    }

    private fun regexFind(pattern: String, caseSensitive: Boolean, text: String): Boolean {
        val key = (if (caseSensitive) "1" else "0") + pattern
        val regex = regexCache.getOrPut(key) { compile(pattern, caseSensitive) } ?: return false
        return boundedFind(regex, text)
    }

    /** Regex search that gives up (no match) after [regexBudgetMillis], so a bad pattern cannot hang receiving. */
    private fun boundedFind(regex: Regex, text: String): Boolean = try {
        regex.containsMatchIn(DeadlineCharSequence(text, System.nanoTime() + regexBudgetMillis * 1_000_000))
    } catch (_: RegexTimeout) {
        false
    }

    private fun Rule.label() = name.ifBlank { "#$id" }

    private inner class Ctx(val message: GuardMessage) {
        private val cache = HashMap<String, String>()
        fun normalized(field: Field, caseSensitive: Boolean): String =
            cache.getOrPut("$field$caseSensitive") {
                TextNormalizer.normalize(if (field == Field.BODY) message.body else message.sender, caseSensitive)
            }
        val looksLikeOtp: Boolean by lazy { Otp.looksLikeOtp(message.body) }
    }

    companion object {
        const val MAX_PATTERN_LENGTH = 500

        private val LINK = Regex(
            """(https?://|www\.)\S+|\b[a-z0-9-]+\.(com|net|org|info|xyz|top|ly|io|co|ir|link|click|site|online|me)(/\S*)?\b""",
            RegexOption.IGNORE_CASE
        )

        fun compile(pattern: String, caseSensitive: Boolean): Regex? {
            if (pattern.length > MAX_PATTERN_LENGTH) return null
            return runCatching {
                if (caseSensitive) Regex(pattern) else Regex(pattern, setOf(RegexOption.IGNORE_CASE))
            }.getOrNull()
        }

        /** Null when the regex is valid, otherwise a message for the rule editor. */
        fun validateRegex(pattern: String): String? {
            if (pattern.length > MAX_PATTERN_LENGTH) return "Pattern is longer than $MAX_PATTERN_LENGTH characters"
            return runCatching { Regex(pattern); null }.getOrElse { it.message ?: "Invalid regular expression" }
        }
    }
}

object Otp {
    private val KEYWORDS = Regex(
        "(code|otp|verification|verify|passcode|password|pin|کد|رمز|تایید|تائید|ورود|پویا|یکبار)",
        RegexOption.IGNORE_CASE
    )
    private val NUMBER = Regex("(?<![0-9])[0-9]{4,8}(?![0-9])")

    /**
     * Heuristic only. A match does not prove the message is genuine; it only
     * keeps such messages out of quarantine so a real code is never hidden.
     */
    fun looksLikeOtp(body: String): Boolean {
        val n = TextNormalizer.normalize(body)
        return KEYWORDS.containsMatchIn(n) && NUMBER.containsMatchIn(n)
    }

    /** The first 4-8 digit code in the message, for a "Copy code" action. */
    fun extractCode(body: String): String? =
        if (looksLikeOtp(body)) NUMBER.find(TextNormalizer.normalize(body))?.value else null
}

private class RegexTimeout : RuntimeException()

/** CharSequence that throws once a deadline passes; regex engines poll charAt constantly. */
private class DeadlineCharSequence(private val inner: CharSequence, private val deadline: Long) : CharSequence {
    override val length: Int get() = inner.length
    override fun get(index: Int): Char {
        if (System.nanoTime() > deadline) throw RegexTimeout()
        return inner[index]
    }
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
        DeadlineCharSequence(inner.subSequence(startIndex, endIndex), deadline)
    override fun toString(): String = inner.toString()
}
