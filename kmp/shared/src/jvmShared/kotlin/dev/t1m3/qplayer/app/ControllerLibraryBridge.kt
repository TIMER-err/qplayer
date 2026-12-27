package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.LibraryBridge
import dev.t1m3.qplayer.app.bridge.LibrarySortMode
import dev.t1m3.qplayer.app.bridge.LibraryState
import dev.t1m3.qplayer.app.bridge.LocalPlaylistBridge
import dev.t1m3.qplayer.app.bridge.LocalPlaylistSort
import dev.t1m3.qplayer.app.bridge.LocalPlaylistState
import dev.t1m3.qplayer.app.bridge.PlaylistDetailBridge
import dev.t1m3.qplayer.app.bridge.PlaylistDetailState
import dev.t1m3.qplayer.media.Album
import dev.t1m3.qplayer.media.Playlist
import dev.t1m3.qplayer.media.Song
import dev.t1m3.qplayer.model.Track
import dev.t1m3.qplayer.netease.dto.NeteasePlaylist
import dev.t1m3.qplayer.netease.dto.NeteaseSong
import dev.t1m3.qplayer.plugin.PluginRow
import dev.t1m3.qplayer.plugin.SourceAccountRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import dev.t1m3.qplayer.playlist.PlaylistSubscription as CorePlaylistSubscription

/** [LibraryBridge] over the user's online and local playlists. */
internal class ControllerLibraryBridge(private val core: ControllerBridge) : LibraryBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(LibraryState())
    override val state: StateFlow<LibraryState> = mutable.asStateFlow()
    private val neteasePlaylists = ListMapper(NeteasePlaylist::toItem)
    private val sourcePlaylists = ListMapper(Playlist::toItem)
    private val localPlaylists = ListMapper(Playlist::toItem)
    private val savedAlbums = ListMapper(Album::toItem)

    /** Owner thread, under the controller lock. */
    fun publish() {
        mutable.value = LibraryState(
            sourceContentActive = c.sourceContentActive.peek() == true,
            neteasePlaylists = neteasePlaylists.map(c.myPlaylists.peek()),
            sourcePlaylists = sourcePlaylists.map(c.sourceMyPlaylists.peek()),
            playlistCount = c.playlistCount.peek() ?: 0,
            sortMode = c.librarySortMode.peek() ?: LibrarySortMode.SOURCE,
            localPlaylists = localPlaylists.map(c.localPlaylists.peek()),
            localPlaylistCount = c.localPlaylistCount.peek() ?: 0,
            playlistTransferAvailable = c.playlistTransferAvailable.peek() == true,
            savedAlbumsProviderId = c.savedAlbumsProviderId.peek().orEmpty(),
            savedAlbums = savedAlbums.map(c.savedAlbums.peek()),
            savedAlbumsLoading = c.savedAlbumsLoading.peek() == true,
            savedAlbumsFailed = c.savedAlbumsFailed.peek() == true,
            savedAlbumsHasMore = c.savedAlbumsHasMore.peek() == true,
        )
    }

    override fun loadMyPlaylists() = core.act { c.loadMyPlaylists() }
    override fun loadSavedAlbums(append: Boolean) = core.act { c.loadSavedAlbums(append) }
    override fun playMediaPlaylist(mediaId: String) = core.act { c.playMediaPlaylist(mediaId) }
    override fun createPlaylist(name: String, providerId: String) = core.act { c.createPlaylist(name, providerId) }
    override fun deletePlaylist(playlistId: Long) = core.act { c.deletePlaylist(playlistId) }
    override fun deleteMediaPlaylist(playlistMediaId: String) = core.act { c.deleteMediaPlaylist(playlistMediaId) }
    override fun moveMyPlaylist(from: Int, to: Int) = core.act { c.moveMyPlaylist(from, to) }
    override fun setLibrarySortMode(mode: String) = core.act { c.setLibrarySortMode(mode) }
    override fun setMediaPlaylistSubscribed(mediaId: String, subscribed: Boolean) =
        core.act { c.setMediaPlaylistSubscribed(mediaId, subscribed) }
    override fun copyPlaylistLink(playlistId: Long) = core.act { c.copyPlaylistLink(playlistId) }
    override fun createLocalPlaylist(name: String) = core.act { c.createLocalPlaylist(name) }
    override fun deleteLocalPlaylist(playlistId: String) = core.act { c.deleteLocalPlaylist(playlistId) }
    override fun moveLocalPlaylistCard(from: Int, to: Int) = core.act { c.moveLocalPlaylistCard(from, to) }
    override fun requestLocalPlaylistImport() = core.act { c.requestLocalPlaylistImport() }

    override suspend fun isSourcePlaylistFollowed(playlistId: String, sourcePlaylistId: String): Boolean =
        core.query { c.isSourcePlaylistFollowed(playlistId, sourcePlaylistId) }
    override fun followSourcePlaylist(playlistId: String, sourcePlaylistId: String) =
        core.act { c.followSourcePlaylist(playlistId, sourcePlaylistId) }
    override fun unfollowSourcePlaylist(playlistId: String, sourcePlaylistId: String) =
        core.act { c.unfollowSourcePlaylist(playlistId, sourcePlaylistId) }
    override fun followSourcePlaylistInNewLocalPlaylist(sourcePlaylistId: String) =
        core.act { c.followSourcePlaylistInNewLocalPlaylist(sourcePlaylistId) }
}

/** [PlaylistDetailBridge] over the online playlist page. */
internal class ControllerPlaylistDetailBridge(private val core: ControllerBridge) : PlaylistDetailBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(PlaylistDetailState())
    override val state: StateFlow<PlaylistDetailState> = mutable.asStateFlow()
    private val sourceTracks = ListMapper(Song::toSongItem)
    private val neteaseTracks = ListMapper(NeteaseSong::toSongItem)

    // Owner thread only: the permission queries, recomputed when their inputs change.
    private var permissionsPlaylistId: String? = null
    private var permissionsAccounts: List<SourceAccountRow>? = null
    private var permissionsPlugins: List<PluginRow>? = null
    private var canMutate = false
    private var canHeart = false
    private var providerLoggedIn = false

    /** Owner thread, under the controller lock. */
    fun publish() {
        val sourceId = c.openSourcePlaylistId.peek().orEmpty()
        val accounts = c.sourceAccounts.peek()
        val plugins = c.sourcePlugins.peek()
        if (sourceId != permissionsPlaylistId || accounts !== permissionsAccounts || plugins !== permissionsPlugins) {
            permissionsPlaylistId = sourceId
            permissionsAccounts = accounts
            permissionsPlugins = plugins
            canMutate = c.canMutateMediaPlaylist(sourceId)
            canHeart = c.canHeartMediaPlaylist(sourceId)
            providerLoggedIn = c.providerLoggedIn(sourceId.substringBefore(':'))
        }
        mutable.value = PlaylistDetailState(
            tracks = if (sourceId.isNotEmpty()) sourceTracks.map(c.sourcePlaylistTracks.peek())
            else neteaseTracks.map(c.playlistTracks.peek()),
            title = c.playlistTitle.peek().orEmpty(),
            coverPath = c.playlistCoverPath.peek().orEmpty(),
            loading = c.playlistLoading.peek() == true,
            offline = c.playlistOffline.peek() == true,
            subscribed = c.playlistSubscribed.peek() == true,
            owned = c.playlistOwned.peek() == true,
            deletable = c.playlistDeletable.peek() == true,
            coverAvailable = c.sourcePlaylistCoverAvailable.peek() == true,
            reorderable = c.sourcePlaylistReorderable.peek() == true,
            intelligenceLoading = c.intelligenceLoading.peek() == true,
            canMutate = canMutate,
            canHeart = canHeart,
            providerLoggedIn = providerLoggedIn,
        )
    }

    override fun playPlaylistTrack(index: Int) = core.act { c.playPlaylistTrack(index) }
    override fun startIntelligenceMode(playlistId: Long) = core.act { c.startIntelligenceMode(playlistId) }
    override fun startMediaIntelligenceMode(playlistMediaId: String) =
        core.act { c.startMediaIntelligenceMode(playlistMediaId) }
    override fun togglePlaylistSubscribe() = core.act { c.togglePlaylistSubscribe() }
    override fun pickPlaylistCover() = core.act { c.pickPlaylistCover() }
    override fun exportPlaylist() = core.act { c.requestOpenPlaylistExport() }
    override fun moveSourcePlaylistTrack(from: Int, to: Int) = core.act { c.moveSourcePlaylistTrack(from, to) }
    override fun commitSourcePlaylistOrder() = core.act { c.commitSourcePlaylistOrder() }
    override fun removeMediaManyFromCurrentPlaylist(idsText: String) =
        core.act { c.removeMediaManyFromCurrentPlaylist(idsText) }
}

/** [LocalPlaylistBridge] over the local playlist page. */
internal class ControllerLocalPlaylistBridge(private val core: ControllerBridge) : LocalPlaylistBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(LocalPlaylistState())
    override val state: StateFlow<LocalPlaylistState> = mutable.asStateFlow()
    private val tracks = ListMapper(Track::toSongItem)
    private val subscriptions = ListMapper(CorePlaylistSubscription::toItem)

    /** Owner thread, under the controller lock. */
    fun publish() {
        mutable.value = LocalPlaylistState(
            title = c.localPlaylistTitle.peek().orEmpty(),
            cover = c.localPlaylistCover.peek().orEmpty(),
            customCover = c.localPlaylistCustomCover.peek() == true,
            tracks = tracks.map(c.localPlaylistTracks.peek()),
            subscriptions = subscriptions.map(c.localPlaylistSubscriptions.peek()),
            syncing = c.localPlaylistSyncing.peek() == true,
            sortField = c.localPlaylistSortField.peek() ?: LocalPlaylistSort.CUSTOM,
            sortDescending = c.localPlaylistSortDescending.peek() == true,
            reorderable = c.localPlaylistReorderable.peek() == true,
        )
    }

    override fun renameLocalPlaylist(playlistId: String, name: String) = core.act { c.renameLocalPlaylist(playlistId, name) }
    override fun playLocalPlaylist(playlistId: String) = core.act { c.playLocalPlaylist(playlistId) }
    override fun playLocalPlaylistIndex(playlistId: String, index: Int) =
        core.act { c.playLocalPlaylistIndex(playlistId, index) }
    override fun removeFromLocalPlaylistAt(playlistId: String, index: Int) =
        core.act { c.removeFromLocalPlaylistAt(playlistId, index) }
    override fun removeMediaManyFromLocalPlaylist(playlistId: String, idsText: String) =
        core.act { c.removeMediaManyFromLocalPlaylist(playlistId, idsText) }
    override fun setLocalPlaylistSort(playlistId: String, field: String, descending: Boolean) =
        core.act { c.setLocalPlaylistSort(playlistId, field, descending) }
    override fun moveLocalPlaylistTrack(playlistId: String, from: Int, to: Int) =
        core.act { c.moveLocalPlaylistTrack(playlistId, from, to) }
    override fun commitLocalPlaylistOrder(playlistId: String) = core.act { c.commitLocalPlaylistOrder(playlistId) }
    override fun refreshLocalPlaylist(playlistId: String) = core.act { c.refreshLocalPlaylist(playlistId) }
    override fun pickLocalPlaylistCover(playlistId: String) = core.act { c.pickLocalPlaylistCover(playlistId) }
    override fun clearLocalPlaylistCover(playlistId: String) = core.act { c.clearLocalPlaylistCover(playlistId) }
    override fun requestLocalPlaylistExport(playlistId: String) = core.act { c.requestLocalPlaylistExport(playlistId) }
}
