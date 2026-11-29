package dev.t1m3.qplayer.android.kmp.files

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import dev.t1m3.qplayer.i18n.I18n
import dev.t1m3.qplayer.lyric.LyricExport
import dev.t1m3.qplayer.store.SongDownload
import dev.t1m3.qplayer.util.Logger
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.function.BiConsumer
import java.util.function.Consumer

/** Shared Downloads storage and the optional, user-authorized SAF destination. */
internal class AndroidSongDownloads(private val context: Context) {
    private val resolver get() = context.contentResolver
    private val preferences = context.getSharedPreferences("song-downloads", Context.MODE_PRIVATE)
    private val folderKey = "folder"
    private val labelKey = "folderLabel"
    private val grant = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val downloadsPath = "${Environment.DIRECTORY_DOWNLOADS}/QPlayer/"

    fun chooseFolder(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(uri, grant)
            val previous = preferences.getString(folderKey, null)
            val id = DocumentsContract.getTreeDocumentId(uri)
            val folder = DocumentsContract.buildDocumentUriUsingTree(uri, id)
            val label = runCatching { displayName(folder, id) }.getOrDefault(id)
            preferences.edit().putString(folderKey, uri.toString()).putString(labelKey, label).apply()
            if (previous != uri.toString()) releaseFolder(previous)
        } catch (error: SecurityException) {
            Logger.warn("cannot retain download folder access: {}", error.toString())
        }
    }

    fun resetFolder() {
        val previous = preferences.getString(folderKey, null)
        preferences.edit().remove(folderKey).remove(labelKey).apply()
        releaseFolder(previous)
    }

    fun folderLabel(): String = preferences.getString(labelKey, null) ?: I18n.tr(
        if (Build.VERSION.SDK_INT >= 29) "settings.downloadFolder.androidDesc"
        else "settings.downloadFolder.androidLegacyDesc",
    )

    private fun releaseFolder(uri: String?) {
        if (uri != null) runCatching { resolver.releasePersistableUriPermission(Uri.parse(uri), grant) }
    }

    fun save(
        filename: String,
        mime: String?,
        writer: BiConsumer<String, Consumer<Boolean>>,
    ): CompletableFuture<SongDownload.Result> {
        val custom = preferences.getString(folderKey, null)?.let(Uri::parse)
        return when {
            custom != null -> SongDownload.save(filename, writer, { treeContains(custom, it) }) { audio, lyrics ->
                saveToTree(custom, audio, lyrics, mime)
            }
            Build.VERSION.SDK_INT >= 29 -> SongDownload.save(filename, writer, ::downloadsContain) { audio, lyrics ->
                saveToDownloads(audio, lyrics, mime)
            }
            else -> {
                val root = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                SongDownload.saveToFolder(root.toPath().resolve("QPlayer"), filename, writer)
            }
        }
    }

    @RequiresApi(29)
    private fun downloadsContain(name: String): Boolean = containsName(
        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), name,
        "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(downloadsPath),
    )

    private fun treeContains(tree: Uri, name: String): Boolean = containsName(
        DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), name,
    )

    private fun containsName(
        collection: Uri, name: String, selection: String? = null, selectionArgs: Array<String>? = null,
    ): Boolean = resolver.query(
        collection, arrayOf(OpenableColumns.DISPLAY_NAME), selection, selectionArgs, null,
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            if (cursor.getString(0).equals(name, ignoreCase = true)) return@use true
        }
        false
    } ?: false

    @RequiresApi(29)
    private fun saveToDownloads(audio: Path, lyrics: List<Path>, mime: String?): SongDownload.Result {
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        fun insert(name: String, type: String): Uri {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, downloadsPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            return resolver.insert(collection, values) ?: throw IOException("Couldn't create $name")
        }
        return saveFiles(audio, lyrics, mime, ::downloadsContain, ::insert,
            delete = { resolver.delete(it, null, null) },
            publish = { uri ->
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                if (resolver.update(uri, ready, null, null) != 1) throw IOException("Couldn't publish download")
            })
    }

    private fun saveToTree(tree: Uri, audio: Path, lyrics: List<Path>, mime: String?): SongDownload.Result {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return saveFiles(audio, lyrics, mime,
            contains = { name -> treeContains(tree, name) },
            create = { name, type ->
                DocumentsContract.createDocument(resolver, folder, type, name)
                    ?: throw IOException("Couldn't create $name")
            },
            delete = { DocumentsContract.deleteDocument(resolver, it) },
            publish = {})
    }

    @Synchronized
    private fun saveFiles(
        audio: Path,
        lyrics: List<Path>,
        mime: String?,
        contains: (String) -> Boolean,
        create: (String, String) -> Uri,
        delete: (Uri) -> Unit,
        publish: (Uri) -> Unit,
    ): SongDownload.Result {
        val audioName = audio.fileName.toString()
        if (contains(audioName)) return SongDownload.Result.SKIPPED
        val type = mime?.takeIf { it.startsWith("audio/") && it != "audio/*" }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(audioName.substringAfterLast('.').lowercase())
            ?: "application/octet-stream"
        val song = create(audioName, type)
        val completedLyrics = mutableListOf<Uri>()
        try {
            val actualName = displayName(song, audioName)
            if (!actualName.equals(audioName, ignoreCase = true)) {
                val stem = LyricExport.stem(audioName)
                val ext = audioName.substringAfterLast('.')
                val collisionName = Regex(
                    "${Regex.escape(stem)} \\(\\d+\\)\\.${Regex.escape(ext)}", RegexOption.IGNORE_CASE,
                )
                if (contains(audioName) || collisionName.matches(actualName)) {
                    delete(song)
                    return SongDownload.Result.SKIPPED
                }
                throw IOException("Couldn't use audio filename $audioName")
            }
            copy(audio, song)
            for (lyric in lyrics) {
                val name = lyric.fileName.toString()
                if (contains(name)) continue
                var uri: Uri? = null
                try {
                    val document = create(name, "application/octet-stream")
                    uri = document
                    if (displayName(document, name) != name) throw IOException("Couldn't use lyric filename $name")
                    copy(lyric, document)
                    publish(document)
                    completedLyrics.add(document)
                } catch (error: Exception) {
                    uri?.let { failed -> runCatching { delete(failed) } }
                    Logger.warn("save lyric document failed: {}", error.toString())
                }
            }
            publish(song)
            return SongDownload.Result.SAVED
        } catch (error: Exception) {
            runCatching { delete(song) }
            completedLyrics.forEach { runCatching { delete(it) } }
            throw error
        }
    }

    private fun displayName(uri: Uri, fallback: String): String =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: fallback

    private fun copy(file: Path, uri: Uri) {
        val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Couldn't open $uri")
        output.use { Files.copy(file, it) }
    }
}
