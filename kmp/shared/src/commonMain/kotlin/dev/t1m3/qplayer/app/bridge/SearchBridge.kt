package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** `PlayerController.searchMode` values. */
object SearchMode {
    const val SONG = "song"
    const val ALBUM = "album"
    const val ARTIST = "artist"
    const val PLAYLIST = "playlist"
}

/**
 * The search page.
 *
 * @property mode one of [SearchMode] (`searchMode`).
 * @property loading / hasMore `searchLoading` / `searchHasMore`.
 * @property rows song results, providers first then local files (`searchRows`, SearchRow → [SongItem]).
 * @property albums `sourceSearchAlbumResults` (Album) when `sourceContentActive`, else
 *   `searchAlbumResults` (NeteaseAlbum).
 * @property artists `sourceSearchArtistResults` (Artist) when `sourceContentActive`, else
 *   `searchArtistResults` (NeteaseArtist).
 * @property playlists `searchPlaylistResults` (Playlist).
 * @property playlistPageRevision bumped when a playlist results page lands (`searchPlaylistPageRevision`).
 * @property hotSearches / history keyword lists (`hotSearches` / `searchHistory`).
 */
data class SearchState(
    val mode: String = SearchMode.SONG,
    val loading: Boolean = false,
    val hasMore: Boolean = false,
    val rows: List<SongItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val artists: List<ArtistItem> = emptyList(),
    val playlists: List<PlaylistItem> = emptyList(),
    val playlistPageRevision: Long = 0L,
    val hotSearches: List<String> = emptyList(),
    val history: List<String> = emptyList(),
)

interface SearchBridge {
    val state: StateFlow<SearchState>

    /** Song search (providers); the page also calls [searchLocal] with the same keyword. */
    fun search(keyword: String)
    fun searchAlbums(keyword: String)
    fun searchArtists(keyword: String)
    fun searchPlaylists(keyword: String)
    fun searchLocal(keyword: String)

    /** Called on every query edit, before the debounce. */
    fun prepareSearch(keyword: String)
    fun loadMoreSearch()

    /** Plays the displayed song if it is still in the results. */
    fun playSearchRow(song: SongItem)

    /** @param mode one of [SearchMode] */
    fun setSearchMode(mode: String)
    fun loadHotSearches()
    fun addSearchHistory(keyword: String)
    fun removeSearchHistory(index: Int)
    fun clearSearchHistory()
}
