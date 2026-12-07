package dev.t1m3.qplayer.app.bridge

import androidx.compose.runtime.Immutable

/**
 * The UI's only view of the player core. Platforms implement it over their core;
 * Android and desktop wrap the JVM `PlayerController` and `SettingsCore`.
 *
 * Each domain publishes one `StateFlow` of an immutable snapshot; equal snapshots are not
 * re-emitted. Actions are fire-and-forget: the implementation runs them on the core's owner
 * thread. Boolean queries the old UI made imperatively are `suspend` and return the answer.
 */
@Immutable
interface PlayerBridge {
    val playback: PlaybackBridge
    val lyrics: LyricsBridge
    val navigation: NavigationBridge
    val home: HomeBridge
    val search: SearchBridge
    val library: LibraryBridge
    val playlistDetail: PlaylistDetailBridge
    val localPlaylist: LocalPlaylistBridge
    val artistAlbum: ArtistAlbumBridge
    val localLibrary: LocalLibraryBridge
    val songActions: SongActionsBridge
    val account: AccountBridge
    val plugins: PluginsBridge
    val system: SystemBridge
    val settings: SettingsBridge

    /** The desktop floating-lyrics window; null on platforms without one. */
    val desktopLyric: DesktopLyricBridge?

    /**
     * Localized text for an i18n key from the core's language files, with `{0}`, `{1}`, ...
     * replaced by [args] in order (the core's `I18n.t`).
     */
    fun text(key: String, vararg args: Any): String
}
