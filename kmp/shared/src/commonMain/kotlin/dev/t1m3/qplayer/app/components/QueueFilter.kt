package dev.t1m3.qplayer.app.components

import dev.t1m3.qplayer.app.bridge.SongItem

internal data class FilteredSongs(
    val songs: List<SongItem>,
    val originalIndices: List<Int>,
)

/** Filter songs by title/artist/album while preserving indices into the source list. */
internal fun filterIndexedSongs(songs: List<SongItem>, query: String): FilteredSongs {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return FilteredSongs(songs, List(songs.size) { it })
    val items = ArrayList<SongItem>()
    val indices = ArrayList<Int>()
    songs.forEachIndexed { index, song ->
        if (song.title.lowercase().contains(needle)
            || song.artist.lowercase().contains(needle)
            || song.album.lowercase().contains(needle)
        ) {
            items += song
            indices += index
        }
    }
    return FilteredSongs(items, indices)
}
