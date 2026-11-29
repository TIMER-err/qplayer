package dev.t1m3.qplayer.desktop.kmp.files

import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.i18n.I18n
import dev.t1m3.qplayer.lyric.skia.ImportedFonts
import dev.t1m3.qplayer.store.StorageFiles
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.future.await
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BiConsumer
import java.util.function.Consumer

/**
 * Native system dialogs and the system-WebView login for the desktop host: AppKit panels
 * on macOS, COM common item dialogs on Windows and the xdg-desktop-portal FileChooser on
 * Linux. The WebView uses the platform browser engine. AWT stays headless.
 * Only one file dialog is open at a time; a request while one is showing is dropped.
 */
object DesktopFilePickers {
    private val open = AtomicBoolean(false)
    private val playlistExtensions = arrayOf("qpl", "json")
    private val audioExtensions = arrayOf("mp3", "flac", "m4a", "ogg")
    private val imageExtensions = arrayOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

    /** Settings path rows: answers the chosen folder, or null when cancelled or failed. */
    fun pickDirectory(initialPath: String, onPicked: (String?) -> Unit) {
        show(I18n.tr("settings.folder.choose"), initialDirectory(initialPath), directoryOnly = true)
            .whenComplete { path, _ -> onPicked(path) }
    }

    /** Font import: reads the chosen file; never answers on cancel. */
    fun pickFontFile(onPicked: (bytes: ByteArray, fileName: String) -> Unit) {
        show(
            I18n.tr("picker.importFont"), initialDirectory(homeSubdirectory("Downloads")),
            description = I18n.tr("picker.fontFiles"), extensions = ImportedFonts.EXTENSIONS,
        ) { selected ->
            val bytes = try {
                StorageFiles.readBytes(Paths.get(selected))
            } catch (error: Throwable) {
                Logger.warn("reading picked font failed: {}", error.toString())
                return@show
            }
            onPicked(bytes, File(selected).name)
        }
    }

    fun pickPlaylistCover(onPicked: (String) -> Unit) {
        show(
            I18n.tr("picker.playlistCover"), initialDirectory(homeSubdirectory("Pictures")),
            description = I18n.tr("picker.imageFiles"), extensions = imageExtensions, onAccepted = onPicked,
        )
    }

    fun pickPluginPackage(onPicked: (String) -> Unit) {
        show(
            I18n.tr("picker.importPlugin"), initialDirectory(homeSubdirectory("Downloads")),
            description = I18n.tr("picker.pluginFiles"), extensions = arrayOf("qplug"), onAccepted = onPicked,
        )
    }

    fun pickPlaylistFile(onPicked: (String) -> Unit) {
        show(
            I18n.tr("picker.importPlaylist"), initialDirectory(homeSubdirectory("Documents")),
            description = I18n.tr("picker.playlistFiles"), extensions = playlistExtensions, onAccepted = onPicked,
        )
    }

    fun savePlaylistFile(suggestedFileName: String?, onPicked: (String) -> Unit) {
        show(
            I18n.tr("picker.exportPlaylist"), initialDirectory(homeSubdirectory("Documents")),
            description = I18n.tr("picker.playlistFiles"), extensions = playlistExtensions,
            suggestedName = suggestedFileName.orEmpty(), saveSuffix = ".qpl.json", onAccepted = onPicked,
        )
    }

    /**
     * The plugin audio save ([PlayerController.FileSavePicker]): asks for a destination, then
     * lets [writer] write it. Completes false when cancelled, otherwise with the writer's result.
     */
    @Suppress("UNUSED_PARAMETER")
    fun saveAudioFile(
        suggestedFileName: String?,
        mimeType: String?,
        writer: BiConsumer<String, Consumer<Boolean>>,
    ): CompletableFuture<Boolean> {
        val chosen = show(
            I18n.tr("picker.saveAudio"), initialDirectory(homeSubdirectory("Documents")),
            description = I18n.tr("picker.audioFiles"), extensions = audioExtensions,
            suggestedName = suggestedFileName.orEmpty(), saveSuffix = ".mp3",
        )
        return chosen.thenCompose { path ->
            if (path == null) return@thenCompose CompletableFuture.completedFuture(false)
            val saved = CompletableFuture<Boolean>()
            try {
                writer.accept(path) { success -> saved.complete(success == true) }
            } catch (error: Throwable) {
                saved.completeExceptionally(error)
            }
            saved
        }
    }

    fun pickAlbumDownloadFolder(): CompletableFuture<PlayerController.FileSavePicker?> =
        show(
            I18n.tr("settings.folder.choose"), initialDirectory(homeSubdirectory("Downloads")),
            directoryOnly = true,
        ).thenApply { path ->
            path?.let { directory ->
                PlayerController.FileSavePicker { name, _, writer ->
                    CompletableFuture.supplyAsync { reserveAlbumFile(Paths.get(directory), name) }
                        .thenCompose { target ->
                            val saved = CompletableFuture<Boolean>()
                            try {
                                writer.accept(target.toString()) { ok -> saved.complete(ok == true) }
                            } catch (error: Throwable) {
                                saved.completeExceptionally(error)
                            }
                            saved.whenComplete { ok, _ -> if (ok != true) Files.deleteIfExists(target) }
                        }
                }
            }
        }

    private fun reserveAlbumFile(directory: Path, fileName: String): Path {
        val base = fileName.substringBeforeLast('.')
        val extension = fileName.substringAfterLast('.')
        var name = fileName
        var suffix = 2
        while (true) {
            try {
                return Files.createFile(directory.resolve(name))
            } catch (_: FileAlreadyExistsException) {
                name = "$base (${suffix++}).$extension"
            }
        }
    }

    /** The official-site login in a system WebView window; reports back to [controller]. */
    fun launchWebLogin(
        controller: PlayerController,
        loginUrl: String?,
        cookieUrl: String?,
        credentialCookieName: String?,
        providerName: String?,
    ) {
        DesktopWebLogin.open(
            loginUrl, cookieUrl, credentialCookieName, providerName,
            { header -> controller.completeWebLogin(header) },
            { message -> controller.failWebLogin(message) },
            { controller.cancelWebLogin() },
        )
    }

    /** Bounded plugin JavaScript in a hidden system WebView at [originUrl]. */
    fun runWebAuthScript(originUrl: String?, script: String?): CompletableFuture<String> =
        DesktopWebAuthScript.run(originUrl, script)

    /** Closes the sessions while the desktop event loop can still process native work. */
    internal suspend fun closeWebViews() {
        try {
            CompletableFuture.runAsync({
                try {
                    DesktopWebLogin.shutdown()
                } finally {
                    DesktopWebAuthScript.shutdown()
                }
            }, DesktopNativeBrowser.EVENTS).await()
        } catch (error: Exception) {
            Logger.warn("closing system WebView sessions failed: {}", error.toString())
        }
    }

    /**
     * Shows one native dialog. [onAccepted] gets accepted paths only; the returned future
     * also reports cancellation (null) so save callers are never left pending. A save
     * ([saveSuffix] set) appends the suffix when the name carries none of [extensions].
     */
    private fun show(
        title: String,
        directory: File,
        directoryOnly: Boolean = false,
        description: String? = null,
        extensions: Array<String>? = null,
        suggestedName: String? = null,
        saveSuffix: String? = null,
        onAccepted: (String) -> Unit = {},
    ): CompletableFuture<String?> {
        val result = CompletableFuture<String?>()
        if (!open.compareAndSet(false, true)) {
            result.complete(null)
            return result
        }
        val save = saveSuffix != null
        val dialog = Runnable {
            try {
                var path: String? = when {
                    MacNativeDialog.isMac() ->
                        if (save) MacNativeDialog.save(title, directory.absolutePath, suggestedName, extensions)
                        else MacNativeDialog.open(title, directory.absolutePath, directoryOnly, extensions)
                    windows() -> WindowsFileDialog.show(
                        title, directory.absolutePath, directoryOnly, description, extensions, suggestedName, save,
                    )
                    else -> LinuxPortalFileDialog.show(
                        title, directory.absolutePath, directoryOnly, description, extensions, suggestedName, save,
                    )
                }
                if (path != null) {
                    if (save && !hasAnyExtension(path, extensions)) path += saveSuffix
                    onAccepted(path)
                }
                result.complete(path)
            } catch (error: Throwable) {
                Logger.warn("desktop native file dialog failed: {}", error.toString())
                result.completeExceptionally(error)
            } finally {
                open.set(false)
            }
        }
        try {
            if (MacNativeDialog.isMac()) {
                // AppKit panels run modally on the main thread, outside the UI's frames.
                MacNativeDialog.runOnMain(dialog)
            } else {
                // COM owns its STA and GIO its thread-default context; neither blocks the UI.
                val worker = Thread(dialog, "qplayer-native-file-dialog")
                worker.isDaemon = true
                worker.start()
            }
        } catch (error: Throwable) {
            open.set(false)
            Logger.warn("desktop native file dialog dispatch failed: {}", error.toString())
            result.completeExceptionally(error)
        }
        return result
    }

    private fun windows(): Boolean = System.getProperty("os.name", "").lowercase(Locale.ROOT).contains("win")

    private fun hasAnyExtension(path: String, extensions: Array<String>?): Boolean {
        val lower = path.lowercase(Locale.ROOT)
        return extensions.orEmpty().any { lower.endsWith(".$it") }
    }

    private fun homeSubdirectory(name: String): String =
        File(System.getProperty("user.home", "."), name).absolutePath

    private fun initialDirectory(path: String?): File {
        if (!path.isNullOrBlank()) {
            val candidate = File(path).absoluteFile
            if (candidate.isDirectory) return candidate
            val parent = candidate.parentFile
            if (parent != null && parent.isDirectory) return parent
        }
        return File(System.getProperty("user.home", ".")).absoluteFile
    }
}
