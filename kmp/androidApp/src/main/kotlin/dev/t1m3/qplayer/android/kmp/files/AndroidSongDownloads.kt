package dev.t1m3.qplayer.android.kmp.files

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import dev.t1m3.qplayer.android.kmp.library.AndroidLibraryScanner
import dev.t1m3.qplayer.i18n.I18n
import dev.t1m3.qplayer.lyric.LyricExport
import dev.t1m3.qplayer.store.SongDownload
import dev.t1m3.qplayer.util.Logger
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BiConsumer
import java.util.function.Consumer

/** Public Downloads and user-selected SAF folders. Each session leases its original tree grant. */
internal class AndroidSongDownloads(
    private val context: Context,
    private val onLibraryChanged: (() -> Unit)? = null,
) {
    private val resolver get() = context.contentResolver
    private val preferences = context.getSharedPreferences("song-downloads", Context.MODE_PRIVATE)
    private val folderKey = "folder"
    private val labelKey = "folderLabel"
    private val grant = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val downloadsPath = "${Environment.DIRECTORY_DOWNLOADS}/${AndroidLibraryScanner.DOWNLOAD_SUBFOLDER}/"
    private val leases = mutableMapOf<Uri, Int>()

    @Synchronized
    fun chooseFolder(uri: Uri) {
        val id = DocumentsContract.getTreeDocumentId(uri)
        val folder = DocumentsContract.buildDocumentUriUsingTree(uri, id)
        resolver.takePersistableUriPermission(uri, grant)
        val previous = selectedFolder()
        val label = runCatching { displayName(folder) }.getOrNull() ?: id
        preferences.edit().putString(folderKey, uri.toString()).putString(labelKey, label).apply()
        if (previous != uri) releaseUnused(previous)
    }

    @Synchronized
    fun resetFolder() {
        val previous = selectedFolder()
        preferences.edit().remove(folderKey).remove(labelKey).apply()
        releaseUnused(previous)
    }

    fun folderLabel(): String = preferences.getString(labelKey, null) ?: I18n.tr("settings.downloadFolder.androidDesc")

    private fun selectedFolder(): Uri? = preferences.getString(folderKey, null)?.let(Uri::parse)

    private fun releaseUnused(uri: Uri?) {
        if (uri == null || uri in leases || uri == selectedFolder()) return
        try {
            resolver.releasePersistableUriPermission(uri, grant)
        } catch (error: SecurityException) {
            Logger.warn("release download folder access failed: {}", error.toString())
        }
    }

    @Synchronized
    private fun endLease(uri: Uri) {
        val count = leases.getValue(uri)
        if (count == 1) {
            leases.remove(uri)
            releaseUnused(uri)
        } else leases[uri] = count - 1
    }

    @Synchronized
    fun open(): CompletableFuture<SongDownload.Session> {
        val custom = selectedFolder()
        if (custom != null) {
            val delegate = SongDownload.at(treeDestination(custom))
            leases[custom] = (leases[custom] ?: 0) + 1
            return CompletableFuture.completedFuture(object : SongDownload.Session {
                override fun save(name: String, mime: String, writer: BiConsumer<String, Consumer<Boolean>>) =
                    delegate.save(name, mime, writer)

                override fun close() = endLease(custom)
            })
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val fileSaver = SongDownload.at(downloadsDestination())
            return CompletableFuture.completedFuture(if (onLibraryChanged != null) {
                onSave(fileSaver, onLibraryChanged)
            } else fileSaver)
        }
        return AndroidFilePickers.requestLegacyDownloadPermission(context).thenApply { granted ->
            if (!granted) throw IOException(I18n.tr("toast.download.storagePermission"))
            legacyDownloads()
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyDownloads(): SongDownload.Session {
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            .toPath().resolve(AndroidLibraryScanner.DOWNLOAD_SUBFOLDER)
        val completed = mutableListOf<String>()
        return onSave(SongDownload.folder(folder) { audio -> completed.add(audio.toString()) }) {
            val remaining = AtomicInteger(completed.size)
            MediaScannerConnection.scanFile(context, completed.toTypedArray(), null) { _, _ ->
                if (remaining.decrementAndGet() == 0) onLibraryChanged?.invoke()
            }
        }
    }

    private fun onSave(delegate: SongDownload.Session, refresh: () -> Unit): SongDownload.Session =
        object : SongDownload.Session {
            private var saved = false

            override fun save(name: String, mime: String, writer: BiConsumer<String, Consumer<Boolean>>) =
                delegate.save(name, mime, writer).thenApply { result ->
                    if (result == SongDownload.Result.SAVED) saved = true
                    result
                }

            override fun close() {
                if (saved) refresh()
            }
        }

    @RequiresApi(29)
    private fun downloadsDestination(): SongDownload.Destination {
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return documentDestination(
            names = {
                namesIn(collection, "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(downloadsPath)) +
                    // Audio indexed by other apps does not necessarily appear in the Downloads collection.
                    namesIn(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(downloadsPath))
            },
            create = { name, type ->
                resolver.insert(collection, ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, type)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, downloadsPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                })
            },
            delete = { resolver.delete(it, null, null) > 0 },
            publish = { uri ->
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                if (resolver.update(uri, ready, null, null) != 1) throw IOException("Couldn't publish download")
            },
        )
    }

    private fun treeDestination(tree: Uri): SongDownload.Destination {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        return documentDestination(
            names = { namesIn(children) },
            create = { name, type -> DocumentsContract.createDocument(resolver, folder, type, name) },
            delete = { DocumentsContract.deleteDocument(resolver, it) },
            publish = {},
        )
    }

    private fun documentDestination(
        names: () -> List<String>,
        create: (String, String) -> Uri?,
        delete: (Uri) -> Boolean,
        publish: (Uri) -> Unit,
    ): SongDownload.Destination = object : SongDownload.Destination {
        override fun names(): Collection<String> = names.invoke()

        override fun publish(audio: Path, sidecars: List<Path>, stem: String, mime: String) {
            val sourceStem = LyricExport.stem(audio.fileName.toString())
            val audioType = mime.takeIf { it.startsWith("audio/") && it != "audio/*" }
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(audio.fileName.toString().substringAfterLast('.').lowercase())
                ?: "application/octet-stream"
            val created = ArrayList<Uri>(sidecars.size + 1)
            fun write(file: Path, type: String) {
                val name = SongDownload.rebase(file, sourceStem, stem)
                val uri = create(name, type) ?: throw IOException("Couldn't create $name")
                created.add(uri)
                val actualName = displayName(uri)
                if (actualName != name) {
                    if (names().any { it.equals(name, ignoreCase = true) }) throw FileAlreadyExistsException(name)
                    throw IOException("Couldn't use filename $name")
                }
                val stream = resolver.openOutputStream(uri) ?: throw IOException("Couldn't open $name")
                stream.use { Files.copy(file, it) }
            }
            try {
                for (lyric in sidecars) write(lyric, "application/octet-stream")
                write(audio, audioType)
                // MediaStore rows stay private until all files were written. Publish audio last.
                for (uri in created) publish.invoke(uri)
            } catch (error: Exception) {
                for (uri in created.asReversed()) {
                    try {
                        if (!delete(uri)) throw IOException("Couldn't remove unfinished download $uri")
                    } catch (cleanup: Exception) {
                        error.addSuppressed(cleanup)
                    }
                }
                throw error
            }
        }
    }

    private fun namesIn(collection: Uri, selection: String? = null, args: Array<String>? = null): List<String> =
        resolver.query(collection, arrayOf(OpenableColumns.DISPLAY_NAME), selection, args, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) cursor.getString(0)?.let { add(it) }
            }
        } ?: throw IOException("Couldn't list $collection")

    private fun displayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
}
