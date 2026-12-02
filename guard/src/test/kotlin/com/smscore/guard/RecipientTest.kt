package com.smscore.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecipientTest {
    private fun r(s: String) = PhoneNumbers.recipientOrNull(s)

    @Test fun mobile() = assertEquals("09121234567", r(" 0912 123 4567 "))
    @Test fun international() = assertEquals("+989121234567", r("+98 (912) 123-4567"))
    @Test fun persianDigits() = assertEquals("09121234567", r("۰۹۱۲۱۲۳۴۵۶۷"))
    @Test fun shortCode() = assertEquals("3000123", r("3000123"))
    @Test fun serviceCode() = assertEquals("*4444#", r("*4444#"))
    @Test fun lettersRejected() = assertNull(r("abcde"))
    @Test fun mixedRejected() = assertNull(r("0912abc4567"))
    @Test fun tooShort() = assertNull(r("12"))
    @Test fun tooLong() = assertNull(r("123456789012345678"))
    @Test fun plusInMiddle() = assertNull(r("0912+1234567"))
    @Test fun plusTooShort() = assertNull(r("+123"))
    @Test fun empty() = assertNull(r("   "))
}
