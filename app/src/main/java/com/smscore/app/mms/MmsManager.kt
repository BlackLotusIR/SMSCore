package com.smscore.app.mms

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.smscore.app.data.Health
import com.smscore.app.notify.Notifications
import com.smscore.mms.Charsets2
import com.smscore.mms.MessageType
import com.smscore.mms.PduComposer
import com.smscore.mms.PduParser
import com.smscore.mms.PduPart
import com.smscore.mms.cleanAddress
import java.io.ByteArrayOutputStream
import java.util.UUID

/**
 * MMS receive, download and send, built on the platform MMS service
 * (SmsManager.downloadMultimediaMessage / sendMultimediaMessage). The platform uses
 * the carrier's MMS connection, so SMS Core still needs no INTERNET permission.
 *
 * Receive path (save first):
 *  1. WAP push -> M-Notification.ind is saved in the MMS store as a placeholder.
 *  2. Download into a private file through [MmsFileProvider].
 *  3. The full message is stored; only then is the placeholder removed.
 *  4. If download fails, the placeholder stays with a Download button (retry).
 */
class MmsManager(
    private val context: Context,
    private val health: Health,
    private val notifications: Notifications,
    private val autoDownload: () -> Boolean,
) {
    private val resolver get() = context.contentResolver
    private val state = context.getSharedPreferences("mms_state", Context.MODE_PRIVATE)

    enum class DownloadState { NONE, RUNNING, FAILED }

    fun downloadState(id: Long): DownloadState {
        val v = state.getString("dl_$id", null) ?: return DownloadState.NONE
        val (kind, time) = v.split('|').let { it[0] to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }
        return when {
            kind == "running" && System.currentTimeMillis() - time < RUNNING_TIMEOUT_MS -> DownloadState.RUNNING
            kind == "running" -> DownloadState.FAILED // never answered: treat as failed so the user can retry
            kind == "failed" -> DownloadState.FAILED
            else -> DownloadState.NONE
        }
    }

    private fun setState(id: Long, s: DownloadState) {
        val e = state.edit()
        when (s) {
            DownloadState.NONE -> e.remove("dl_$id")
            DownloadState.RUNNING -> e.putString("dl_$id", "running|${System.currentTimeMillis()}")
            DownloadState.FAILED -> e.putString("dl_$id", "failed|${System.currentTimeMillis()}")
        }
        e.commit()
    }

    fun sendFailed(id: Long) = state.getBoolean("sf_$id", false)

    private fun manager(subId: Int): SmsManager {
        val base = requireNotNull(context.getSystemService(SmsManager::class.java)) { "No SmsManager" }
        return if (subId >= 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) base.createForSubscriptionId(subId)
        else if (subId >= 0) @Suppress("DEPRECATION") SmsManager.getSmsManagerForSubscriptionId(subId)
        else base
    }

    private fun pending(action: String, id: Long, extra: String? = null): PendingIntent {
        val i = Intent(context, MmsResultReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("smscore-mms://$action/$id"))
            .putExtra(MmsResultReceiver.EXTRA_ID, id)
            .putExtra(MmsResultReceiver.EXTRA_FILE, extra)
        // Mutable: the platform adds the result data (e.g. the carrier's send confirmation).
        return PendingIntent.getBroadcast(context, 0, i, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // ------------------------------------------------------------- download

    /** Starts downloads for placeholders that are not expired, not running and not failed (unless [includeFailed]). */
    fun downloadPending(includeFailed: Boolean = false) {
        if (!autoDownload() && !includeFailed) return
        val now = System.currentTimeMillis() / 1000
        for (row in MmsStore.notificationRows(resolver)) {
            if (row.expirySeconds in 1 until now) continue
            when (downloadState(row.id)) {
                DownloadState.RUNNING -> continue
                DownloadState.FAILED -> if (!includeFailed) continue
                DownloadState.NONE -> Unit
            }
            download(row.id)
        }
    }

    /** Starts (or retries) the download of one placeholder. Returns false if it cannot start. */
    fun download(id: Long): Boolean {
        val row = MmsStore.notificationRows(resolver, onlyId = id).firstOrNull() ?: return false
        val location = row.contentLocation ?: return false
        val name = "dl_$id.pdu"
        return try {
            MmsFileProvider.file(context, name).delete()
            setState(id, DownloadState.RUNNING)
            manager(row.subId).downloadMultimediaMessage(
                context, location, MmsFileProvider.uri(context, name), null, pending(MmsResultReceiver.ACTION_DOWNLOADED, id, name),
            )
            health.count("mms_download_started")
            true
        } catch (e: Exception) {
            setState(id, DownloadState.FAILED)
            health.error("mms_download_failed", e.javaClass.simpleName)
            false
        }
    }

    /** Called with the platform's download result. */
    fun onDownloaded(id: Long, fileName: String?, resultCode: Int) {
        val file = fileName?.let { MmsFileProvider.file(context, it) }
        try {
            if (resultCode != Activity.RESULT_OK || file == null || !file.exists() || file.length() == 0L) {
                error("download result $resultCode")
            }
            if (file.length() > MAX_PDU_BYTES) error("download too large") // security review: bounded read
            val pdu = PduParser.parse(file.readBytes())
            if (pdu.messageType != MessageType.RETRIEVE_CONF) error("unexpected PDU ${pdu.messageType}")
            if (pdu.retrieveStatus != null && pdu.retrieveStatus != 0x80) error("retrieve status ${pdu.retrieveStatus}")
            if (pdu.parts.isEmpty()) error("no content")
            val row = MmsStore.notificationRows(resolver, onlyId = id).firstOrNull() ?: run {
                // Placeholder gone (deleted by the user): nothing to attach the message to.
                setState(id, DownloadState.NONE); return
            }
            val newId = MmsStore.insertRetrieved(context, pdu, row, participants(pdu, row))
            MmsStore.delete(resolver, id) // placeholder only; the full message now exists
            setState(id, DownloadState.NONE)
            health.count("mms_downloaded")
            row.transactionId?.let { acknowledge(it, row.subId, newId) }
            val threadId = threadOf(newId)
            if (threadId > 0) runCatching { notifications.showConversation(threadId) }
        } catch (e: Exception) {
            setState(id, DownloadState.FAILED)
            // Only our own fixed texts (error()/PduException) are kept; anything else is reduced to its class name.
            val reason = if (e is IllegalStateException || e is com.smscore.mms.PduException) e.message?.take(40) else null
            health.error("mms_download_failed", reason ?: e.javaClass.simpleName)
            runCatching { notifications.showMmsDownloadFailed() }
        } finally {
            file?.delete()
        }
    }

    fun threadOfPublic(mmsId: Long): Long = threadOf(mmsId)

    private fun threadOf(mmsId: Long): Long = resolver.query(
        android.content.ContentUris.withAppendedId(android.provider.Telephony.Mms.CONTENT_URI, mmsId),
        arrayOf(android.provider.Telephony.Mms.THREAD_ID), null, null, null,
    )?.use { if (it.moveToFirst()) it.getLong(0) else -1L } ?: -1L

    /** Tells the MMSC the message was retrieved. Best effort: failure changes nothing for the user. */
    private fun acknowledge(transactionId: String, subId: Int, id: Long) {
        runCatching {
            val name = "nr_$id.pdu"
            MmsFileProvider.file(context, name).writeBytes(PduComposer.notifyRespInd(transactionId))
            manager(subId).sendMultimediaMessage(context, MmsFileProvider.uri(context, name), null, null,
                pending(MmsResultReceiver.ACTION_ACK_SENT, id, name))
        }
    }

    /** Everyone in the conversation except this phone's own numbers (group MMS). */
    private fun participants(pdu: com.smscore.mms.Pdu, row: MmsStore.NotificationRow): Set<String> {
        val from = pdu.from?.let(::cleanAddress)?.takeIf { it.isNotBlank() } ?: row.from
        val others = (pdu.to + pdu.cc).map(::cleanAddress).filter { it.isNotBlank() }
        if (others.size <= 1) return setOf(from) // one recipient: that is us
        val mine = ownNumbers()
        val rest = if (mine.isEmpty()) others else others.filter { o -> mine.none { sameNumber(it, o) } }
        return (listOf(from) + rest).distinctBy { digitsTail(it) }.toSet()
    }

    private fun digitsTail(n: String) = n.filter { it.isDigit() }.takeLast(9)
    private fun sameNumber(a: String, b: String) = digitsTail(a).length >= 7 && digitsTail(a) == digitsTail(b)

    @Suppress("DEPRECATION")
    private fun ownNumbers(): List<String> = runCatching {
        val sm = context.getSystemService(SubscriptionManager::class.java)
        val tm = context.getSystemService(TelephonyManager::class.java)
        sm?.activeSubscriptionInfoList.orEmpty().flatMap { info ->
            listOfNotNull(
                runCatching { info.number }.getOrNull(),
                runCatching { tm?.createForSubscriptionId(info.subscriptionId)?.line1Number }.getOrNull(),
                if (Build.VERSION.SDK_INT >= 33) runCatching { sm?.getPhoneNumber(info.subscriptionId) }.getOrNull() else null,
            )
        }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------- send

    /** Largest MMS the carrier accepts, in bytes (300 KB if the carrier does not say). */
    fun maxMessageSize(subId: Int): Int = runCatching {
        manager(subId).carrierConfigValues.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, DEFAULT_MAX_SIZE)
    }.getOrDefault(DEFAULT_MAX_SIZE).coerceIn(50 * 1024, 2 * 1024 * 1024)

    /** Shrinks a picture to fit [budget] bytes as JPEG. */
    fun compressImage(uri: Uri, budget: Int): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2560) sample *= 2
        val src = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: error("Cannot read image")
        var maxSide = 1600
        while (true) {
            val scale = minOf(1f, maxSide.toFloat() / maxOf(src.width, src.height))
            val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true) else src
            for (q in intArrayOf(85, 70, 55, 40)) {
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, q, out)
                if (out.size() <= budget) return out.toByteArray()
            }
            if (maxSide <= 320) error("Image too large for MMS")
            maxSide = (maxSide * 0.7).toInt()
        }
    }

    data class Outgoing(val mmsId: Long, val threadId: Long)

    /**
     * Stores the MMS in the outbox, then submits it on [subId]. Never retried
     * automatically; a failure leaves it as "failed" with a manual Retry.
     */
    fun send(recipients: List<String>, text: String, images: List<Uri>, subId: Int): Outgoing {
        val budget = maxMessageSize(subId) - 8 * 1024
        val parts = ArrayList<PduPart>()
        val imageNames = images.indices.map { "image$it.jpg" }
        val perImage = (budget - text.toByteArray().size) / maxOf(1, images.size)
        images.forEachIndexed { i, u ->
            parts += PduPart("image/jpeg", compressImage(u, perImage), contentId = "<image$i>", contentLocation = imageNames[i], name = imageNames[i])
        }
        val textName = if (text.isNotBlank()) "text0.txt" else null
        if (textName != null) parts += PduPart("text/plain", text.toByteArray(Charsets.UTF_8), Charsets2.UTF_8, "<text0>", textName)
        val all = listOf(PduComposer.smil(imageNames, textName)) + parts
        val tx = "T" + UUID.randomUUID().toString().replace("-", "").take(24)
        val now = System.currentTimeMillis()
        val id = MmsStore.insertOutgoing(context, recipients, all, subId, tx, now)
        val pdu = PduComposer.sendReq(recipients, all, tx, dateSeconds = now / 1000)
        submit(id, pdu, subId)
        return Outgoing(id, threadOf(id))
    }

    private fun submit(id: Long, pdu: ByteArray, subId: Int) {
        val name = "send_$id.pdu"
        try {
            MmsFileProvider.file(context, name).writeBytes(pdu)
            state.edit().remove("sf_$id").putInt("sub_$id", subId).commit()
            manager(subId).sendMultimediaMessage(context, MmsFileProvider.uri(context, name), null, null,
                pending(MmsResultReceiver.ACTION_SENT, id, name))
            health.count("mms_send_requested")
        } catch (e: Exception) {
            markSendFailed(id)
            health.error("mms_send_failed", e.javaClass.simpleName)
        }
    }

    /** Manual retry of a failed outgoing MMS. The PDU file is kept until the send succeeds. */
    fun retrySend(id: Long, subId: Int): Boolean {
        val f = MmsFileProvider.file(context, "send_$id.pdu")
        if (!f.exists()) return false
        MmsStore.setBox(resolver, id, MmsStore.BOX_OUTBOX)
        submit(id, f.readBytes(), subId)
        return true
    }

    fun onSent(id: Long, fileName: String?, resultCode: Int, data: ByteArray?) {
        val conf = data?.let { runCatching { PduParser.parse(it) }.getOrNull() }
        val ok = resultCode == Activity.RESULT_OK && (conf?.responseStatus == null || conf.responseStatus == 0x80)
        if (ok) {
            MmsStore.setBox(resolver, id, MmsStore.BOX_SENT, conf?.messageId, conf?.responseStatus)
            state.edit().remove("sf_$id").remove("sub_$id").commit()
            fileName?.let { MmsFileProvider.file(context, it).delete() }
            health.count("mms_sent")
        } else {
            markSendFailed(id, conf?.responseStatus)
            health.error("mms_send_failed", "result $resultCode status ${conf?.responseStatus}")
            runCatching { notifications.showSendFailed(threadOf(id)) }
        }
    }

    private fun markSendFailed(id: Long, status: Int? = null) {
        runCatching { MmsStore.setBox(resolver, id, MmsStore.BOX_FAILED, responseStatus = status) }
        state.edit().putBoolean("sf_$id", true).commit()
    }

    companion object {
        /** Security review (V0.9.3): MMS are a few hundred KB; refuse anything absurd before reading it into memory. */
        const val MAX_PDU_BYTES = 16L * 1024 * 1024
        const val DEFAULT_MAX_SIZE = 300 * 1024
        const val RUNNING_TIMEOUT_MS = 5 * 60_000L
    }
}
