package com.smscore.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * All messages here are synthetic examples written for tests. Never put real user messages
 * (or real phone numbers) in this file.
 */
class SpamScorerTest {
    private val scorer = SpamScorer()
    private fun score(sender: String, body: String, history: SenderHistory = SenderHistory.NONE, contact: Boolean = false) =
        scorer.score(GuardMessage(sender, body, contact, -1, history))

    private fun ids(s: SpamScore) = s.signals.map { it.id }.toSet()

    // ---------------------------------------------------------------- must never be flagged

    @Test fun otpIsClean() {
        for (body in listOf(
            "کد تایید شما: ۴۸۲۹۱۳",
            "رمز پویا: 739120 مهلت 2 دقیقه",
            "Your verification code is 1234",
            "کد ورود شما به اپلیکیشن ۵۵۲۱۸ است. این کد را به کسی ندهید",
        )) {
            assertEquals(body, Tier.NONE, score("10004567", body).tier)
            assertEquals(body, Tier.NONE, score("+989120000000", body).tier)
        }
    }

    @Test fun bankTransactionsAreClean() {
        for (body in listOf(
            "بانک نمونه\nبرداشت: 1,250,000\nمانده: 8,400,000\n1405/09/11-10:22",
            "واریز ۵۰۰٬۰۰۰ ریال به حساب ***1234\nموجودی: ۲۳۰۰۰۰۰۰",
            "Deposit 2,000,000 IRR. Balance 15,000,000",
        )) {
            val s = score("3000123456", body)
            assertEquals(body, Tier.NONE, s.tier)
            assertTrue(body, "bank" in ids(s))
        }
    }

    @Test fun ordinaryPersonalMessagesAreClean() {
        for (body in listOf(
            "سلام، فردا ساعت ۵ میای؟",
            "این لینک رو ببین www.example.com", // 35 points: below the LOW level
            "خیییلی ممنون 😀😀",
        )) assertEquals(body, Tier.NONE, score("09120000000", body).tier)
    }

    // ---------------------------------------------------------------- should be caught

    @Test fun typicalAdvertisingIsSpam() {
        val s = score("30001234567", "حراج بزرگ پاییزه! تا ۵۰٪ تخفیف روی همه محصولات. مشاهده: bit.ly/abc لغو۱۱")
        assertEquals(Tier.HIGH, s.tier)
        assertTrue(ids(s).containsAll(listOf("kw_medium", "percent", "bulk_sender", "link_short")))
    }

    @Test fun optOutCodeIsNotASpamSignal() {
        // Opt-in services the user signed up for also carry «لغو۱۱», so it must not add points.
        val s = score("30001234567", "اشتراک شما در خبرنامه هفتگی فعال شد. لغو۱۱")
        assertEquals(Tier.NONE, s.tier)
        assertEquals(score("30001234567", "اشتراک شما در خبرنامه هفتگی فعال شد.").points, s.points)
    }

    @Test fun ownerKeywordListsScore() {
        val s = score("Shop", "کد تخفیف ویژه شما فعال شد، از دست ندی! شروع شد")
        assertTrue("kw_high" in ids(s))
        assertTrue("kw_medium" in ids(s))
        assertTrue("kw_low" in ids(s))
        assertEquals(Tier.HIGH, s.tier)
    }

    @Test fun ownerReclassifiedWordsAreHigh() {
        assertTrue("kw_high" in ids(score("Shop", "وام فوری بدون ضامن")))
        assertTrue("kw_high" in ids(score("Shop", "ارسال رایگان فقط تا امشب")))
        assertFalse("kw_medium" in ids(score("Shop", "ارسال رایگان")))
    }

    @Test fun keywordLevelSetsTier() {
        // V1.8: the best list a keyword is in sets the level, even without other signals (owner's choice).
        assertEquals(Tier.HIGH, score("Shop", "وام فوری").tier)
        assertEquals(Tier.MEDIUM, score("Shop", "جایزه").tier)
        assertEquals(Tier.LOW, score("Shop", "خرید آنلاین").tier)
        assertEquals(Tier.NONE, score("Shop", "سلام").tier)
    }

    @Test fun personalNumberKeywordsOnlyAddPoints() {
        // Everyday chat from an unsaved 09xx number is not hidden by one word.
        assertEquals(Tier.NONE, score("09120000000", "سلام، تا شب میام").tier)
        assertEquals(Tier.NONE, score("09120000000", "تخفیف رو گرفتی؟").tier)
        assertEquals(Tier.NONE, score("09120000000", "مامان منتظرته").tier)
        // Ad text with a link from a personal number still reaches a hiding level by points.
        val ad = score("09120000000", "وام فوری بدون ضامن، ثبت نام: bit.ly/x")
        assertTrue(ad.tier == Tier.MEDIUM || ad.tier == Tier.HIGH)
    }

    @Test fun reviewedLevels() {
        assertFalse("kw_high" in ids(score("Shop", "تا شب")))
        assertEquals(Tier.MEDIUM, score("Shop", "بسته اینترنت رایگان شما فعال شد").tier)
        assertEquals(Tier.MEDIUM, score("Shop", "ثبت نام حج تمتع").tier)
        assertEquals(Tier.HIGH, score("Shop", "فروش فیش حج").tier)
        assertEquals(Tier.LOW, score("Shop", "شانست رو امتحان کن").tier)
    }

    @Test fun discountCodeIsNotAOneTimeCode() {
        assertFalse(Otp.looksLikeOtp("کد تخفیف شما: 5050"))
        assertFalse(Otp.looksLikeOtp("Your discount code 1234"))
        assertTrue(Otp.looksLikeOtp("کد تایید شما: ۴۸۲۹۱۳"))
        val d = GuardEngine(emptyList(), GuardSettings(smartMode = SmartMode.ON)).decide(GuardMessage("Shop", "کد تخفیف ویژه: 5050"))
        assertTrue(d.quarantined)
    }

    @Test fun notSpamAnswersStopKeywordsAlone() {
        // After the user said "Not spam" for this sender, a keyword alone no longer sets the level.
        val h = SenderHistory(ham = 2)
        assertEquals(Tier.NONE, score("Shop", "وام فوری", h).tier)
        assertEquals(Tier.NONE, score("Shop", "جایزه", h).tier)
    }

    @Test fun phishingLinkFromPersonalNumberIsSpam() {
        val s = score("+989350000000", "ابلاغیه الکترونیک برای شما صادر شد. مشاهده: https://example-notice.xyz/v")
        assertEquals(Tier.HIGH, s.tier)
        assertTrue(ids(s).containsAll(listOf("link", "link_personal", "link_tld", "phishing_theme")))
    }

    @Test fun bankLookalikeWithLinkIsNotProtected() {
        val body = "واریز یارانه 1,000,000 ریال. جهت دریافت وارد شوید bit.ly/abc"
        assertFalse(Bank.looksLikeTransaction(body))
        assertEquals(Tier.HIGH, score("09130000000", body).tier)
    }

    @Test fun exceptionalDoesNotTriggerSanaTheme() {
        // «استثنایی» contains «ثنا»; the phishing theme needs a word start.
        val s = score("Shop", "فرصت استثنایی www.example.com")
        assertFalse("phishing_theme" in ids(s))
    }

    @Test fun latinKeywordIsWholeWord() {
        assertFalse("kw_medium" in ids(score("Shop", "see you at the office")))
        assertTrue("kw_medium" in ids(score("Shop", "50% OFF today")))
    }

    // ---------------------------------------------------------------- feedback

    @Test fun senderHistoryMovesScore() {
        assertEquals(0, SpamScorer.historyPoints(SenderHistory.NONE))
        assertTrue(SpamScorer.historyPoints(SenderHistory(spam = 1)) > 0)
        assertTrue(SpamScorer.historyPoints(SenderHistory(spam = 3)) >= 40)
        assertTrue(SpamScorer.historyPoints(SenderHistory(ham = 3)) <= -40)
        assertEquals(0, SpamScorer.historyPoints(SenderHistory(spam = 2, ham = 2)))

        val body = "فقط امروز ارسال رایگان"
        val base = score("Shop", body).points
        assertTrue(score("Shop", body, SenderHistory(spam = 3)).points > base)
        assertTrue(score("Shop", body, SenderHistory(ham = 3)).points < base)
    }

    // ---------------------------------------------------------------- text handling

    @Test fun stretchedLettersCollapseButDigitsDoNot() {
        assertEquals("خیلی", SpamScorer.forScoring("خیییییلی"))
        assertEquals("1000", SpamScorer.forScoring("۱۰۰۰"))
        assertEquals("aa", SpamScorer.forScoring("aa"))
    }

    @Test fun normalizerMapsTehMarbutaAndHehYeh() {
        assertEquals("هدیه خانه", TextNormalizer.normalize("هدیة خانۀ"))
    }

    @Test fun senderKinds() {
        assertTrue(SpamScorer.isPersonalNumber("09121234567"))
        assertTrue(SpamScorer.isPersonalNumber("+989121234567"))
        assertTrue(SpamScorer.isPersonalNumber("00989121234567"))
        assertFalse(SpamScorer.isPersonalNumber("30001234"))
        assertFalse(SpamScorer.isPersonalNumber("+983000123456"))
        assertFalse(SpamScorer.isPersonalNumber("MyBank"))
        assertTrue(SpamScorer.isBulkLine("3000123456"))
        assertTrue(SpamScorer.isBulkLine("+985000123456"))
        assertFalse(SpamScorer.isBulkLine("09121234567"))
    }

    // ---------------------------------------------------------------- engine modes

    private val ad = GuardMessage("30001234567", "حراج بزرگ! تا ۵۰٪ تخفیف. خرید: bit.ly/x")

    @Test fun shadowModeOnlyPreviews() {
        val d = GuardEngine(emptyList(), GuardSettings(smartMode = SmartMode.SHADOW)).decide(ad)
        assertFalse(d.quarantined)
        assertTrue(d.wouldHide)
        assertEquals(Tier.HIGH, d.score?.tier)
        assertEquals("No rule matched", d.reason)
    }

    @Test fun onModeHides() {
        val d = GuardEngine(emptyList(), GuardSettings(smartMode = SmartMode.ON)).decide(ad)
        assertTrue(d.quarantined)
        assertTrue(d.bySmartFilter)
        assertNull(d.ruleId)
        assertTrue(d.reason.startsWith(GuardEngine.SMART_PREFIX))
        assertTrue(d.reason.contains("kw_medium"))
    }

    @Test fun offModeDoesNotScore() {
        val d = GuardEngine(emptyList(), GuardSettings(smartMode = SmartMode.OFF)).decide(ad)
        assertFalse(d.quarantined)
        assertNull(d.score)
    }

    @Test fun onModeRespectsProtections() {
        val e = GuardEngine(emptyList(), GuardSettings(smartMode = SmartMode.ON))
        val contact = e.decide(ad.copy(senderIsContact = true))
        assertFalse(contact.quarantined)
        assertEquals("contact", contact.protectedBy)
        val shadow = GuardEngine(emptyList(), GuardSettings(smartMode = SmartMode.SHADOW)).decide(ad.copy(senderIsContact = true))
        assertFalse(shadow.wouldHide)
    }

    @Test fun rulesStillWinOverSmartFilter() {
        val allow = Rule(id = 1, conditions = listOf(Condition(ConditionKind.SENDER_IS_SHORT_CODE)), action = GuardAction.KEEP)
        val sender = ad.copy(sender = "30001234")
        val d = GuardEngine(listOf(allow), GuardSettings(smartMode = SmartMode.ON)).decide(sender)
        assertFalse(d.quarantined)
        assertEquals(1L, d.ruleId)
    }

    @Test fun bankProtectionAppliesToRules() {
        val block = Rule(id = 1, conditions = listOf(Condition(ConditionKind.SENDER_IS_SHORT_CODE)))
        val body = "برداشت 1,250,000 مانده 8,400,000"
        val d = GuardEngine(listOf(block), GuardSettings()).decide(GuardMessage("30001234", body))
        assertFalse(d.quarantined)
        assertEquals("bank", d.protectedBy)
        val off = GuardEngine(listOf(block), GuardSettings(protectBank = false)).decide(GuardMessage("30001234", body))
        assertTrue(off.quarantined)
    }

    // ---------------------------------------------------------------- V1.8 tiers

    private fun on() = GuardEngine(emptyList(), GuardSettings(smartMode = SmartMode.ON))

    @Test fun tierActions() {
        val high = on().decide(GuardMessage("Shop", "وام فوری"))
        assertEquals(GuardAction.QUARANTINE, high.action)
        val medium = on().decide(GuardMessage("Shop", "جایزه"))
        assertEquals(GuardAction.QUARANTINE_NOTIFY, medium.action)
        assertTrue(medium.quarantined)
        val low = on().decide(GuardMessage("Shop", "خرید آنلاین"))
        assertEquals(GuardAction.MUTE, low.action)
        assertFalse(low.quarantined)
        assertFalse(low.action.notifies)
        assertEquals(GuardAction.KEEP, on().decide(GuardMessage("Shop", "سلام")).action)
    }

    @Test fun lowTierIsNotSubjectToProtection() {
        // Keeping silently is not hiding, so protections do not need to step in.
        val d = on().decide(GuardMessage("Shop", "خرید آنلاین", senderIsContact = true))
        assertNull(d.protectedBy)
    }

    @Test fun muteRuleDoesNotBeatHideRule() {
        val mute = Rule(id = 1, priority = 0, conditions = listOf(Condition(value = "هدیه")), action = GuardAction.MUTE)
        val hide = Rule(id = 2, priority = 1, conditions = listOf(Condition(value = "کد تخفیف")), action = GuardAction.QUARANTINE)
        val e = GuardEngine(listOf(mute, hide), GuardSettings(smartMode = SmartMode.OFF))
        assertEquals(GuardAction.QUARANTINE, e.decide(GuardMessage("Shop", "کد تخفیف هدیه")).action)
        val muted = e.decide(GuardMessage("Shop", "یک هدیه"))
        assertEquals(GuardAction.MUTE, muted.action)
        assertEquals(1L, muted.ruleId)
        assertFalse(muted.quarantined)
    }

    @Test fun shadowModeDoesNotMute() {
        val d = GuardEngine(emptyList(), GuardSettings(smartMode = SmartMode.SHADOW)).decide(GuardMessage("Shop", "خرید آنلاین"))
        assertEquals(GuardAction.KEEP, d.action)
        assertFalse(d.wouldHide)
    }

    // ---------------------------------------------------------------- V1.8 learner

    private val spamTexts = listOf(
        "فروش ویژه گوشی با اقساط بلند مدت مراجعه کنید",
        "اقساط بلند مدت لوازم خانگی بدون پیش پرداخت",
        "گوشی اقساطی بدون پیش پرداخت فقط این هفته",
        "فروش اقساطی لوازم خانگی با چک",
        "اقساط بلند مدت موبایل و تبلت مراجعه حضوری",
        "پیش پرداخت صفر فروش اقساطی گوشی",
    )
    private val hamTexts = listOf(
        "سلام فردا جلسه ساعت ده است",
        "جلسه فردا لغو شد خبر بده",
        "سلام رسیدی خونه خبر بده",
        "فردا ساعت ده میبینمت",
        "سلام خوبی جلسه چطور بود",
        "خبر بده کی میرسی خونه",
    )

    // V1.8: the learner needs 20 examples of each kind; repeat the small synthetic sets.
    private fun trained(): NaiveBayes = NaiveBayes().apply {
        repeat(4) { spamTexts.forEach { learn(it, true) } }
        repeat(4) { hamTexts.forEach { learn(it, false) } }
    }

    @Test fun learnerNeedsExamplesOfBothKinds() {
        val m = NaiveBayes()
        repeat(4) { spamTexts.forEach { m.learn(it, true) } }
        hamTexts.forEach { m.learn(it, false) }
        assertFalse(m.ready)
        assertEquals(0, m.points("فروش اقساطی گوشی"))
    }

    @Test fun learnerSeparatesWhatItWasTaught() {
        val m = trained()
        assertTrue(m.ready)
        assertTrue(m.points("فروش اقساط گوشی بدون پیش پرداخت") > 10)
        assertTrue(m.points("سلام فردا جلسه داریم خبر بده") < -10)
        val maxP = NaiveBayes.MAX_POINTS
        assertTrue(m.points("فروش اقساط گوشی بدون پیش پرداخت") <= maxP)
    }

    @Test fun learnerFeedsTheScore() {
        val scorer = SpamScorer(learner = trained())
        val s = scorer.score(GuardMessage("Shop", "فروش اقساطی گوشی بدون پیش پرداخت"))
        assertTrue(s.signals.any { it.id == "learned_spam" && it.points > 0 })
        val h = scorer.score(GuardMessage("Shop", "سلام فردا جلسه داریم"))
        assertTrue(h.signals.any { it.id == "learned_ham" && it.points < 0 })
    }

    @Test fun learnerRoundTripAndNoText() {
        val m = trained()
        val bytes = java.io.ByteArrayOutputStream().also { m.write(it) }.toByteArray()
        assertEquals(8 * NaiveBayes.DEFAULT_BUCKETS + 16, bytes.size)
        val back = NaiveBayes.read(bytes.inputStream())!!
        assertEquals(m.spamDocs, back.spamDocs)
        assertEquals(m.points("فروش اقساطی گوشی"), back.points("فروش اقساطی گوشی"))
        // Only hashed counts are stored: no piece of a message appears in the file.
        assertFalse(String(bytes, Charsets.UTF_8).contains("اقساط"))
        assertNull(NaiveBayes.read("not a model".byteInputStream()))
    }

    @Test fun numbersAreNotFeatures() {
        assertEquals(
            NaiveBayes.features("کد 1234").toSet(),
            NaiveBayes.features("کد ۹۸۷۶").toSet(),
        )
    }

    @Test fun unlearnTakesBackAnAnswer() {
        val m = trained()
        val before = java.io.ByteArrayOutputStream().also { m.write(it) }.toByteArray()
        m.learn("پیام آزمایشی برای برگشت", true)
        m.unlearn("پیام آزمایشی برای برگشت", true)
        val after = java.io.ByteArrayOutputStream().also { m.write(it) }.toByteArray()
        assertTrue(before.contentEquals(after))
        // Changing an answer: unlearn as spam, learn as not spam.
        val spamBefore = m.spamDocs
        m.learn("پیام آزمایشی", true); m.unlearn("پیام آزمایشی", true); m.learn("پیام آزمایشی", false)
        assertEquals(spamBefore, m.spamDocs)
        // Never goes below zero.
        NaiveBayes().apply { unlearn("چیزی", true); assertEquals(0, spamDocs) }
    }
}
