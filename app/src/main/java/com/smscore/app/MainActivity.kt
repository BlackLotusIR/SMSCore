package com.smscore.app

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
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
import com.smscore.app.ui.theme.SmsCoreTheme

class MainActivity : ComponentActivity() {
    private var launch by mutableStateOf<LaunchRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Kept from V0.1: no screenshots or recents thumbnails of message content.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        launch = parse(intent)
        setContent {
            val settings by SmsCoreApp.instance.prefs.settings.collectAsStateWithLifecycle()
            SmsCoreTheme(settings.themeMode, settings.dynamicColor) {
                AppRoot(launch = launch, onLaunchHandled = { launch = null })
            }
        }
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
                val threadId = i.getLongExtra(EXTRA_THREAD_ID, -1)
                val screen = i.getStringExtra(EXTRA_SCREEN)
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
        const val SCREEN_DIAGNOSTICS = "diagnostics"
    }
}
