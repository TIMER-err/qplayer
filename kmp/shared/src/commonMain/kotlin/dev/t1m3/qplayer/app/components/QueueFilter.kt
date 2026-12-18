package dev.t1m3.qplayer.app.components

import dev.t1m3.qplayer.app.bridge.SongItem

internal data class FilteredSongs(
    val songs: List<SongItem>,
    val originalIndices: List<Int>,
)

/** A blank query leaves the source list unchanged and needs no index mapping. */
internal fun filterIndexedSongs(songs: List<SongItem>, query: String): FilteredSongs? {
    val needle = query.trim()
    if (needle.isEmpty()) return null
    val items = ArrayList<SongItem>()
    val indices = ArrayList<Int>()
    songs.forEachIndexed { index, song ->
        if (song.title.contains(needle, ignoreCase = true)
            || song.artist.contains(needle, ignoreCase = true)
            || song.album.contains(needle, ignoreCase = true)
        ) {
            items += song
            indices += index
        }
    }
    return FilteredSongs(items, indices)
}
