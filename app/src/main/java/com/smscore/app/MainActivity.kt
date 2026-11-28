package com.smscore.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smscore.app.sms.HeadlessSmsSendService
import com.smscore.app.ui.AppRoot
import com.smscore.app.ui.LaunchRequest
import com.smscore.app.ui.components.LockScreen
import com.smscore.app.ui.theme.SmsCoreTheme

class MainActivity : ComponentActivity() {
    private var launch by mutableStateOf<LaunchRequest?>(null)
    /** V0.8 app lock: content is not composed at all while locked. */
    private var locked by mutableStateOf(false)
    private var stoppedAt = 0L
    private var prompting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // V1.2: screenshot protection (FLAG_SECURE) removed at the owner's request; screenshots are allowed everywhere.
        enableEdgeToEdge()
        launch = parse(intent)
        // V0.9.3: a rotation or theme change keeps the unlocked state; a fresh start is locked.
        // After process death the saved stop time still applies, so onStart re-locks if too long passed.
        val appLock = SmsCoreApp.instance.prefs.current.appLock
        locked = if (savedInstanceState != null) savedInstanceState.getBoolean(STATE_LOCKED, appLock) && appLock else appLock
        stoppedAt = savedInstanceState?.getLong(STATE_STOPPED_AT, 0L) ?: 0L
        setContent {
            val settings by SmsCoreApp.instance.prefs.settings.collectAsStateWithLifecycle()
            SmsCoreTheme(settings.themeMode, settings.dynamicColor) {
                if (locked && settings.appLock) LockScreen(onUnlock = { unlock() })
                else AppRoot(launch = launch, onLaunchHandled = { launch = null })
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Lock again after the chosen time in the background (30 s to 5 min).
        val p = SmsCoreApp.instance.prefs.current
        // V1.2: screenshots are allowed, but with App lock on the Recents preview stays blank (Android 13+).
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!p.appLock)
        if (p.appLock && stoppedAt > 0 &&
            android.os.SystemClock.elapsedRealtime() - stoppedAt > p.lockAfterSeconds * 1000L) locked = true
        if (locked) unlock()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_LOCKED, locked)
        outState.putLong(STATE_STOPPED_AT, stoppedAt)
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = android.os.SystemClock.elapsedRealtime()
    }

    private fun unlock() {
        if (!locked || prompting) return
        authenticate { ok ->
            if (ok) { locked = false; SmsCoreApp.instance.health.count("app_unlocked") }
        }
    }

    /** Fingerprint, face, or the phone's PIN/pattern/password. */
    fun authenticate(onResult: (Boolean) -> Unit) {
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (km?.isDeviceSecure != true) { onResult(true); return } // no screen lock: nothing to check against
        prompting = true
        val b = android.hardware.biometrics.BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.lock_title))
            .setSubtitle(getString(R.string.lock_subtitle))
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(
                android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        }
        runCatching {
            b.build().authenticate(android.os.CancellationSignal(), mainExecutor,
                object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) {
                        prompting = false; onResult(true)
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        prompting = false; onResult(false)
                    }
                })
        }.onFailure { prompting = false; onResult(false) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launch = parse(intent)
    }

    /** Validates external input: only phone-number-like recipients and plain text are accepted. */
    private fun parse(i: Intent?): LaunchRequest? {
        if (i == null) return null
        return when (i.action) {
            Intent.ACTION_SENDTO, Intent.ACTION_SEND, Intent.ACTION_VIEW -> {
                // Security review (V0.9.3): the activity is exported, so "open thread / open screen" extras
                // are honoured only from our own notifications, which carry a per-install secret.
                val ours = i.getStringExtra(EXTRA_TOKEN)?.let { t ->
                    java.security.MessageDigest.isEqual(t.toByteArray(), runCatching { launchToken(this) }.getOrDefault("").toByteArray())
                } == true
                val threadId = if (ours) i.getLongExtra(EXTRA_THREAD_ID, -1) else -1
                val screen = if (ours) i.getStringExtra(EXTRA_SCREEN) else null
                val scheme = i.data?.scheme
                when {
                    threadId > 0 -> LaunchRequest.OpenThread(threadId)
                    screen != null -> LaunchRequest.OpenScreen(screen)
                    scheme in setOf("sms", "smsto", "mms", "mmsto") -> {
                        val to = HeadlessSmsSendService.recipientsFrom(i.data!!).filter { r -> r.length <= 40 }
                        val body = (i.data?.getQueryParameter("body") ?: i.getStringExtra("sms_body") ?: i.getStringExtra(Intent.EXTRA_TEXT))?.take(5000)
                        LaunchRequest.Compose(to, body.orEmpty())
                    }
                    i.action == Intent.ACTION_SEND && i.type == "text/plain" ->
                        LaunchRequest.Compose(emptyList(), i.getStringExtra(Intent.EXTRA_TEXT)?.take(5000).orEmpty())
                    else -> null
                }
            }
            else -> null
        }
    }

    companion object {
        const val EXTRA_THREAD_ID = "com.smscore.app.THREAD_ID"
        const val EXTRA_SCREEN = "com.smscore.app.SCREEN"
        const val SCREEN_SPAM = "spam"
        const val EXTRA_TOKEN = "com.smscore.app.TOKEN"
        private const val STATE_LOCKED = "locked"
        private const val STATE_STOPPED_AT = "stopped_at"

        /** Random per install, kept in private storage that is excluded from backup and transfer. */
        @Synchronized
        fun launchToken(ctx: android.content.Context): String {
            val sp = ctx.getSharedPreferences("internal", android.content.Context.MODE_PRIVATE)
            sp.getString("launch_token", null)?.let { return it }
            val b = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            val t = b.joinToString("") { "%02x".format(it) }
            sp.edit().putString("launch_token", t).commit()
            return t
        }
        const val SCREEN_DIAGNOSTICS = "diagnostics"
    }
}
