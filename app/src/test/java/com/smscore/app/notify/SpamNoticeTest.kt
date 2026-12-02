package com.smscore.app.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpamNoticeTest {
    @Test fun hideAndNotifyUsesTheAlertChannel() {
        assertEquals(SpamNotice.CH_SPAM_ALERT, SpamNotice.channelFor(actionNotifies = true, notifyAllHidden = false))
        assertEquals(SpamNotice.CH_SPAM_ALERT, SpamNotice.channelFor(actionNotifies = true, notifyAllHidden = true))
    }

    @Test fun globalSwitchStaysQuiet() {
        assertEquals(SpamNotice.CH_GUARD, SpamNotice.channelFor(actionNotifies = false, notifyAllHidden = true))
        assertNull(SpamNotice.channelFor(actionNotifies = false, notifyAllHidden = false))
    }

    @Test fun strongestWins() {
        assertEquals(SpamNotice.CH_SPAM_ALERT, SpamNotice.strongest(SpamNotice.CH_GUARD, SpamNotice.CH_SPAM_ALERT))
        assertEquals(SpamNotice.CH_GUARD, SpamNotice.strongest(null, SpamNotice.CH_GUARD))
        assertNull(SpamNotice.strongest(null, null))
    }
}
