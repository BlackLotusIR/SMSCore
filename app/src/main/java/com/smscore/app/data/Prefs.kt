package com.smscore.app.data

import android.content.Context
import android.content.SharedPreferences
import com.smscore.guard.GuardSettings
import com.smscore.guard.SmartMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** How much of a message a notification shows. */
enum class NotificationPreview {
    /** Sender and text. On the lock screen only "New message" is shown. */
    FULL,
    /** Sender only. */
    SENDER_ONLY,
    /** Neither sender nor text. */
    HIDDEN,
}

data class AppSettings(
    val guard: GuardSettings = GuardSettings(),
    val notifyQuarantined: Boolean = false,
    val deliveryReports: Boolean = false,
    val preview: NotificationPreview = NotificationPreview.FULL,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val confirmBeforeSend: Boolean = false,
    /** Download MMS automatically when they arrive (needs mobile data). */
    val autoDownloadMms: Boolean = true,
    /** Several recipients: one group MMS instead of separate SMS. */
    val groupMms: Boolean = false,
    /** V0.8: ask for fingerprint, face or screen lock when opening SMS Core. */
    val appLock: Boolean = false,
    /** Lock again after this long in the background: 30, 60, 120 or 300 seconds. */
    val lockAfterSeconds: Int = 30,
    /** ask Bazaar for a newer version when the app opens (only if Bazaar is installed). */
    val checkUpdates: Boolean = true,
)

val LOCK_CHOICES = listOf(30, 60, 120, 300)

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val current: AppSettings get() = _settings.value

    private fun read() = AppSettings(
        guard = GuardSettings(
            enabled = sp.getBoolean("guard_enabled", true),
            protectContacts = sp.getBoolean("protect_contacts", true),
            protectOtp = sp.getBoolean("protect_otp", true),
            protectBank = sp.getBoolean("protect_bank", true),
            smartMode = enumOr(sp.getString("smart_mode", null), SmartMode.SHADOW),
        ),
        notifyQuarantined = sp.getBoolean("notify_quarantined", false),
        deliveryReports = sp.getBoolean("delivery_reports", false),
        preview = enumOr(sp.getString("preview", null), NotificationPreview.FULL),
        themeMode = enumOr(sp.getString("theme", null), ThemeMode.SYSTEM),
        dynamicColor = sp.getBoolean("dynamic_color", false),
        confirmBeforeSend = sp.getBoolean("confirm_send", false),
        autoDownloadMms = sp.getBoolean("mms_auto_download", true),
        groupMms = sp.getBoolean("group_mms", false),
        appLock = sp.getBoolean("app_lock", false),
        lockAfterSeconds = sp.getInt("lock_after_s", 30).takeIf { it in LOCK_CHOICES } ?: 30,
        checkUpdates = sp.getBoolean("check_updates", true),
    )

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val s = transform(_settings.value)
        sp.edit()
            .putBoolean("guard_enabled", s.guard.enabled)
            .putBoolean("protect_contacts", s.guard.protectContacts)
            .putBoolean("protect_otp", s.guard.protectOtp)
            .putBoolean("protect_bank", s.guard.protectBank)
            .putString("smart_mode", s.guard.smartMode.name)
            .putBoolean("notify_quarantined", s.notifyQuarantined)
            .putBoolean("delivery_reports", s.deliveryReports)
            .putString("preview", s.preview.name)
            .putString("theme", s.themeMode.name)
            .putBoolean("dynamic_color", s.dynamicColor)
            .putBoolean("confirm_send", s.confirmBeforeSend)
            .putBoolean("mms_auto_download", s.autoDownloadMms)
            .putBoolean("group_mms", s.groupMms)
            .putBoolean("app_lock", s.appLock)
            .putInt("lock_after_s", s.lockAfterSeconds)
            .putBoolean("check_updates", s.checkUpdates)
            .apply()
        _settings.value = s
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default
}
