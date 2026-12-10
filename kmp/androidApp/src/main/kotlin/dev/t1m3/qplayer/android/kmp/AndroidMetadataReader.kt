package dev.t1m3.qplayer.android.kmp

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import dev.t1m3.qplayer.audio.MetadataReader
import dev.t1m3.qplayer.bridge.QPlayerNative
import dev.t1m3.qplayer.model.Track
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * [MetadataReader] accelerated by [QPlayerNative] (`lofty`) via direct file/FD parsing
 * to avoid cross-process [MediaMetadataRetriever] IPC on large local libraries, falling
 * back cleanly to [MediaMetadataRetriever] for unsupported containers.
 */
class AndroidMetadataReader(context: Context) : MetadataReader {
    private val appContext = context.applicationContext

    override fun read(track: Track) {
        if (track.filePath == null && track.contentUri == null) return
        if (QPlayerNative.isAvailable() && readNative(track)) return
        readJava(track)
    }

    private fun readNative(track: Track): Boolean {
        val blob = try {
            val contentUri = track.contentUri
            if (contentUri != null) {
                appContext.contentResolver.openFileDescriptor(Uri.parse(contentUri), "r")?.use { pfd ->
                    QPlayerNative.readAudioMetaFd(pfd.fd)
                }
            } else {
                track.filePath?.let { QPlayerNative.readAudioMetaPath(it) }
            }
        } catch (_: Throwable) {
            null
        } ?: return false

        return applyMetaBlob(track, blob)
    }

    private fun readJava(track: Track) {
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

    private fun applyMetaBlob(track: Track, blob: ByteArray): Boolean {
        if (blob.size < 24) return false
        val buf = ByteBuffer.wrap(blob).order(ByteOrder.BIG_ENDIAN)
        val durationMs = buf.getLong()
        val title = readUtf8(buf, blob) ?: return false
        val artist = readUtf8(buf, blob) ?: return false
        val album = readUtf8(buf, blob) ?: return false
        if (buf.remaining() < 4) return false
        val coverLen = buf.getInt()
        if (coverLen < 0 || coverLen > buf.remaining()) return false
        val cover = if (coverLen > 0) ByteArray(coverLen).also { buf.get(it) } else null

        if (title.isNotEmpty()) track.title = title
        if (artist.isNotEmpty()) track.artist = artist
        if (album.isNotEmpty()) track.album = album
        if (durationMs > 0L) track.durationMs = durationMs
        if (cover != null) track.coverBytes = cover
        return true
    }

    private fun readUtf8(buf: ByteBuffer, blob: ByteArray): String? {
        if (buf.remaining() < 4) return null
        val len = buf.getInt()
        if (len < 0 || len > buf.remaining()) return null
        if (len == 0) return ""
        val pos = buf.position()
        val text = String(blob, pos, len, StandardCharsets.UTF_8)
        buf.position(pos + len)
        return text
    }
}
