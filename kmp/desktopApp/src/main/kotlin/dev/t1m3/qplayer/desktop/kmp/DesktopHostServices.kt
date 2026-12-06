package dev.t1m3.qplayer.desktop.kmp

import dev.nucleusframework.application.NucleusWindow
import dev.t1m3.qplayer.app.HostDirectoryPicker
import dev.t1m3.qplayer.app.HostServices
import dev.t1m3.qplayer.app.HostWindow
import dev.t1m3.qplayer.app.bridge.HostWindowState
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.desktop.kmp.files.DesktopFilePickers
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.store.SongDownload
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.nio.file.Paths
import java.util.Locale
import java.util.concurrent.CompletableFuture

/** The window's UI thread (Compose desktop posts to AWT's event queue, even under Tao). */
internal val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

/**
 * Desktop platform services for the bridge: the OS browser, hide-to-tray exit, the
 * clipboard and the native file choosers ([DesktopFilePickers]).
 *
 * @param hideToTray hides the main window; playback continues in the tray
 */
class DesktopHostServices(private val hideToTray: () -> Unit) : HostServices {
    /** Writes text to the system clipboard; set by the window once it is composed. */
    @Volatile
    var clipboardSink: ((String) -> Unit)? = null

    /** Opens [url] through the OS handler; no AWT (it runs headless here). */
    override fun openUrl(url: String) {
        if (url.isBlank()) return
        val os = System.getProperty("os.name", "").lowercase(Locale.ROOT)
        val command = when {
            os.contains("win") -> listOf("rundll32", "url.dll,FileProtocolHandler", url)
            os.contains("mac") -> listOf("open", url)
            else -> listOf("xdg-open", url)
        }
        try {
            ProcessBuilder(command).start()
        } catch (e: Exception) {
            Logger.warn("open url failed ({}): {}", url, e.toString())
        }
    }

    /** Nothing consumed Back: hide to the tray, as the old window's `onExitRequested` did. */
    override fun exit() {
        uiScope.launch { hideToTray() }
    }

    override val directoryPicker: HostDirectoryPicker = HostDirectoryPicker { initialPath, onPicked ->
        DesktopFilePickers.pickDirectory(initialPath, onPicked)
    }

    override fun pickFontFile(onPicked: (bytes: ByteArray, fileName: String) -> Unit) {
        DesktopFilePickers.pickFontFile(onPicked)
    }

    override fun pickSettingsImport() = DesktopFilePickers.pickSettingsImport()

    override fun pickSettingsExport(name: String) = DesktopFilePickers.pickSettingsExport(name)

    override fun saveImagePng(suggestedName: String, pngBytes: ByteArray): CompletableFuture<Boolean> {
        val safeName = suggestedName.ifBlank { "qplayer_lyric" }
            .let { if (it.endsWith(".png", ignoreCase = true)) it else "$it.png" }
        return DesktopFilePickers.pickSettingsExport(safeName).thenApply { writer ->
            if (writer == null) false else {
                writer(pngBytes)
                true
            }
        }
    }

    /**
     * Installs the controller's own host hooks: clipboard, playlist cover, plugin import,
     * audio save, playlist import/export and the web login launchers.
     */
    fun installControllerHooks(controller: PlayerController, settings: SettingsCore) {
        settings.registerAction("resetDownloadFolder") { settings.put("downloadFolder", "") }
        controller.setClipboard { text -> uiScope.launch { clipboardSink?.invoke(text) } }
        controller.setCoverPicker { playlistKey ->
            DesktopFilePickers.pickPlaylistCover { path -> controller.setPlaylistCover(playlistKey, path) }
        }
        controller.setPluginPicker {
            DesktopFilePickers.pickPluginPackage { path -> controller.inspectPluginPackage(path) }
        }
        controller.setFileSavePicker { suggestedFileName, mimeType, writer ->
            DesktopFilePickers.saveAudioFile(suggestedFileName, mimeType, writer)
        }
        controller.setSongSave {
            val configured = settings.str("downloadFolder")
            val folder = if (configured.isNotBlank()) Paths.get(configured)
            else Paths.get(settings.str("musicFolder")).resolve("QPlayer")
            CompletableFuture.completedFuture(SongDownload.folder(folder) {})
        }
        controller.setPlaylistFileBridge(object : PlayerController.PlaylistFileBridge {
            override fun open(onPicked: java.util.function.Consumer<String>) {
                DesktopFilePickers.pickPlaylistFile { path -> onPicked.accept(path) }
            }

            override fun save(suggestedFileName: String, onPicked: java.util.function.Consumer<String>) {
                DesktopFilePickers.savePlaylistFile(suggestedFileName) { path -> onPicked.accept(path) }
            }
        })
        controller.setWebLoginLauncher { loginUrl, cookieUrl, credentialCookieName, providerName ->
            DesktopFilePickers.launchWebLogin(controller, loginUrl, cookieUrl, credentialCookieName, providerName)
        }
        controller.setWebAuthScriptLauncher { originUrl, script ->
            DesktopFilePickers.runWebAuthScript(originUrl, script)
        }
    }
}

/**
 * The main window's chrome as the bridge publishes it (`hostWindow`): focus, maximize and
 * fullscreen from the Nucleus window, plus the hold-to-exit-fullscreen hint the key
 * handler drives. Caption buttons are Nucleus' own, so `nativeButtonsEnd` stays 0.
 */
class DesktopHostWindow(private val hideToTray: () -> Unit) : HostWindow {
    private val flow = MutableStateFlow(HostWindowState(available = true))
    override val state: StateFlow<HostWindowState> = flow.asStateFlow()

    /** The composed window; set from its content. */
    @Volatile
    var window: NucleusWindow? = null

    fun update(transform: (HostWindowState) -> HostWindowState) {
        flow.update(transform)
    }

    override fun minimize() {
        uiScope.launch { window?.setMinimized(true) }
    }

    override fun toggleMaximize() {
        uiScope.launch { window?.let { it.setMaximized(!it.isMaximized) } }
    }

    /** The lyric page's close button: like the window's own close, hide to the tray. */
    override fun close() {
        uiScope.launch { hideToTray() }
    }
}
