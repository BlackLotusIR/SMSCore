package com.smscore.app.data

import android.net.Uri

data class Contact(
    val name: String?,
    val number: String,
    val photoUri: Uri? = null,
    val lookupKey: String? = null,
    /** V1.1: a name the user gave this number inside SMS Core (only when it is not a saved contact). */
    val nickname: String? = null,
) {
    val displayName: String get() = name ?: nickname ?: number
    /** True when something better than the raw number is shown. */
    val hasName: Boolean get() = name != null || nickname != null
}

data class Conversation(
    val threadId: Long,
    val recipients: List<Contact>,
    val snippet: String,
    val date: Long,
    val unreadCount: Int,
    val messageCount: Int,
    val pinned: Boolean,
    val archived: Boolean,
    val muted: Boolean = false,
    val hasDraft: Boolean = false,
    val lastSubscriptionId: Int = -1,
    /** User category id, 0 = none. */
    val category: Long = 0,
) {
    val title: String
        get() = recipients.joinToString(", ") { it.displayName }.ifEmpty { "Unknown" }
    val addresses: List<String> get() = recipients.map { it.number }
    val isGroup: Boolean get() = recipients.size > 1
}

enum class MessageBox { INBOX, SENT, OUTBOX, FAILED, DRAFT, QUEUED;

    val isIncoming: Boolean get() = this == INBOX

    companion object {
        /** Maps android.provider.Telephony.TextBasedSmsColumns.TYPE values. */
        fun fromSmsType(type: Int): MessageBox = when (type) {
            1 -> INBOX
            2 -> SENT
            3 -> DRAFT
            4 -> OUTBOX
            5 -> FAILED
            6 -> QUEUED
            else -> INBOX
        }

        /** Maps android.provider.Telephony.BaseMmsColumns.MESSAGE_BOX values. */
        fun fromMmsBox(box: Int): MessageBox = when (box) {
            1 -> INBOX
            2 -> SENT
            3 -> DRAFT
            4 -> OUTBOX
            5 -> FAILED
            else -> INBOX
        }
    }
}

/**
 * Outgoing state. SENT means the carrier accepted the message (submission),
 * not that the recipient got it; DELIVERED needs a delivery report.
 */
enum class DeliveryStatus { NONE, QUEUED, SENT, DELIVERED, FAILED, UNKNOWN }

data class MmsPart(val uri: Uri, val contentType: String, val text: String?)

/** An MMS that has been announced but not downloaded yet (placeholder in the MMS store). */
data class MmsPending(
    val sizeBytes: Long,
    /** Epoch millis, or 0 when unknown. */
    val expiresAt: Long,
    val downloading: Boolean,
    val failed: Boolean,
) {
    val expired: Boolean get() = expiresAt in 1 until System.currentTimeMillis()
}

data class Message(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val box: MessageBox,
    val read: Boolean,
    val delivery: DeliveryStatus,
    val subscriptionId: Int,
    val isMms: Boolean = false,
    val parts: List<MmsPart> = emptyList(),
    val errorCode: Int = 0,
    /** Multipart send progress from SMS Core's own records, if any. */
    val partsTotal: Int = 0,
    val partsFailed: Int = 0,
    val quarantined: Boolean = false,
    /** Set for MMS that still need downloading. */
    val mmsPending: MmsPending? = null,
) {
    /** Stable key for lists: SMS and MMS ids come from different tables. */
    val key: String get() = (if (isMms) "m" else "s") + id
}

data class SearchResult(
    val message: Message,
    val conversationTitle: String,
)

/** A message hidden by Guard. It is still stored in the Android SMS store. */
data class QuarantinedMessage(
    val smsId: Long,
    val threadId: Long,
    val address: String,
    val displayName: String,
    val body: String,
    val date: Long,
    val subscriptionId: Int,
    val reason: String,
    val ruleId: Long?,
    /** False when the SMS row no longer exists (deleted by another app). */
    val present: Boolean,
)

data class SimCard(
    val subscriptionId: Int,
    val label: String,
    val slotIndex: Int,
    val isEmbedded: Boolean,
    val color: Int,
    val number: String?,
) {
    val shortLabel: String get() = "SIM ${slotIndex + 1}"
}
