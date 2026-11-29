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
    ): CompletableFuture<Boolean> {
        val custom = preferences.getString(folderKey, null)?.let(Uri::parse)
        return SongDownload.save(filename, writer) { audio, lyrics ->
            when {
                custom != null -> saveToTree(custom, audio, lyrics, mime)
                Build.VERSION.SDK_INT >= 29 -> saveToDownloads(audio, lyrics, mime)
                else -> {
                    val root = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                    SongDownload.saveToFolder(root.toPath().resolve("QPlayer"), audio, lyrics)
                }
            }
        }
    }

    @RequiresApi(29)
    private fun saveToDownloads(audio: Path, lyrics: List<Path>, mime: String?) {
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        fun insert(name: String, type: String): Uri {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/QPlayer/")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            return resolver.insert(collection, values) ?: throw IOException("Couldn't create $name")
        }
        saveFiles(audio, lyrics, mime, ::insert,
            delete = { resolver.delete(it, null, null) },
            publish = { uri ->
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                if (resolver.update(uri, ready, null, null) != 1) throw IOException("Couldn't publish download")
            })
    }

    private fun saveToTree(tree: Uri, audio: Path, lyrics: List<Path>, mime: String?) {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        saveFiles(audio, lyrics, mime,
            create = { name, type ->
                DocumentsContract.createDocument(resolver, folder, type, name)
                    ?: throw IOException("Couldn't create $name")
            },
            delete = { DocumentsContract.deleteDocument(resolver, it) },
            publish = {})
    }

    private fun saveFiles(
        audio: Path,
        lyrics: List<Path>,
        mime: String?,
        create: (String, String) -> Uri,
        delete: (Uri) -> Unit,
        publish: (Uri) -> Unit,
    ) {
        val audioName = audio.fileName.toString()
        val stagedStem = LyricExport.stem(audioName)
        val type = mime?.takeIf { it.startsWith("audio/") && it != "audio/*" }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(audioName.substringAfterLast('.').lowercase())
            ?: "application/octet-stream"
        val song = create(audioName, type)
        val completedLyrics = mutableListOf<Uri>()
        try {
            val stem = LyricExport.stem(displayName(song, audioName))
            copy(audio, song)
            for (lyric in lyrics) {
                val name = stem + lyric.fileName.toString().removePrefix(stagedStem)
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
