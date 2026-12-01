package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.AlbumDetailState
import dev.t1m3.qplayer.app.bridge.ArtistAlbumBridge
import dev.t1m3.qplayer.app.bridge.ArtistAlbumState
import dev.t1m3.qplayer.app.bridge.ArtistDetailState
import dev.t1m3.qplayer.app.bridge.LocalLibraryBridge
import dev.t1m3.qplayer.app.bridge.LocalLibraryState
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.media.Album
import dev.t1m3.qplayer.media.Song
import dev.t1m3.qplayer.model.Track
import dev.t1m3.qplayer.netease.dto.NeteaseAlbum
import dev.t1m3.qplayer.netease.dto.NeteaseSong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [ArtistAlbumBridge]: source lists while a canonical id is open, NetEase lists otherwise, as the core indexes. */
internal class ControllerArtistAlbumBridge(private val core: ControllerBridge) : ArtistAlbumBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(ArtistAlbumState())
    override val state: StateFlow<ArtistAlbumState> = mutable.asStateFlow()
    private val sourceArtistSongs = ListMapper(Song::toSongItem)
    private val sourceArtistAllSongs = ListMapper(Song::toSongItem)
    private val neteaseArtistSongs = ListMapper(NeteaseSong::toSongItem)
    private val sourceArtistAlbums = ListMapper(Album::toItem)
    private val neteaseArtistAlbums = ListMapper(NeteaseAlbum::toItem)
    private val sourceAlbumTracks = ListMapper(Song::toSongItem)
    private val neteaseAlbumTracks = ListMapper(NeteaseSong::toSongItem)

    /** Owner thread, under the controller lock. */
    fun publish() {
        val sourceArtist = !c.openSourceArtistId.peek().isNullOrEmpty()
        val sourceAlbum = !c.openSourceAlbumId.peek().isNullOrEmpty()
        mutable.value = ArtistAlbumState(
            artist = ArtistDetailState(
                name = c.artistName.peek().orEmpty(),
                coverPath = c.artistCoverPath.peek().orEmpty(),
                briefDesc = c.artistBriefDesc.peek().orEmpty(),
                loading = c.artistLoading.peek() == true,
                songs = if (sourceArtist) sourceArtistSongs.map(c.sourceArtistSongs.peek())
                else neteaseArtistSongs.map(c.artistSongs.peek()),
                albums = if (sourceArtist) sourceArtistAlbums.map(c.sourceArtistAlbums.peek())
                else neteaseArtistAlbums.map(c.artistAlbums.peek()),
                allSongs = sourceArtistAllSongs.map(c.sourceArtistAllSongs.peek()),
                supportsAllSongs = sourceArtist && (c.artistSupportsAllSongs.peek() == true),
                totalSongCount = if (sourceArtist) (c.artistTotalSongCount.peek() ?: 0) else 0,
                songsHasMore = sourceArtist && (c.artistSongsHasMore.peek() == true),
                songsLoadingMore = sourceArtist && (c.artistSongsLoadingMore.peek() == true),
            ),
            album = AlbumDetailState(
                name = c.albumName.peek().orEmpty(),
                coverPath = c.albumCoverPath.peek().orEmpty(),
                artistName = c.albumArtistName.peek().orEmpty(),
                artistId = c.albumArtistId.peek() ?: 0L,
                artistMediaId = c.albumArtistMediaId.peek().orEmpty(),
                publishYear = c.albumPublishYear.peek().orEmpty(),
                loading = c.albumLoading.peek() == true,
                tracks = if (sourceAlbum) sourceAlbumTracks.map(c.sourceAlbumTracks.peek())
                else neteaseAlbumTracks.map(c.albumTracks.peek()),
                canDownload = c.canDownloadOpenAlbum(),
                downloading = c.albumDownloadBusy.peek() == true,
                subscribed = c.albumSubscribed.peek() == true,
                subscriptionAvailable = c.supportsOpenAlbumSubscription(),
                subscriptionEnabled = c.canToggleOpenAlbumSubscription(),
            ),
        )
    }

    override fun playArtistSong(index: Int) = core.act { c.playArtistSong(index) }
    override fun playArtistAllSong(index: Int) = core.act { c.playArtistAllSong(index) }
    override fun loadMoreArtistSongs() = core.act { c.loadMoreArtistSongs() }
    override fun playAlbumTrack(index: Int) = core.act { c.playAlbumTrack(index) }
    override fun downloadAlbum() = core.act { c.downloadOpenAlbum() }
    override fun toggleAlbumSubscription() = core.act { c.toggleOpenAlbumSubscription() }
}

/** [LocalLibraryBridge] over the scanned library, downloaded songs and playback history. */
internal class ControllerLocalLibraryBridge(private val core: ControllerBridge) : LocalLibraryBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(LocalLibraryState())
    override val state: StateFlow<LocalLibraryState> = mutable.asStateFlow()
    private val tracks = ListMapper(Track::toSongItem)
    private val cached = ListMapper(Track::toSongItem)
    private val history = ListMapper(Track::toSongItem)

    /** Owner thread, under the controller lock. */
    fun publish() {
        mutable.value = LocalLibraryState(
            tracks = tracks.map(c.tracks.peek()),
            libraryCount = c.libraryCount.peek() ?: 0,
            cachedSongs = cached.map(c.cachedSongs.peek()),
            historyTracks = history.map(c.playbackHistoryTracks.peek()),
        )
    }

    override fun playSelection(tracks: List<SongItem>, index: Int) = core.act {
        c.playLocalSelection(tracks.map(SongItem::filePath), index)
    }
    override fun refreshCachedSongs() = core.act { c.refreshCachedSongs() }
    override fun playCachedSong(index: Int) = core.act { c.playCachedSong(index) }
    override fun loadPlaybackHistory() = core.act { c.loadPlaybackHistory() }
    override fun playHistoryTrack(canonicalId: String) = core.act { c.playHistoryTrack(canonicalId) }
}
