package com.smscore.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.smscore.app.ui.components.PillNavBar
import com.smscore.app.ui.components.PillTab
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.smscore.app.MainActivity
import com.smscore.app.R
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.live
import com.smscore.app.ui.screens.BackupScreen
import com.smscore.app.ui.screens.ConversationsScreen
import com.smscore.app.ui.screens.DiagnosticsScreen
import com.smscore.app.ui.screens.GuardScreen
import com.smscore.app.ui.screens.NewConversationScreen
import com.smscore.app.ui.screens.RuleEditorScreen
import com.smscore.app.ui.screens.SearchScreen
import com.smscore.app.ui.screens.SettingsScreen
import com.smscore.app.ui.screens.SimulationScreen
import com.smscore.app.ui.screens.SpamScreen
import com.smscore.app.ui.screens.ThreadScreen
import com.smscore.app.ui.screens.TrashScreen
import com.smscore.app.ui.screens.ScheduledScreen
import com.smscore.app.ui.screens.StatsScreen
import com.smscore.app.ui.screens.AuditScreen
import com.smscore.app.update.UpdateCheckOnStart

sealed class LaunchRequest {
    data class OpenThread(val threadId: Long) : LaunchRequest()
    data class OpenScreen(val screen: String) : LaunchRequest()
    data class Compose(val to: List<String>, val body: String) : LaunchRequest()
}

object Routes {
    const val MESSAGES = "messages"
    const val ARCHIVED = "archived"
    const val GUARD = "guard"
    const val SPAM = "spam"
    const val SETTINGS = "settings"
    const val DIAGNOSTICS = "diagnostics"
    const val BACKUP = "backup"
    const val TRASH = "trash"
    const val SCHEDULED = "scheduled"
    const val STATS = "stats"
    const val AUDIT = "audit"
    const val SEARCH = "search"
    const val SIMULATE = "simulate"
    fun thread(id: Long) = "thread/$id"
    fun rule(id: Long) = "rule/$id"
    fun compose(to: List<String> = emptyList(), body: String = "") =
        "compose?to=${android.net.Uri.encode(to.joinToString(","))}&body=${android.net.Uri.encode(body)}"
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector, val selectedIcon: ImageVector)

// Settings is reached from the ⋮ menu of each tab, like stock messengers.
private val tabs = listOf(
    Tab(Routes.MESSAGES, R.string.tab_messages, Icons.AutoMirrored.Outlined.Chat, Icons.AutoMirrored.Filled.Chat),
    Tab(Routes.GUARD, R.string.tab_guard, Icons.Outlined.Shield, Icons.Filled.Shield),
    Tab(Routes.SPAM, R.string.tab_spam, Icons.Outlined.Report, Icons.Filled.Report),
)

@Composable
fun AppRoot(launch: LaunchRequest?, onLaunchHandled: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val spamCount by live(0) { app.db.quarantineCount() }

    LaunchedEffect(launch) {
        when (launch) {
            is LaunchRequest.OpenThread -> nav.navigate(Routes.thread(launch.threadId)) { launchSingleTop = true }
            is LaunchRequest.OpenScreen -> nav.navigate(if (launch.screen == MainActivity.SCREEN_SPAM) Routes.SPAM else Routes.DIAGNOSTICS) { launchSingleTop = true }
            // V1.5: a new share replaces an open New message screen instead of being ignored.
            is LaunchRequest.Compose -> nav.navigate(Routes.compose(launch.to, launch.body)) {
                popUpTo("compose?to={to}&body={body}") { inclusive = true }
            }
            null -> return@LaunchedEffect
        }
        onLaunchHandled()
    }

    val pillTabs = tabs.map { PillTab(it.route, stringResource(it.label), it.icon, it.selectedIcon, if (it.route == Routes.SPAM) spamCount else 0) }
    // No outer padding: each screen handles system bar insets itself. Padding here as well
    // doubled the navigation-bar gap under the message composer (V0.7 report).
    Box(Modifier.fillMaxSize()) {
        NavHost(nav, startDestination = Routes.MESSAGES, modifier = Modifier.fillMaxSize()) {
            composable(Routes.MESSAGES) { ConversationsScreen(nav, archived = false) }
            composable(Routes.ARCHIVED) { ConversationsScreen(nav, archived = true) }
            composable(Routes.GUARD) { GuardScreen(nav) }
            composable(Routes.SPAM) { SpamScreen(nav) }
            composable(Routes.SETTINGS) { SettingsScreen(nav) }
            composable(Routes.DIAGNOSTICS) { DiagnosticsScreen(nav) }
            composable(Routes.BACKUP) { BackupScreen(nav) }
            composable(Routes.TRASH) { TrashScreen(nav) }
            composable(Routes.SCHEDULED) { ScheduledScreen(nav) }
            composable(Routes.STATS) { StatsScreen(nav) }
            composable(Routes.AUDIT) { AuditScreen(nav) }
            composable(Routes.SEARCH) { SearchScreen(nav) }
            composable(Routes.SIMULATE) { SimulationScreen(nav) }
            composable("thread/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                ThreadScreen(nav, it.arguments?.getLong("id") ?: -1)
            }
            composable("rule/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                RuleEditorScreen(nav, it.arguments?.getLong("id") ?: 0)
            }
            composable(
                "compose?to={to}&body={body}",
                listOf(
                    navArgument("to") { type = NavType.StringType; defaultValue = "" },
                    navArgument("body") { type = NavType.StringType; defaultValue = "" },
                ),
            ) {
                val to = it.arguments?.getString("to").orEmpty().split(',').filter { s -> s.isNotBlank() }
                NewConversationScreen(nav, to, it.arguments?.getString("body").orEmpty())
            }
        }
        if (tabs.any { it.route == route }) PillNavBar(
            pillTabs, selected = route.orEmpty(), onSelect = { nav.switchTab(it) },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp),
        )
        // Composed only after the app lock is passed, so the prompt never shows over the lock screen.
        UpdateCheckOnStart()
    }
}

private fun NavHostController.switchTab(route: String) = navigate(route) {
    popUpTo(Routes.MESSAGES) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
