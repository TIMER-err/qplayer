package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.HomeBridge
import dev.t1m3.qplayer.app.bridge.HomeState
import dev.t1m3.qplayer.app.bridge.SearchBridge
import dev.t1m3.qplayer.app.bridge.SearchMode
import dev.t1m3.qplayer.app.bridge.SearchState
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.bridge.SearchRow
import dev.t1m3.qplayer.media.Album
import dev.t1m3.qplayer.media.Artist
import dev.t1m3.qplayer.media.Playlist
import dev.t1m3.qplayer.media.Song
import dev.t1m3.qplayer.netease.dto.NeteaseAlbum
import dev.t1m3.qplayer.netease.dto.NeteaseArtist
import dev.t1m3.qplayer.netease.dto.NeteasePlaylist
import dev.t1m3.qplayer.netease.dto.NeteaseSong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import dev.t1m3.qplayer.media.HomeSection as CoreHomeSection

/** [HomeBridge]: one list per slot, chosen by `sourceContentActive` as the core's index actions choose. */
internal class ControllerHomeBridge(private val core: ControllerBridge) : HomeBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(HomeState())
    override val state: StateFlow<HomeState> = mutable.asStateFlow()
    private val sourceSongs = ListMapper(Song::toSongItem)
    private val neteaseSongs = ListMapper(NeteaseSong::toSongItem)
    private val sourcePlaylists = ListMapper(Playlist::toItem)
    private val neteasePlaylists = ListMapper(NeteasePlaylist::toItem)
    private val sections = ListMapper(CoreHomeSection::toItem)
    private val sectionPlaylists = ListMapper(Playlist::toItem)

    /** Owner thread, under the controller lock. */
    fun publish() {
        val sourceActive = c.sourceContentActive.peek() == true
        mutable.value = HomeState(
            sourceContentActive = sourceActive,
            songs = if (sourceActive) sourceSongs.map(c.sourceRecommendations.peek())
            else neteaseSongs.map(c.recommendations.peek()),
            playlists = if (sourceActive) sourcePlaylists.map(c.sourceRecommendPlaylists.peek())
            else neteasePlaylists.map(c.recommendPlaylists.peek()),
            sections = if (sourceActive) sections.map(c.sourceHomeSections.peek()) else emptyList(),
            sectionPlaylists = sectionPlaylists.map(c.sourceSectionPlaylists.peek()),
            loading = c.homeLoading.peek() == true,
        )
    }

    override fun loadHome() = core.act { c.loadHome() }
    override fun playRecommendation(index: Int) = core.act { c.playRecommendation(index) }
}

/** [SearchBridge]: album/artist results chosen by `sourceContentActive`, as SearchPage did. */
internal class ControllerSearchBridge(private val core: ControllerBridge) : SearchBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(SearchState())
    override val state: StateFlow<SearchState> = mutable.asStateFlow()
    private val rows = ListMapper(SearchRow::toSongItem)
    private val sourceAlbums = ListMapper(Album::toItem)
    private val neteaseAlbums = ListMapper(NeteaseAlbum::toItem)
    private val sourceArtists = ListMapper(Artist::toItem)
    private val neteaseArtists = ListMapper(NeteaseArtist::toItem)
    private val playlists = ListMapper(Playlist::toItem)
    private val hot = ListMapper<String, String> { it }
    private val history = ListMapper<String, String> { it }

    /** Owner thread, under the controller lock. */
    fun publish() {
        val sourceActive = c.sourceContentActive.peek() == true
        mutable.value = SearchState(
            mode = c.searchMode.peek() ?: SearchMode.SONG,
            loading = c.searchLoading.peek() == true,
            hasMore = c.searchHasMore.peek() == true,
            rows = rows.map(c.searchRows.peek()),
            albums = if (sourceActive) sourceAlbums.map(c.sourceSearchAlbumResults.peek())
            else neteaseAlbums.map(c.searchAlbumResults.peek()),
            artists = if (sourceActive) sourceArtists.map(c.sourceSearchArtistResults.peek())
            else neteaseArtists.map(c.searchArtistResults.peek()),
            playlists = playlists.map(c.searchPlaylistResults.peek()),
            playlistPageRevision = c.searchPlaylistPageRevision.peek() ?: 0L,
            hotSearches = hot.map(c.hotSearches.peek()),
            history = history.map(c.searchHistory.peek()),
        )
    }

    override fun search(keyword: String) = core.act { c.search(keyword) }
    override fun searchAlbums(keyword: String) = core.act { c.searchAlbums(keyword) }
    override fun searchArtists(keyword: String) = core.act { c.searchArtists(keyword) }
    override fun searchPlaylists(keyword: String) = core.act { c.searchPlaylists(keyword) }
    override fun searchLocal(keyword: String) = core.act { c.searchLocal(keyword) }
    override fun prepareSearch(keyword: String) = core.act { c.prepareSearch(keyword) }
    override fun loadMoreSearch() = core.act { c.loadMoreSearch() }
    override fun playSearchRow(song: SongItem) = core.act { c.playSearchRow(song.mediaId, song.filePath) }
    override fun setSearchMode(mode: String) = core.act { c.setSearchMode(mode) }
    override fun loadHotSearches() = core.act { c.loadHotSearches() }
    override fun addSearchHistory(keyword: String) = core.act { c.addSearchHistory(keyword) }
    override fun removeSearchHistory(index: Int) = core.act { c.removeSearchHistory(index) }
    override fun clearSearchHistory() = core.act { c.clearSearchHistory() }
}
