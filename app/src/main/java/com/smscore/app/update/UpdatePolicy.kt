package com.smscore.app.update

/**
 * What SMS Core knows about a newer version, as reported by Bazaar.
 * Plain Kotlin (no Android types) so the prompt rules can be unit tested.
 */
enum class UpdateStatus {
    /** Bazaar already downloaded the newer version; only the install is left. */
    DOWNLOADED,
    /** A newer version is on Bazaar and not downloaded yet. */
    AVAILABLE,
    /** This is the newest version Bazaar knows. */
    UP_TO_DATE,
    /** Bazaar is not installed on this phone. */
    NO_BAZAAR,
    /** The check failed (Bazaar did not answer, or answered something unknown). */
    UNKNOWN,
}

/** State of Bazaar's daily automatic update for SMS Core. */
enum class AutoUpdateStatus { ENABLED, DISABLED, NOT_SUPPORTED }

object UpdatePolicy {
    /** After "Later", the start-up prompt stays quiet for this long. */
    const val SNOOZE_MS = 24L * 60 * 60 * 1000

    /** The start-up check runs at most this often, so opening the app does not wake Bazaar every time. */
    const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000

    /** Whether the start-up check should ask Bazaar at all. */
    fun shouldCheckOnStart(enabled: Boolean, now: Long, lastCheckAt: Long, snoozedUntil: Long): Boolean =
        enabled && now >= snoozedUntil && (lastCheckAt <= 0L || now - lastCheckAt >= CHECK_INTERVAL_MS || now < lastCheckAt)

    /** Whether a check result is worth a "new version" prompt. */
    fun shouldPrompt(status: UpdateStatus): Boolean =
        status == UpdateStatus.DOWNLOADED || status == UpdateStatus.AVAILABLE
}
