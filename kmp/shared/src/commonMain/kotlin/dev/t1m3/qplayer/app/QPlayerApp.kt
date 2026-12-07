package dev.t1m3.qplayer.app

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.shell.blockInput
import dev.t1m3.qplayer.app.dialogs.AppDialogs
import dev.t1m3.qplayer.app.pages.AccountPage
import dev.t1m3.qplayer.app.pages.AlbumDetailPage
import dev.t1m3.qplayer.app.pages.ArtistDetailPage
import dev.t1m3.qplayer.app.pages.CachedSongsPage
import dev.t1m3.qplayer.app.pages.HomePage
import dev.t1m3.qplayer.app.pages.LibraryPage
import dev.t1m3.qplayer.app.pages.LocalPage
import dev.t1m3.qplayer.app.pages.LocalPlaylistPage
import dev.t1m3.qplayer.app.pages.PlaylistDetailPage
import dev.t1m3.qplayer.app.pages.RecentPlaybackPage
import dev.t1m3.qplayer.app.pages.SearchPage
import dev.t1m3.qplayer.app.player.ComposeLyricScene
import dev.t1m3.qplayer.app.player.LyricBackdrop
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.app.player.LyricPage
import dev.t1m3.qplayer.app.player.LyricScene
import dev.t1m3.qplayer.app.player.LyricTransition
import dev.t1m3.qplayer.app.player.LocalLyricTransition
import dev.t1m3.qplayer.app.player.MiniPlayer
import dev.t1m3.qplayer.app.player.MiniPlayerSurface
import dev.t1m3.qplayer.app.player.TemperaLayer
import dev.t1m3.qplayer.app.player.miniPlayerHeight
import dev.t1m3.qplayer.app.settings.PluginSettingsPage
import dev.t1m3.qplayer.app.settings.SettingsPage
import dev.t1m3.qplayer.app.shell.AppNavigationRail
import dev.t1m3.qplayer.app.shell.BottomNav
import dev.t1m3.qplayer.app.shell.DebugLogOverlay
import dev.t1m3.qplayer.app.shell.FullscreenExitIndicator
import dev.t1m3.qplayer.app.shell.LocalShellBack
import dev.t1m3.qplayer.app.shell.ManagedPageLoader
import dev.t1m3.qplayer.app.shell.NavItem
import dev.t1m3.qplayer.app.shell.NoticeStack
import dev.t1m3.qplayer.app.shell.QueueSheet
import dev.t1m3.qplayer.app.shell.RootHeader
import dev.t1m3.qplayer.app.shell.RootTab
import dev.t1m3.qplayer.app.shell.RouteType
import dev.t1m3.qplayer.app.shell.ShellBackRegistry
import dev.t1m3.qplayer.app.shell.ShellInsets
import dev.t1m3.qplayer.app.shell.ShellNavigator
import dev.t1m3.qplayer.app.shell.SourceSetupPrompt
import dev.t1m3.qplayer.app.shell.UpdateProgressPill
import dev.t1m3.qplayer.app.shell.bottomNavBarHeight
import dev.t1m3.qplayer.app.shell.rememberAppActions
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import kotlin.math.abs

/**
 * Root of the Compose UI shared by every platform: the `Main.qml` shell. Root tabs,
 * the route stack and its transitions, the responsive rail / bottom bar, the
 * MiniPlayer, the lyric and Tempera layers, the queue sheet, notices, dialogs and
 * back handling. Must sit inside [QPlayerTheme].
 *
 * @param insets safe-area insets relative to this composable
 * @param lyricScene how this platform draws the lyric page body
 * @param lyricMotion the lyric page's per-frame motion; hosts that gate their own
 *   chrome on the lyric slide (the desktop title bar) pass theirs
 * @param temperaScene the independent Tempera artwork, under its shared controls
 */
@Composable
fun QPlayerApp(
    bridge: PlayerBridge,
    insets: ShellInsets,
    lyricScene: LyricScene = ComposeLyricScene,
    lyricMotion: LyricMotion = remember { LyricMotion() },
    modifier: Modifier = Modifier,
    temperaScene: (@Composable (Boolean, LyricMotion) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val settings by bridge.settings.state.collectAsState()
    val system by bridge.system.state.collectAsState()
    val lyricsOpen by bridge.lyrics.state.collectDerived { it.lyricsOpen }
    val temperaOpen by bridge.lyrics.state.collectDerived { it.temperaOpen }
    val navigation by bridge.navigation.state.collectAsState()
    val plugins by bridge.plugins.state.collectAsState()
    val nav = remember(bridge) { ShellNavigator(bridge, scope, settings.bool("showLocalTab")) }
    val registry = remember { ShellBackRegistry() }
    val miniCoverLayer = rememberGraphicsLayer()
    val lyricTransition = remember(lyricMotion, miniCoverLayer) { LyricTransition(lyricMotion, miniCoverLayer) }
    val actions = rememberAppActions(bridge)

    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    SideEffect {
        nav.dismissTextInput = {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
    }

    // ---- settings the shell follows ----------------------------------------------------
    val showLocalTab = settings.bool("showLocalTab")
    LaunchedEffect(showLocalTab) { nav.updateShowLocalTab(showLocalTab) }
    val preset = settings.int("pageTransitionPreset")
    LaunchedEffect(preset) { nav.updatePreset(preset) }
    // Liquid glass needs runtime shaders (Android API 33+); without them the ordinary chrome draws.
    val liquidGlass = settings.bool("liquidGlassNavigation") && isRuntimeShaderSupported()

    // ---- UI -> core pushes ---------------------------------------------------------------
    LaunchedEffect(nav.queueSheetOpen) { bridge.system.setQueueOpen(nav.queueSheetOpen) }
    LaunchedEffect(nav.showLog) { bridge.system.setLogVisible(nav.showLog) }
    LaunchedEffect(nav) { nav.runPrewarm() }
    LaunchedEffect(nav, lyricMotion) {
        snapshotFlow { lyricMotion.slide > 0.001f }.collect { nav.lyricPageShown = it }
    }

    // ---- controller-driven routing and one-shot events --------------------------------------
    OnEvent(navigation.pageNavigationRevision) {
        val state = bridge.navigation.state.value
        if (state.pageNavigationRevision <= 0) return@OnEvent
        when (state.pageNavigationTarget) {
            "artist" -> nav.pushPage(RouteType.Artist, state.pageNavigationEntityId)
            "album" -> nav.pushPage(RouteType.Album, state.pageNavigationEntityId)
        }
    }
    OnEvent(navigation.pluginSettingsRevision) {
        val state = bridge.navigation.state.value
        if (state.pluginSettingsRevision > 0) nav.pushPage(RouteType.PluginSettings, state.pluginSettingsId)
    }
    OnEvent(navigation.debugRouteRevision) {
        val state = bridge.navigation.state.value
        if (state.debugRouteRevision <= 0) return@OnEvent
        when (state.debugRouteType) {
            "tab" -> state.debugRouteId.toIntOrNull()?.let(nav::switchToIndex)
            "settings" -> nav.replacePage(RouteType.Settings)
            "lyrics" -> nav.pushPage(RouteType.Lyrics)
            "detail" -> nav.pushPage(RouteType.Detail, state.debugRouteId)
            "pop" -> nav.popPage()
            "home" -> nav.goHome()
        }
    }
    OnChange(lyricsOpen) { nav.onLyricsOpenChanged(it) }
    OnEvent(navigation.backTick) { nav.handleBack(registry, lyricMotion.temperaVisible) }
    OnEvent(navigation.toastRevision) {
        val toast = bridge.navigation.state.value.toast
        if (toast.isNotEmpty()) nav.showToast(toast)
    }
    OnChange(system.update.progress) { progress ->
        if (progress == -2) nav.showToast(bridge.text("update.downloadFailed"))
    }

    val navItems = remember(nav.rootTabs, settings.values) {
        nav.rootTabs.map { tab ->
            when (tab) {
                RootTab.Home -> NavItem(tab, "recommend", bridge.text("nav.home"))
                RootTab.Search -> NavItem(tab, "search", bridge.text("nav.search"))
                RootTab.Local -> NavItem(tab, "folder", bridge.text("nav.local"))
                RootTab.Library -> NavItem(tab, "library_music", bridge.text("nav.library"))
            }
        }
    }

    val colors = Ui.colors
    CompositionLocalProvider(LocalShellBack provides registry, LocalLyricTransition provides lyricTransition) {
        Scaffold(modifier = modifier, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { _ ->
            BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
                val width = maxWidth
                val height = maxHeight
                // Responsive breakpoints: compact < 600, medium 600-839, expanded >= 840.
                val wide = width >= Ui.compactMax
                val expanded = width >= Ui.expandedMin
                LaunchedEffect(wide) { bridge.system.setWideLayout(wide) }

                val railTarget = if (!wide) 0.dp else if (expanded) Ui.sidebarWide else Ui.sidebarNarrow
                val railWidth by animateDpAsState(railTarget, tween(200, easing = Ui.easeEnter))
                val railRight = insets.left + railWidth

                // MiniPlayer geometry, anchored to the bottom bar's top.
                val bottomNavHeight = if (wide) insets.bottom else bottomNavBarHeight(insets.bottom, liquidGlass)
                val miniSide = if (liquidGlass) 24.dp else 12.dp
                val miniX = railRight + miniSide
                val miniWidth = max(0.dp, width - miniX - insets.right - miniSide)
                val miniHeight = miniPlayerHeight(miniWidth, liquidGlass)
                val miniGap = if (wide) miniSide else 8.dp
                val miniY = height - bottomNavHeight - miniGap - miniHeight
                // Every page extends behind the player and pads its scroll by this.
                val bottomContentInset = max(0.dp, height - miniY + 8.dp)
                SideEffect {
                    nav.bottomContentInset = bottomContentInset
                    nav.topInset = insets.top
                    nav.bottomInset = insets.bottom
                    nav.wide = wide
                }

                val overlay = nav.currentOverlay
                val rootEnabled = overlay == null && !lyricsOpen
                val backdrop = if (liquidGlass) rememberLayerBackdrop() else null

                // ---- the page layer (recorded for the glass chrome when it is on) -------
                Box(
                    Modifier.fillMaxSize()
                        .drawWithContent {
                            val slide = lyricMotion.slide
                            if (slide >= 0.999f) return@drawWithContent
                            if (slide > 0.001f && backdrop != null) {
                                val layer = backdrop.graphicsLayer
                                if (
                                    !layer.isReleased &&
                                    layer.size.width > 0 &&
                                    abs(layer.size.width - size.width.toInt()) <= 1 &&
                                    abs(layer.size.height - size.height.toInt()) <= 1
                                ) {
                                    val t = slide.coerceIn(0f, 1f)
                                    val s = 1f - 0.04f * t
                                    scale(s, s, pivot = center) {
                                        drawLayer(layer)
                                    }
                                    return@drawWithContent
                                }
                            }
                            drawContent()
                        }
                        .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier.sinkWhenLyricOpen(lyricMotion))
                        .background(colors.background),
                ) {
                    if (wide) {
                        AppNavigationRail(
                            nav = nav,
                            actions = actions,
                            items = navItems,
                            expanded = expanded,
                            topInset = insets.top,
                            bottomInset = insets.bottom,
                            modifier = Modifier.offset(x = insets.left).width(railWidth).fillMaxHeight(),
                        )
                    }

                    // Root-page chrome shares the root motion; outside the page wrap so
                    // incoming routes use the full viewport.
                    Box(
                        Modifier
                            .offset(x = railRight, y = insets.top)
                            .width(max(0.dp, width - railRight - insets.right))
                            .height(Ui.headerHeight)
                            .rootMotion(nav)
                            .then(if (rootEnabled) Modifier else Modifier.blockInput()),
                    ) {
                        // Fully faded mid-switch it draws nothing (alpha 0); while a route
                        // is open it is input-blocked, as QML's `visible: opacity > 0.001`.
                        RootHeader(
                            nav = nav,
                            title = navItems.getOrNull(nav.page)?.text.orEmpty(),
                            actions = actions,
                        )
                    }

                    // Root content keeps a fixed header offset; route pages use the full wrap.
                    Box(
                        Modifier.fillMaxSize()
                            .padding(top = insets.top, start = railRight, end = insets.right)
                            .clipToBounds(),
                    ) {
                        Box(
                            Modifier.fillMaxSize().padding(top = Ui.headerHeight)
                                .rootMotion(nav)
                                .then(if (rootEnabled) Modifier else Modifier.blockInput()),
                        ) {
                            // Built pages stay composed and keep their state; only the
                            // current one is measured and drawn.
                            for (tab in RootTab.entries) {
                                val index = nav.rootTabs.indexOf(tab)
                                if (index < 0 || !nav.isLoaded(tab)) continue
                                key(tab) {
                                    Box(Modifier.fillMaxSize().keepAlive(nav.page == index)) {
                                        when (tab) {
                                            RootTab.Home -> HomePage(nav)
                                            RootTab.Search -> SearchPage(nav)
                                            RootTab.Local -> LocalPage(nav)
                                            RootTab.Library -> LibraryPage(nav)
                                        }
                                    }
                                }
                            }
                        }

                        ManagedPageLoader(nav, RouteType.Detail) { PlaylistDetailPage(nav) }
                        ManagedPageLoader(nav, RouteType.LocalPlaylist) { LocalPlaylistPage(nav) }
                        ManagedPageLoader(nav, RouteType.Artist) { ArtistDetailPage(nav) }
                        ManagedPageLoader(nav, RouteType.Album) { AlbumDetailPage(nav) }
                        ManagedPageLoader(nav, RouteType.Recent) { RecentPlaybackPage(nav) }
                        ManagedPageLoader(nav, RouteType.Settings) { SettingsPage(nav) }
                        ManagedPageLoader(nav, RouteType.Account) { AccountPage(nav) }
                        ManagedPageLoader(nav, RouteType.PluginSettings) { PluginSettingsPage(nav) }
                        ManagedPageLoader(nav, RouteType.CachedSongs) { CachedSongsPage(nav) }
                    }

                    // Online destinations share one setup affordance. Sized from the final
                    // navigation footprint, not the animated rail width.
                    val showSourceSetupPrompt = plugins.sourceSetupRequired && when (overlay) {
                        null -> nav.page == 0 || nav.page == 1 || nav.page == nav.libraryPageIndex
                        RouteType.Detail, RouteType.Artist, RouteType.Album, RouteType.Account -> true
                        else -> false
                    }
                    if (showSourceSetupPrompt) {
                        val promptY = insets.top + if (overlay == null) Ui.headerHeight else 0.dp
                        SourceSetupPrompt(
                            bridge = bridge,
                            modifier = Modifier
                                .offset(x = insets.left + railTarget, y = promptY)
                                .size(
                                    max(0.dp, width - insets.left - insets.right - railTarget),
                                    max(0.dp, miniY - promptY),
                                ),
                        )
                    }
                }

                val miniBounds = Modifier.offset(x = miniX, y = miniY).width(miniWidth)
                MiniPlayerSurface(liquidGlass, backdrop, miniBounds.height(miniHeight).hideWhenLyricFull(lyricMotion))

                if (!wide) {
                    BottomNav(
                        items = navItems,
                        currentIndex = if (liquidGlass) nav.nextPage else nav.page,
                        bottomInset = insets.bottom,
                        liquidGlass = liquidGlass,
                        backdrop = backdrop,
                        onNavigate = nav::switchToIndex,
                        modifier = Modifier.align(Alignment.BottomStart)
                            .padding(start = railRight, end = insets.right)
                            .hideWhenLyricFull(lyricMotion),
                    )
                }

                // Put both sets of transport controls above the animated backdrop.
                LyricBackdrop(nav.bridge, lyricScene, lyricMotion)
                MiniPlayer(
                    host = nav,
                    liquidGlass = liquidGlass,
                    onLyricsRequested = { nav.pushPage(RouteType.Lyrics) },
                    onQueueRequested = nav::openQueue,
                    modifier = miniBounds.hideWhenLyricFull(lyricMotion),
                )

                // Now playing grows from the placed MiniPlayer, independently of the page preset.
                LyricPage(
                    bridge = nav.bridge,
                    scene = lyricScene,
                    motion = lyricMotion,
                    toasts = nav.lyricNotices,
                    onCloseRequested = nav::popPage,
                    modifier = Modifier.fillMaxSize(),
                )

                temperaScene?.invoke(temperaOpen, lyricMotion)
                TemperaLayer(host = nav, motion = lyricMotion, modifier = Modifier.fillMaxSize())

                QueueSheet(
                    host = nav,
                    open = nav.queueSheetOpen,
                    contentLeft = railRight,
                    topInset = insets.top,
                    rightInset = insets.right,
                    bottomInset = insets.bottom,
                    onDismissRequest = nav::closeQueue,
                )

                AppDialogs(host = nav, open = nav.dialog, onDismiss = { nav.dialog = null })

                // In-app update download progress (-1 idle, 0..100, -2 failed).
                val updateProgress = system.update.progress
                if (updateProgress in 0..99) {
                    val pillWidth = min(320.dp, miniWidth)
                    UpdateProgressPill(
                        bridge = bridge,
                        progress = updateProgress,
                        width = pillWidth,
                        modifier = Modifier.offset(x = miniX + (miniWidth - pillWidth) / 2, y = miniY - 54.dp),
                    )
                }

                // Above the floating player bar (and bottom navigation), never over it.
                if (!nav.lyricPageShown) {
                    NoticeStack(
                        state = nav.notices,
                        modifier = Modifier.padding(start = railRight, end = insets.right),
                        bottomInset = bottomContentInset + 4.dp,
                    )
                }

                val hostWindow = system.hostWindow
                FullscreenExitIndicator(
                    bridge = bridge,
                    fullscreen = hostWindow.fullscreen,
                    holding = hostWindow.fullscreenExitHold,
                    progress = hostWindow.fullscreenExitProgress.toFloat(),
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = 24.dp)
                        .size(min(260.dp, width - 32.dp), 128.dp),
                )

                if (nav.showLog) {
                    DebugLogOverlay(
                        bridge = bridge,
                        topInset = insets.top,
                        bottomInset = insets.bottom,
                        onCloseRequest = { nav.showLog = false },
                    )
                }
            }
        }
    }
}

/** The root destinations' and root header's shared transform (`rootPageMotion`). */
private fun Modifier.rootMotion(nav: ShellNavigator): Modifier = graphicsLayer {
    val motion = nav.motion
    alpha = motion.contentOpacity
    scaleX = motion.contentScale
    scaleY = motion.contentScale
    translationX = motion.contentX * density
    translationY = motion.contentY * density
}

/** Draw-phase hide while the lyric page covers the shell, avoiding Frame-1 re-measure/layout storms. */
private fun Modifier.hideWhenLyricFull(motion: LyricMotion): Modifier = graphicsLayer {
    alpha = if (motion.slide >= 0.999f) 0f else 1f
}

/** GPU-only depth sink when liquid glass backdrop is disabled. */
private fun Modifier.sinkWhenLyricOpen(motion: LyricMotion): Modifier = graphicsLayer {
    val t = motion.slide.coerceIn(0f, 1f)
    val s = 1f - 0.04f * t
    scaleX = s
    scaleY = s
}

/** Composed but neither measured nor drawn while hidden, like a QML `visible: false` page. */
private fun Modifier.keepAlive(visible: Boolean): Modifier = layout { measurable, constraints ->
    if (!visible) {
        layout(constraints.maxWidth, constraints.maxHeight) {}
    } else {
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

/** Fires [block] when [value] changes after the first composition (a QML `on…Changed`). */
@Composable
private fun OnEvent(value: Long, block: () -> Unit) {
    val current by rememberUpdatedState(block)
    val seen = remember { longArrayOf(value) }
    LaunchedEffect(value) {
        if (value != seen[0]) {
            seen[0] = value
            current()
        }
    }
}

@Composable
private fun <T> OnChange(value: T, block: (T) -> Unit) {
    val current by rememberUpdatedState(block)
    val seen = remember { arrayOf<Any?>(value) }
    LaunchedEffect(value) {
        if (value != seen[0]) {
            seen[0] = value
            current(value)
        }
    }
}
