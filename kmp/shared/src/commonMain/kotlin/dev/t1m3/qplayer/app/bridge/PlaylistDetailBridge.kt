package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/**
 * The online playlist detail page. Which playlist is open is
 * [NavigationState.openSourcePlaylistId] / [NavigationState.openPlaylistId].
 *
 * @property tracks `sourcePlaylistTracks` (Song) while `openSourcePlaylistId` is non-empty, else
 *   `playlistTracks` (NeteaseSong). [PlaylistDetailBridge.playPlaylistTrack] and
 *   [PlaylistDetailBridge.moveSourcePlaylistTrack] index this list; the core makes the same choice.
 * @property title / coverPath `playlistTitle` / `playlistCoverPath`.
 * @property loading `playlistLoading`.
 * @property offline every track is cached; rows show the offline badge (`playlistOffline`).
 * @property subscribed / owned / deletable `playlistSubscribed` / `playlistOwned` / `playlistDeletable`.
 * @property coverAvailable the source can change this playlist's cover (`sourcePlaylistCoverAvailable`).
 * @property reorderable the source accepts track reordering (`sourcePlaylistReorderable`).
 * @property intelligenceLoading heart mode is starting (`intelligenceLoading`).
 * @property canMutate `canMutateMediaPlaylist(openSourcePlaylistId)`, recomputed whenever
 *   `sourceAccounts` or the open playlist changes.
 * @property canHeart `canHeartMediaPlaylist(openSourcePlaylistId)`, recomputed likewise.
 * @property providerLoggedIn `providerLoggedIn(<prefix of openSourcePlaylistId before ':'>)`, recomputed likewise.
 */
data class PlaylistDetailState(
    val tracks: List<SongItem> = emptyList(),
    val title: String = "",
    val coverPath: String = "",
    val loading: Boolean = false,
    val offline: Boolean = false,
    val subscribed: Boolean = false,
    val owned: Boolean = false,
    val deletable: Boolean = false,
    val coverAvailable: Boolean = false,
    val reorderable: Boolean = false,
    val intelligenceLoading: Boolean = false,
    val canMutate: Boolean = false,
    val canHeart: Boolean = false,
    val providerLoggedIn: Boolean = false,
)

interface PlaylistDetailBridge {
    val state: StateFlow<PlaylistDetailState>

    /** Plays [PlaylistDetailState.tracks] from [index]. */
    fun playPlaylistTrack(index: Int)

    /** Heart mode for a legacy NetEase playlist. */
    fun startIntelligenceMode(playlistId: Long)
    fun startMediaIntelligenceMode(playlistMediaId: String)
    fun togglePlaylistSubscribe()

    /** Picks a new cover for the open playlist. */
    fun pickPlaylistCover()

    /** Exports the open playlist's current songs as a `.qpl.json` file. */
    fun exportPlaylist()

    /** Moves a row during a drag; [commitSourcePlaylistOrder] sends the final order. */
    fun moveSourcePlaylistTrack(from: Int, to: Int)
    fun commitSourcePlaylistOrder()

    /** @param idsText selected [SongItem.key]s joined by "\n" */
    fun removeMediaManyFromCurrentPlaylist(idsText: String)
}
