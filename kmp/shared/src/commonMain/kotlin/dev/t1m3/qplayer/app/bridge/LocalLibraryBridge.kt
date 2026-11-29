package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/**
 * Device library, downloaded (cached) songs and playback history.
 *
 * @property tracks the scanned library in scan order (`tracks`, Track).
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

    /** Starts at [index] in the displayed selection and queues that selection in its shown order. */
    fun playSelection(tracks: List<SongItem>, index: Int)
    fun refreshCachedSongs()
    fun playCachedSong(index: Int)
    fun loadPlaybackHistory()

    /** @param canonicalId the history row's [SongItem.mediaId] */
    fun playHistoryTrack(canonicalId: String)
}
