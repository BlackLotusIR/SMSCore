package com.smscore.guard

object PhoneNumbers {
    /** Latin digits only (Persian/Arabic digits converted). */
    fun digits(raw: String): String = TextNormalizer.latinDigits(raw)

    /** Keeps Latin digits and a leading plus sign. */
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        val d = digits(trimmed)
        return if (trimmed.startsWith("+") && d.isNotEmpty()) "+$d" else d
    }

    /**
     * V1.4: what may be typed as an SMS recipient. Returns the cleaned address (Latin digits, optional
     * leading "+", and "*"/"#" for service codes), or null when it is not a number at all, e.g. "abcde".
     * Spaces, dashes, dots and brackets are ignored; Persian and Arabic digits are accepted.
     */
    fun recipientOrNull(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty() || t.length > 40) return null
        val out = StringBuilder()
        var digitCount = 0
        for ((i, ch) in t.withIndex()) {
            val d = when (ch) {
                in '0'..'9' -> ch
                in '۰'..'۹' -> '0' + (ch - '۰')
                in '٠'..'٩' -> '0' + (ch - '٠')
                else -> null
            }
            when {
                d != null -> { out.append(d); digitCount++ }
                ch == '+' && i == 0 -> out.append('+')
                ch == '*' || ch == '#' -> out.append(ch)
                ch == ' ' || ch == '-' || ch == '.' || ch == '(' || ch == ')' || ch == '\u200c' || ch == '\u200f' || ch == '\u200e' -> Unit
                else -> return null
            }
        }
        if (digitCount !in 3..17) return null
        if (out.startsWith("+") && digitCount < 7) return null
        return out.toString()
    }

    /** True when the sender has letters, i.e. it is an alphanumeric sender ID, not a dialable number. */
    fun isAlphanumeric(sender: String): Boolean = sender.any { it.isLetter() }

    /** Short codes and service numbers: 3 to 8 digits, no letters (e.g. Iranian 1000xxxx, 3000xxxx). */
    fun isShortCode(sender: String): Boolean {
        if (isAlphanumeric(sender)) return false
        val trimmed = sender.trim()
        if (trimmed.startsWith("+")) return false
        return digits(trimmed).length in 3..8
    }

    /**
     * Compares two senders. Alphanumeric IDs compare case-insensitively.
     * Phone numbers compare by digits, ignoring leading zeros (trunk / "00" prefixes)
     * and up to 3 leading country-code digits, so "+98 912 123 4567", "00989121234567"
     * and "09121234567" are the same number. Requires at least 8 matching digits
     * unless both are identical.
     */
    fun same(a: String, b: String): Boolean {
        if (isAlphanumeric(a) || isAlphanumeric(b)) return a.trim().equals(b.trim(), ignoreCase = true)
        val da = digits(a).trimStart('0')
        val db = digits(b).trimStart('0')
        if (da.isEmpty() || db.isEmpty()) return false
        if (da == db) return true
        val shorter = minOf(da.length, db.length)
        if (shorter < 8) return false
        return da.takeLast(shorter) == db.takeLast(shorter) &&
            (da.length - shorter <= 3) && (db.length - shorter <= 3)
    }

    fun startsWith(sender: String, prefix: String): Boolean {
        val p = prefix.trim()
        if (p.isEmpty()) return false
        if (isAlphanumeric(p) || isAlphanumeric(sender)) return sender.trim().startsWith(p, ignoreCase = true)
        val s = normalize(sender)
        val np = normalize(p)
        if (np.isEmpty()) return false
        if (s.startsWith(np)) return true
        // "+98990" also matches a sender stored without the plus, e.g. "98990...".
        return np.startsWith("+") && digits(s).startsWith(digits(np))
    }
}
