package com.smscore.guard

/**
 * Finds web links and phone numbers in message text so the app can make them tappable
 * (inbox only; the app always asks before opening or calling). Pure Kotlin, no Android.
 */
object TextLinks {
    enum class Kind { URL, PHONE }

    /** [start] inclusive, [end] exclusive, in the original text. [target] is what to open or dial. */
    data class Span(val start: Int, val end: Int, val kind: Kind, val target: String)

    private const val TLDS = "com|net|org|info|xyz|top|ly|io|co|ir|link|click|site|online|me|app|shop|store|dev|biz|tv|in|gl|gd|to|cc|us|uk|de"
    private val URL = Regex(
        """(?:https?://|www\.)[^\s<>"'«»]+|(?<![\p{L}\p{N}@.-])(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+(?:$TLDS)(?![\p{L}\p{N}])(?:/[^\s<>"'«»]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private const val D = "0-9۰-۹٠-٩"
    private val PHONE = Regex("""(?<![\p{L}\p{N}+])(?:\+|00)?[$D][$D \-]{5,17}[$D](?![\p{L}\p{N}])""")
    private val DATE = Regex("""^[$D]{2,4}[-/][$D]{1,2}[-/][$D]{1,4}$""")
    private val TRAILING = setOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '،', '؛', '؟', '»', '\'', '"')

    fun find(text: String): List<Span> {
        if (text.isEmpty() || text.length > 10_000) return emptyList()
        val out = ArrayList<Span>()
        for (m in URL.findAll(text)) {
            var end = m.range.last + 1
            while (end > m.range.first && text[end - 1] in TRAILING) end--
            val raw = text.substring(m.range.first, end)
            if (raw.length < 4) continue
            val target = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw else "https://$raw"
            out += Span(m.range.first, end, Kind.URL, target)
        }
        for (m in PHONE.findAll(text)) {
            val s = m.range.first; val e = m.range.last + 1
            if (out.any { it.kind == Kind.URL && s < it.end && e > it.start }) continue
            val raw = m.value.trim()
            if (DATE.matches(raw)) continue
            val digits = TextNormalizer.latinDigits(raw)
            if (digits.length !in 7..15) continue
            val target = (if (raw.startsWith("+")) "+" else "") + digits
            out += Span(s, e, Kind.PHONE, target)
        }
        return out.sortedBy { it.start }
    }
}
