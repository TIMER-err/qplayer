package dev.t1m3.qplayer.desktop.kmp

import dev.t1m3.qplayer.desktop.kmp.files.windowFileDrop
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.nucleusframework.window.WindowsBackdrop
import dev.nucleusframework.window.WindowsBackdropStyle
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.platform.SystemFont
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.rememberWindowState
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.sun.jna.WString
import com.sun.jna.platform.win32.Shell32
import dev.nucleusframework.application.DecoratedWindow
import dev.nucleusframework.application.nucleusApplication
import dev.nucleusframework.core.runtime.ExecutableRuntime
import dev.nucleusframework.window.TitleBar
import dev.nucleusframework.window.styling.LocalTitleBarStyle
import dev.nucleusframework.window.styling.TitleBarColors
import dev.nucleusframework.window.styling.TitleBarMetrics
import dev.nucleusframework.window.styling.TitleBarStyle
import dev.nucleusframework.window.WindowControls
import dev.nucleusframework.window.windowDragArea
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.JsonSettingsStore
import dev.t1m3.qplayer.app.LocalLyricFontFamily
import dev.t1m3.qplayer.app.QPlayerApp
import dev.t1m3.qplayer.app.QPlayerTheme
import dev.t1m3.qplayer.app.bridge.Insets
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.LocalMiuixMenuVisibility
import dev.t1m3.qplayer.app.design.IosPagePalette
import dev.t1m3.qplayer.app.pages.LocalIosDetailPages
import dev.t1m3.qplayer.app.rememberShellNavigator
import dev.t1m3.qplayer.app.shell.LocalAiConfigDialog
import dev.t1m3.qplayer.app.shell.RootTab
import dev.t1m3.qplayer.app.shell.RouteType
import dev.t1m3.qplayer.desktop.kmp.ai.AiConfigDialog
import dev.t1m3.qplayer.desktop.kmp.ios.DesktopIosPages
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.player.ImmersiveLyricsController
import dev.t1m3.qplayer.app.player.LocalImmersiveLyrics
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.app.player.lyrics.ClaudeLyricScene
import dev.t1m3.qplayer.app.player.lyrics.ClaudeStartupOverlay
import dev.t1m3.qplayer.app.player.lyrics.JvmLyricScene
import dev.t1m3.qplayer.app.player.lyrics.rememberClaudeStartupSplash
import dev.t1m3.qplayer.app.rememberLyricFontFamily
import dev.t1m3.qplayer.app.rememberUiFontFamily
import dev.t1m3.qplayer.app.shell.ShellInsets
import dev.t1m3.qplayer.app.shell.TitleBarContent
import dev.t1m3.qplayer.app.shell.TitleBarHeight
import dev.t1m3.qplayer.app.shell.titleBarVisible
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.desktop.app.DesktopLogSink
import dev.t1m3.qplayer.desktop.app.SingleInstance
import dev.t1m3.qplayer.desktop.app.WinConsole
import dev.t1m3.qplayer.desktop.kmp.files.DesktopFilePickers
import dev.t1m3.qplayer.desktop.kmp.lyric.DesktopLyricHost
import dev.t1m3.qplayer.desktop.kmp.lyric.DesktopLyricWindow
import dev.t1m3.qplayer.desktop.library.DesktopMetadataReader
import dev.t1m3.qplayer.desktop.security.DesktopCredentialProtection
import dev.t1m3.qplayer.kmp.audio.MiniaudioAudioBackend
import dev.t1m3.qplayer.library.CoverScaler
import dev.t1m3.qplayer.lyric.LyricFontHost
import dev.t1m3.qplayer.lyric.skia.BundledLyricFonts
import dev.t1m3.qplayer.lyric.skia.ImportedFonts
import dev.t1m3.qplayer.lyric.skia.SkiaLyricFontHost
import dev.t1m3.qplayer.plugin.PluginCompatibility
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.graalvm.nativeimage.ProcessProperties
import org.jetbrains.skiko.hostId
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Holding Esc this long leaves fullscreen (`FULLSCREEN_EXIT_HOLD_NANOS`). */
private const val FULLSCREEN_EXIT_HOLD_MS = 1200L

/** Windows 11 starts at build 22000; `os.version` reports 10.0 on both. */
private val windows11OrLater: Boolean by lazy {
    try {
        com.sun.jna.platform.win32.Advapi32Util.registryGetStringValue(
            com.sun.jna.platform.win32.WinReg.HKEY_LOCAL_MACHINE,
            "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion",
            "CurrentBuildNumber",
        ).trim().toInt() >= 22000
    } catch (error: Exception) {
        true
    } catch (error: LinkageError) {
        true
    }
}

fun main(args: Array<String>) {
    val startupStartedNanos = System.nanoTime()
    // Compose 1.12 desktop still posts work to AWT's event queue (skiko's
    // MainUIDispatcher), even under Tao. Headless AWT runs that queue without an
    // X server, so the app needs neither X11 nor XWayland. Set before any AWT use.
    System.setProperty("java.awt.headless", "true")
    configurePackagedSkikoLibraryPath()
    val windows = System.getProperty("os.name", "").lowercase(Locale.ROOT).contains("win")
    // The native executable is a GUI-subsystem binary: stream to the launching terminal's
    // console, if any, before anything writes to stdout.
    if (windows && ExecutableRuntime.isGraalVmNativeImage) WinConsole.attachParentConsole()
    // A second launch raises the running window and exits, before it opens the shared log
    // file or touches the data directory. The window is wired in once it exists.
    val activate = AtomicReference(Runnable {})
    if (!SingleInstance.acquire { activate.get().run() }) return
    // We own the instance lock, so no running process still writes the old flat layout.
    AppDirs.migrateLegacyLayout()
    // The rolling log lives under the writable data dir (~/.qplayer/logs) unless overridden.
    Logger.setSink(DesktopLogSink(Paths.get(System.getProperty("qplayer.logs") ?: AppDirs.logsDir().toString())))
    if (windows) configureWindowsAppIdentity()
    // Library scans downscale covers with Compose's Skia binding.
    CoverScaler.install(SkikoCoverScaler)
    DesktopCredentialProtection.install()
    val version = appVersion()
    // Plugins are version-checked while the controller starts them.
    PluginCompatibility.setHostVersion(version)
    // Lyric fonts must be in place before settings load applies the font selection.
    BundledLyricFonts.install()
    LyricFontHost.install(SkiaLyricFontHost())

    val reader = DesktopMetadataReader()
    val controller = PlayerController(MiniaudioAudioBackend(), reader)
    controller.setHostPlatform("desktop")
    controller.setCurrentVersion(version)
    controller.setColorExtractor(DesktopColorExtractor)
    val settings = SettingsCore()
    settings.setDefault("musicFolder", File(System.getProperty("user.home", "."), "Music").absolutePath)
    settings.setDefault("cacheFolder", AppDirs.cacheBase())
    var aiConfigOpen by mutableStateOf(false)
    settings.registerAction("aiConnection") { uiScope.launch { aiConfigOpen = true } }

    // Closing the window keeps playback in the tray; quit lives in the tray menu.
    var windowVisible by mutableStateOf(true)
    val hideToTray = { windowVisible = false }
    val hostServices = DesktopHostServices(hideToTray)
    val hostWindow = DesktopHostWindow(hideToTray)
    hostServices.installControllerHooks(controller, settings)
    // One store instance: the floating lyric window persists its position next to the settings.
    val store = JsonSettingsStore()
    // Before the bridge loads the settings: the persisted cache folder applies at once.
    val library = DesktopLocalLibrary(controller, reader, settings)
    library.install(store)
    /** Shows the main window from the tray; on the UI thread. */
    val restorePlayer: () -> Unit = {
        windowVisible = true
        hostWindow.window?.let {
            if (it.isMinimized) it.setMinimized(false)
            it.show()
            it.toFront()
            it.requestFocus()
        }
    }
    val desktopLyricHost = DesktopLyricHost(restorePlayer = restorePlayer)
    val bridge = ControllerBridge(
        controller,
        settings,
        store,
        SettingsCatalog.DESKTOP,
        host = hostServices,
        hostWindow = hostWindow,
        desktopLyricHost = desktopLyricHost,
    )
    val temperaScene = DesktopTemperaScene(bridge)

    // Quitting: the tray menu, MPRIS Quit and an update installer that replaces the app.
    var exitApplication: (() -> Unit)? = null
    lateinit var systemMedia: DesktopSystemMedia
    val quitting = AtomicBoolean()
    /** Releases playback, the OS integrations and the windows, then ends the process; on the UI thread. */
    fun finishQuit() {
        armExitWatchdog()
        library.stop()
        systemMedia.shutdown()
        uiScope.launch {
            // WebKitGTK uses the Tao event loop; keep it running through teardown.
            DesktopFilePickers.closeWebViews()
            bridge.close()
            temperaScene.dispose()
            exitApplication?.invoke()
        }
    }
    /** Quits, installing a downloaded update first when the user enabled install on exit; on the UI thread. */
    fun quit() {
        if (!quitting.compareAndSet(false, true)) return
        if (controller.shouldInstallUpdateOnExit()) {
            // Install on exit: Setup may wait on a UAC prompt, and the silent handoff needs this
            // process alive until Setup accepts it, so it runs before the exit watchdog is armed.
            windowVisible = false
            thread(name = "qplayer-update-on-exit") {
                val started = DesktopUpdates.installOnExit(controller)
                Logger.info("install on exit {}", if (started) "started" else "did not start")
                uiScope.launch { finishQuit() }
            }
            return
        }
        finishQuit()
    }
    val requestQuit = { uiScope.launch { quit() }; Unit }
    val requestRestore = { uiScope.launch { restorePlayer() }; Unit }
    systemMedia = DesktopSystemMedia(controller, restore = requestRestore, quit = requestQuit)
    DesktopUpdates.install(controller, requestQuit)
    activate.set(Runnable { requestRestore() })

    // The window is the only startup-critical work: disk scans, network requests and the
    // OS media integration start once its first frame is on screen.
    val deferredStarted = AtomicBoolean()
    fun startDeferredServices(windowHandle: Long) {
        if (!deferredStarted.compareAndSet(false, true)) return
        val elapsedMs = (System.nanoTime() - startupStartedNanos) / 1_000_000L
        Logger.info("startup first frame ready in {} ms; starting deferred services", elapsedMs)
        DesktopUpdates.cleanupStale()
        thread(name = "qplayer-deferred-startup", isDaemon = true) {
            library.start()
            if (DesktopUpdates.packaged) controller.checkForUpdate()
            bridge.plugins.refreshPluginCatalog()
            systemMedia.start(windowHandle)
        }
    }

    // Single instance is SingleInstance's above: it runs before the controller exists.
    nucleusApplication(args, enableSingleInstance = false) {
        val application = this
        SideEffect { exitApplication = application::exitApplication }
        QPlayerTray(
            bridge = bridge,
            onShow = { windowVisible = true },
            onQuit = ::quit,
        )

        var mainFrameReady by remember { mutableStateOf(false) }
        val keyScope = rememberCoroutineScope()
        val lyricMotion = remember { LyricMotion() }
        val keys = remember { WindowKeys(bridge, hostWindow, lyricMotion, keyScope) }
        DecoratedWindow(
            onCloseRequest = hideToTray,
            visible = windowVisible,
            title = "QPlayer",
            state = rememberWindowState(size = DpSize(1100.dp, 720.dp)),
            minimumSize = DpSize(420.dp, 560.dp),
            onKeyEvent = keys::onKeyEvent,
        ) {
            val window = nucleusWindow
            val sidebarExpander = remember(window) {
                DesktopSidebarWindowExpander { if (windows) window.unsafe.taoWindow?.nativeHandle ?: 0L else 0L }
            }
            val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
            DisposableEffect(dispatcher, keys) {
                // Tao gives us the unhandled key but does not feed it to NavigationEvent.
                val input = dispatcher?.let { owner ->
                    DirectNavigationEventInput().also { owner.addInput(it) }
                }
                keys.menuBackInput = input
                onDispose {
                    keys.menuBackInput = null
                    if (input != null) dispatcher.removeInput(input)
                }
            }
            SideEffect { hostWindow.window = window }
            LaunchedEffect(window) {
                launch { window.focusFlow.collect { f -> hostWindow.update { it.copy(focused = f) } } }
                launch {
                    window.maximizedFlow.collect { m ->
                        if (m) sidebarExpander.resetTrackedShift()
                        hostWindow.update { it.copy(maximized = m) }
                    }
                }
                window.fullscreenFlow.collect { full ->
                    if (full) sidebarExpander.resetTrackedShift()
                    hostWindow.update {
                        if (full) it.copy(fullscreen = true)
                        else it.copy(fullscreen = false, fullscreenExitHold = false, fullscreenExitProgress = 0.0)
                    }
                    // The core lays out against the title bar strip, gone in fullscreen.
                    bridge.system.setInsets(Insets(top = if (full) 0f else TitleBarHeight.value))
                }
            }
            LaunchedEffect(Unit) {
                // The first frame is on screen once the frame after it begins.
                withFrameNanos {}
                withFrameNanos {}
                mainFrameReady = true
                startDeferredServices(if (windows) window.unsafe.taoWindow?.nativeHandle ?: 0L else 0L)
            }
            val windowsClipboard = if (windows) remember(window) {
                WindowsTextClipboard { window.unsafe.taoWindow?.nativeHandle ?: 0L }
            } else null
            @Suppress("DEPRECATION") // The text clipboard of the window's own text fields.
            val clipboard = windowsClipboard ?: LocalClipboardManager.current
            SideEffect {
                hostServices.clipboardSink = { text ->
                    if (windows && windowsClipboard == null) DesktopNativeClipboard.setText(text)
                    else clipboard.setText(AnnotatedString(text))
                }
            }

            // The UI scale setting (80–150 %) scales the whole window content.
            val uiScalePercent by remember {
                bridge.settings.state
                    .map { it.int(SettingsCatalog.UI_SCALE_KEY, SettingsCatalog.UI_SCALE_DEFAULT) }
                    .distinctUntilChanged()
            }.collectAsState(SettingsCatalog.UI_SCALE_DEFAULT)
            val baseDensity = LocalDensity.current
            val uiScale = uiScalePercent.coerceIn(SettingsCatalog.UI_SCALE_MIN, SettingsCatalog.UI_SCALE_MAX) / 100f
            val fontFamily = rememberUiFontFamily { file, weight -> Font(file, weight) }
            val lyricSettings by bridge.settings.state.collectAsState()
            val lyricFont = rememberLyricFontFamily(
                lyricSettings.fontSelection,
                lyricSettings.int("lyricFontWeight", 2),
                lyricSettings.availableFontFamilies,
                custom = { family, weight ->
                    val file = ImportedFonts.instance().file(family, weight.weight)?.toFile()
                    @OptIn(ExperimentalTextApi::class)
                    FontFamily(if (file != null) Font(file, weight) else SystemFont(family, weight))
                },
            ) { file, weight -> Font(file, weight) }
            val nav = rememberShellNavigator(bridge)
            // Apple artist/album lookups send what the user is viewing to Apple: opt-in only.
            val appleEditorial = lyricSettings.bool("desktopAppleEditorial")
            SideEffect { dev.t1m3.qplayer.desktop.kmp.artwork.DesktopEditorial.enabled = appleEditorial }
            // One switch for every AI surface. Off (the default): no session exists, no AI
            // hook is provided, so no AI entry shows and nothing AI-related runs or connects.
            val aiEnabled = lyricSettings.bool("aiFeatures")
            val aiSession = if (aiEnabled) remember(bridge) { dev.t1m3.qplayer.desktop.kmp.ai.DjSession(bridge) } else null
            if (aiSession != null) {
                DisposableEffect(aiSession) {
                    onDispose { aiSession.dailyVibes.dispose() }
                }
            }
            // Leaving the AI page open when the switch turns off would strand it empty.
            LaunchedEffect(aiEnabled) {
                if (!aiEnabled) {
                    aiConfigOpen = false
                    if (nav.currentOverlay == RouteType.AiDj) nav.popPage()
                }
            }
            val iosPages = if (lyricSettings.int("desktopInterfaceMode") == 1) {
                remember(hostServices) { DesktopIosPages(hostServices::openUrl) }
            } else null
            val iosPalette = if (iosPages == null) null else when (nav.currentOverlay) {
                RouteType.Artist -> IosPagePalette.Artist
                RouteType.Album -> IosPagePalette.Album
                else -> if (nav.currentOverlay == null && nav.rootTabs.getOrNull(nav.page) == RootTab.Search
                    || !lyricSettings.resolvedDark) IosPagePalette.Browse else IosPagePalette.Artist
            }
            var sidebarRightDp by remember { mutableStateOf(0.dp) }
            val sidebarExpanderHost = remember(sidebarExpander) {
                dev.t1m3.qplayer.app.shell.SidebarWindowExpanderHost(
                    begin = sidebarExpander::beginTransition,
                    step = sidebarExpander::stepTransition,
                )
            }
            CompositionLocalProvider(
                dev.t1m3.qplayer.app.design.LocalNativeTextClipboard provides DesktopNativeClipboard,
                dev.t1m3.qplayer.app.shell.LocalDailyMusicPhrase provides aiSession?.let { session ->
                    { dev.t1m3.qplayer.desktop.kmp.ai.DailyMusicPhrase(bridge, session) }
                },
                LocalAiConfigDialog provides aiSession?.let { session ->
                    { if (aiConfigOpen) AiConfigDialog(bridge, session, onDismiss = { aiConfigOpen = false }) }
                },
                dev.t1m3.qplayer.app.shell.LocalHomeAiDailyShelf provides aiSession?.let { session ->
                    { pad: androidx.compose.ui.unit.Dp ->
                        dev.t1m3.qplayer.desktop.kmp.ai.HomeAiDailyShelf(bridge, session, pad) {
                            nav.pushPage(RouteType.AiDj)
                        }
                    }
                },
                dev.t1m3.qplayer.app.shell.LocalHomeClaudeAlbumPosters provides aiSession?.let { session ->
                    { host: dev.t1m3.qplayer.app.shell.PageHost, pad: androidx.compose.ui.unit.Dp ->
                        dev.t1m3.qplayer.desktop.kmp.ai.ClaudeHomeAlbumPosters(host, bridge, session, pad)
                    }
                },
                dev.t1m3.qplayer.app.shell.LocalHomeClaudePlaylistCard provides { playlist, onOpen, cardMod ->
                    dev.t1m3.qplayer.desktop.kmp.ai.ClaudeHomePlaylistCard(bridge, playlist, onOpen, cardMod)
                },
                dev.t1m3.qplayer.app.shell.LocalSidebarWindowExpander provides sidebarExpanderHost,
                dev.t1m3.qplayer.app.shell.LocalSidebarRightReporter provides { sidebarRightDp = it },
                dev.t1m3.qplayer.app.shell.LocalAiDjPage provides aiSession?.let { session ->
                    { host: dev.t1m3.qplayer.app.shell.PageHost ->
                        dev.t1m3.qplayer.desktop.kmp.ai.AiDjChatPage(host, bridge, session)
                    }
                },
                dev.t1m3.qplayer.app.shell.LocalClaudeArtistPage provides { host, pageMod ->
                    dev.t1m3.qplayer.desktop.kmp.ai.ClaudeArtistDetailPage(host, pageMod)
                },
                LocalIosDetailPages provides iosPages,
                LocalDensity provides Density(baseDensity.density * uiScale, baseDensity.fontScale),
                LocalLyricFontFamily provides lyricFont,
                LocalMiuixMenuVisibility provides keys.onMenuVisibilityChanged,
                LocalClipboard provides (windowsClipboard ?: LocalClipboard.current),
                @Suppress("DEPRECATION")
                (LocalClipboardManager provides clipboard),
            ) {
                QPlayerTheme(bridge, fontFamily, iosPalette) {
                    val system by bridge.system.state.collectAsState()
                    val lyrics by bridge.lyrics.state.collectAsState()
                    var immersiveLyrics by remember { mutableStateOf(false) }
                    LaunchedEffect(lyrics.lyricsOpen) {
                        if (!lyrics.lyricsOpen) immersiveLyrics = false
                    }
                    val startupSplash = rememberClaudeStartupSplash(
                        enabled = remember { lyricSettings.int("desktopInterfaceMode") == 2 },
                    )
                    val showTitleBar by remember {
                        derivedStateOf { titleBarVisible(system.hostWindow, lyrics, lyricMotion) && !startupSplash.active }
                    }
                    val colors = Ui.colors
                    // Windows 10's accent acrylic also tints the invisible resize frame, which then
                    // shows as grey bands on the left, right and bottom of the window (issue #223).
                    val desktopBackdrop = windows && windows11OrLater && lyricSettings.bool("liquidGlassNavigation")
                    if (desktopBackdrop) {
                        WindowsBackdrop(WindowsBackdropStyle.Acrylic, tint = colors.sidebar.copy(alpha = 0.57f))
                    }
                    val titleBarStyle = TitleBarStyle(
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
                    )
                    // The hover bar over the lyric page: caption buttons on a transparent field,
                    // with hover fills translucent too so they sit on the scrim, not a slab.
                    val lyricTitleBarStyle = titleBarStyle.copy(
                        colors = titleBarStyle.colors.copy(
                            background = Color.Transparent,
                            inactiveBackground = Color.Transparent,
                            fullscreenControlButtonsBackground = Color.Transparent,
                            iconButtonHoveredBackground = colors.textPrimary.copy(alpha = .10f),
                            iconButtonPressedBackground = colors.textPrimary.copy(alpha = .16f),
                        ),
                    )
                    if (showTitleBar) {
                        TitleBar(
                            modifier = Modifier.drawBehind {
                                if (!desktopBackdrop) {
                                    drawRect(colors.background, Offset.Zero, size)
                                } else {
                                    val splitX = sidebarRightDp.toPx().coerceIn(0f, size.width)
                                    if (splitX < size.width) {
                                        drawRect(
                                            color = colors.background,
                                            topLeft = Offset(splitX, 0f),
                                            size = Size(size.width - splitX, size.height),
                                        )
                                    }
                                }
                            },
                            style = TitleBarStyle(
                                colors = TitleBarColors(
                                    background = Color.Transparent,
                                    inactiveBackground = Color.Transparent,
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
                    // While the bar is hidden over the content (lyric page, Tempera, startup splash),
                    // the shell keeps its strip so nothing beneath jumps; fullscreen has no strip at all.
                    val topInset = if (showTitleBar || system.hostWindow.fullscreen) 0.dp else TitleBarHeight
                    Box(Modifier.fillMaxSize().windowFileDrop(controller)) {
                        val splashBlur = startupSplash.blurDp
                        Box(
                            Modifier.fillMaxSize()
                                .then(if (startupSplash.active && splashBlur > 0.dp) Modifier.blur(splashBlur) else Modifier),
                        ) {
                            CompositionLocalProvider(
                                LocalImmersiveLyrics provides ImmersiveLyricsController(
                                    active = immersiveLyrics,
                                    onToggle = { immersiveLyrics = !immersiveLyrics },
                                ),
                            ) {
                                QPlayerApp(
                                    bridge = bridge,
                                    insets = ShellInsets(top = topInset),
                                    nav = nav,
                                    lyricScene = if (immersiveLyrics) ClaudeLyricScene else JvmLyricScene,
                                    lyricMotion = lyricMotion,
                                    desktopBackdrop = desktopBackdrop,
                                    temperaScene = temperaScene.content,
                                )
                            }
                        }
                        if (!showTitleBar && !startupSplash.active && system.hostWindow.available && !system.hostWindow.fullscreen) {
                            var revealed by remember { mutableStateOf(false) }
                            // Fade/slide in quickly on hover; linger a little before leaving so a
                            // pointer passing over the edge does not flash the bar.
                            val reveal by animateFloatAsState(
                                targetValue = if (revealed) 1f else 0f,
                                animationSpec = if (revealed) {
                                    tween(Ui.motionBase, easing = Ui.easeEnter)
                                } else {
                                    tween(Ui.motionSlow, delayMillis = 120, easing = Ui.easeLeave)
                                },
                                label = "lyricTitleBarReveal",
                            )
                            val shown = revealed || reveal > 0.001f
                            Box(
                                Modifier.fillMaxWidth()
                                    .height(if (shown) TitleBarHeight else 8.dp)
                                    .pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                when (awaitPointerEvent().type) {
                                                    PointerEventType.Enter -> revealed = true
                                                    PointerEventType.Exit -> revealed = false
                                                }
                                            }
                                        }
                                    },
                            ) {
                                if (shown) {
                                    // Over the lyric page's own artwork: a translucent scrim that fades
                                    // into the page instead of an opaque strip in the app's theme colour.
                                    val scrim = remember(colors.dark) {
                                        val tone = if (colors.dark) Color.Black else Color.White
                                        Brush.verticalGradient(
                                            0f to tone.copy(alpha = .42f),
                                            .7f to tone.copy(alpha = .24f),
                                            1f to tone.copy(alpha = 0f),
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxSize()
                                            .graphicsLayer {
                                                alpha = reveal
                                                translationY = -6.dp.toPx() * (1f - reveal)
                                            }
                                            .background(scrim)
                                            .windowDragArea(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TitleBarContent(focused = system.hostWindow.focused, modifier = Modifier.weight(1f))
                                        CompositionLocalProvider(LocalTitleBarStyle provides lyricTitleBarStyle) {
                                            WindowControls()
                                        }
                                    }
                                }
                            }
                        }
                        if (startupSplash.active) {
                            ClaudeStartupOverlay(
                                progress = startupSplash.progress,
                                dark = colors.dark,
                                onSkip = startupSplash::skip,
                            )
                        }
                    }
                }
            }
        }

        if (mainFrameReady) DesktopLyricWindow(bridge, store, desktopLyricHost)
    }
}

private fun configurePackagedSkikoLibraryPath() {
    if (!ExecutableRuntime.isGraalVmNativeImage) return
    val os = System.getProperty("os.name")
    if (os != "Linux" && !os.startsWith("Mac")) return
    val property = "skiko.library.path"
    if (System.getProperty(property) != null) return

    // Nucleus ships Skiko in lib/ beside the native executable, not as a JVM
    // resource. Resolve the actual executable even when Finder sets a different cwd.
    val executable = ProcessProperties.getExecutableName() ?: return
    val directory = Paths.get(executable).resolveSibling("lib")
    if (Files.isRegularFile(directory.resolve(System.mapLibraryName("skiko-$hostId")))) {
        System.setProperty(property, directory.toString())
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
    private val lyricMotion: LyricMotion,
    private val scope: CoroutineScope,
) {
    private var escapeHold: Job? = null
    private var escapePressedInFullscreen = false
    var menuBackInput: DirectNavigationEventInput? = null
    private var openMenus = 0
    private var escapePressedInMenu = false
    val onMenuVisibilityChanged: (Boolean) -> Unit = { visible ->
        openMenus += if (visible) 1 else -1
    }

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
                val input = menuBackInput
                when {
                    escapePressedInMenu -> if (up) escapePressedInMenu = false
                    up && escapePressedInFullscreen -> cancelEscapeHold()
                    down && input != null && openMenus > 0 -> {
                        escapePressedInMenu = true
                        input.backCompleted()
                    }
                    down && escapeHold == null && !escapePressedInFullscreen -> {
                        if (hostWindow.state.value.fullscreen &&
                            !bridge.lyrics.state.value.temperaOpen && !lyricMotion.temperaVisible
                        ) {
                            startEscapeHold()
                        } else {
                            bridge.navigation.pressBack()
                        }
                    }
                }
                true
            }
            Key.Spacebar -> {
                // Text fields don't consume the Space KeyDown, so it reaches here while typing.
                if (dev.t1m3.qplayer.app.components.TextInputFocus.active) return false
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

/** The version stamped into `version.properties` at build time; "dev" when absent. */
private fun appVersion(): String {
    val properties = java.util.Properties()
    object {}.javaClass.getResourceAsStream("/version.properties")?.use(properties::load)
    return properties.getProperty("version")?.takeIf { it.isNotBlank() } ?: "dev"
}

/** Longest a normal shutdown (queue/state persistence, window teardown) may take. */
private const val EXIT_GRACE_MS = 15_000L

/**
 * Ends the process if quitting does not finish within [EXIT_GRACE_MS]: a hung cleanup step
 * or a leftover non-daemon thread would otherwise keep a windowless process alive that
 * still holds the single-instance lock, so every later launch would only ping it and exit.
 */
private fun armExitWatchdog() {
    thread(name = "qplayer-exit-watchdog", isDaemon = true) {
        try {
            Thread.sleep(EXIT_GRACE_MS)
        } catch (_: InterruptedException) {
            return@thread
        }
        val stuck = Thread.getAllStackTraces().keys
            .filter { it.isAlive && !it.isDaemon }
            .joinToString { it.name }
        Logger.error("shutdown did not finish within {} ms; forcing exit (non-daemon threads: {})", EXIT_GRACE_MS, stuck)
        Runtime.getRuntime().halt(2)
    }
}

/**
 * Gives the process a stable Shell identity before the window exists, so the Windows Shell
 * surfaces its media session (SMTC) as QPlayer. Match the installer shortcuts.
 */
private fun configureWindowsAppIdentity() {
    try {
        val hr = Shell32.INSTANCE.SetCurrentProcessExplicitAppUserModelID(WString("dev.t1m3.qplayer")).toInt()
        if (hr < 0) Logger.warn("Windows AppUserModelID unavailable: 0x{}", Integer.toHexString(hr))
    } catch (t: Throwable) {
        Logger.warn("Windows AppUserModelID unavailable: {}", t)
    }
}
