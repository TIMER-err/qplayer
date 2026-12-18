package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.DownloadQueueState
import dev.t1m3.qplayer.app.bridge.SongActionsBridge
import dev.t1m3.qplayer.app.bridge.SongActionsState
import dev.t1m3.qplayer.plugin.PluginRow
import dev.t1m3.qplayer.plugin.SourceAccountRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [SongActionsBridge] over the song menu, row buttons, likes and downloads. */
internal class ControllerSongActionsBridge(private val core: ControllerBridge) : SongActionsBridge {
    private val c = core.controller
    private val mutable = MutableStateFlow(SongActionsState())
    override val state: StateFlow<SongActionsState> = mutable.asStateFlow()

    // Owner thread only.
    private var likedRevision = -1L
    private var likedIds: Set<String> = emptySet()
    private var likeProvidersPlugins: List<PluginRow>? = null
    private var likeProvidersAccounts: List<SourceAccountRow>? = null
    private var likeProviders: Set<String> = emptySet()

    /** Owner thread, under the controller lock. */
    fun publish() {
        val revision = (c.likedRevision.peek() ?: 0).toLong()
        if (revision != likedRevision) {
            likedRevision = revision
            likedIds = c.likedMediaIdsSnapshot()
        }
        val plugins = c.sourcePlugins.peek()
        val accounts = c.sourceAccounts.peek()
        if (plugins !== likeProvidersPlugins || accounts !== likeProvidersAccounts) {
            likeProvidersPlugins = plugins
            likeProvidersAccounts = accounts
            // isMediaLikeable only asks whether the provider's plugin can like songs.
            likeProviders = plugins.orEmpty()
                .mapNotNull { row -> row?.id?.takeIf { it.isNotEmpty() && c.isMediaLikeable("$it:song:x") } }
                .toSet()
        }
        mutable.value = SongActionsState(
            likedRevision = revision,
            likedIds = likedIds,
            likeProviders = likeProviders,
            downloadQualityOpen = c.downloadQualityOpen.peek() == true,
            downloadQualityTitle = c.downloadQualityTitle.peek().orEmpty(),
            downloadQualityCount = c.downloadQualityCount.peek() ?: 0,
            downloadCover = c.downloadCoverEnabled.peek() != false,
            downloadLyrics = c.downloadLyricsEnabled.peek() != false,
            downloadQueue = queueState(),
        )
    }

    // Reused while unchanged so rows that read it do not recompose on every publish.
    private var queue = DownloadQueueState()

    private fun queueState(): DownloadQueueState {
        val next = DownloadQueueState(
            total = c.downloadQueueTotal.peek() ?: 0,
            finished = c.downloadQueueFinished.peek() ?: 0,
            failed = c.downloadQueueFailed.peek() ?: 0,
            current = c.downloadQueueCurrent.peek().orEmpty(),
            percent = c.downloadQueuePercent.peek() ?: -1,
        )
        if (next != queue) queue = next
        return queue
    }

    override fun toggleLikeMedia(canonicalId: String) = core.act { c.toggleLikeMedia(canonicalId) }
    override fun unlikeMediaMany(idsText: String) = core.act { c.unlikeMediaMany(idsText) }
    override fun playNextMedia(mediaId: String) = core.act { c.playNextMedia(mediaId) }
    override fun playNextLocalFile(filePath: String) = core.act { c.playNextLocalFile(filePath) }
    override fun downloadLocalFile(filePath: String) = core.act { c.downloadLocalFile(filePath) }
    override fun cacheSong(songId: Long) = core.act { c.cacheSong(songId) }
    override fun deleteCachedSong(songId: Long) = core.act { c.deleteCachedSong(songId) }
    override fun cacheMediaSong(mediaId: String) = core.act { c.cacheMediaSong(mediaId) }
    override fun removeMediaCache(mediaId: String) = core.act { c.removeMediaCache(mediaId) }
    override fun requestDownloadQuality(mediaId: String) = core.act { c.requestDownloadQuality(mediaId) }
    override fun requestDownloadQualityMany(idsText: String) = core.act { c.requestDownloadQualityMany(idsText) }
    override fun downloadCurrentSong() = core.act { c.downloadCurrentSong() }
    override fun confirmDownloadQuality(quality: String) = core.act { c.confirmDownloadQuality(quality) }
    override fun cancelDownloadQuality() = core.act { c.cancelDownloadQuality() }
    override fun cancelDownloads() = core.act { c.cancelDownloads() }
    override fun copyMediaReference(mediaId: String) = core.act { c.copyMediaReference(mediaId) }
    override fun shareMedia(mediaId: String) = core.act { c.shareMedia(mediaId) }
    override fun copySongLink(songId: Long) = core.act { c.copySongLink(songId) }
    override fun addToPlaylist(playlistId: Long, songId: Long) = core.act { c.addToPlaylist(playlistId, songId) }
    override fun addMediaToPlaylist(playlistMediaId: String, songMediaId: String) =
        core.act { c.addMediaToPlaylist(playlistMediaId, songMediaId) }
    override fun removeMediaFromCurrentPlaylist(songMediaId: String) =
        core.act { c.removeMediaFromCurrentPlaylist(songMediaId) }
    override fun removeFromCurrentPlaylist(songId: Long) = core.act { c.removeFromCurrentPlaylist(songId) }

    override suspend fun isInLocalPlaylist(playlistId: String, songMediaId: String): Boolean =
        core.query { c.isInLocalPlaylist(playlistId, songMediaId) }
    override suspend fun isSongInLocalPlaylist(playlistId: String, songId: Long): Boolean =
        core.query { c.isSongInLocalPlaylist(playlistId, songId) }
    override suspend fun isLocalFileInLocalPlaylist(playlistId: String, filePath: String): Boolean =
        core.query { c.isLocalFileInLocalPlaylist(playlistId, filePath) }

    override fun addMediaToLocalPlaylist(playlistId: String, songMediaId: String) =
        core.act { c.addMediaToLocalPlaylist(playlistId, songMediaId) }
    override fun addSongToLocalPlaylist(playlistId: String, songId: Long) =
        core.act { c.addSongToLocalPlaylist(playlistId, songId) }
    override fun addLocalFileToLocalPlaylist(playlistId: String, filePath: String) =
        core.act { c.addLocalFileToLocalPlaylist(playlistId, filePath) }
    override fun removeMediaFromLocalPlaylist(playlistId: String, songMediaId: String) =
        core.act { c.removeMediaFromLocalPlaylist(playlistId, songMediaId) }
    override fun removeSongFromLocalPlaylist(playlistId: String, songId: Long) =
        core.act { c.removeSongFromLocalPlaylist(playlistId, songId) }
    override fun removeLocalFileFromLocalPlaylist(playlistId: String, filePath: String) =
        core.act { c.removeLocalFileFromLocalPlaylist(playlistId, filePath) }
    override fun addMediaToNewLocalPlaylist(songMediaId: String) = core.act { c.addMediaToNewLocalPlaylist(songMediaId) }
    override fun addSongToNewLocalPlaylist(songId: Long) = core.act { c.addSongToNewLocalPlaylist(songId) }
    override fun addLocalFileToNewLocalPlaylist(filePath: String) = core.act { c.addLocalFileToNewLocalPlaylist(filePath) }
}
