package com.smscore.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    private val now = 1_800_000_000_000L
    private val hour = 60L * 60 * 1000

    @Test fun firstStartChecks() = assertTrue(UpdatePolicy.shouldCheckOnStart(true, now, 0L, 0L))

    @Test fun turnedOffNeverChecks() = assertFalse(UpdatePolicy.shouldCheckOnStart(false, now, 0L, 0L))

    @Test fun recentCheckIsSkipped() = assertFalse(UpdatePolicy.shouldCheckOnStart(true, now, now - hour, 0L))

    @Test fun oldCheckRunsAgain() = assertTrue(UpdatePolicy.shouldCheckOnStart(true, now, now - 7 * hour, 0L))

    @Test fun snoozeHoldsForADay() {
        assertFalse(UpdatePolicy.shouldCheckOnStart(true, now, 0L, now + hour))
        assertTrue(UpdatePolicy.shouldCheckOnStart(true, now + UpdatePolicy.SNOOZE_MS, 0L, now))
    }

    @Test fun clockMovedBackStillChecks() = assertTrue(UpdatePolicy.shouldCheckOnStart(true, now, now + 10 * hour, 0L))

    @Test fun onlyNewVersionsPrompt() {
        assertTrue(UpdatePolicy.shouldPrompt(UpdateStatus.AVAILABLE))
        assertTrue(UpdatePolicy.shouldPrompt(UpdateStatus.DOWNLOADED))
        assertFalse(UpdatePolicy.shouldPrompt(UpdateStatus.UP_TO_DATE))
        assertFalse(UpdatePolicy.shouldPrompt(UpdateStatus.NO_BAZAAR))
        assertFalse(UpdatePolicy.shouldPrompt(UpdateStatus.UNKNOWN))
    }
}
