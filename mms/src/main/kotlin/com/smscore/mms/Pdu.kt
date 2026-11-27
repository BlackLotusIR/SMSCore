package com.smscore.mms

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * Minimal, self-contained reader/writer for MMS PDUs (OMA MMS Encapsulation 1.2,
 * WAP-230 WSP encoding), written for SMS Core. It covers what a phone needs:
 *
 *  - read M-Notification.ind (from the WAP push), M-Retrieve.conf (downloaded MMS)
 *    and M-Send.conf (carrier's answer to a send);
 *  - write M-Send.req (outgoing MMS) and M-NotifyResp.ind (download acknowledgement).
 *
 * Unknown headers are skipped using the generic WSP value rules, so newer
 * carrier headers do not break parsing. Malformed input throws [PduException].
 */
class PduException(message: String) : Exception(message)

object MessageType {
    const val SEND_REQ = 0x80
    const val SEND_CONF = 0x81
    const val NOTIFICATION_IND = 0x82
    const val NOTIFYRESP_IND = 0x83
    const val RETRIEVE_CONF = 0x84
    const val ACKNOWLEDGE_IND = 0x85
    const val DELIVERY_IND = 0x86
}

object Header {
    const val BCC = 0x81
    const val CC = 0x82
    const val CONTENT_LOCATION = 0x83
    const val CONTENT_TYPE = 0x84
    const val DATE = 0x85
    const val DELIVERY_REPORT = 0x86
    const val EXPIRY = 0x88
    const val FROM = 0x89
    const val MESSAGE_CLASS = 0x8A
    const val MESSAGE_ID = 0x8B
    const val MESSAGE_TYPE = 0x8C
    const val MMS_VERSION = 0x8D
    const val MESSAGE_SIZE = 0x8E
    const val PRIORITY = 0x8F
    const val READ_REPORT = 0x90
    const val REPORT_ALLOWED = 0x91
    const val RESPONSE_STATUS = 0x92
    const val RESPONSE_TEXT = 0x93
    const val STATUS = 0x95
    const val SUBJECT = 0x96
    const val TO = 0x97
    const val TRANSACTION_ID = 0x98
    const val RETRIEVE_STATUS = 0x99
    const val RETRIEVE_TEXT = 0x9A
}

object Charsets2 {
    const val UTF_8 = 106
    const val US_ASCII = 3
    const val ISO_8859_1 = 4
    const val UCS2 = 1000
    const val UTF_16 = 1015

    fun forMib(mib: Int?): Charset = when (mib) {
        US_ASCII -> Charsets.US_ASCII
        ISO_8859_1 -> Charsets.ISO_8859_1
        UCS2 -> Charsets.UTF_16BE
        UTF_16 -> Charsets.UTF_16
        1013 -> Charsets.UTF_16BE
        1014 -> Charsets.UTF_16LE
        else -> Charsets.UTF_8
    }
}

/** WSP well-known content types (WAP-230 Appendix A, as used by MMS). */
internal object ContentTypes {
    private val TABLE = arrayOf(
        "*/*", "text/*", "text/html", "text/plain", "text/x-hdml", "text/x-ttml", "text/x-vCalendar",
        "text/x-vCard", "text/vnd.wap.wml", "text/vnd.wap.wmlscript", "text/vnd.wap.wta-event", "multipart/*",
        "multipart/mixed", "multipart/form-data", "multipart/byterantes", "multipart/alternative", "application/*",
        "application/java-vm", "application/x-www-form-urlencoded", "application/x-hdmlc", "application/vnd.wap.wmlc",
        "application/vnd.wap.wmlscriptc", "application/vnd.wap.wta-eventc", "application/vnd.wap.uaprof",
        "application/vnd.wap.wtls-ca-certificate", "application/vnd.wap.wtls-user-certificate",
        "application/x-x509-ca-cert", "application/x-x509-user-cert", "image/*", "image/gif", "image/jpeg",
        "image/tiff", "image/png", "image/vnd.wap.wbmp", "application/vnd.wap.multipart.*",
        "application/vnd.wap.multipart.mixed", "application/vnd.wap.multipart.form-data",
        "application/vnd.wap.multipart.byteranges", "application/vnd.wap.multipart.alternative", "application/xml",
        "text/xml", "application/vnd.wap.wbxml", "application/x-x968-cross-cert", "application/x-x968-ca-cert",
        "application/x-x968-user-cert", "text/vnd.wap.si", "application/vnd.wap.sic", "text/vnd.wap.sl",
        "application/vnd.wap.slc", "text/vnd.wap.co", "application/vnd.wap.coc", "application/vnd.wap.multipart.related",
        "application/vnd.wap.sia", "text/vnd.wap.connectivity-xml", "application/vnd.wap.connectivity-wbxml",
        "application/pkcs7-mime", "application/vnd.wap.hashed-certificate", "application/vnd.wap.signed-certificate",
        "application/vnd.wap.cert-response", "application/xhtml+xml", "application/wml+xml", "text/css",
        "application/vnd.wap.mms-message", "application/vnd.wap.rollover-certificate", "application/vnd.wap.locc+wbxml",
        "application/vnd.wap.loc+xml", "application/vnd.syncml.dm+wbxml", "application/vnd.syncml.dm+xml",
        "application/vnd.syncml.notification", "application/vnd.wap.xhtml+xml", "application/vnd.wv.csp.cir",
        "application/vnd.oma.dd+xml", "application/vnd.oma.drm.message", "application/vnd.oma.drm.content",
        "application/vnd.oma.drm.rights+xml", "application/vnd.oma.drm.rights+wbxml",
    )

    fun name(code: Int): String = TABLE.getOrNull(code) ?: "application/octet-stream"
    fun code(name: String): Int = TABLE.indexOfFirst { it.equals(name, ignoreCase = true) }

    const val MULTIPART_RELATED = 0x33
    const val MULTIPART_MIXED = 0x23
}

/** One body part of an MMS. Text parts carry [charset] (MIBenum). */
data class PduPart(
    val contentType: String,
    val data: ByteArray,
    val charset: Int? = null,
    val contentId: String? = null,
    val contentLocation: String? = null,
    val name: String? = null,
) {
    val isText get() = contentType.startsWith("text/", ignoreCase = true) && !contentType.equals("text/x-vCard", true)
    val isSmil get() = contentType.equals("application/smil", ignoreCase = true)
    fun text(): String = String(data, Charsets2.forMib(charset))

    override fun equals(other: Any?) = other is PduPart && contentType == other.contentType && data.contentEquals(other.data) &&
        charset == other.charset && contentId == other.contentId && contentLocation == other.contentLocation && name == other.name
    override fun hashCode() = contentType.hashCode() * 31 + data.contentHashCode()
}

data class ContentType(val mediaType: String, val params: Map<String, String> = emptyMap())

/** Parsed PDU of any supported type. Fields not present are null/empty. */
data class Pdu(
    val messageType: Int,
    val transactionId: String? = null,
    val version: Int? = null,
    val from: String? = null,
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    val bcc: List<String> = emptyList(),
    val subject: String? = null,
    val messageClass: String? = null,
    val messageId: String? = null,
    val dateSeconds: Long? = null,
    val messageSize: Long? = null,
    /** Absolute expiry in epoch seconds, or relative seconds when [expiryRelative]. */
    val expiry: Long? = null,
    val expiryRelative: Boolean = false,
    val contentLocation: String? = null,
    val responseStatus: Int? = null,
    val responseText: String? = null,
    val retrieveStatus: Int? = null,
    val status: Int? = null,
    val contentType: ContentType? = null,
    val parts: List<PduPart> = emptyList(),
) {
    /** Expiry as epoch seconds, given when the notification arrived (for relative expiry). */
    fun expiryEpochSeconds(receivedEpochSeconds: Long): Long? =
        expiry?.let { if (expiryRelative) receivedEpochSeconds + it else it }
}

/** Removes the "/TYPE=PLMN" suffix from MMS addresses. */
fun cleanAddress(a: String): String = a.substringBefore("/TYPE=", a).trim()

object PduParser {
    fun parse(bytes: ByteArray): Pdu = Reader(bytes).readPdu()
}

private class Reader(private val b: ByteArray) {
    var pos = 0

    fun eof() = pos >= b.size
    fun peek(): Int { if (pos >= b.size) throw PduException("Unexpected end"); return b[pos].toInt() and 0xFF }
    fun u8(): Int { val v = peek(); pos++; return v }
    fun need(n: Int) { if (n < 0 || pos + n > b.size) throw PduException("Length out of range") }

    fun uintvar(): Long {
        var v = 0L
        repeat(5) {
            val x = u8()
            v = (v shl 7) or (x and 0x7F).toLong()
            if (x and 0x80 == 0) return v
        }
        throw PduException("Bad uintvar")
    }

    fun valueLength(): Int {
        val x = u8()
        return when {
            x < 31 -> x
            x == 31 -> uintvar().toInt()
            else -> throw PduException("Bad value-length")
        }
    }

    fun longInt(): Long {
        val n = u8()
        if (n > 8 || n == 0) throw PduException("Bad long-integer")
        need(n)
        var v = 0L
        repeat(n) { v = (v shl 8) or u8().toLong() }
        return v
    }

    fun integer(): Long = if (peek() >= 0x80) (u8() and 0x7F).toLong() else longInt()

    fun textBytes(): ByteArray {
        if (peek() == 0x7F || peek() == 0x22) pos++ // quote / quoted-string marker
        val start = pos
        while (pos < b.size && b[pos].toInt() != 0) pos++
        if (pos >= b.size) throw PduException("Unterminated text")
        val out = b.copyOfRange(start, pos)
        pos++ // NUL
        return out
    }

    fun text(): String = String(textBytes(), Charsets.UTF_8)

    fun encodedString(): String {
        val x = peek()
        if (x < 31 || x == 31) {
            val len = valueLength()
            val end = pos + len
            need(len)
            val cs = integer().toInt()
            val bytes = textBytes()
            pos = end
            return String(bytes, Charsets2.forMib(cs))
        }
        return text()
    }

    /** Skips any value using the generic WSP rules. */
    fun skipValue() {
        val x = peek()
        when {
            x >= 0x80 -> pos++
            x <= 30 -> { pos++; need(x); pos += x }
            x == 31 -> { pos++; val n = uintvar().toInt(); need(n); pos += n }
            else -> textBytes()
        }
    }

    fun contentType(): ContentType {
        val x = peek()
        if (x >= 0x80) return ContentType(ContentTypes.name(u8() and 0x7F))
        if (x >= 0x20) return ContentType(text())
        val len = valueLength()
        need(len)
        val end = pos + len
        val media = when {
            peek() >= 0x80 -> ContentTypes.name(u8() and 0x7F)
            peek() <= 30 -> ContentTypes.name(longInt().toInt())
            else -> text()
        }
        val params = LinkedHashMap<String, String>()
        while (pos < end) {
            val t = peek()
            if (t >= 0x80) {
                pos++
                when (t and 0x7F) {
                    0x01 -> params["charset"] = if (peek() == 0x80 || peek() == 0x00) { pos++; "*" } else integer().toString()
                    0x03 -> params["type"] = integer().toString()
                    0x09 -> params["type"] = if (peek() >= 0x80) ContentTypes.name(u8() and 0x7F) else text()
                    0x05, 0x17 -> params["name"] = if (peek() == 0) { pos++; "" } else text()
                    0x06, 0x18 -> params["filename"] = if (peek() == 0) { pos++; "" } else text()
                    0x0A, 0x19 -> params["start"] = text()
                    0x0B, 0x1A -> params["start-info"] = text()
                    else -> skipValue()
                }
            } else {
                val name = text().lowercase()
                if (peek() == 0) { pos++; params[name] = "" }
                else if (peek() >= 0x80 || peek() <= 31) { params[name] = integer().toString() }
                else params[name] = text()
            }
        }
        pos = end
        return ContentType(media, params)
    }

    fun readPdu(): Pdu {
        var p = Pdu(messageType = -1)
        val to = ArrayList<String>(); val cc = ArrayList<String>(); val bcc = ArrayList<String>()
        while (!eof()) {
            val h = u8()
            if (h < 0x80) {
                // Application header: token text name then text value.
                pos--
                text(); if (!eof()) text()
                continue
            }
            when (h) {
                Header.MESSAGE_TYPE -> p = p.copy(messageType = u8())
                Header.TRANSACTION_ID -> p = p.copy(transactionId = text())
                Header.MMS_VERSION -> p = p.copy(version = integer().toInt())
                Header.FROM -> {
                    val len = valueLength(); need(len); val end = pos + len
                    val token = u8()
                    p = p.copy(from = if (token == 0x80 && pos < end) encodedString() else null)
                    pos = end
                }
                Header.TO -> to += encodedString()
                Header.CC -> cc += encodedString()
                Header.BCC -> bcc += encodedString()
                Header.SUBJECT -> p = p.copy(subject = encodedString())
                Header.MESSAGE_CLASS -> p = p.copy(messageClass = when (val v = peek()) {
                    0x80 -> { pos++; "personal" }
                    0x81 -> { pos++; "advertisement" }
                    0x82 -> { pos++; "informational" }
                    0x83 -> { pos++; "auto" }
                    else -> if (v >= 0x80) { pos++; "personal" } else text()
                })
                Header.MESSAGE_ID -> p = p.copy(messageId = text())
                Header.DATE -> p = p.copy(dateSeconds = longInt())
                Header.MESSAGE_SIZE -> p = p.copy(messageSize = integer())
                Header.EXPIRY -> {
                    val len = valueLength(); need(len); val end = pos + len
                    val token = u8()
                    val v = integer()
                    p = p.copy(expiry = v, expiryRelative = token == 0x81)
                    pos = end
                }
                Header.CONTENT_LOCATION -> p = p.copy(contentLocation = text())
                Header.RESPONSE_STATUS -> p = p.copy(responseStatus = u8())
                Header.RESPONSE_TEXT -> p = p.copy(responseText = encodedString())
                Header.RETRIEVE_STATUS -> p = p.copy(retrieveStatus = u8())
                Header.RETRIEVE_TEXT -> encodedString()
                Header.STATUS -> p = p.copy(status = u8())
                Header.CONTENT_TYPE -> {
                    val ct = contentType()
                    val parts = if (ct.mediaType.contains("multipart", ignoreCase = true)) multipart()
                    else listOf(PduPart(ct.mediaType, b.copyOfRange(pos, b.size), ct.params["charset"]?.toIntOrNull()))
                    pos = b.size
                    p = p.copy(contentType = ct, parts = parts)
                }
                else -> skipValue()
            }
        }
        if (p.messageType < 0) throw PduException("No message type")
        return p.copy(to = to, cc = cc, bcc = bcc)
    }

    fun multipart(): List<PduPart> {
        if (eof()) return emptyList()
        val n = uintvar().toInt()
        if (n < 0 || n > 1000) throw PduException("Bad part count")
        val parts = ArrayList<PduPart>(n)
        repeat(n) {
            val headersLen = uintvar().toInt()
            val dataLen = uintvar().toInt()
            need(headersLen)
            val headersEnd = pos + headersLen
            val ct = contentType()
            var cid: String? = null
            var cl: String? = null
            while (pos < headersEnd) {
                val h = peek()
                if (h >= 0x80) {
                    pos++
                    when (h and 0x7F) {
                        0x40 -> cid = text()
                        0x0E -> cl = text()
                        else -> skipValue()
                    }
                } else {
                    text(); if (pos < headersEnd) text()
                }
            }
            pos = headersEnd
            need(dataLen)
            val data = b.copyOfRange(pos, pos + dataLen)
            pos += dataLen
            parts += PduPart(
                contentType = ct.mediaType,
                data = data,
                charset = ct.params["charset"]?.toIntOrNull(),
                contentId = cid,
                contentLocation = cl,
                name = ct.params["name"] ?: ct.params["filename"],
            )
        }
        return parts
    }
}

/** Writes PDUs. */
object PduComposer {
    const val VERSION_1_2 = 0x12

    private class W {
        val o = ByteArrayOutputStream()
        fun u8(v: Int) = o.write(v and 0xFF)
        fun bytes(b: ByteArray) = o.write(b)
        fun shortInt(v: Int) = u8(v or 0x80)
        fun uintvar(v: Long) {
            val tmp = ArrayList<Int>()
            var x = v
            do { tmp += (x and 0x7F).toInt(); x = x ushr 7 } while (x > 0)
            for (i in tmp.indices.reversed()) u8(tmp[i] or if (i > 0) 0x80 else 0)
        }
        fun valueLength(n: Int) { if (n < 31) u8(n) else { u8(31); uintvar(n.toLong()) } }
        fun longInt(v: Long) {
            var n = 0; var x = v
            do { n++; x = x ushr 8 } while (x > 0)
            u8(n)
            for (i in n - 1 downTo 0) u8((v ushr (8 * i)).toInt())
        }
        fun integer(v: Long) = if (v in 0..127) shortInt(v.toInt()) else longInt(v)
        fun text(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            if (b.isNotEmpty() && (b[0].toInt() and 0xFF) >= 0x80) u8(0x7F)
            bytes(b); u8(0)
        }
        fun quoted(s: String) { u8(0x22); bytes(s.toByteArray(Charsets.UTF_8)); u8(0) }
        fun encodedString(s: String) {
            if (s.all { it.code in 0x20..0x7E }) { text(s); return }
            val inner = W().apply { shortInt(Charsets2.UTF_8); text(s) }.o.toByteArray()
            valueLength(inner.size); bytes(inner)
        }
        fun sub(block: W.() -> Unit): ByteArray = W().apply(block).o.toByteArray()
    }

    /** Formats a phone number or e-mail address for the To header. */
    fun address(a: String): String {
        val t = a.trim()
        return if ('@' in t) t else t.filter { it.isDigit() || it == '+' } + "/TYPE=PLMN"
    }

    /**
     * M-Send.req with a multipart/related body. The first part should be SMIL
     * (see [smil]); [parts] are written in order.
     */
    fun sendReq(
        to: List<String>,
        parts: List<PduPart>,
        transactionId: String,
        subject: String? = null,
        dateSeconds: Long? = null,
        expirySeconds: Long? = 7 * 24 * 3600L,
        deliveryReport: Boolean = false,
    ): ByteArray {
        val w = W()
        w.u8(Header.MESSAGE_TYPE); w.u8(MessageType.SEND_REQ)
        w.u8(Header.TRANSACTION_ID); w.text(transactionId)
        w.u8(Header.MMS_VERSION); w.shortInt(VERSION_1_2)
        if (dateSeconds != null) { w.u8(Header.DATE); w.longInt(dateSeconds) }
        w.u8(Header.FROM); w.u8(1); w.u8(0x81) // insert-address-token: the network fills in our number
        for (a in to) { w.u8(Header.TO); w.encodedString(address(a)) }
        if (!subject.isNullOrEmpty()) { w.u8(Header.SUBJECT); w.encodedString(subject) }
        w.u8(Header.MESSAGE_CLASS); w.u8(0x80) // personal
        if (expirySeconds != null) {
            val e = w.sub { u8(0x81); longInt(expirySeconds) } // relative
            w.u8(Header.EXPIRY); w.valueLength(e.size); w.bytes(e)
        }
        w.u8(Header.PRIORITY); w.u8(0x81) // normal
        w.u8(Header.DELIVERY_REPORT); w.u8(if (deliveryReport) 0x80 else 0x81)
        w.u8(Header.READ_REPORT); w.u8(0x81)
        val smil = parts.firstOrNull { it.isSmil }
        val ct = w.sub {
            shortInt(ContentTypes.MULTIPART_RELATED)
            if (smil != null) {
                shortInt(0x09); text("application/smil")
                shortInt(0x0A); text(smil.contentId ?: "<smil>")
            }
        }
        w.u8(Header.CONTENT_TYPE); w.valueLength(ct.size); w.bytes(ct)
        w.bytes(multipart(parts))
        return w.o.toByteArray()
    }

    /** Tells the MMSC the message was retrieved (status 0x81), deferred (0x83) or rejected (0x82). */
    fun notifyRespInd(transactionId: String, status: Int = 0x81): ByteArray {
        val w = W()
        w.u8(Header.MESSAGE_TYPE); w.u8(MessageType.NOTIFYRESP_IND)
        w.u8(Header.TRANSACTION_ID); w.text(transactionId)
        w.u8(Header.MMS_VERSION); w.shortInt(VERSION_1_2)
        w.u8(Header.STATUS); w.u8(status)
        w.u8(Header.REPORT_ALLOWED); w.u8(0x81)
        return w.o.toByteArray()
    }

    private fun partContentType(p: PduPart): ByteArray {
        val code = ContentTypes.code(p.contentType)
        val needParams = p.charset != null || p.name != null
        return W().apply {
            if (!needParams) {
                if (code >= 0) shortInt(code) else text(p.contentType)
            } else {
                val inner = sub {
                    if (code >= 0) shortInt(code) else text(p.contentType)
                    if (p.charset != null) { shortInt(0x01); integer(p.charset.toLong()) }
                    if (p.name != null) { shortInt(0x05); text(p.name) }
                }
                valueLength(inner.size); bytes(inner)
            }
        }.o.toByteArray()
    }

    private fun multipart(parts: List<PduPart>): ByteArray = W().apply {
        uintvar(parts.size.toLong())
        for (p in parts) {
            val headers = sub {
                bytes(partContentType(p))
                if (p.contentId != null) { u8(0xC0); quoted(p.contentId) }
                if (p.contentLocation != null) { u8(0x8E); text(p.contentLocation) }
            }
            uintvar(headers.size.toLong())
            uintvar(p.data.size.toLong())
            bytes(headers)
            bytes(p.data)
        }
    }.o.toByteArray()

    /** A simple SMIL layout: optional image above optional text, one slide. */
    fun smil(imageLocations: List<String>, textLocation: String?): PduPart {
        val body = buildString {
            append("<smil><head><layout><root-layout width=\"100%\" height=\"100%\"/>")
            append("<region id=\"Image\" left=\"0\" top=\"0\" width=\"100%\" height=\"80%\" fit=\"meet\"/>")
            append("<region id=\"Text\" left=\"0\" top=\"80%\" width=\"100%\" height=\"20%\" fit=\"scroll\"/>")
            append("</layout></head><body>")
            val slides = imageLocations.ifEmpty { listOf(null) }
            slides.forEachIndexed { i, img ->
                append("<par dur=\"5000ms\">")
                if (img != null) append("<img src=\"").append(img).append("\" region=\"Image\"/>")
                if (textLocation != null && i == slides.lastIndex) append("<text src=\"").append(textLocation).append("\" region=\"Text\"/>")
                append("</par>")
            }
            append("</body></smil>")
        }
        return PduPart("application/smil", body.toByteArray(Charsets.UTF_8), contentId = "<smil>", contentLocation = "smil.xml")
    }
}
