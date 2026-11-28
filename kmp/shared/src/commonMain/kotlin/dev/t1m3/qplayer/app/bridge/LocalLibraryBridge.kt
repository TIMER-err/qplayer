package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/**
 * Device library, downloaded (cached) songs and playback history.
 *
 * @property tracks the scanned library in scan order (`tracks`, Track). [LocalLibraryBridge.play] indexes it.
 * @property libraryCount `libraryCount`.
 * @property cachedSongs `cachedSongs` (Track); [LocalLibraryBridge.playCachedSong] indexes it.
 * @property historyTracks `playbackHistoryTracks` (Track).
 */
data class LocalLibraryState(
    val tracks: List<SongItem> = emptyList(),
    val libraryCount: Int = 0,
    val cachedSongs: List<SongItem> = emptyList(),
    val historyTracks: List<SongItem> = emptyList(),
)

interface LocalLibraryBridge {
    val state: StateFlow<LocalLibraryState>

    /** Plays [LocalLibraryState.tracks] from [index] (an index into the scan order, not a sorted view). */
    fun play(index: Int)
    fun refreshCachedSongs()
    fun playCachedSong(index: Int)
    fun loadPlaybackHistory()

    /** @param canonicalId the history row's [SongItem.mediaId] */
    fun playHistoryTrack(canonicalId: String)
}
