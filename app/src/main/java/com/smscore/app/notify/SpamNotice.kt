package com.smscore.app.notify

/**
 * V1.8: which notification channel announces a message hidden in Spam. Pure Kotlin so it can be
 * unit-tested.
 *
 * "Hide in Spam + notify" (a rule action, or the smart filter's Medium level) must be seen, so it
 * uses [CH_SPAM_ALERT] (default importance: sound and status bar icon). Before 1.8 it used the
 * low-importance Guard channel, which many phones (Samsung included) file under "Silent" with no
 * icon, so it looked like no notification at all. The global "notify about hidden messages" switch
 * keeps the quiet Guard channel.
 */
object SpamNotice {
    const val CH_GUARD = "guard"
    const val CH_SPAM_ALERT = "spam_alert"

    /** Null when no notification should be shown. */
    fun channelFor(actionNotifies: Boolean, notifyAllHidden: Boolean): String? = when {
        actionNotifies -> CH_SPAM_ALERT
        notifyAllHidden -> CH_GUARD
        else -> null
    }

    /** When several messages were hidden at once, the most visible channel wins. */
    fun strongest(a: String?, b: String?): String? = when {
        a == CH_SPAM_ALERT || b == CH_SPAM_ALERT -> CH_SPAM_ALERT
        else -> a ?: b
    }
}
