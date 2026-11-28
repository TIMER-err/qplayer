package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/**
 * Controller-driven navigation, the open detail entities, back presses, toasts and the
 * song-artist picker.
 *
 * Every `*Revision` counter (and [backTick]) is a one-shot event: react with
 * `LaunchedEffect(revision)` and ignore the value seen on first composition.
 *
 * @property pageNavigationTarget `"artist"` or `"album"`: the route to push on [pageNavigationRevision].
 * @property pageNavigationEntityId the entity id for that route.
 * @property pluginSettingsId plugin whose settings page to push on [pluginSettingsRevision].
 * @property debugRouteType / debugRouteId route requested by the debug server on [debugRouteRevision].
 * @property openPlaylistId legacy NetEase playlist open in the detail page, 0 when none.
 * @property openSourcePlaylistId canonical id of the source playlist open in the detail page, "" when none.
 * @property openArtistId / openSourceArtistId artist open in the artist page (legacy / canonical).
 * @property openAlbumId / openSourceAlbumId album open in the album page (legacy / canonical).
 * @property openLocalPlaylistId local playlist open in the local playlist page.
 * @property backTick bumped by the host on a system back press ([pressBack]).
 * @property toast latest toast text; [toastRevision] is bumped by the bridge every time the core
 *   sets a non-empty toast, so repeating the same text still shows again.
 * @property songArtistPickerOpen / songArtistPickerList the "which artist?" dialog.
 */
data class NavigationState(
    val pageNavigationTarget: String = "",
    val pageNavigationEntityId: String = "",
    val pageNavigationRevision: Long = 0L,
    val pluginSettingsId: String = "",
    val pluginSettingsRevision: Long = 0L,
    val debugRouteType: String = "",
    val debugRouteId: String = "",
    val debugRouteRevision: Long = 0L,
    val openPlaylistId: Long = 0L,
    val openSourcePlaylistId: String = "",
    val openArtistId: Long = 0L,
    val openSourceArtistId: String = "",
    val openAlbumId: Long = 0L,
    val openSourceAlbumId: String = "",
    val openLocalPlaylistId: String = "",
    val backTick: Long = 0L,
    val toast: String = "",
    val toastRevision: Long = 0L,
    val songArtistPickerOpen: Boolean = false,
    val songArtistPickerList: List<ArtistRef> = emptyList(),
)

interface NavigationBridge {
    val state: StateFlow<NavigationState>

    /** Opens an artist by canonical or legacy decimal id; the core then requests the route. */
    fun openMediaArtist(mediaId: String)

    /** Opens an album by canonical or legacy decimal id; the core then requests the route. */
    fun openMediaAlbum(mediaId: String)

    /** Loads a playlist by canonical or legacy decimal id into the detail page. */
    fun openMediaPlaylist(mediaId: String)
    fun openLocalPlaylist(playlistId: String)

    /** Opens a legacy NetEase artist. */
    fun openArtist(artistId: Long)

    /** Shows the artist picker for a multi-artist song; a single artist opens directly. */
    fun openSongArtistPicker(idsCsv: String, namesCsv: String)
    fun closeSongArtistPicker()

    /** Host back press: bumps [NavigationState.backTick]. */
    fun pressBack()
}
