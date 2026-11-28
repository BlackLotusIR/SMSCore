package com.smscore.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream

class BackupTest {
    private val pw = "correct horse".toCharArray()
    private val iterations = 1_000 // fast for tests; real backups use DEFAULT_ITERATIONS

    private fun msg(i: Int, body: String = "پیام $i ي ك", type: Int = 1, date: Long = 1_700_000_000_000 + i, hidden: Boolean = false) =
        SmsRecord(type, "+98912000000$i", body, date, date - 500, read = i % 2 == 0, seen = true, status = -1, subId = i % 2 + 3, hidden = hidden)

    private fun content(n: Int = 50) = BackupContent(
        createdAt = 1_700_000_100_000, appVersion = "0.4",
        messages = (1..n).map { msg(it, hidden = it % 10 == 0) } + msg(1) /* identical legitimate duplicate */,
        blobs = mapOf("rules" to """{"format":"smscore-rules","rules":[]}""", "settings" to "{\"x\":1}"),
        skippedMms = 3,
    )

    private fun encrypt(c: BackupContent, password: CharArray = pw): ByteArray =
        ByteArrayOutputStream().also { BackupCodec.encrypt(c, password, it, iterations) }.toByteArray()

    private fun expectFailure(reason: BackupException.Reason, block: () -> Unit) {
        try { block(); fail("expected $reason") } catch (e: BackupException) { assertEquals(reason, e.reason) }
    }

    @Test fun decompressionBombIsRejected() {
        // A highly compressible payload that expands past the cap must fail cleanly, not exhaust memory.
        val c = BackupContent(1, "0.9.3", listOf(msg(1, body = "a".repeat(2_000_000))))
        val file = encrypt(c)
        val old = BackupCodec.MAX_PAYLOAD_BYTES
        BackupCodec.MAX_PAYLOAD_BYTES = 1_000_000
        try {
            expectFailure(BackupException.Reason.DAMAGED) { BackupCodec.decrypt(file, pw) }
        } finally { BackupCodec.MAX_PAYLOAD_BYTES = old }
        assertEquals(c.messages, BackupCodec.decrypt(file, pw).messages)
    }

    @Test fun oversizedInputStreamIsRejected() {
        val huge = object : java.io.InputStream() {
            var left = 3_000_000L
            override fun read(): Int = if (left-- > 0) 0 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len.toLong(), left).toInt(); left -= n; return n
            }
        }
        expectFailure(BackupException.Reason.DAMAGED) { BackupCodec.readBounded(huge, 1_000_000) }
        assertEquals(5, BackupCodec.readBounded(java.io.ByteArrayInputStream(ByteArray(5)), 5).size)
    }

    @Test fun roundTripKeepsEverything() {
        val c = content()
        assertEquals(c, BackupCodec.decrypt(encrypt(c), pw))
    }

    @Test fun largeAndLongMessagesRoundTrip() {
        val long = "x".repeat(20_000) + "‌" + "😀"
        val c = BackupContent(1, "0.4", (1..5_000).map { msg(it, body = if (it == 7) long else "m$it") })
        assertEquals(c, BackupCodec.decrypt(encrypt(c), pw))
    }

    @Test fun emptyBackupRoundTrips() {
        val c = BackupContent(1, "0.4", emptyList())
        assertEquals(c, BackupCodec.decrypt(encrypt(c), pw))
    }

    @Test fun wrongPasswordIsRejected() = expectFailure(BackupException.Reason.WRONG_PASSWORD_OR_DAMAGED) {
        BackupCodec.decrypt(encrypt(content()), "wrong password".toCharArray())
    }

    @Test fun everyFlippedByteIsDetected() {
        val file = encrypt(content(5))
        // Header bytes (after the magic) and ciphertext bytes are all authenticated.
        for (i in 9 until file.size step maxOf(1, file.size / 60)) {
            val bad = file.copyOf().also { it[i] = (it[i].toInt() xor 0x01).toByte() }
            try {
                BackupCodec.decrypt(bad, pw)
                fail("byte $i change not detected")
            } catch (_: BackupException) {
            }
        }
    }

    @Test fun truncatedFileIsRejected() {
        val file = encrypt(content())
        for (len in listOf(5, 20, 50, file.size / 2, file.size - 1)) {
            try { BackupCodec.decrypt(file.copyOf(len), pw); fail("truncation to $len not detected") } catch (_: BackupException) {}
        }
    }

    @Test fun otherFilesAreNotBackups() = expectFailure(BackupException.Reason.NOT_A_BACKUP) {
        BackupCodec.decrypt("{\"format\":\"smscore-rules\"}".toByteArray(), pw)
    }

    @Test fun newerFormatIsReportedAsUnsupported() {
        val file = encrypt(content(2)).also { it[9] = 2 }
        expectFailure(BackupException.Reason.UNSUPPORTED_VERSION) { BackupCodec.decrypt(file, pw) }
    }

    @Test fun shortPasswordIsRefused() {
        try { encrypt(content(1), "short".toCharArray()); fail() } catch (_: IllegalArgumentException) {}
    }

    @Test fun sameContentEncryptsDifferentlyEachTime() {
        val c = content(3)
        assertTrue(!encrypt(c).contentEquals(encrypt(c)))
    }

    @Test fun payloadChecksumCatchesInnerDamage() {
        val p = BackupCodec.payload(content(3))
        p[10] = (p[10].toInt() xor 1).toByte()
        expectFailure(BackupException.Reason.DAMAGED) { BackupCodec.parsePayload(p) }
    }

    // ------------------------------------------------------------ restore planning

    @Test fun restoreIntoEmptyPhoneAddsEverythingIncludingIdenticalMessages() {
        val c = content(10)
        val plan = RestorePlanner.plan(c.messages, emptyMap())
        assertEquals(11, plan.toInsert.size)
        assertEquals(0, plan.alreadyPresent)
    }

    @Test fun restoringTwiceAddsNothingTheSecondTime() {
        val c = content(10)
        val first = RestorePlanner.plan(c.messages, emptyMap())
        val phone = first.toInsert.groupingBy { it.key }.eachCount()
        val second = RestorePlanner.plan(c.messages, phone)
        assertEquals(0, second.toInsert.size)
        assertEquals(11, second.alreadyPresent)
    }

    @Test fun partialOverlapAddsOnlyMissingCopies() {
        val a = msg(1); val b = msg(2)
        val backup = listOf(a, a, a, b)
        val plan = RestorePlanner.plan(backup, mapOf(a.key to 1))
        assertEquals(listOf(a, a, b), plan.toInsert)
        assertEquals(1, plan.alreadyPresent)
    }

    @Test fun sameTextFromDifferentSenderOrTimeIsNotADuplicate() {
        val a = msg(1, body = "same")
        val otherTime = a.copy(date = a.date + 1)
        val otherSender = a.copy(address = "+15550000")
        val otherBox = a.copy(type = 2)
        val plan = RestorePlanner.plan(listOf(otherTime, otherSender, otherBox), mapOf(a.key to 1))
        assertEquals(3, plan.toInsert.size)
    }
}
