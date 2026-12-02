package com.smscore.guard

/**
 * Smart filter. How the result is used when no Guard rule matched:
 * OFF ignores it, SHADOW only records what it would do (and the preview shows it),
 * ON applies the [Tier] action. Protections still apply in every mode.
 */
enum class SmartMode { OFF, SHADOW, ON }

/**
 * What the user has told SMS Core about one sender: messages marked as spam (or deleted from
 * Spam) versus messages restored with "Not spam". Only counts are kept, never message text.
 */
data class SenderHistory(val spam: Int = 0, val ham: Int = 0) {
    companion object {
        val NONE = SenderHistory()
    }
}

/**
 * V1.8, the owner's three levels. HIGH: hide in Spam silently. MEDIUM: hide in Spam and notify.
 * LOW: keep in the inbox without a notification. NONE: normal message.
 */
enum class Tier(val action: GuardAction) {
    NONE(GuardAction.KEEP),
    LOW(GuardAction.MUTE),
    MEDIUM(GuardAction.QUARANTINE_NOTIFY),
    HIGH(GuardAction.QUARANTINE),
}

/** One reason that moved the score. [points] is negative for signs of a genuine message. */
data class Signal(val id: String, val points: Int)

/**
 * [tier] is the higher of the keyword level (the best list a keyword matched in) and the
 * score level (points against the thresholds). Keywords alone do not set the level for a
 * personal number, or for a sender the user said is not a spammer; only the points do.
 */
data class SpamScore(val points: Int, val tier: Tier, val signals: List<Signal>) {
    /** 0-100 for display. */
    val display: Int get() = points.coerceIn(0, 100)

    /** The signals that pushed towards spam, strongest first, as stable ids (e.g. "kw_high,link_personal"). */
    val spamSignalIds: String
        get() = signals.filter { it.points > 0 }.sortedByDescending { it.points }.joinToString(",") { it.id }
}

/**
 * Explainable, on-device spam score: hand-weighted signals for Iranian SMS, the owner's keyword
 * lists, and the user's own feedback per sender. Pure Kotlin, deterministic, no network, no model
 * file. Every point comes from a named [Signal] so the app can say why a message was hidden.
 *
 * Signal ids are part of the stored reason text; keep them stable.
 */
class SpamScorer(
    high: List<String> = SpamKeywords.HIGH,
    medium: List<String> = SpamKeywords.MEDIUM,
    low: List<String> = SpamKeywords.LOW,
    val lowAt: Int = 40,
    val mediumAt: Int = 55,
    val highAt: Int = 70,
    /** V1.8: the user's own learned model, or null. */
    private val learner: NaiveBayes? = null,
) {
    private val highK = keywords(high)
    private val mediumK = keywords(medium)
    private val lowK = keywords(low)

    fun score(message: GuardMessage): SpamScore {
        val signals = ArrayList<Signal>()
        fun add(id: String, points: Int) { if (points != 0) signals += Signal(id, points) }

        val text = forScoring(message.body)
        val sender = message.sender
        val personal = isPersonalNumber(sender)
        val links = TextLinks.find(message.body).filter { it.kind == TextLinks.Kind.URL }

        // Keywords (the owner's lists). Several hits in one list add a little each, with a cap.
        val h = highK.count { it.containsMatchIn(text) }
        val m = mediumK.count { it.containsMatchIn(text) }
        val l = lowK.count { it.containsMatchIn(text) }
        if (h > 0) add("kw_high", minOf(45 + (h - 1) * 10, 65))
        if (m > 0) add("kw_medium", minOf(m * 15, 35))
        if (l > 0) add("kw_low", minOf(l * 7, 14))

        // No signal for opt-out codes such as «لغو۱۱»: opt-in services the user signed up for
        // carry them too, so they do not tell spam from wanted messages (owner's decision, V1.7).

        if (links.isNotEmpty()) {
            add("link", 10)
            if (personal) add("link_personal", 25)
            val hosts = links.map { host(it.target) }
            if (hosts.any { it in SHORTENERS }) add("link_short", 15)
            if (hosts.any { h2 -> RISKY_TLDS.any { h2.endsWith(".$it") } }) add("link_tld", 12)
            if (hosts.any { IP_HOST.matches(it) }) add("link_ip", 25)
            // Court notices, subsidies, fines and account blocks with a link are the usual phishing lures.
            if (PHISHING.containsMatchIn(text)) add("phishing_theme", 35)
        }

        if (isBulkLine(sender)) add("bulk_sender", 10)
        if (PERCENT.containsMatchIn(text)) add("percent", 10)
        if (emojiCount(message.body) >= 2) add("emoji", 8)
        if (personal && (h + m) > 0) add("promo_personal", 10)

        // Signs of a genuine message.
        if (Otp.looksLikeOtp(message.body)) add("otp", -30)
        if (Bank.looksLikeTransaction(message.body)) add("bank", -40)

        // The user's own feedback about this sender, and what the model learned from their answers.
        val history = historyPoints(message.senderHistory)
        add(historySignalId(message.senderHistory), history)
        learner?.points(message.body)?.let { add(if (it > 0) "learned_spam" else "learned_ham", it) }

        val points = signals.sumOf { it.points }
        val byScore = when {
            points >= highAt -> Tier.HIGH
            points >= mediumAt -> Tier.MEDIUM
            points >= lowAt -> Tier.LOW
            else -> Tier.NONE
        }
        // Keywords alone set the level only for service senders (ad lines, short codes, names).
        // From a personal number they only add points, so everyday chat is not hidden by one word.
        val byKeyword = when {
            history < 0 || personal -> Tier.NONE
            h > 0 -> Tier.HIGH
            m > 0 -> Tier.MEDIUM
            l > 0 -> Tier.LOW
            else -> Tier.NONE
        }
        return SpamScore(points, maxOf(byScore, byKeyword), signals)
    }

    companion object {
        val DEFAULT = SpamScorer()

        /** Score points from sender feedback, -60..60. Needs two answers for full weight. */
        fun historyPoints(h: SenderHistory): Int {
            val n = h.spam + h.ham
            if (n <= 0) return 0
            val p = (h.spam + 0.5) / (n + 1.0)
            val confidence = minOf(1.0, n / 2.0)
            return Math.round((p - 0.5) * 2 * confidence * 60).toInt()
        }

        private fun historySignalId(h: SenderHistory) = if (h.spam >= h.ham) "sender_spam" else "sender_ham"

        /**
         * Matching text for scoring: [TextNormalizer] plus stretched letters collapsed
         * («خیییلی» -> «خیلی», "freeee" -> "fre"). Digits are never collapsed.
         */
        fun forScoring(body: String): String {
            val n = TextNormalizer.normalize(body)
            val sb = StringBuilder(n.length)
            var run = 0
            for (i in n.indices) {
                val ch = n[i]
                run = if (i > 0 && n[i - 1] == ch) run + 1 else 1
                if (run >= 3 && ch.isLetter()) {
                    // Third and later copies are dropped; also drop the second one already written.
                    if (run == 3) sb.setLength(sb.length - 1)
                    continue
                }
                sb.append(ch)
            }
            return sb.toString()
        }

        /** Iranian mobile numbers (09xx, +989xx, 00989xx) and other international numbers with a plus sign. */
        fun isPersonalNumber(sender: String): Boolean {
            if (PhoneNumbers.isAlphanumeric(sender) || PhoneNumbers.isShortCode(sender)) return false
            val d = PhoneNumbers.digits(sender).trimStart('0')
            val national = if (d.startsWith("98")) d.substring(2) else d
            if (national.length == 10 && national.startsWith("9")) return true
            return sender.trim().startsWith("+") && d.length >= 10 && !isBulkLine(sender)
        }

        /** Iranian bulk / advertising lines such as 1000…, 2000…, 3000…, 5000… (also with a 98 prefix). */
        fun isBulkLine(sender: String): Boolean {
            if (PhoneNumbers.isAlphanumeric(sender)) return false
            var d = PhoneNumbers.digits(sender).trimStart('0')
            if (d.length >= 9 && d.startsWith("98")) d = d.substring(2)
            return d.length >= 6 && BULK_PREFIXES.any { d.startsWith(it) }
        }

        private val BULK_PREFIXES = listOf("1000", "2000", "3000", "5000", "9000")

        private val PERCENT = Regex("[0-9]{1,2}\\s*(?:%|٪|درصد)")
        private val IP_HOST = Regex("[0-9]{1,3}(?:\\.[0-9]{1,3}){3}")

        /** Left word boundary only, so suffixes still match but «استثنایی» does not match «ثنا». */
        private val PHISHING = Regex(
            "(?<![\\p{L}])(?:ابلاغیه|اخطاریه|شکایت|پرونده|قضایی|دادگاه|ثنا|یارانه|سهام عدالت|جریمه|خلافی|احراز هویت|مسدود|بازگشت وجه)"
        )
        private val SHORTENERS = setOf(
            "bit.ly", "tinyurl.com", "cutt.ly", "is.gd", "t.ly", "rb.gy", "shorturl.at", "s.id", "goo.gl",
            "b2n.ir", "yun.ir", "l1l.ir", "kutt.it", "t.co", "ow.ly",
        )
        private val RISKY_TLDS = listOf("xyz", "top", "click", "online", "site", "shop", "live", "icu", "buzz", "info", "link")

        private fun host(url: String): String =
            url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase().removePrefix("www.")

        private fun keywords(list: List<String>): List<Regex> = list.mapNotNull { raw ->
            val k = TextNormalizer.normalize(raw)
            if (k.isEmpty()) null
            // Latin-only keywords such as "OFF" match as whole words so "office" does not count.
            else if (k.all { it.code < 128 }) Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(k) + "(?![\\p{L}\\p{N}])")
            else Regex(Regex.escape(k))
        }

        private fun emojiCount(body: String): Int {
            var n = 0
            var i = 0
            while (i < body.length) {
                val cp = body.codePointAt(i)
                if (cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF) n++
                i += Character.charCount(cp)
            }
            return n
        }
    }
}

/**
 * V1.7: bank transaction messages (deposit, withdrawal, balance) are protected like one-time codes.
 * They need a transaction word and an amount, and must not contain a link: genuine bank
 * transaction SMS do not carry links, phishing that imitates them usually does.
 */
object Bank {
    private val WORDS = Regex("(?:واریز|برداشت|مانده|موجودی|تراکنش|deposit|withdraw|balance)", RegexOption.IGNORE_CASE)
    private val AMOUNT = Regex("(?<![0-9])(?:[0-9]{1,3}(?:[,٬][0-9]{3})+|[0-9]{5,})(?![0-9])")

    fun looksLikeTransaction(body: String): Boolean {
        val n = TextNormalizer.normalize(body)
        if (!WORDS.containsMatchIn(n) || !AMOUNT.containsMatchIn(n)) return false
        return TextLinks.find(body).none { it.kind == TextLinks.Kind.URL }
    }
}
