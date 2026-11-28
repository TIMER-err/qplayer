package dev.t1m3.qplayer.desktop.kmp

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.rememberWindowState
import dev.nucleusframework.application.DecoratedWindow
import dev.nucleusframework.application.nucleusApplication
import dev.nucleusframework.window.TitleBar
import dev.nucleusframework.window.styling.TitleBarColors
import dev.nucleusframework.window.styling.TitleBarMetrics
import dev.nucleusframework.window.styling.TitleBarStyle
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.JsonSettingsStore
import dev.t1m3.qplayer.app.QPlayerApp
import dev.t1m3.qplayer.app.QPlayerTheme
import dev.t1m3.qplayer.app.bridge.Insets
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.app.rememberUiFontFamily
import dev.t1m3.qplayer.app.shell.ShellInsets
import dev.t1m3.qplayer.app.shell.TitleBarContent
import dev.t1m3.qplayer.app.shell.TitleBarHeight
import dev.t1m3.qplayer.app.shell.titleBarVisible
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.desktop.kmp.lyric.DesktopLyricHost
import dev.t1m3.qplayer.desktop.kmp.lyric.DesktopLyricWindow
import dev.t1m3.qplayer.desktop.library.DesktopMetadataReader
import dev.t1m3.qplayer.desktop.security.DesktopCredentialProtection
import dev.t1m3.qplayer.kmp.audio.MiniaudioAudioBackend
import dev.t1m3.qplayer.library.CoverScaler
import dev.t1m3.qplayer.lyric.LyricFontHost
import dev.t1m3.qplayer.lyric.skia.BundledLyricFonts
import dev.t1m3.qplayer.lyric.skia.SkiaLyricFontHost
import dev.t1m3.qplayer.plugin.PluginCompatibility
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.store.AppDirs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** Holding Esc this long leaves fullscreen (`FULLSCREEN_EXIT_HOLD_NANOS`). */
private const val FULLSCREEN_EXIT_HOLD_MS = 1200L

fun main(args: Array<String>) {
    // Compose 1.12 desktop still posts work to AWT's event queue (skiko's
    // MainUIDispatcher), even under Tao. Headless AWT runs that queue without an
    // X server, so the app needs neither X11 nor XWayland. Set before any AWT use.
    System.setProperty("java.awt.headless", "true")
    AppDirs.migrateLegacyLayout()
    // Library scans downscale covers with Compose's Skia binding.
    CoverScaler.install(SkikoCoverScaler)
    DesktopCredentialProtection.install()
    val version = System.getProperty("qplayer.app.version", "dev")
    // Plugins are version-checked while the controller starts them.
    PluginCompatibility.setHostVersion(version)
    // Lyric fonts must be in place before settings load applies the font selection.
    BundledLyricFonts.install()
    LyricFontHost.install(SkiaLyricFontHost())

    val controller = PlayerController(MiniaudioAudioBackend(), DesktopMetadataReader())
    controller.setHostPlatform("desktop")
    controller.setCurrentVersion(version)
    val settings = SettingsCore()
    settings.setDefault("musicFolder", File(System.getProperty("user.home", "."), "Music").absolutePath)
    settings.setDefault("cacheFolder", AppDirs.cacheBase())

    // Closing the window keeps playback in the tray; quit lives in the tray menu.
    var windowVisible by mutableStateOf(true)
    val hideToTray = { windowVisible = false }
    val hostServices = DesktopHostServices(hideToTray)
    val hostWindow = DesktopHostWindow(hideToTray)
    hostServices.installControllerHooks(controller)
    // One store instance: the floating lyric window persists its position next to the settings.
    val store = JsonSettingsStore()
    val desktopLyricHost = DesktopLyricHost(restorePlayer = {
        windowVisible = true
        hostWindow.window?.let {
            if (it.isMinimized) it.setMinimized(false)
            it.show()
            it.toFront()
            it.requestFocus()
        }
    })
    val bridge = ControllerBridge(
        controller,
        settings,
        store,
        SettingsCatalog.DESKTOP,
        host = hostServices,
        hostWindow = hostWindow,
        desktopLyricHost = desktopLyricHost,
    )
    val lyricScene = SkiaLyricScene(controller, settings)

    nucleusApplication(args) {
        QPlayerTray(
            bridge = bridge,
            onShow = { windowVisible = true },
            onQuit = {
                bridge.close()
                lyricScene.dispose()
                exitApplication()
            },
        )

        val keyScope = rememberCoroutineScope()
        val keys = remember { WindowKeys(bridge, hostWindow, keyScope) }
        DecoratedWindow(
            onCloseRequest = hideToTray,
            visible = windowVisible,
            title = "QPlayer",
            state = rememberWindowState(size = DpSize(1100.dp, 720.dp)),
            minimumSize = DpSize(420.dp, 560.dp),
            onKeyEvent = keys::onKeyEvent,
        ) {
            val window = nucleusWindow
            SideEffect { hostWindow.window = window }
            LaunchedEffect(window) {
                launch { window.focusFlow.collect { f -> hostWindow.update { it.copy(focused = f) } } }
                launch { window.maximizedFlow.collect { m -> hostWindow.update { it.copy(maximized = m) } } }
                window.fullscreenFlow.collect { full ->
                    hostWindow.update {
                        if (full) it.copy(fullscreen = true)
                        else it.copy(fullscreen = false, fullscreenExitHold = false, fullscreenExitProgress = 0.0)
                    }
                    // The core lays out against the title bar strip, gone in fullscreen.
                    bridge.system.setInsets(Insets(top = if (full) 0f else TitleBarHeight.value))
                }
            }
            @Suppress("DEPRECATION") // The text clipboard of the window's own text fields.
            val clipboard = LocalClipboardManager.current
            SideEffect { hostServices.clipboardSink = { text -> clipboard.setText(AnnotatedString(text)) } }

            val fontFamily = rememberUiFontFamily { file, weight -> Font(file, weight) }
            QPlayerTheme(bridge, fontFamily) {
                val system by bridge.system.state.collectAsState()
                val lyrics by bridge.lyrics.state.collectAsState()
                val lyricMotion = remember { LyricMotion() }
                val showTitleBar by remember {
                    derivedStateOf { titleBarVisible(system.hostWindow, lyrics, lyricMotion.slide) }
                }
                if (showTitleBar) {
                    val colors = Ui.colors
                    TitleBar(
                        style = TitleBarStyle(
                            colors = TitleBarColors(
                                background = colors.background,
                                inactiveBackground = colors.background,
                                content = colors.textPrimary,
                                border = Color.Transparent,
                                fullscreenControlButtonsBackground = colors.background,
                                iconButtonHoveredBackground = colors.surfaceHover,
                                iconButtonPressedBackground = colors.surfacePressed,
                                controlButtonIconColor = if (system.hostWindow.focused) {
                                    colors.textPrimary
                                } else {
                                    colors.textTertiary
                                },
                                controlButtonIconHoverColor = colors.textPrimary,
                            ),
                            metrics = TitleBarMetrics(height = TitleBarHeight),
                        ),
                    ) {
                        TitleBarContent(
                            focused = system.hostWindow.focused,
                            modifier = Modifier.align(Alignment.Start),
                        )
                    }
                }
                // While the bar is hidden over the content (lyric page, Tempera), the shell
                // keeps its strip so nothing beneath jumps; fullscreen has no strip at all.
                val topInset = if (showTitleBar || system.hostWindow.fullscreen) 0.dp else TitleBarHeight
                QPlayerApp(
                    bridge = bridge,
                    insets = ShellInsets(top = topInset),
                    lyricScene = lyricScene.scene,
                    lyricMotion = lyricMotion,
                )
            }
        }

        DesktopLyricWindow(bridge, store, desktopLyricHost)
    }
}

/**
 * The main window's keys, after the focused content had its chance (a text field keeps
 * Space; an open menu or dialog keeps Esc). F11 toggles fullscreen; Esc is Back, except
 * in fullscreen, where holding it for 1.2 s exits and an early release only cancels the
 * hint; Space toggles playback.
 */
private class WindowKeys(
    private val bridge: PlayerBridge,
    private val hostWindow: DesktopHostWindow,
    private val scope: CoroutineScope,
) {
    private var escapeHold: Job? = null
    private var escapePressedInFullscreen = false

    fun onKeyEvent(event: KeyEvent): Boolean {
        val down = event.type == KeyEventType.KeyDown
        val up = event.type == KeyEventType.KeyUp
        return when (event.key) {
            Key.F11 -> {
                if (down) {
                    cancelEscapeHold()
                    hostWindow.window?.let { it.setFullscreen(!it.isFullscreen) }
                }
                true
            }
            Key.Escape -> {
                if (up && escapePressedInFullscreen) {
                    cancelEscapeHold()
                } else if (down && escapeHold == null && !escapePressedInFullscreen) {
                    if (hostWindow.state.value.fullscreen) startEscapeHold() else bridge.navigation.pressBack()
                }
                true
            }
            Key.Spacebar -> {
                if (down) bridge.playback.toggle()
                down
            }
            else -> false
        }
    }

    private fun startEscapeHold() {
        escapePressedInFullscreen = true
        hostWindow.update { it.copy(fullscreenExitHold = true, fullscreenExitProgress = 0.0) }
        val started = System.nanoTime()
        escapeHold = scope.launch {
            while (isActive) {
                if (!hostWindow.state.value.fullscreen) {
                    hostWindow.update { it.copy(fullscreenExitHold = false, fullscreenExitProgress = 0.0) }
                    break
                }
                val progress = (System.nanoTime() - started) / (FULLSCREEN_EXIT_HOLD_MS * 1_000_000.0)
                if (progress >= 1.0) {
                    hostWindow.update { it.copy(fullscreenExitHold = true, fullscreenExitProgress = 1.0) }
                    hostWindow.window?.setFullscreen(false)
                    break
                }
                hostWindow.update { it.copy(fullscreenExitHold = true, fullscreenExitProgress = progress) }
                delay(16)
            }
            escapeHold = null
        }
    }

    private fun cancelEscapeHold() {
        escapeHold?.cancel()
        escapeHold = null
        escapePressedInFullscreen = false
        hostWindow.update { it.copy(fullscreenExitHold = false, fullscreenExitProgress = 0.0) }
    }
}
