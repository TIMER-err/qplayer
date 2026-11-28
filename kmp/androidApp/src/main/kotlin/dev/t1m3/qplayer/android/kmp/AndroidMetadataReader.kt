package dev.t1m3.qplayer.android.kmp

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import dev.t1m3.qplayer.audio.MetadataReader
import dev.t1m3.qplayer.model.Track

/**
 * [MetadataReader] over [MediaMetadataRetriever]. Best effort: on any failure the
 * caller's filename defaults stay.
 *
 * Reads through the track's `content://` URI when present: under scoped storage a
 * bare file path on shared storage is denied, which silently dropped tags and art.
 */
class AndroidMetadataReader(context: Context) : MetadataReader {
    private val appContext = context.applicationContext

    override fun read(track: Track) {
        if (track.filePath == null && track.contentUri == null) return
        val retriever = MediaMetadataRetriever()
        try {
            val contentUri = track.contentUri
            if (contentUri != null) retriever.setDataSource(appContext, Uri.parse(contentUri))
            else retriever.setDataSource(track.filePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotEmpty() }?.let { track.title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.let { track.artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.let { track.album = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { track.durationMs = it }
            retriever.embeddedPicture?.let { track.coverBytes = it }
        } catch (_: Throwable) {
            // Unreadable or unsupported: keep the filename defaults.
        } finally {
            runCatching { retriever.release() }
        }
    }
}
