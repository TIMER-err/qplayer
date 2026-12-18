package dev.t1m3.qplayer.app.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.t1m3.qplayer.app.bridge.PlayerBridge

enum class AppActionKind { Recent, Download, DownloadCurrent, Plugin, SleepTimer, DesktopLyric, Account, Settings }

/**
 * One secondary destination or tool (`AppActions.qml` entry).
 *
 * @property route the route it opens, used to highlight it while open; null for tools.
 */
@Immutable
data class AppAction(
    val kind: AppActionKind,
    val icon: String,
    val text: String,
    val route: RouteType? = null,
    val pluginId: String = "",
    val contributionId: String = "",
)

/**
 * The single list of secondary destinations and tools, shared by the sidebar and the
 * compact overflow menu so labels, icons, order and behaviour cannot drift apart.
 */
@Immutable
data class AppActions(
    /** Recent, downloads, plugin player actions, sleep timer. */
    val items: List<AppAction>,
    val accountItem: AppAction,
    val settingsItem: AppAction,
    val desktopLyricItem: AppAction,
    val desktopLyricAvailable: Boolean,
) {
    /** Full ordered list for one-column surfaces such as the compact menu. */
    fun menuEntries(): List<AppAction> = buildList {
        addAll(items)
        if (desktopLyricAvailable) add(desktopLyricItem)
        add(accountItem)
        add(settingsItem)
    }
}

@Composable
fun rememberAppActions(bridge: PlayerBridge): AppActions {
    val plugins by bridge.plugins.state.collectAsState()
    val account by bridge.account.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val desktopLyricAvailable = settings.has("desktopLyricEnabled")
    // Settings values are a key too: a language change re-reads every label.
    return remember(plugins.uiContributions, account.loggedIn, account.userName, settings.values) {
        val items = buildList {
            add(AppAction(AppActionKind.Recent, "history", bridge.text("nav.recent"), RouteType.Recent))
            add(AppAction(AppActionKind.Download, "download_done", bridge.text("nav.downloaded"), RouteType.CachedSongs))
            add(AppAction(AppActionKind.DownloadCurrent, "download", bridge.text("menu.downloadCurrent")))
            for (row in plugins.uiContributions) {
                if (row.placement != "playerAction") continue
                add(AppAction(AppActionKind.Plugin, row.icon, row.label, pluginId = row.pluginId, contributionId = row.id))
            }
            add(AppAction(AppActionKind.SleepTimer, "bedtime", bridge.text("sleepTimer.title")))
        }
        AppActions(
            items = items,
            accountItem = AppAction(
                kind = AppActionKind.Account,
                icon = if (account.loggedIn) "account_circle" else "login",
                text = if (account.loggedIn && account.userName.isNotEmpty()) {
                    account.userName
                } else {
                    bridge.text(if (account.loggedIn) "account.title" else "nav.signIn")
                },
                route = RouteType.Account,
            ),
            settingsItem = AppAction(AppActionKind.Settings, "settings", bridge.text("nav.settings"), RouteType.Settings),
            desktopLyricItem = AppAction(AppActionKind.DesktopLyric, "subtitles", bridge.text("settings.desktopLyric.title")),
            desktopLyricAvailable = desktopLyricAvailable,
        )
    }
}

/** `AppActions.run(entry)`. */
fun ShellNavigator.runAppAction(entry: AppAction) {
    when (entry.kind) {
        AppActionKind.Recent -> replacePage(RouteType.Recent)
        AppActionKind.Download -> {
            bridge.localLibrary.refreshCachedSongs()
            replacePage(RouteType.CachedSongs)
        }
        AppActionKind.DownloadCurrent -> bridge.songActions.downloadCurrentSong()
        AppActionKind.Plugin -> bridge.plugins.requestPluginUi(entry.pluginId, entry.contributionId)
        AppActionKind.SleepTimer -> openDialog(AppDialog.SleepTimer)
        AppActionKind.DesktopLyric -> bridge.settings.setValue(
            "desktopLyricEnabled",
            !bridge.settings.state.value.bool("desktopLyricEnabled"),
        )
        // Also when signed out: the account page lists every installed source.
        AppActionKind.Account -> replacePage(RouteType.Account)
        AppActionKind.Settings -> replacePage(RouteType.Settings)
    }
}
