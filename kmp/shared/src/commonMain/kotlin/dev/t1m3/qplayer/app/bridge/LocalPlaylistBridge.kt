package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** `LocalPlaylist` sort fields (`localPlaylistSortField`). */
object LocalPlaylistSort {
    /** User order (`LocalPlaylist.SORT_CUSTOM`). */
    const val CUSTOM = ""
    const val TITLE = "title"
    const val ARTIST = "artist"
    const val DURATION = "duration"
    const val ADDED = "added"
    const val SOURCE = "source"
}

/**
 * The local playlist page. Which playlist is open is [NavigationState.openLocalPlaylistId].
 *
 * @property title / cover `localPlaylistTitle` / `localPlaylistCover`.
 * @property customCover the cover was picked by the user (`localPlaylistCustomCover`).
 * @property tracks `localPlaylistTracks` (Track); index-based actions index this list.
 * @property subscriptions followed source playlists (`localPlaylistSubscriptions`).
 * @property syncing `localPlaylistSyncing`.
 * @property sortField one of [LocalPlaylistSort] (`localPlaylistSortField`).
 * @property sortDescending `localPlaylistSortDescending`.
 * @property reorderable `localPlaylistReorderable`.
 */
data class LocalPlaylistState(
    val title: String = "",
    val cover: String = "",
    val customCover: Boolean = false,
    val tracks: List<SongItem> = emptyList(),
    val subscriptions: List<PlaylistSubscription> = emptyList(),
    val syncing: Boolean = false,
    val sortField: String = LocalPlaylistSort.CUSTOM,
    val sortDescending: Boolean = false,
    val reorderable: Boolean = false,
)

/** Deletion and unfollowing live in [LibraryBridge]; import/export availability in [LibraryState]. */
interface LocalPlaylistBridge {
    val state: StateFlow<LocalPlaylistState>

    fun renameLocalPlaylist(playlistId: String, name: String)
    fun playLocalPlaylist(playlistId: String)
    fun playLocalPlaylistIndex(playlistId: String, index: Int)
    fun removeFromLocalPlaylistAt(playlistId: String, index: Int)

    /** @param idsText selected [SongItem.key]s joined by "\n" */
    fun removeMediaManyFromLocalPlaylist(playlistId: String, idsText: String)

    /** @param field one of [LocalPlaylistSort] */
    fun setLocalPlaylistSort(playlistId: String, field: String, descending: Boolean)

    /** Moves a row during a drag; [commitLocalPlaylistOrder] persists the final order. */
    fun moveLocalPlaylistTrack(playlistId: String, from: Int, to: Int)
    fun commitLocalPlaylistOrder(playlistId: String)

    /** Re-syncs the followed sources. */
    fun refreshLocalPlaylist(playlistId: String)
    fun pickLocalPlaylistCover(playlistId: String)
    fun clearLocalPlaylistCover(playlistId: String)
    fun requestLocalPlaylistExport(playlistId: String)
}
