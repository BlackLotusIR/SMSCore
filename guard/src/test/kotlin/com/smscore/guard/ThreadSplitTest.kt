package com.smscore.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadSplitTest {
    private val a = "09121234567"
    private val b = "09357654321"

    @Test fun sameNumberWrittenDifferentlyCountsOnce() =
        assertEquals(listOf(a), ThreadSplit.distinctNumbers(listOf(a, "+989121234567", "0912 123 4567")))

    @Test fun twoNumbersInOrder() = assertEquals(listOf(b, a), ThreadSplit.distinctNumbers(listOf(b, a, b, "+989121234567")))

    @Test fun blanksIgnored() = assertEquals(listOf(a), ThreadSplit.distinctNumbers(listOf("", " ", a)))

    @Test fun oneToOneIsNotMixed() = assertFalse(ThreadSplit.isMixed(listOf(a, "+989121234567"), hasMms = false))

    @Test fun twoNumbersAreMixed() = assertTrue(ThreadSplit.isMixed(listOf(a, b), hasMms = false))

    @Test fun groupMmsIsNeverMixed() = assertFalse(ThreadSplit.isMixed(listOf(a, b), hasMms = true))

    @Test fun senderIdsCompareByName() = assertTrue(ThreadSplit.isMixed(listOf("SHOP", "BANK"), hasMms = false))

    @Test fun groupOfFindsSpelling() {
        val numbers = listOf(a, b)
        assertEquals(0, ThreadSplit.groupOf("+989121234567", numbers))
        assertEquals(1, ThreadSplit.groupOf(b, numbers))
        assertEquals(-1, ThreadSplit.groupOf("09990000000", numbers))
    }

    @Test fun onlyNumber() {
        assertTrue(ThreadSplit.onlyNumber(listOf(a, "+989121234567"), a))
        assertTrue(ThreadSplit.onlyNumber(emptyList(), a))
        assertFalse(ThreadSplit.onlyNumber(listOf(a, b), a))
    }

    @Test fun landedSeparately() {
        assertTrue(ThreadSplit.landedSeparately(mapOf(a to 5L, b to 9L)))
        assertFalse(ThreadSplit.landedSeparately(mapOf(a to 5L, b to 5L)))
        assertFalse(ThreadSplit.landedSeparately(mapOf(a to 5L, b to -1L)))
    }
}
