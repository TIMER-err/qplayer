package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/**
 * The home page.
 *
 * @property sourceContentActive source plugins supply content (`sourceContentActive`); selects the lists below.
 * @property songs daily songs: `sourceRecommendations` (Song) when [sourceContentActive], else
 *   `recommendations` (NeteaseSong). [HomeBridge.playRecommendation] indexes this list; the core
 *   makes the same choice.
 * @property playlists recommended playlists: `sourceRecommendPlaylists` (Playlist) when
 *   [sourceContentActive], else `recommendPlaylists` (NeteasePlaylist).
 * @property sections `sourceHomeSections` when [sourceContentActive], else empty.
 * @property sectionPlaylists `sourceSectionPlaylists`: the cards [sections] index into.
 * @property loading `homeLoading`.
 */
data class HomeState(
    val sourceContentActive: Boolean = false,
    val songs: List<SongItem> = emptyList(),
    val playlists: List<PlaylistItem> = emptyList(),
    val sections: List<HomeSection> = emptyList(),
    val sectionPlaylists: List<PlaylistItem> = emptyList(),
    val loading: Boolean = false,
)

interface HomeBridge {
    val state: StateFlow<HomeState>

    fun loadHome()

    /** Plays [HomeState.songs] from [index]. */
    fun playRecommendation(index: Int)
}
