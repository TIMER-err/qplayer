package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** Download qualities the download dialog offers, in its order (`menu.download.<quality>` labels). */
val DownloadQualities: List<String> = listOf("standard", "higher", "exhigh", "lossless", "hires")

/** One row of the batch download review panel (`PlayerController.BatchDownloadEntry`). */
data class BatchEntryState(val id: String, val title: String, val state: String)

/** One row of the download history (`PlayerController.DownloadHistoryRow`); `at` is epoch millis. */
data class DownloadedRow(val id: String, val title: String, val at: Long)

/**
 * Per-song state shared by every song row and the song menu.
 *
 * @property likedRevision bumped whenever the liked set changes (`likedRevision`).
 * @property likedIds canonical song ids the user has liked, snapshot of the core's liked set taken
 *   when [likedRevision] changes; replaces `isMediaLiked(id)`.
 * @property likeProviders provider ids whose plugin can like songs; replaces `isMediaLikeable(id)`.
 * @property downloadHelperEnabled rows show a download button (`downloadHelperEnabled`).
 * @property downloadQualityOpen / downloadQualityTitle the download quality dialog and its song
 *   title (`downloadQualityOpen` / `downloadQualityTitle`).
 * @property batchDownloadTotal / Done / Skipped / Failed batch download progress for the
 *   persistent badge (`batchDownloadTotal` is 0 while no batch runs); `batchDownloadCurrent` is
 *   the title of the song currently downloading, "" between songs. Skipped counts same-name
 *   files already in the download folder.
 */
data class SongActionsState(
    val likedRevision: Long = 0L,
    val likedIds: Set<String> = emptySet(),
    val likeProviders: Set<String> = emptySet(),
    val downloadHelperEnabled: Boolean = false,
    val downloadQualityOpen: Boolean = false,
    val downloadQualityTitle: String = "",
    val batchDownloadTotal: Int = 0,
    val batchDownloadDone: Int = 0,
    val batchDownloadSkipped: Int = 0,
    val batchDownloadFailed: Int = 0,
    val batchDownloadCurrent: String = "",
    val batchDownloadCurrentBytes: Long = 0L,
    val batchDownloadCurrentTotal: Long = 0L,
    val batchEntries: List<BatchEntryState> = emptyList(),
    /** Row keys already sitting in the download folder; the row download button renders blue. */
    val downloadedIds: Set<String> = emptySet(),
    /** Download history (saved or skipped), newest first, for the download manager page. */
    val downloadedHistory: List<DownloadedRow> = emptyList(),
) {
    /** `isMediaLiked(canonicalId)`. */
    fun isMediaLiked(canonicalId: String): Boolean = canonicalId in likedIds

    /** `isMediaLikeable(canonicalId)`: a `<provider>:song:<native>` id whose provider can like. */
    fun isMediaLikeable(canonicalId: String): Boolean {
        val parts = canonicalId.split(':', limit = 3)
        return parts.size == 3 && parts[1] == "song" && parts[2].isNotEmpty() && parts[0] in likeProviders
    }
}

/**
 * Actions of the song menu and the row buttons. Methods come in three families keyed by
 * [SongItem.kind]: media (canonical id), song (legacy numeric NetEase id) and local file (path).
 */
interface SongActionsBridge {
    val state: StateFlow<SongActionsState>

    fun toggleLikeMedia(canonicalId: String)

    /** @param idsText [SongItem.key]s joined by "\n" */
    fun unlikeMediaMany(idsText: String)

    fun playNextMedia(mediaId: String)
    fun playNextLocalFile(filePath: String)
    fun downloadLocalFile(filePath: String)

    fun cacheSong(songId: Long)
    fun deleteCachedSong(songId: Long)
    fun cacheMediaSong(mediaId: String)
    fun removeMediaCache(mediaId: String)

    /** Opens the download quality dialog for a song ([SongItem.key]). */
    fun requestDownloadQuality(mediaId: String)

    /**
     * Opens the download quality dialog once for the selected songs (`idsText` = keys joined
     * by "\n"), then downloads them sequentially with the chosen quality. Non-song keys
     * (local files) are skipped.
     */
    fun requestDownloadQualityBatch(idsText: String)

    /** @param quality one of [DownloadQualities] */
    fun confirmDownloadQuality(quality: String)
    fun cancelDownloadQuality()

    fun copyMediaReference(mediaId: String)

    /** Copies the share link of a canonical song or playlist id. */
    fun shareMedia(mediaId: String)
    fun copySongLink(songId: Long)

    /** Adds a legacy song to an owned legacy NetEase playlist. */
    fun addToPlaylist(playlistId: Long, songId: Long)
    fun addMediaToPlaylist(playlistMediaId: String, songMediaId: String)

    /** Removes from the playlist open in the detail page. */
    fun removeMediaFromCurrentPlaylist(songMediaId: String)
    fun removeFromCurrentPlaylist(songId: Long)

    suspend fun isInLocalPlaylist(playlistId: String, songMediaId: String): Boolean
    suspend fun isSongInLocalPlaylist(playlistId: String, songId: Long): Boolean
    suspend fun isLocalFileInLocalPlaylist(playlistId: String, filePath: String): Boolean

    fun addMediaToLocalPlaylist(playlistId: String, songMediaId: String)
    fun addSongToLocalPlaylist(playlistId: String, songId: Long)
    fun addLocalFileToLocalPlaylist(playlistId: String, filePath: String)

    fun removeMediaFromLocalPlaylist(playlistId: String, songMediaId: String)
    fun removeSongFromLocalPlaylist(playlistId: String, songId: Long)
    fun removeLocalFileFromLocalPlaylist(playlistId: String, filePath: String)

    fun addMediaToNewLocalPlaylist(songMediaId: String)
    fun addSongToNewLocalPlaylist(songId: Long)
    fun addLocalFileToNewLocalPlaylist(filePath: String)
}
