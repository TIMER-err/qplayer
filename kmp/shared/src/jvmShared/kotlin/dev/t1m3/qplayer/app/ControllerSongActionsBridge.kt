package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.BatchEntryState
import dev.t1m3.qplayer.app.bridge.DownloadedRow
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
    private var batchEntriesCore: List<dev.t1m3.qplayer.bridge.PlayerController.BatchDownloadEntry>? = null
    private var batchEntriesMapped: List<BatchEntryState> = emptyList()
    private var downloadedSetCore: Set<String>? = null
    private var downloadedIdsMapped: Set<String> = emptySet()
    private var historyCore: List<dev.t1m3.qplayer.bridge.PlayerController.DownloadHistoryRow>? = null
    private var historyMapped: List<DownloadedRow> = emptyList()
    private var downloadedIdsMapped: Set<String> = emptySet()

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
        val coreEntries = c.batchDownloadEntries.peek()
        if (coreEntries !== batchEntriesCore) {
            batchEntriesCore = coreEntries
            batchEntriesMapped = coreEntries.orEmpty()
                .map { row -> BatchEntryState(id = row.id, title = row.title, state = row.state) }
        }
        val downloaded = c.downloadedMediaIdsSnapshot.peek()
        if (downloaded !== downloadedSetCore) {
            downloadedSetCore = downloaded
            downloadedIdsMapped = downloaded.orEmpty()
        }
        val history = c.downloadHistorySnapshot.peek()
        if (history !== historyCore) {
            historyCore = history
            historyMapped = history.orEmpty()
                .map { row -> DownloadedRow(id = row.id, title = row.title, at = row.at) }
        }
        mutable.value = SongActionsState(
            likedRevision = revision,
            likedIds = likedIds,
            likeProviders = likeProviders,
            downloadHelperEnabled = c.downloadHelperEnabled.peek() == true,
            downloadQualityOpen = c.downloadQualityOpen.peek() == true,
            downloadQualityTitle = c.downloadQualityTitle.peek().orEmpty(),
            batchDownloadTotal = c.batchDownloadTotal.peek() ?: 0,
            batchDownloadDone = c.batchDownloadDone.peek() ?: 0,
            batchDownloadSkipped = c.batchDownloadSkipped.peek() ?: 0,
            batchDownloadFailed = c.batchDownloadFailed.peek() ?: 0,
            batchDownloadCurrent = c.batchDownloadCurrent.peek().orEmpty(),
            batchDownloadCurrentBytes = c.batchDownloadCurrentBytes.peek() ?: 0L,
            batchDownloadCurrentTotal = c.batchDownloadCurrentTotal.peek() ?: 0L,
            batchEntries = batchEntriesMapped,
            downloadedIds = downloadedIdsMapped,
            downloadedHistory = historyMapped,
        )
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
    override fun requestDownloadQualityBatch(idsText: String) = core.act { c.requestDownloadQualityBatch(idsText) }
    override fun confirmDownloadQuality(quality: String) = core.act { c.confirmDownloadQuality(quality) }
    override fun cancelDownloadQuality() = core.act { c.cancelDownloadQuality() }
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
