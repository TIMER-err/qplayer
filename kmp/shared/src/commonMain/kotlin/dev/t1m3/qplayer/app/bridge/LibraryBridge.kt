package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** `PlayerController.librarySortMode` values. */
object LibrarySortMode {
    const val SOURCE = "source"

    /** User order; enables drag reordering of [LibraryState.myPlaylists]. */
    const val CUSTOM = "custom"
}

/**
 * The library ("我的") page: the user's online playlists and the local playlists.
 *
 * Both online lists are kept because the song menu needs each separately: legacy numeric
 * songs are added to owned [neteasePlaylists], media songs to [mutable][PlaylistItem.mutable]
 * [sourcePlaylists] with the same provider prefix.
 *
 * @property sourceContentActive `sourceContentActive`.
 * @property neteasePlaylists `myPlaylists` (NeteasePlaylist).
 * @property sourcePlaylists `sourceMyPlaylists` (Playlist). [LibraryBridge.moveMyPlaylist] indexes this list.
 * @property playlistCount `playlistCount` (also shown on the account page).
 * @property sortMode one of [LibrarySortMode] (`librarySortMode`).
 * @property localPlaylists `localPlaylists` (Playlist); [LibraryBridge.moveLocalPlaylistCard] indexes it.
 * @property localPlaylistCount `localPlaylistCount`.
 * @property playlistTransferAvailable import/export of local playlists is available (`playlistTransferAvailable`).
 */
data class LibraryState(
    val sourceContentActive: Boolean = false,
    val neteasePlaylists: List<PlaylistItem> = emptyList(),
    val sourcePlaylists: List<PlaylistItem> = emptyList(),
    val playlistCount: Int = 0,
    val sortMode: String = LibrarySortMode.SOURCE,
    val localPlaylists: List<PlaylistItem> = emptyList(),
    val localPlaylistCount: Int = 0,
    val playlistTransferAvailable: Boolean = false,
    val savedAlbumsProviderId: String = "",
    val savedAlbums: List<AlbumItem> = emptyList(),
    val savedAlbumsLoading: Boolean = false,
    val savedAlbumsFailed: Boolean = false,
    val savedAlbumsHasMore: Boolean = false,
) {
    /**
     * The "mine" tab list, as LibraryPage chose it: [sourcePlaylists] when
     * [sourceContentActive] or it is non-empty, else [neteasePlaylists].
     */
    val myPlaylists: List<PlaylistItem>
        get() = if (sourceContentActive || sourcePlaylists.isNotEmpty()) sourcePlaylists else neteasePlaylists
}

interface LibraryBridge {
    val state: StateFlow<LibraryState>

    fun loadMyPlaylists()
    fun loadSavedAlbums(append: Boolean = false)

    /** Replaces the queue with a playlist (card menu "play now"). */
    fun playMediaPlaylist(mediaId: String)

    /** @param providerId a [SourceAccountRow.providerId] that can create playlists */
    fun createPlaylist(name: String, providerId: String)

    /** Deletes a legacy NetEase playlist. */
    fun deletePlaylist(playlistId: Long)
    fun deleteMediaPlaylist(playlistMediaId: String)
    fun moveMyPlaylist(from: Int, to: Int)

    /** @param mode one of [LibrarySortMode] */
    fun setLibrarySortMode(mode: String)
    fun setMediaPlaylistSubscribed(mediaId: String, subscribed: Boolean)

    /** Copies a legacy NetEase playlist link; canonical ids use [SongActionsBridge.shareMedia]. */
    fun copyPlaylistLink(playlistId: Long)

    fun createLocalPlaylist(name: String)
    fun deleteLocalPlaylist(playlistId: String)
    fun moveLocalPlaylistCard(from: Int, to: Int)
    fun requestLocalPlaylistImport()

    /** Whether local playlist [playlistId] follows source playlist [sourcePlaylistId]. */
    suspend fun isSourcePlaylistFollowed(playlistId: String, sourcePlaylistId: String): Boolean
    fun followSourcePlaylist(playlistId: String, sourcePlaylistId: String)
    fun unfollowSourcePlaylist(playlistId: String, sourcePlaylistId: String)
    fun followSourcePlaylistInNewLocalPlaylist(sourcePlaylistId: String)
}
