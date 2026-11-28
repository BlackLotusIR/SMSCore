package com.smscore.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextLinksTest {
    private fun targets(t: String) = TextLinks.find(t).map { it.kind.name + ":" + it.target }

    @Test fun httpsLink() = assertEquals(listOf("URL:https://example.com/a?b=1"), targets("see https://example.com/a?b=1."))
    @Test fun wwwLink() = assertEquals(listOf("URL:https://www.digikala.com"), targets("www.digikala.com را ببینید"))
    @Test fun bareDomainPersian() = assertEquals(listOf("URL:https://snapp.ir/x1"), targets("تخفیف ویژه snapp.ir/x1 لغو11"))
    @Test fun emailIsNotALink() = assertTrue(TextLinks.find("mail me: ali@example.com").none { it.kind == TextLinks.Kind.URL && it.target.contains("example") && it.start > 8 })
    @Test fun mobileNumber() = assertEquals(listOf("PHONE:09121234567"), targets("تماس: 09121234567"))
    @Test fun persianDigitsAndSpaces() = assertEquals(listOf("PHONE:+989121234567"), targets("شماره +98 912 123 4567 است"))
    @Test fun persianDigits() = assertEquals(listOf("PHONE:02188776655"), targets("تلفن ۰۲۱۸۸۷۷۶۶۵۵"))
    @Test fun otpIsNotAPhone() = assertEquals(emptyList<String>(), targets("کد تایید شما 482913 است"))
    @Test fun cardNumberIsNotAPhone() = assertEquals(emptyList<String>(), targets("6037991234567890"))
    @Test fun dateIsNotAPhone() = assertEquals(emptyList<String>(), targets("تاریخ 1403-09-07"))
    @Test fun linkAndPhone() {
        val r = TextLinks.find("Call 0912 123 4567 or visit shop.example.com/sale")
        assertEquals(listOf(TextLinks.Kind.PHONE, TextLinks.Kind.URL), r.map { it.kind })
        assertEquals("0912 123 4567", "Call 0912 123 4567 or visit shop.example.com/sale".substring(r[0].start, r[0].end))
    }
    @Test fun noFalseLinkInPlainWords() = assertEquals(emptyList<String>(), targets("hello world, see you at 5."))
}
