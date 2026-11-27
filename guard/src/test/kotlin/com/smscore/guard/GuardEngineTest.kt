package com.smscore.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardEngineTest {
    private fun msg(sender: String, body: String = "hello", contact: Boolean = false, sub: Int = -1) =
        GuardMessage(sender, body, contact, sub)

    private fun text(value: String, op: Operator = Operator.CONTAINS, field: Field = Field.BODY, negate: Boolean = false, cs: Boolean = false) =
        Condition(ConditionKind.TEXT, field, op, value, cs, negate)

    private fun rule(id: Long, vararg c: Condition, action: GuardAction = GuardAction.QUARANTINE, priority: Int = 0, combine: Combine = Combine.ALL) =
        Rule(id = id, name = "r$id", priority = priority, conditions = c.toList(), combine = combine, action = action)

    private fun engine(vararg r: Rule, settings: GuardSettings = GuardSettings()) = GuardEngine(r.toList(), settings)

    @Test fun noRulesKeeps() {
        val d = engine().decide(msg("+989121234567"))
        assertFalse(d.quarantined)
        assertEquals("No rule matched", d.reason)
    }

    @Test fun persianKeywordWithArabicLettersAndZwnj() {
        val e = engine(rule(1, text("فروش ویژه")))
        // Arabic Yeh (ي) and Kaf, ZWNJ, extra spaces and diacritics in the incoming text.
        assertTrue(e.decide(msg("3000123", "جشنواره  فروش‌ويژه امروز")).quarantined)
        assertTrue(e.decide(msg("3000123", "فُروش ویژه")).quarantined)
        assertFalse(e.decide(msg("3000123", "فروشگاه")).quarantined)
    }

    @Test fun persianDigitsMatchLatin() {
        val e = engine(rule(1, text("50%")))
        assertTrue(e.decide(msg("1", "تخفیف ۵۰% فقط امروز")).quarantined)
    }

    @Test fun normalizerPreservesNothingButMatching() {
        assertEquals("کد یک 123", TextNormalizer.normalize("  كد  يك ۱۲۳ "))
        assertEquals("abc def", TextNormalizer.normalize("ABC​ ‏def"))
    }

    @Test fun otpIsProtectedFromQuarantine() {
        val e = engine(rule(1, Condition(ConditionKind.SENDER_IS_SHORT_CODE)))
        val d = e.decide(msg("10004567", "کد تایید شما: ۴۸۲۹۱۳"))
        assertFalse(d.quarantined)
        assertEquals("otp", d.protectedBy)
        assertTrue(e.decide(msg("10004567", "جشنواره فروش")).quarantined)
        val off = engine(rule(1, Condition(ConditionKind.SENDER_IS_SHORT_CODE)), settings = GuardSettings(protectOtp = false))
        assertTrue(off.decide(msg("10004567", "کد تایید شما: ۴۸۲۹۱۳")).quarantined)
    }

    @Test fun contactsProtected() {
        val e = engine(rule(1, text("win")))
        assertFalse(e.decide(msg("+15550000000", "you win", contact = true)).quarantined)
        val off = engine(rule(1, text("win")), settings = GuardSettings(protectContacts = false))
        assertTrue(off.decide(msg("+15550000000", "you win", contact = true)).quarantined)
    }

    @Test fun keepRuleWinsRegardlessOfPriority() {
        val e = engine(
            rule(1, text("وام"), priority = 0),
            rule(2, text("MyBank", Operator.EXACT, Field.SENDER), action = GuardAction.KEEP, priority = 99),
        )
        val d = e.decide(msg("MYBANK", "وام فوری"))
        assertFalse(d.quarantined)
        assertEquals(2L, d.ruleId)
        assertTrue(e.decide(msg("OTHER", "وام فوری")).quarantined)
    }

    @Test fun priorityOrdersQuarantineRules() {
        val e = engine(
            rule(1, text("sale"), action = GuardAction.QUARANTINE, priority = 5),
            rule(2, text("sale"), action = GuardAction.QUARANTINE_NOTIFY, priority = 1),
        )
        assertEquals(GuardAction.QUARANTINE_NOTIFY, e.decide(msg("1", "big sale")).action)
    }

    @Test fun combineAnyAllAndNot() {
        val all = engine(rule(1, text("loan"), text("+98", Operator.STARTS_WITH, Field.SENDER, negate = true)))
        assertTrue(all.decide(msg("+44700000000", "loan offer")).quarantined)
        assertFalse(all.decide(msg("+989121234567", "loan offer")).quarantined)
        val any = engine(rule(1, text("loan"), text("crypto"), combine = Combine.ANY))
        assertTrue(any.decide(msg("1", "crypto now")).quarantined)
        assertFalse(any.decide(msg("1", "hello")).quarantined)
    }

    @Test fun senderExactAcrossFormats() {
        val e = engine(rule(1, text("09121234567", Operator.EXACT, Field.SENDER)))
        assertTrue(e.decide(msg("+989121234567")).quarantined)
        assertTrue(e.decide(msg("00989121234567")).quarantined)
        assertFalse(e.decide(msg("+989121234568")).quarantined)
    }

    @Test fun senderPrefix() {
        val e = engine(rule(1, text("+98990", Operator.STARTS_WITH, Field.SENDER)))
        assertTrue(e.decide(msg("+989901112233")).quarantined)
        assertFalse(e.decide(msg("+989121112233")).quarantined)
        val sc = engine(rule(1, text("3000", Operator.STARTS_WITH, Field.SENDER)))
        assertTrue(sc.decide(msg("30001234")).quarantined)
    }

    @Test fun wholeWordAndWildcardAndEnds() {
        val ww = engine(rule(1, text("sale", Operator.WHOLE_WORD)))
        assertTrue(ww.decide(msg("1", "Sale today!")).quarantined)
        assertFalse(ww.decide(msg("1", "wholesale prices")).quarantined)
        val wc = engine(rule(1, text("free*gift")))
        assertFalse(wc.decide(msg("1", "free big gift")).quarantined) // CONTAINS treats * literally
        val wc2 = engine(rule(1, text("free*gift", Operator.WILDCARD)))
        assertTrue(wc2.decide(msg("1", "a free big gift")).quarantined)
        val ends = engine(rule(1, text("لغو11", Operator.ENDS_WITH)))
        assertTrue(ends.decide(msg("1", "تخفیف ویژه لغو۱۱")).quarantined)
    }

    @Test fun caseSensitiveOption() {
        val e = engine(rule(1, text("SALE", cs = true)))
        assertTrue(e.decide(msg("1", "BIG SALE")).quarantined)
        assertFalse(e.decide(msg("1", "big sale")).quarantined)
    }

    @Test fun regexRuleAndInvalidRegex() {
        val e = engine(rule(1, text("""\b(loan|crypto)\b.*\d+%""", Operator.REGEX)))
        assertTrue(e.decide(msg("1", "Get a LOAN at 3% today")).quarantined)
        val bad = engine(rule(1, text("([unclosed", Operator.REGEX)))
        assertFalse(bad.decide(msg("1", "anything")).quarantined)
        assertNotNull(GuardEngine.validateRegex("([unclosed"))
        assertNull(GuardEngine.validateRegex("ok.*"))
    }

    @Test fun catastrophicRegexTimesOutAndKeeps() {
        val e = GuardEngine(listOf(rule(1, text("(a+)+\$", Operator.REGEX))), GuardSettings(), regexBudgetMillis = 30)
        val start = System.currentTimeMillis()
        val d = e.decide(msg("1", "a".repeat(40) + "!"))
        assertFalse(d.quarantined)
        assertTrue("took too long", System.currentTimeMillis() - start < 2000)
    }

    @Test fun simScopedRule() {
        val e = engine(rule(1, text("promo"), Condition(ConditionKind.SIM, value = "2")))
        assertTrue(e.decide(msg("1", "promo", sub = 2)).quarantined)
        assertFalse(e.decide(msg("1", "promo", sub = 1)).quarantined)
        assertFalse(e.decide(msg("1", "promo", sub = -1)).quarantined)
    }

    @Test fun disabledGuardAndRules() {
        assertFalse(engine(rule(1, text("x")), settings = GuardSettings(enabled = false)).decide(msg("1", "x")).quarantined)
        assertFalse(engine(rule(1, text("x")).copy(enabled = false)).decide(msg("1", "x")).quarantined)
    }

    @Test fun newVersusHistoryScope() {
        val r = rule(1, text("x")).copy(applyToNew = false)
        assertFalse(engine(r).decide(msg("1", "x"), Mode.NEW).quarantined)
        assertTrue(engine(r).decide(msg("1", "x"), Mode.HISTORY).quarantined)
    }

    @Test fun linksAndSenderKinds() {
        val e = engine(rule(1, Condition(ConditionKind.HAS_LINK), Condition(ConditionKind.SENDER_IS_CONTACT, negate = true)))
        assertTrue(e.decide(msg("+15551234567", "Track parcel: bit.ly/abc")).quarantined)
        assertTrue(e.decide(msg("+15551234567", "https://x.example now")).quarantined)
        assertFalse(e.decide(msg("+15551234567", "see you at 5.30")).quarantined)
        assertTrue(engine(rule(1, Condition(ConditionKind.SENDER_IS_ALPHANUMERIC))).decide(msg("DEALS")).quarantined)
    }

    @Test fun otpExtraction() {
        assertEquals("482913", Otp.extractCode("کد تایید شما: ۴۸۲۹۱۳"))
        assertEquals("1234", Otp.extractCode("Your verification code is 1234"))
        assertNull(Otp.extractCode("Meeting at 1530 tomorrow"))
    }

    @Test fun simulationChangesNothingAndCounts() {
        val e = engine(rule(1, text("فروش")), rule(2, text("Bank", Operator.EXACT, Field.SENDER), action = GuardAction.KEEP))
        val items = listOf(
            msg("1", "فروش ویژه"),
            msg("2", "سلام"),
            msg("bank", "فروش اقساطی"),
            msg("3", "فروش — کد تایید 12345"),
        )
        val report = simulate(e, items) { it }
        assertEquals(4, report.total)
        assertEquals(1, report.wouldQuarantine.size)
        assertEquals(1, report.protected.size)
        assertEquals(1, report.keptByAllowRule)
        assertEquals(1, report.perRule[1L])
    }
}
