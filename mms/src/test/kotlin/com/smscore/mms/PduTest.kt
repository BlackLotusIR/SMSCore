package com.smscore.mms

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream

class PduTest {
    private fun bytes(vararg parts: Any): ByteArray {
        val o = ByteArrayOutputStream()
        for (p in parts) when (p) {
            is Int -> o.write(p)
            is String -> { o.write(p.toByteArray(Charsets.UTF_8)); o.write(0) }
            is ByteArray -> o.write(p)
            else -> error("bad")
        }
        return o.toByteArray()
    }

    /** M-Notification.ind written byte by byte from the OMA spec, independent of the composer. */

    @Test fun parsesNotificationInd() {
        // Fix the From value-length: token (1) + text + NUL.
        val from = "+98912345/TYPE=PLMN"
        val fixed = bytes(
            0x8C, 0x82, 0x98, "T123", 0x8D, 0x92,
            0x89, 1 + from.length + 1, 0x80, from,
            0x8A, 0x80, 0x8E, 0x02, 0x01, 0xF4,
            0x88, 0x05, 0x81, 0x03, 0x09, 0x3A, 0x80,
            0x83, "http://mmsc.example/abc",
        )
        val p = PduParser.parse(fixed)
        assertEquals(MessageType.NOTIFICATION_IND, p.messageType)
        assertEquals("T123", p.transactionId)
        assertEquals(0x12, p.version)
        assertEquals("+98912345", cleanAddress(p.from!!))
        assertEquals("personal", p.messageClass)
        assertEquals(500L, p.messageSize)
        assertEquals(604800L, p.expiry)
        assertTrue(p.expiryRelative)
        assertEquals(1_000L + 604800L, p.expiryEpochSeconds(1_000L))
        assertEquals("http://mmsc.example/abc", p.contentLocation)
    }

    @Test fun parsesSendConf() {
        val p = PduParser.parse(bytes(0x8C, 0x81, 0x98, "T9", 0x8D, 0x92, 0x92, 0x80, 0x8B, "MID-1"))
        assertEquals(MessageType.SEND_CONF, p.messageType)
        assertEquals(0x80, p.responseStatus)
        assertEquals("MID-1", p.messageId)
    }

    private fun sampleParts(): List<PduPart> {
        val image = ByteArray(3000) { (it * 7).toByte() }
        return listOf(
            PduComposer.smil(listOf("image0.jpg"), "text0.txt"),
            PduPart("image/jpeg", image, contentId = "<image0>", contentLocation = "image0.jpg", name = "image0.jpg"),
            PduPart("text/plain", "سلام، این یک MMS آزمایشی است 😀".toByteArray(), charset = Charsets2.UTF_8,
                contentId = "<text0>", contentLocation = "text0.txt"),
        )
    }

    @Test fun sendReqRoundTrips() {
        val parts = sampleParts()
        val pdu = PduComposer.sendReq(listOf("+98 912 000 1111", "0912-000-2222"), parts, "tx-1", subject = "سلام", dateSeconds = 1_700_000_000)
        val p = PduParser.parse(pdu)
        assertEquals(MessageType.SEND_REQ, p.messageType)
        assertEquals("tx-1", p.transactionId)
        assertEquals(listOf("+989120001111/TYPE=PLMN", "09120002222/TYPE=PLMN"), p.to)
        assertEquals("سلام", p.subject)
        assertEquals(1_700_000_000L, p.dateSeconds)
        assertNull(p.from) // insert-address-token
        assertEquals("application/vnd.wap.multipart.related", p.contentType!!.mediaType)
        assertEquals("application/smil", p.contentType!!.params["type"])
        assertEquals("<smil>", p.contentType!!.params["start"])
        assertEquals(parts, p.parts)
        assertEquals("سلام، این یک MMS آزمایشی است 😀", p.parts[2].text())
    }

    @Test fun retrieveConfWithUnknownHeadersParses() {
        val parts = sampleParts()
        val body = PduComposer.sendReq(listOf("+15550001"), parts, "tx-2")
        // Turn it into a retrieve-conf and add a From, a CC and two unknown headers before the body.
        val ctIndex = body.indexOfFirst { (it.toInt() and 0xFF) == Header.CONTENT_TYPE }
        val from = "+98935000/TYPE=PLMN"
        val extra = bytes(
            0x89, 1 + from.length + 1, 0x80, from,
            0x82, "+98936000/TYPE=PLMN",
            0x8B, "msg-77",
            0xA0, 0x85,          // unknown header, short-integer value
            0xB4, "x-carrier",   // unknown header, text value
            0xB5, 0x03, 1, 2, 3, // unknown header, value-length form
        )
        val pdu = body.copyOf().also { it[1] = MessageType.RETRIEVE_CONF.toByte() }
        val joined = pdu.copyOfRange(0, ctIndex) + extra + pdu.copyOfRange(ctIndex, pdu.size)
        val p = PduParser.parse(joined)
        assertEquals(MessageType.RETRIEVE_CONF, p.messageType)
        assertEquals("+98935000", cleanAddress(p.from!!))
        assertEquals(listOf("+98936000/TYPE=PLMN"), p.cc)
        assertEquals("msg-77", p.messageId)
        assertEquals(3, p.parts.size)
        assertArrayEquals(parts[1].data, p.parts[1].data)
        assertEquals("image0.jpg", p.parts[1].name)
    }

    @Test fun notifyRespIsWellFormed() {
        val p = PduParser.parse(PduComposer.notifyRespInd("T123"))
        assertEquals(MessageType.NOTIFYRESP_IND, p.messageType)
        assertEquals("T123", p.transactionId)
        assertEquals(0x81, p.status)
    }

    @Test fun largePartsUseMultiByteLengths() {
        val big = PduPart("image/png", ByteArray(200_000) { it.toByte() }, contentId = "<i>", contentLocation = "i.png")
        val p = PduParser.parse(PduComposer.sendReq(listOf("+1"), listOf(PduComposer.smil(listOf("i.png"), null), big), "t"))
        assertEquals(200_000, p.parts[1].data.size)
        assertEquals("image/png", p.parts[1].contentType)
    }

    @Test fun truncatedOrGarbageInputFailsCleanly() {
        val good = PduComposer.sendReq(listOf("+1"), sampleParts(), "t")
        for (len in listOf(1, 4, good.size / 2, good.size - 1)) {
            try { PduParser.parse(good.copyOf(len)); fail("truncated at $len accepted") } catch (_: PduException) {}
        }
        try { PduParser.parse(byteArrayOf()); fail() } catch (_: PduException) {}
    }

    @Test fun addressFormatting() {
        assertEquals("+989121234567/TYPE=PLMN", PduComposer.address(" +98 (912) 123-4567 "))
        assertEquals("a@b.com", PduComposer.address("a@b.com"))
        assertEquals("+98912", cleanAddress("+98912/TYPE=PLMN"))
    }
}
