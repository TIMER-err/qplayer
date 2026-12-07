package dev.t1m3.qplayer.app.bridge

import androidx.compose.runtime.Immutable

/*
 * Immutable list items the UI reads, mirroring the core's Java POJOs.
 *
 * Every song-like row (Track, NeteaseSong, Song, SearchRow) is one [SongItem], because the
 * old UI rendered all four through the same VirtualSongList/SongRow/SongContextMenu and read
 * them through the same duck-typed fields. Likewise Playlist + NeteasePlaylist are one
 * [PlaylistItem], Album + NeteaseAlbum one [AlbumItem], Artist + NeteaseArtist one [ArtistItem].
 * Each KDoc names the Java field that feeds every property. Nullable Java strings arrive as "".
 */

/** How a [SongItem] is addressed by the song menu, likes, caches and playlists. */
enum class SongKind {
    /** A file on this device; addressed by [SongItem.filePath]. */
    LocalFile,

    /** A provider song; addressed by its canonical [SongItem.mediaId] (`<provider>:song:<native>`). */
    Media,

    /** A legacy numeric NetEase song; addressed by [SongItem.songId]. */
    NeteaseSong,

    /** Nothing to address: no menu, no like button. */
    None,
}

/**
 * One song row.
 *
 * Fed by `model.Track` (queue, local library, cache, history, local playlists),
 * `netease.dto.NeteaseSong` (NetEase recommendations, playlist/artist/album tracks),
 * `media.Song` (source-plugin recommendations, playlist/artist/album tracks) and
 * `bridge.SearchRow` (search results).
 *
 * @property key row identity, exactly VirtualSongList's `rowId`: [mediaId] when non-empty, else the
 *   Java `id` as text (NeteaseSong.id, SearchRow.id), else [filePath]. Track has no `id`, so a Track
 *   key is `mediaId` or `filePath`. Compared with [PlaybackState.currentMediaId] for highlighting,
 *   used for likes, download quality and multi-select (`idsText` = selected keys joined by "\n").
 * @property mediaId canonical media id or "": Track.mediaId, Song.id, SearchRow.mediaId; "" for NeteaseSong.
 * @property songId legacy numeric NetEase id or 0: NeteaseSong.id, SearchRow.id, Track.neteaseId; 0 for Song.
 * @property filePath local file path or "": Track.filePath, SearchRow.filePath.
 * @property customId Track.customId / SearchRow.customId, else "".
 * @property title Track.title; NeteaseSong.name; Song.name (Song.title when name is empty); SearchRow.name.
 * @property artist display artist line (`artist` on every source).
 * @property artistId numeric artist id or 0 (Track/NeteaseSong/SearchRow.artistId).
 * @property artistMediaId canonical artist id or "" (Track/Song/SearchRow.artistMediaId).
 * @property artistIdsCsv all credited artist ids, comma separated (`artistIdsCsv`).
 * @property artistNamesCsv all credited artist names, comma separated (`artistNamesCsv`).
 * @property album album name: Track.album, NeteaseSong.album, Song.album.name; "" for SearchRow.
 * @property albumId album id as text: NeteaseSong.albumId (0 → ""), Song.album.id; "" otherwise.
 * @property durationMs `durationMs`; 0 for SearchRow.
 * @property coverUrl remote cover: Track/NeteaseSong.coverUrl, Song.coverUrl (else artworkUrl); "" for SearchRow.
 * @property coverThumbPath local cover thumbnail path (`coverThumbPath`), "" when none.
 * @property cachedOffline NeteaseSong/Song.cachedOffline (offline badge); false otherwise.
 * @property trial Track/Song.trial.
 * @property playable Song.playable; true for the other sources.
 * @property restricted Song.restricted.
 * @property fee NeteaseSong.fee.
 * @property searchKind SearchRow.kind, "" otherwise.
 * @property kindLabel SearchRow.kindLabel: the row's source badge text, "" otherwise.
 * @property providerId SearchRow.providerId, "" otherwise.
 * @property menuEnabled SearchRow.menuEnabled; true for the other sources. Lists built with
 *   `menuEligibilityFromModel` offer the song menu only when this is true.
 */
@Immutable
data class SongItem(
    val key: String,
    val mediaId: String = "",
    val songId: Long = 0L,
    val filePath: String = "",
    val customId: String = "",
    val title: String = "",
    val artist: String = "",
    val artistId: Long = 0L,
    val artistMediaId: String = "",
    val artistIdsCsv: String = "",
    val artistNamesCsv: String = "",
    val album: String = "",
    val albumId: String = "",
    val durationMs: Long = 0L,
    val coverUrl: String = "",
    val coverThumbPath: String = "",
    val cachedOffline: Boolean = false,
    val trial: Boolean = false,
    val playable: Boolean = true,
    val restricted: Boolean = false,
    val fee: Boolean = false,
    val searchKind: String = "",
    val kindLabel: String = "",
    val providerId: String = "",
    val menuEnabled: Boolean = true,
) {
    /** The song menu's branch, in SongContextMenu's order: file path, then `:` media id, then numeric id. */
    val kind: SongKind
        get() = when {
            filePath.isNotEmpty() -> SongKind.LocalFile
            mediaId.contains(':') -> SongKind.Media
            songId != 0L -> SongKind.NeteaseSong
            else -> SongKind.None
        }

    /** Artist link target as SongRow resolved it: [artistMediaId], else [artistId] as text, else "". */
    val artistLinkId: String
        get() = artistMediaId.ifEmpty { if (artistId != 0L) artistId.toString() else "" }

    /** Cover source as CoverImage resolved it: [coverThumbPath], else [coverUrl]. */
    val cover: String
        get() = coverThumbPath.ifEmpty { coverUrl }
}

/**
 * One playlist card or row.
 *
 * Fed by `media.Playlist` (source playlists, local playlists, search results) and
 * `netease.dto.NeteasePlaylist` (legacy NetEase lists).
 *
 * @property id Playlist.id (canonical, e.g. `netease:playlist:1`, `local:playlist:<uuid>`), or
 *   NeteasePlaylist.id as decimal text. An id without `:` is a legacy numeric NetEase playlist and
 *   goes to the `Long` overloads (`copyPlaylistLink`, `deletePlaylist`, `addToPlaylist`).
 * @property coverUrl Playlist.coverUrl (else artworkUrl), NeteasePlaylist.coverUrl.
 * @property artworkUrl Playlist.artworkUrl, "" for NeteasePlaylist.
 * @property sourceName Playlist.sourceName; "" for NeteasePlaylist.
 * @property ownerId Playlist.owner.id; NeteasePlaylist.creatorUid as text (0 → "").
 * @property ownerName Playlist.owner.name; NeteasePlaylist.creatorNickname.
 * @property mutable Playlist.mutable; false for NeteasePlaylist (the QML read `owned` there instead).
 * @property deletable Playlist.deletable; false for NeteasePlaylist (the QML read an undefined field).
 */
@Immutable
data class PlaylistItem(
    val id: String,
    val name: String = "",
    val description: String = "",
    val coverUrl: String = "",
    val coverThumbPath: String = "",
    val artworkUrl: String = "",
    val sourceName: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val trackCount: Long = 0L,
    val playCount: Long = 0L,
    val subscribed: Boolean = false,
    val owned: Boolean = false,
    val mutable: Boolean = false,
    val deletable: Boolean = false,
) {
    /** Cover source as CoverImage resolved it: [coverThumbPath], else [coverUrl]. */
    val cover: String
        get() = coverThumbPath.ifEmpty { coverUrl }
}

/**
 * One album card. Fed by `media.Album` and `netease.dto.NeteaseAlbum`.
 *
 * @property id Album.id, or NeteaseAlbum.id as decimal text; passed to `openMediaAlbum`.
 * @property coverUrl Album.coverUrl (else artworkUrl), NeteaseAlbum.coverUrl.
 * @property artistId Album.artistMediaId, or NeteaseAlbum.artistId as text (0 → "").
 * @property publishTimeMs Album.publishTimeMs, NeteaseAlbum.publishTime.
 */
@Immutable
data class AlbumItem(
    val id: String,
    val name: String = "",
    val coverUrl: String = "",
    val coverThumbPath: String = "",
    val artistName: String = "",
    val artistId: String = "",
    val publishTimeMs: Long = 0L,
    val description: String = "",
    val trackCount: Int = 0,
) {
    val cover: String
        get() = coverThumbPath.ifEmpty { coverUrl }
}

/**
 * One artist card. Fed by `media.Artist` and `netease.dto.NeteaseArtist`.
 *
 * @property id Artist.id, or NeteaseArtist.id as decimal text; passed to `openMediaArtist`.
 * @property coverUrl Artist.coverUrl (else artworkUrl), NeteaseArtist.coverUrl.
 * @property description Artist.description, NeteaseArtist.briefDesc.
 * @property albumCount Artist.albumCount, NeteaseArtist.albumSize.
 * @property songCount Artist.songCount, NeteaseArtist.musicSize (ArtistCard showed `songCount || musicSize`).
 */
@Immutable
data class ArtistItem(
    val id: String,
    val name: String = "",
    val coverUrl: String = "",
    val coverThumbPath: String = "",
    val description: String = "",
    val albumCount: Int = 0,
    val songCount: Int = 0,
) {
    val cover: String
        get() = coverThumbPath.ifEmpty { coverUrl }
}

/**
 * One credited artist in the song-artist picker. Mirrors `NeteaseSong.ArtistRef`.
 * Tapping opens `openMediaArtist(mediaId)` when [mediaId] is set, else `openArtist(id)`.
 */
@Immutable
data class ArtistRef(
    val id: Long = 0L,
    val mediaId: String = "",
    val name: String = "",
    val coverUrl: String = "",
    val coverThumbPath: String = "",
) {
    val cover: String
        get() = coverThumbPath.ifEmpty { coverUrl }
}

/**
 * A source-supplied home section. Mirrors `media.HomeSection`: its cards are
 * `HomeState.sectionPlaylists[start until start + count]`.
 */
@Immutable
data class HomeSection(
    val title: String = "",
    val start: Int = 0,
    val count: Int = 0,
)

/** An installed source plugin. Mirrors `plugin.PluginRow`. */
@Immutable
data class PluginRow(
    val id: String = "",
    val name: String = "",
    val version: String = "",
    val enabled: Boolean = false,
    val primary: Boolean = false,
    val signed: Boolean = false,
    val permissions: String = "",
)

/** One source account. Mirrors `plugin.SourceAccountRow`. */
@Immutable
data class SourceAccountRow(
    val providerId: String = "",
    val sourceName: String = "",
    val primary: Boolean = false,
    val loggedIn: Boolean = false,
    val accountError: Boolean = false,
    val canCreatePlaylist: Boolean = false,
    val displayName: String = "",
    val avatarUrl: String = "",
    val membershipTier: Int = 0,
    val level: Int = 0,
    val signature: String = "",
)

/** One plugin in the online catalog. Mirrors `plugin.PluginCatalogEntry`. */
@Immutable
data class PluginCatalogEntry(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val version: String = "",
    val minHostVersion: String = "",
    val homepage: String = "",
    val downloadUrl: String = "",
    val publisherKey: String = "",
    val installed: Boolean = false,
    val installedVersion: String = "",
    val updateAvailable: Boolean = false,
)

/**
 * A UI entry point a plugin contributes. Mirrors `plugin.PluginUiContributionRow`.
 * [placement] is `"settings"` (plugin settings page) or a player placement (AppActions).
 * [icon] is a Material Symbols name.
 */
@Immutable
data class PluginUiContributionRow(
    val pluginId: String = "",
    val pluginName: String = "",
    val id: String = "",
    val placement: String = "",
    val label: String = "",
    val icon: String = "extension",
)

/** A source playlist a local playlist follows. Mirrors `playlist.PlaylistSubscription`. */
@Immutable
data class PlaylistSubscription(
    val sourcePlaylistId: String = "",
    val provider: String = "",
    val name: String = "",
    val providerName: String = "",
    val artworkUrl: String = "",
    val lastSyncedAtMs: Long = 0L,
    val trackCount: Int = 0,
    val lastError: String = "",
)

/** One login method a source plugin offers. Mirrors `media.LoginMethod`. */
@Immutable
data class LoginMethod(
    val id: String = "",
    val type: String = "",
    val label: String = "",
    val instructions: String = "",
    val webUrl: String = "",
    val cookieUrl: String = "",
    val credentialCookieName: String = "",
    val appLabel: String = "",
)

/**
 * A stored setting value. SettingsCore stores Boolean (switch), Integer (stepper, slider,
 * segmented, radio, dropdown) and String (text, path, color, host defaults such as `musicFolder`).
 */
@Immutable
sealed interface SettingValue {
    data class Bool(val value: Boolean) : SettingValue
    data class Integer(val value: Int) : SettingValue
    data class Text(val value: String) : SettingValue
}

/** One settings card: consecutive rows sharing a group id. Mirrors `settings.SettingGroup`. */
@Immutable
data class SettingGroup(
    val id: String,
    val rows: List<SettingSpec>,
)

/**
 * One settings row. Mirrors `settings.SettingSpec` field for field.
 *
 * @property type one of the TYPE_* constants; anything else renders as an action row.
 * @property title i18n key, except the literal "QPlayer" of the about row.
 * @property def default value; null for action rows.
 */
@Immutable
data class SettingSpec(
    val key: String,
    val type: String,
    val category: String,
    val group: String,
    val title: String,
    val desc: String = "",
    val def: SettingValue? = null,
    val min: Int = 0,
    val max: Int = 0,
    val step: Int = 1,
    val scale: Int = 1,
    val unit: String = "",
    val dots: Boolean = false,
    val options: List<String> = emptyList(),
    val hint: String = "",
    val button: String = "",
    val action: String = "",
    val provider: String = "",
    val dependsOn: String = "",
    val platform: String = "",
    val icon: String = "",
    val buttonType: String = "",
    val inlineProvider: Boolean = false,
    val accessory: String = "",
    val hidden: Boolean = false,
) {
    companion object {
        const val TYPE_SWITCH = "switch"
        const val TYPE_STEPPER = "stepper"
        const val TYPE_SLIDER = "slider"
        const val TYPE_SEGMENTED = "segmented"
        const val TYPE_TEXT = "text"
        const val TYPE_PATH = "path"
        const val TYPE_RADIO = "radio"
        const val TYPE_DROPDOWN = "dropdown"
        const val TYPE_COLOR = "color"
        const val TYPE_ACTION = "action"
    }
}
