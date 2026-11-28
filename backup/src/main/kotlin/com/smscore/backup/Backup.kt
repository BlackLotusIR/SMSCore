package com.smscore.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * One SMS as stored in a backup. [type] uses Android's Telephony.Sms.TYPE values
 * (1 inbox, 2 sent, 3 draft, 4 outbox, 5 failed, 6 queued). [subId] is -1 when unknown.
 */
data class SmsRecord(
    val type: Int,
    val address: String,
    val body: String,
    val date: Long,
    val dateSent: Long,
    val read: Boolean,
    val seen: Boolean,
    val status: Int,
    val subId: Int,
    /** Hidden by Guard (in Spam) when the backup was made. */
    val hidden: Boolean,
) {
    /** Identity used for duplicate detection: never the text alone. */
    val key: SmsKey get() = SmsKey(type, address, date, body)
}

data class SmsKey(val type: Int, val address: String, val date: Long, val body: String)

/**
 * Everything in a backup. [blobs] carries app data the backup format does not need
 * to understand (rules, settings, conversation flags), each as a UTF-8 string.
 */
data class BackupContent(
    val createdAt: Long,
    val appVersion: String,
    val messages: List<SmsRecord>,
    val blobs: Map<String, String> = emptyMap(),
    /** Messages that exist on the phone but are not in this backup format yet (e.g. MMS). */
    val skippedMms: Int = 0,
)

class BackupException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason {
        /** Not an SMS Core backup file at all. */
        NOT_A_BACKUP,
        /** Made by a newer SMS Core that this version cannot read. */
        UNSUPPORTED_VERSION,
        /** The password is wrong, or the file was changed or damaged (indistinguishable by design). */
        WRONG_PASSWORD_OR_DAMAGED,
        /** Decrypted, but the content is inconsistent (truncated or written by a faulty writer). */
        DAMAGED,
    }
}

/**
 * SMS Core encrypted backup, format version 1.
 *
 * File layout (big-endian):
 * ```
 * "SMSCOREBK"  9 bytes magic
 * u8           format version (1)
 * u8           KDF id (1 = PBKDF2-HMAC-SHA256)
 * i32          KDF iterations
 * 16 bytes     salt
 * 12 bytes     AES-GCM nonce
 * ...          AES-256-GCM ciphertext + 16-byte tag, with the header above as associated data
 * ```
 * The plaintext is a GZIP stream of the payload. The payload ends with a SHA-256 of
 * everything before it, and declares its own record counts, so a truncated or
 * badly written payload is detected even if decryption succeeded.
 *
 * The password is never stored. A forgotten password means the backup cannot be opened.
 */
object BackupCodec {
    private val MAGIC = "SMSCOREBK".toByteArray(Charsets.US_ASCII)
    const val FORMAT_VERSION = 1
    private const val KDF_PBKDF2_SHA256 = 1
    const val DEFAULT_ITERATIONS = 200_000
    private const val PAYLOAD_SCHEMA = 1
    private const val SALT_LEN = 16
    private const val NONCE_LEN = 12
    private const val TAG_BITS = 128
    const val MIN_PASSWORD_LENGTH = 8
    private const val MAX_ITERATIONS = 5_000_000
    internal const val MAX_FILE_BYTES = 128L * 1024 * 1024
    internal var MAX_PAYLOAD_BYTES = 256L * 1024 * 1024 // var only so tests can lower it

    private const val SECTION_SMS = 1
    private const val SECTION_BLOB = 2
    private const val SECTION_END = 0x7F

    private val random = SecureRandom()

    fun encrypt(content: BackupContent, password: CharArray, out: OutputStream, iterations: Int = DEFAULT_ITERATIONS) {
        require(password.size >= MIN_PASSWORD_LENGTH) { "Password too short" }
        val salt = ByteArray(SALT_LEN).also(random::nextBytes)
        val nonce = ByteArray(NONCE_LEN).also(random::nextBytes)
        val header = header(iterations, salt, nonce)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(header)
        val plain = gzip(payload(content))
        out.write(header)
        out.write(cipher.doFinal(plain))
        out.flush()
    }

    fun decrypt(input: InputStream, password: CharArray): BackupContent = decrypt(readBounded(input, MAX_FILE_BYTES), password)

    /** Security review (V0.9.3): never read an unbounded file or payload into memory. */
    internal fun readBounded(input: InputStream, max: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) throw BackupException(BackupException.Reason.DAMAGED, "Too large")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun decrypt(file: ByteArray, password: CharArray): BackupContent {
        val headerLen = MAGIC.size + 1 + 1 + 4 + SALT_LEN + NONCE_LEN
        if (file.size < MAGIC.size || !file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw BackupException(BackupException.Reason.NOT_A_BACKUP, "Not an SMS Core backup")
        }
        if (file.size < headerLen + TAG_BITS / 8) throw BackupException(BackupException.Reason.DAMAGED, "File too short")
        val d = DataInputStream(ByteArrayInputStream(file, MAGIC.size, headerLen - MAGIC.size))
        val version = d.readUnsignedByte()
        if (version != FORMAT_VERSION) throw BackupException(BackupException.Reason.UNSUPPORTED_VERSION, "Backup format $version")
        val kdf = d.readUnsignedByte()
        if (kdf != KDF_PBKDF2_SHA256) throw BackupException(BackupException.Reason.UNSUPPORTED_VERSION, "Key derivation $kdf")
        val iterations = d.readInt()
        if (iterations < 1 || iterations > MAX_ITERATIONS) throw BackupException(BackupException.Reason.DAMAGED, "Bad header")
        val salt = ByteArray(SALT_LEN).also(d::readFully)
        val nonce = ByteArray(NONCE_LEN).also(d::readFully)
        val header = file.copyOfRange(0, headerLen)

        val plain = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(header)
            cipher.doFinal(file, headerLen, file.size - headerLen)
        } catch (e: GeneralSecurityException) {
            throw BackupException(BackupException.Reason.WRONG_PASSWORD_OR_DAMAGED, "Wrong password or damaged file", e)
        }
        return try {
            parsePayload(gunzip(plain))
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException(BackupException.Reason.DAMAGED, "Damaged content", e)
        }
    }

    private fun header(iterations: Int, salt: ByteArray, nonce: ByteArray): ByteArray {
        val b = ByteArrayOutputStream()
        DataOutputStream(b).apply {
            write(MAGIC); writeByte(FORMAT_VERSION); writeByte(KDF_PBKDF2_SHA256); writeInt(iterations)
            write(salt); write(nonce); flush()
        }
        return b.toByteArray()
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    // ---------------------------------------------------------------- payload

    private fun DataOutputStream.str(s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        writeInt(b.size); write(b)
    }

    private fun DataInputStream.str(): String {
        val n = readInt()
        if (n < 0 || n > 64 * 1024 * 1024) throw BackupException(BackupException.Reason.DAMAGED, "Bad string length")
        val b = ByteArray(n); readFully(b)
        return String(b, Charsets.UTF_8)
    }

    internal fun payload(c: BackupContent): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeInt(PAYLOAD_SCHEMA)
            writeLong(c.createdAt)
            str(c.appVersion)
            writeInt(c.skippedMms)
            writeByte(SECTION_SMS)
            writeInt(c.messages.size)
            for (m in c.messages) {
                writeByte(m.type); str(m.address); str(m.body); writeLong(m.date); writeLong(m.dateSent)
                writeBoolean(m.read); writeBoolean(m.seen); writeInt(m.status); writeInt(m.subId); writeBoolean(m.hidden)
            }
            writeByte(SECTION_BLOB)
            writeInt(c.blobs.size)
            for ((k, v) in c.blobs) { str(k); str(v) }
            writeByte(SECTION_END)
            flush()
        }
        val body = bytes.toByteArray()
        return body + MessageDigest.getInstance("SHA-256").digest(body)
    }

    internal fun parsePayload(p: ByteArray): BackupContent {
        if (p.size < 32) throw BackupException(BackupException.Reason.DAMAGED, "Payload too short")
        val body = p.copyOfRange(0, p.size - 32)
        val digest = p.copyOfRange(p.size - 32, p.size)
        if (!MessageDigest.isEqual(digest, MessageDigest.getInstance("SHA-256").digest(body))) {
            throw BackupException(BackupException.Reason.DAMAGED, "Checksum mismatch")
        }
        val d = DataInputStream(ByteArrayInputStream(body))
        try {
            val schema = d.readInt()
            if (schema != PAYLOAD_SCHEMA) throw BackupException(BackupException.Reason.UNSUPPORTED_VERSION, "Payload schema $schema")
            val created = d.readLong()
            val app = d.str()
            val skippedMms = d.readInt()
            expect(d.readUnsignedByte(), SECTION_SMS)
            val n = d.readInt()
            if (n < 0) throw BackupException(BackupException.Reason.DAMAGED, "Bad count")
            val messages = ArrayList<SmsRecord>(minOf(n, 100_000))
            repeat(n) {
                messages += SmsRecord(
                    type = d.readUnsignedByte(), address = d.str(), body = d.str(), date = d.readLong(), dateSent = d.readLong(),
                    read = d.readBoolean(), seen = d.readBoolean(), status = d.readInt(), subId = d.readInt(), hidden = d.readBoolean(),
                )
            }
            expect(d.readUnsignedByte(), SECTION_BLOB)
            val bn = d.readInt()
            if (bn < 0) throw BackupException(BackupException.Reason.DAMAGED, "Bad count")
            val blobs = LinkedHashMap<String, String>()
            repeat(bn) { blobs[d.str()] = d.str() }
            expect(d.readUnsignedByte(), SECTION_END)
            if (d.read() != -1) throw BackupException(BackupException.Reason.DAMAGED, "Trailing data")
            return BackupContent(created, app, messages, blobs, skippedMms)
        } catch (e: EOFException) {
            throw BackupException(BackupException.Reason.DAMAGED, "Truncated payload", e)
        }
    }

    private fun expect(actual: Int, expected: Int) {
        if (actual != expected) throw BackupException(BackupException.Reason.DAMAGED, "Unexpected section $actual")
    }

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    /** Bounded, so a crafted file cannot expand into gigabytes (decompression bomb). */
    private fun gunzip(b: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { readBounded(it, MAX_PAYLOAD_BYTES) }
}

/**
 * Decides which backup messages to add, without creating duplicates and without
 * merging legitimate identical messages.
 *
 * Messages are grouped by [SmsKey] (type, address, time to the millisecond, exact text).
 * If the backup holds a message k times and the phone already holds it e times, then
 * max(0, k - e) copies are added. So restoring the same backup twice adds nothing the
 * second time, and two genuinely identical messages in the backup both come back.
 */
object RestorePlanner {
    data class Plan(
        val toInsert: List<SmsRecord>,
        val alreadyPresent: Int,
        val total: Int,
    )

    fun plan(backup: List<SmsRecord>, existing: Map<SmsKey, Int>): Plan {
        val toInsert = ArrayList<SmsRecord>()
        var present = 0
        for ((key, group) in backup.groupBy { it.key }) {
            val have = existing[key] ?: 0
            val add = (group.size - have).coerceAtLeast(0)
            present += group.size - add
            toInsert += group.take(add)
        }
        return Plan(toInsert.sortedBy { it.date }, present, backup.size)
    }
}
