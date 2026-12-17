package dev.t1m3.qplayer.app.shell

import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.Dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge

/** Full-screen drill-in routes of the QML shell's `navigationStack` (`Main.qml`). */
enum class RouteType(val id: String) {
    Detail("detail"),
    LocalPlaylist("localPlaylist"),
    Artist("artist"),
    Album("album"),
    Recent("recent"),
    Settings("settings"),
    Account("account"),
    PluginSettings("pluginSettings"),
    CachedSongs("cachedSongs"),
    DownloadManager("downloadManager"),
    AiDj("aiDj"),
    Lyrics("lyrics"),
}

/** Root tabs, by identity; their index depends on the `showLocalTab` setting. */
enum class RootTab { Home, Search, Local, Library }

/** App-level dialogs the shell owns and opens on request (`Main.qml`'s dialog set). */
enum class AppDialog { Login, Volume, SleepTimer }

/**
 * What a page needs from the shell, the Compose counterpart of the QML `app` /
 * `pageManager` object every page received. Pages call these instead of owning
 * navigation; the shell runs transitions, back handling and the route stack.
 */
@Stable
interface PageHost {
    val bridge: PlayerBridge

    /** Trailing scroll padding: every page extends behind the MiniPlayer and pads by this. */
    val bottomContentInset: Dp

    /** Window insets in dp (status/title bar on top, navigation/gesture area at the bottom). */
    val topInset: Dp
    val bottomInset: Dp

    /** True from `Ui.compactMax` (600 dp) up: rail instead of bottom bar. */
    val wide: Boolean

    /** Drill in on top of the current route (`pushPage`). */
    fun pushPage(type: RouteType, entityId: String = "")

    /** Make [type] the only route (`replacePage`), for destinations opened from app chrome. */
    fun replacePage(type: RouteType, entityId: String = "")

    /** Leave the top route (`popPage`). */
    fun popPage()

    /** Switch root tab, dropping every route (`switchTo`). */
    fun switchTo(tab: RootTab)

    fun openQueue()

    fun openDialog(dialog: AppDialog)

    /** In-app toast (`NoticeStack.show`). */
    fun showToast(message: String)

    /** Shows the full-window debug log (`SettingsPage.openDebugLog` → `app.showLog = true`). */
    fun openDebugLog()

    /**
     * The lyric page is at least partly on screen (`player.lyricSlide > 0.001`); the
     * song-artist dialog and the main notices wait until it has slid away.
     */
    val lyricPageShown: Boolean
}
