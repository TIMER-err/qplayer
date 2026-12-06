package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.HostWindowState
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.flow.StateFlow

/*
 * Host hooks: what the platform app feeds into [ControllerBridge] because the JVM core has
 * no source for it. Desktop passes all three; Android passes only [HostServices].
 *
 * Desktop (`desktopApp` Main.kt):
 *   ControllerBridge(controller, settings, JsonSettingsStore(), SettingsCatalog.DESKTOP,
 *       host = <HostServices: browser opener, hide-to-tray exit, native directory + font choosers>,
 *       hostWindow = <HostWindow over the DecoratedWindow>,
 *       desktopLyricHost = <HostDesktopLyric over the floating lyric window, or null without one>)
 *
 * Android (`QPlayerKmpApplication`):
 *   ControllerBridge(controller, SettingsCore(), store, SettingsCatalog.ANDROID,
 *       host = <HostServices: ACTION_VIEW opener, exit/font chooser delegated to the current
 *              Activity, directoryPicker = null>)
 *
 * The bridge installs [HostServices.openUrl] as the controller's URL opener and
 * [HostServices.exit] as its exit listener. Other controller host hooks (clipboard, cover,
 * plugin, file-save and playlist-file pickers, web login launchers, playback listener) are
 * still set on the controller directly by the host.
 *
 * Insets, back presses and the OS theme are pushed through the bridge itself:
 * `system.setInsets(Insets(...))` (dp), `navigation.pressBack()`, `settings.setSystemDark(dark)`.
 */

/** Platform services every host provides. */
interface HostServices {
    /**
     * Opens [url] in the system browser. Called on the bridge owner thread, never under the
     * controller lock (the About page's repository link, update fallbacks, plugin links).
     */
    fun openUrl(url: String)

    /**
     * Nothing consumed a back press (`system.requestExit()`): Android moves the task to the
     * back or finishes the activity, desktop hides the window to the tray. Called on the bridge
     * owner thread, never under the controller lock.
     */
    fun exit()

    /** The directory chooser behind settings path rows; null where there are none (Android). */
    val directoryPicker: HostDirectoryPicker?

    /**
     * Opens the platform font-file chooser (the font picker's "import from file" row).
     * Deliver the chosen file through [onPicked] from any thread; never call it on cancel.
     * The bridge imports the font on its owner thread and selects it.
     */
    fun pickFontFile(onPicked: (bytes: ByteArray, fileName: String) -> Unit)

    /** Native backup pickers. Null means cancelled; the returned file access runs on an IO worker. */
    fun pickSettingsImport(): CompletableFuture<(() -> InputStream)?>
    fun pickSettingsExport(name: String): CompletableFuture<((ByteArray) -> Unit)?>

    /** Saves a generated PNG image (e.g. lyric poster) to the platform gallery or file picker. */
    fun saveImagePng(suggestedName: String, pngBytes: ByteArray): CompletableFuture<Boolean>
}

/** A platform directory chooser. */
fun interface HostDirectoryPicker {
    /**
     * Shows the chooser at [initialPath]. Answer through [onPicked] from any thread, with the
     * chosen absolute path, or null (or blank) when cancelled. Called on the bridge owner
     * thread, never under the controller lock.
     */
    fun pick(initialPath: String, onPicked: (String?) -> Unit)
}

/**
 * The desktop window's custom chrome, published as `SystemState.hostWindow`.
 *
 * Back [state] with a `MutableStateFlow` updated from the window (focus, maximize and
 * fullscreen changes, caption-button geometry, the hold-to-exit-fullscreen hint), with
 * `available = true`. The bridge collects it and republishes `SystemState` at once.
 */
interface HostWindow {
    val state: StateFlow<HostWindowState>

    // Called on the bridge owner thread, never under the controller lock; marshal to the
    // window's own thread if it needs one.
    fun minimize()
    fun toggleMaximize()
    fun close()
}

/**
 * What only the desktop floating-lyrics window knows: whether the pointer is over it and
 * the palette it draws with. Colours are ARGB; defaults are the old window's defaults.
 */
data class DesktopLyricHostState(
    val pointerInside: Boolean = false,
    val surfaceColor: Int = 0xFF28282B.toInt(),
    val outlineColor: Int = 0xFF49454F.toInt(),
    val primaryColor: Int = 0xFFD0BCFF.toInt(),
    val secondaryContainerColor: Int = 0xFF4A4458.toInt(),
    val onSecondaryContainerColor: Int = 0xFFE8DEF8.toInt(),
    val onSurfaceVariantColor: Int = 0xFFCAC4D0.toInt(),
)

/**
 * The desktop floating-lyrics window, behind `PlayerBridge.desktopLyric`.
 *
 * Playback state, transport, the click-through lock (setting `desktopLyricMousePassthrough`)
 * and closing (setting `desktopLyricEnabled = false`) come from the core; the host supplies
 * the rest. The bridge collects [state] and republishes at once.
 */
interface HostDesktopLyric {
    val state: StateFlow<DesktopLyricHostState>

    /** Brings the main window forward. Called on the bridge owner thread, never under the controller lock. */
    fun openPlayer()
}
