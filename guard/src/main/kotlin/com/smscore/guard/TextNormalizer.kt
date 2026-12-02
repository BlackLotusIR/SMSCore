package com.smscore.guard

/**
 * Normalization used only for matching. Original message text is never changed.
 *
 * - Arabic Yeh/Kaf/Alef Maksura (ي ك ى) become Persian (ی ک ی).
 * - Hamza-carrying Alef forms (أ إ) become plain Alef; ؤ becomes و.
 * - Teh Marbuta and Heh with Yeh above (ة ۀ) become Heh (ه), so «هدیة» and «خانۀ» match «هدیه» and «خانه».
 * - Persian (۰-۹) and Arabic-Indic (٠-٩) digits become Latin 0-9.
 * - Arabic diacritics (harakat, tanwin, superscript alef) and tatweel are removed.
 * - Zero-width non-joiner (U+200C) becomes a space, so "می‌شود" and "می شود" match.
 * - Other zero-width and bidi control characters are removed.
 * - Whitespace runs collapse to one space; text is trimmed.
 * - Lowercased unless case-sensitive matching was requested.
 */
object TextNormalizer {
    fun normalize(text: String, caseSensitive: Boolean = false): String {
        val sb = StringBuilder(text.length)
        var lastWasSpace = true // drops leading whitespace
        for (ch in text) {
            val mapped: Char? = when (ch) {
                'ي', 'ى' -> 'ی' // ي ى -> ی
                'ك' -> 'ک'           // ك -> ک
                'أ', 'إ' -> 'ا' // أ إ -> ا
                'ؤ' -> 'و'           // ؤ -> و
                'ة', 'ۀ' -> 'ه'      // ة ۀ -> ه (V1.7)
                in '۰'..'۹' -> '0' + (ch - '۰')
                in '٠'..'٩' -> '0' + (ch - '٠')
                '‌' -> ' '                // ZWNJ -> space
                '​', '‍', '‎', '‏', '﻿', '⁦', '⁧', '⁨', '⁩',
                '‪', '‫', '‬', '‭', '‮', 'ـ' -> null
                in 'ً'..'ٟ', 'ٰ' -> null
                else -> ch
            }
            if (mapped == null) continue
            if (mapped.isWhitespace()) {
                if (!lastWasSpace) sb.append(' ')
                lastWasSpace = true
            } else {
                sb.append(if (caseSensitive) mapped else mapped.lowercaseChar())
                lastWasSpace = false
            }
        }
        if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') sb.setLength(sb.length - 1)
        return sb.toString()
    }

    /** Converts Persian/Arabic-Indic digits to Latin and keeps only 0-9. */
    fun latinDigits(text: String): String {
        val sb = StringBuilder()
        for (ch in text) {
            when (ch) {
                in '0'..'9' -> sb.append(ch)
                in '۰'..'۹' -> sb.append('0' + (ch - '۰'))
                in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
            }
        }
        return sb.toString()
    }
}
