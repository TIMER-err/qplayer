package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/**
 * The artist page. Which artist is open is [NavigationState.openSourceArtistId] / [NavigationState.openArtistId].
 *
 * @property name / coverPath / briefDesc `artistName` / `artistCoverPath` / `artistBriefDesc`.
 * @property loading `artistLoading`.
 * @property songs `sourceArtistSongs` (Song) while `openSourceArtistId` is non-empty, else
 *   `artistSongs` (NeteaseSong). [ArtistAlbumBridge.playArtistSong] indexes this list; the core
 *   makes the same choice.
 * @property albums `sourceArtistAlbums` (Album) while `openSourceArtistId` is non-empty, else
 *   `artistAlbums` (NeteaseAlbum).
 */
data class ArtistDetailState(
    val name: String = "",
    val coverPath: String = "",
    val briefDesc: String = "",
    val loading: Boolean = false,
    val songs: List<SongItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val allSongs: List<SongItem> = emptyList(),
    val supportsAllSongs: Boolean = false,
    val totalSongCount: Int = 0,
    val songsHasMore: Boolean = false,
    val songsLoadingMore: Boolean = false,
)

/**
 * The album page. Which album is open is [NavigationState.openSourceAlbumId] / [NavigationState.openAlbumId].
 *
 * @property name / coverPath / artistName `albumName` / `albumCoverPath` / `albumArtistName`.
 * @property artistId legacy artist id, 0 when none (`albumArtistId`).
 * @property artistMediaId canonical artist id, "" when none (`albumArtistMediaId`).
 * @property publishYear `albumPublishYear`, "" when unknown.
 * @property loading `albumLoading`.
 * @property tracks `sourceAlbumTracks` (Song) while `openSourceAlbumId` is non-empty, else
 *   `albumTracks` (NeteaseSong). [ArtistAlbumBridge.playAlbumTrack] indexes this list; the core
 *   makes the same choice.
 */
data class AlbumDetailState(
    val name: String = "",
    val coverPath: String = "",
    val artistName: String = "",
    val artistId: Long = 0L,
    val artistMediaId: String = "",
    val publishYear: String = "",
    val loading: Boolean = false,
    val tracks: List<SongItem> = emptyList(),
    val canDownload: Boolean = false,
    val downloading: Boolean = false,
    val subscribed: Boolean = false,
    val subscriptionAvailable: Boolean = false,
    val subscriptionEnabled: Boolean = false,
)

data class ArtistAlbumState(
    val artist: ArtistDetailState = ArtistDetailState(),
    val album: AlbumDetailState = AlbumDetailState(),
)

interface ArtistAlbumBridge {
    val state: StateFlow<ArtistAlbumState>

    /** Plays [ArtistDetailState.songs] from [index]. */
    fun playArtistSong(index: Int)

    fun playArtistAllSong(index: Int)

    /** Loads the next page of tracks for the open plugin artist. */
    fun loadMoreArtistSongs()

    /** Plays [AlbumDetailState.tracks] from [index]. */
    fun playAlbumTrack(index: Int)
    fun downloadAlbum()
    fun toggleAlbumSubscription()
}
