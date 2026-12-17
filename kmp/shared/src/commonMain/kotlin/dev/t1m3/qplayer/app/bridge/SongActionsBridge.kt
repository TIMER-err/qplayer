package dev.t1m3.qplayer.app.bridge

import kotlinx.coroutines.flow.StateFlow

/** Download qualities the download dialog offers, in its order (`menu.download.<quality>` labels). */
val DownloadQualities: List<String> = listOf("standard", "higher", "exhigh", "lossless", "hires")

/**
 * The song download queue (`downloadQueue*`).
 *
 * @property total songs in the current run, 0 when idle.
 * @property finished songs of the run already done, failed ones included.
 * @property failed songs of the run that failed.
 * @property current title of the song being transferred, "" between songs.
 * @property percent byte progress of [current] 0..100, or -1 when the size is unknown.
 */
data class DownloadQueueState(
    val total: Int = 0,
    val finished: Int = 0,
    val failed: Int = 0,
    val current: String = "",
    val percent: Int = -1,
) {
    val active: Boolean get() = total > 0
}

/**
 * Per-song state shared by every song row and the song menu.
 *
 * @property likedRevision bumped whenever the liked set changes (`likedRevision`).
 * @property likedIds canonical song ids the user has liked, snapshot of the core's liked set taken
 *   when [likedRevision] changes; replaces `isMediaLiked(id)`.
 * @property likeProviders provider ids whose plugin can like songs; replaces `isMediaLikeable(id)`.
 * @property downloadQualityOpen / downloadQualityTitle the download quality dialog and its song
 *   title (`downloadQualityOpen` / `downloadQualityTitle`).
 * @property downloadQualityCount songs the open dialog applies to (`downloadQualityCount`).
 * @property downloadCover / downloadLyrics the dialog's options, mirrored from settings.
 * @property downloadQueue the running download queue.
 */
data class SongActionsState(
    val likedRevision: Long = 0L,
    val likedIds: Set<String> = emptySet(),
    val likeProviders: Set<String> = emptySet(),
    val downloadQualityOpen: Boolean = false,
    val downloadQualityTitle: String = "",
    val downloadQualityCount: Int = 0,
    val downloadCover: Boolean = true,
    val downloadLyrics: Boolean = true,
    val downloadQueue: DownloadQueueState = DownloadQueueState(),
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

    /** Opens the download quality dialog once for selected rows (`idsText` = keys joined by "\n"). */
    fun requestDownloadQualityMany(idsText: String)

    /** Opens the download quality dialog for the song now playing. */
    fun downloadCurrentSong()

    /** @param quality one of [DownloadQualities] */
    fun confirmDownloadQuality(quality: String)
    fun cancelDownloadQuality()

    /** Drops waiting songs and stops recording the active one. */
    fun cancelDownloads()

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
