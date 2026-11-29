package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.NavigationBridge
import dev.t1m3.qplayer.app.bridge.NavigationState
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.netease.dto.NeteaseSong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [NavigationBridge] over the controller's routes, open entities, back ticks, toasts and artist picker. */
internal class ControllerNavigationBridge(private val core: ControllerBridge) : NavigationBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(NavigationState())
    override val state: StateFlow<NavigationState> = mutable.asStateFlow()
    private val pickerArtists = ListMapper(NeteaseSong.ArtistRef::toItem)

    // Owner thread only. The core repeats a toast by clearing it first, so every change
    // to a non-empty text is a new toast.
    private var lastToast = ""
    private var toastRevision = 0L

    /** Owner thread, under the controller lock. */
    fun publish() {
        val toast = c.toast.peek().orEmpty()
        if (toast != lastToast) {
            lastToast = toast
            if (toast.isNotEmpty()) toastRevision++
        }
        mutable.value = NavigationState(
            pageNavigationTarget = c.pageNavigationTarget.peek().orEmpty(),
            pageNavigationEntityId = c.pageNavigationEntityId.peek().orEmpty(),
            pageNavigationRevision = c.pageNavigationRevision.peek() ?: 0L,
            pluginSettingsId = c.pluginSettingsId.peek().orEmpty(),
            pluginSettingsRevision = c.pluginSettingsRevision.peek() ?: 0L,
            debugRouteType = c.debugRouteType.peek().orEmpty(),
            debugRouteId = c.debugRouteId.peek().orEmpty(),
            debugRouteRevision = c.debugRouteRevision.peek() ?: 0L,
            openPlaylistId = c.openPlaylistId.peek() ?: 0L,
            openSourcePlaylistId = c.openSourcePlaylistId.peek().orEmpty(),
            openArtistId = c.openArtistId.peek() ?: 0L,
            openSourceArtistId = c.openSourceArtistId.peek().orEmpty(),
            openAlbumId = c.openAlbumId.peek() ?: 0L,
            openSourceAlbumId = c.openSourceAlbumId.peek().orEmpty(),
            openLocalPlaylistId = c.openLocalPlaylistId.peek().orEmpty(),
            backTick = (c.backTick.peek() ?: 0).toLong(),
            toast = toast,
            toastRevision = toastRevision,
            songArtistPickerOpen = c.songArtistPickerOpen.peek() == true,
            songArtistPickerList = pickerArtists.map(c.songArtistPickerList.peek()),
        )
    }

    override fun openMediaArtist(mediaId: String) = core.act { c.openMediaArtist(mediaId) }
    override fun openMediaAlbum(mediaId: String) = core.act { c.openMediaAlbum(mediaId) }
    override fun openMediaPlaylist(mediaId: String) = core.act { c.openMediaPlaylist(mediaId) }
    override fun openLocalPlaylist(playlistId: String) = core.act { c.openLocalPlaylist(playlistId) }
    override fun openArtist(artistId: Long) = core.act { c.openArtist(artistId) }
    override fun openSongArtists(song: SongItem) = core.act {
        c.openSongArtists(
            song.mediaId.ifEmpty { if (song.songId != 0L) "netease:song:${song.songId}" else "" },
            song.artistIdsCsv.ifEmpty { song.artistLinkId },
            song.artistNamesCsv.ifEmpty { song.artist },
        )
    }
    override fun closeSongArtistPicker() = core.act { c.closeSongArtistPicker() }
    override fun pressBack() = core.act { c.pressBack() }
}
