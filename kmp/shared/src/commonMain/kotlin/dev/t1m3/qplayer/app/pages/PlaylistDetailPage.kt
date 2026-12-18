package dev.t1m3.qplayer.app.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.HeroHeader
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.MenuEntry
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.MiuixMenu
import dev.t1m3.qplayer.app.components.ScrollToTopFab
import dev.t1m3.qplayer.app.components.VirtualSongList
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.heroHeaderHeight
import dev.t1m3.qplayer.app.components.rememberSongSelection
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.playbackGlass
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import dev.t1m3.qplayer.app.pages.detail.CoverEditOverlay
import dev.t1m3.qplayer.app.pages.detail.FilterField
import dev.t1m3.qplayer.app.pages.detail.HeaderTapBlocker
import dev.t1m3.qplayer.app.pages.detail.LoadingIndicator
import dev.t1m3.qplayer.app.pages.detail.NoMatchesText
import dev.t1m3.qplayer.app.pages.detail.SelectBar
import dev.t1m3.qplayer.app.pages.detail.filterWidth
import dev.t1m3.qplayer.app.pages.detail.followMenuEntries
import dev.t1m3.qplayer.app.pages.detail.heroTitleBottom
import dev.t1m3.qplayer.app.pages.detail.listAlpha
import dev.t1m3.qplayer.app.pages.detail.selectBarWidth
import dev.t1m3.qplayer.app.pages.detail.swallowTaps
import dev.t1m3.qplayer.app.pages.detail.titleProgress
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import dev.t1m3.qplayer.app.shell.ShellNavigator
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/**
 * Drill-in source playlist (`PlaylistDetailPage.qml`, route `detail`): one scrolling
 * surface whose header is the hero plus the in-playlist filter. With liquid glass on (either
 * the lens or the gaussian style) there is no bar: the route header's controls become 54 dp
 * glass pills pinned over the page — back on the left, select plus overflow sharing one oval
 * on the right — refracting the recorded list. With glass off the original route header bar
 * returns. Either way the hero keeps the play-all / follow / subscribe / intelligence actions
 * inline, and select mode, reorder, intelligence and delete are unchanged.
 */
@Composable
fun PlaylistDetailPage(host: PageHost, modifier: Modifier = Modifier) {
    if (dev.t1m3.qplayer.app.LocalClaudeDesign.current) {
        ClaudePlaylistDetailPage(host, modifier)
        return
    }
    val bridge = host.bridge
    val detail by bridge.playlistDetail.state.collectDerived { it }
    val sourceId by bridge.navigation.state.collectDerived { it.openSourcePlaylistId }
    val playlistId by bridge.navigation.state.collectDerived { it.openPlaylistId }
    val accounts by bridge.account.state.collectDerived { it.sourceAccounts }
    val actions by bridge.songActions.state.collectDerived { it }
    val settings by bridge.settings.state.collectDerived { it }
    // The floating header controls belong to the liquid glass design and exist only while it
    // is on: both the lens style and the gaussian blur style count as "on".
    val glassHeader = settings.bool("liquidGlassNavigation") && isRuntimeShaderSupported()
    val glassStyle = settings.int("liquidGlassEffectsStyle")
    val state = rememberVirtualListState()
    val selection = rememberSongSelection()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var filterText by remember { mutableStateOf("") }
    var selectMode by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var followEntries by remember { mutableStateOf<List<MenuEntry>?>(null) }
    var deleteOpen by remember { mutableStateOf(false) }

    fun exitSelectMode() {
        selectMode = false
        selection.clear()
    }

    LaunchedEffect(sourceId.ifEmpty { playlistId.toString() }) {
        state.lazyListState.scrollToItem(0)
        filterText = ""
        exitSelectMode()
    }

    val loading = detail.loading
    val allTracks = detail.tracks
    val query = filterText.trim().lowercase()
    val filtered: List<SongItem> = remember(allTracks, query) {
        if (query.isEmpty()) allTracks
        else allTracks.filter { it.title.lowercase().contains(query) || it.artist.lowercase().contains(query) }
    }
    val total = allTracks.size
    val hasSource = sourceId.isNotEmpty()
    val canHeart = !loading && hasSource && detail.canHeart && total > 0
    val canFollow = !loading && hasSource
    val canSubscribe = !loading && !detail.owned && hasSource && detail.canMutate
    val canChangeCover = !loading && detail.owned && detail.coverAvailable && hasSource && detail.providerLoggedIn
    val canDelete = !loading && detail.deletable && hasSource && detail.canMutate
    val canSelect = !loading && filtered.isNotEmpty()

    val sourceName = if (!hasSource) {
        if (playlistId > 0) bridge.text("source.netease") else ""
    } else {
        val prefix = sourceId.substringBefore(':')
        accounts.firstOrNull { it.providerId == prefix }?.sourceName.orEmpty()
    }
    val heroMeta = if (total > 0) bridge.text("common.songCount", total) else ""
    val showFilter = !loading && (total > 8 || filterText.isNotEmpty())
    val toolbarHeight = if (showFilter) 76.dp else 8.dp

    fun playVisible(visibleIndex: Int) {
        val row = filtered.getOrNull(visibleIndex) ?: return
        val i = allTracks.indexOfFirst { it === row }
        if (i >= 0) bridge.playlistDetail.playPlaylistTrack(i)
    }
    fun startHeart() {
        if (hasSource) bridge.playlistDetail.startMediaIntelligenceMode(sourceId)
        else bridge.playlistDetail.startIntelligenceMode(playlistId)
    }
    fun toggleSelectMode() {
        selectMode = !selectMode
        if (!selectMode) selection.clear()
    }
    fun overflowEntries(): List<MenuEntry> = buildList {
        add(MenuEntry.Item(bridge.text("queue.tab.queue"), "queue_music") { host.openQueue() })
        if (hasSource || playlistId > 0) {
            add(
                MenuEntry.Item(bridge.text("menu.copyLink"), "link") {
                    if (hasSource) bridge.songActions.shareMedia(sourceId)
                    else bridge.library.copyPlaylistLink(playlistId)
                },
            )
        }
        if (canChangeCover) {
            add(MenuEntry.Item(bridge.text("playlist.local.pickCover"), "image") {
                bridge.playlistDetail.pickPlaylistCover()
            })
        }
        if (canDelete) {
            add(MenuEntry.Separator)
            add(MenuEntry.Item(bridge.text("common.delete"), "delete") { deleteOpen = true })
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Ui.colors.background).swallowTaps()) {
        val width = maxWidth
        val gutter = Ui.gutter(width)
        // Glass on: the 54 dp pills take 8 + 54 = 62 dp, and the hero reserves 70 dp so the
        // cover starts below them at rest. Glass off: the 64 dp route header keeps its bar.
        val headerInset = if (glassHeader) 64.dp else Ui.headerHeight
        val heroHeight = heroHeaderHeight(width, sourceName, heroMeta, headerInset)
        val headerHeight = if (loading) (if (glassHeader) 0.dp else Ui.headerHeight) else heroHeight + toolbarHeight
        val contentY = with(density) { state.contentY.toDp() }
        val progress = if (loading) 1f else titleProgress(contentY, heroTitleBottom(width, sourceName, heroMeta))
        val alpha = listAlpha(loading && filtered.isEmpty())
        val glassFadePx = with(density) { 100.dp.toPx() }
        val rawGlassProgress = (state.contentY / glassFadePx).coerceIn(0f, 1f)
        val glassAlpha = rawGlassProgress * rawGlassProgress * (3f - 2f * rawGlassProgress)
        val showGlass = glassAlpha > 0.001f
        // Record the list so the floating pills can refract what scrolls beneath them.
        val backdrop = if (glassHeader) rememberLayerBackdrop() else null

        VirtualSongList(
            bridge = bridge,
            songs = filtered,
            modifier = Modifier.fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .background(Ui.colors.background)
                .graphicsLayer { this.alpha = alpha },
            state = state,
            selection = selection,
            header = {
                if (!loading) {
                    Box(Modifier.fillMaxSize()) {
                        HeroHeader(
                            coverSource = detail.coverPath,
                            title = detail.title.ifEmpty { bridge.text("playlist.title") },
                            coverIcon = "queue_music",
                            kind = bridge.text("playlist.title"),
                            subtitle = sourceName,
                            meta = heroMeta,
                            topInset = headerInset,
                        ) {
                            MiuixButton(
                                text = bridge.text("list.playAll"),
                                onClick = { playVisible(0) },
                                icon = "play_arrow",
                                type = ButtonType.Filled,
                                enabled = filtered.isNotEmpty(),
                                cornerRadius = Ui.radiusFull,
                            )
                            if (canFollow) {
                                Box {
                                    GlyphIconButton(
                                        "library_add",
                                        onClick = { scope.launch { followEntries = followMenuEntries(bridge, sourceId) } },
                                        type = IconButtonType.FilledTonal,
                                    )
                                    MiuixMenu(
                                        expanded = followEntries != null,
                                        onDismissRequest = { followEntries = null },
                                        entries = followEntries.orEmpty(),
                                    )
                                }
                            }
                            if (canSubscribe) {
                                GlyphIconButton(
                                    if (detail.subscribed) "bookmark" else "bookmark_border",
                                    onClick = { bridge.playlistDetail.togglePlaylistSubscribe() },
                                    type = IconButtonType.FilledTonal,
                                    contentColor = if (detail.subscribed) Ui.colors.brandAccent else Color.Unspecified,
                                )
                            }
                            if (canHeart) {
                                GlyphIconButton(
                                    "auto_awesome",
                                    onClick = ::startHeart,
                                    type = IconButtonType.FilledTonal,
                                    enabled = !detail.intelligenceLoading,
                                )
                            }
                        }
                        if (canChangeCover) {
                            CoverEditOverlay(width, onClick = { bridge.playlistDetail.pickPlaylistCover() })
                        }
                        if (showFilter) {
                            val fieldY = heroHeight + 8.dp
                            FilterField(
                                bridge = bridge,
                                text = filterText,
                                onTextChange = { filterText = it },
                                enabled = glassHeader || contentY <= fieldY - Ui.headerHeight + 4.dp,
                                width = filterWidth(width),
                                modifier = Modifier.offset(gutter, fieldY),
                            )
                        }
                    }
                }
            },
            headerHeight = headerHeight,
            bottomContentInset = host.bottomContentInset + if (selectMode) 72.dp else 0.dp,
            ownedPlaylist = detail.owned,
            showOfflineBadge = detail.offline,
            selectMode = selectMode,
            rowInset = gutter,
            scrollBarTopInset = headerInset,
            reorderable = !selectMode && detail.reorderable && filterText.isEmpty(),
            onActivated = ::playVisible,
            onMove = { from, to -> bridge.playlistDetail.moveSourcePlaylistTrack(from, to) },
            onReorderCommitted = { bridge.playlistDetail.commitSourcePlaylistOrder() },
        )

        if (loading && filtered.isEmpty()) LoadingIndicator(Modifier.align(Alignment.Center))

        if (!loading && filterText.isNotEmpty() && filtered.isEmpty()) {
            NoMatchesText(
                bridge,
                Modifier.offset(gutter, headerHeight - contentY + 24.dp).width(width - gutter * 2),
            )
        }

        ScrollToTopFab(
            state,
            Modifier.align(Alignment.BottomEnd).padding(
                end = gutter,
                bottom = 16.dp + host.bottomContentInset + if (selectMode) 64.dp else 0.dp,
            ),
        )

        if (selectMode) {
            SelectBar(
                bridge = bridge,
                count = selection.count,
                allLiked = selection.allLiked(actions),
                showDelete = detail.owned,
                onSelectAll = { selection.selectAll(filtered) },
                onUnlike = {
                    bridge.songActions.unlikeMediaMany(selection.idsText)
                    exitSelectMode()
                },
                onDownload = {
                    bridge.songActions.requestDownloadQualityMany(selection.idsText)
                    exitSelectMode()
                },
                onDelete = {
                    bridge.playlistDetail.removeMediaManyFromCurrentPlaylist(selection.idsText)
                    exitSelectMode()
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = host.bottomContentInset + 4.dp)
                    .width(selectBarWidth(width)),
            )
        }

        if (glassHeader) {
            // Liquid glass on: 48 dp floating controls over content.
            val control = 48.dp
            val glassShape = RoundedCornerShape(Ui.radiusFull)
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(horizontal = gutter)
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(control)) {
                    if (showGlass) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .playbackGlass(
                                    backdrop = backdrop,
                                    shape = glassShape,
                                    glassEffectStyle = glassStyle,
                                    alpha = { glassAlpha },
                                ),
                        )
                    }
                    GlyphIconButton(
                        icon = "arrow_back",
                        onClick = { host.popPage() },
                        width = control,
                        height = control,
                        iconSize = 24.dp,
                        modifier = Modifier.clip(glassShape),
                    )
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.height(control)) {
                    if (showGlass) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .playbackGlass(
                                    backdrop = backdrop,
                                    shape = glassShape,
                                    glassEffectStyle = glassStyle,
                                    alpha = { glassAlpha },
                                ),
                        )
                    }
                    Row(
                        Modifier.height(control).clip(glassShape),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (canSelect || selectMode) {
                            GlyphIconButton(
                                icon = if (selectMode) "close" else "checklist",
                                onClick = { toggleSelectMode() },
                                width = control,
                                height = control,
                                iconSize = 24.dp,
                            )
                        }
                        Box {
                            GlyphIconButton(
                                icon = "more_vert",
                                onClick = { overflowOpen = true },
                                width = control,
                                height = control,
                                iconSize = 24.dp,
                            )
                            MiuixMenu(
                                expanded = overflowOpen,
                                onDismissRequest = { overflowOpen = false },
                                entries = overflowEntries(),
                            )
                        }
                    }
                }
            }
        } else {
            // Liquid glass off: the original route header, with its title fading in as the
            // hero scrolls under it.
            Box(Modifier.align(Alignment.TopStart).fillMaxWidth()) {
                HeaderTapBlocker()
                RouteHeader(
                    title = detail.title.ifEmpty { bridge.text("playlist.title") },
                    onBack = host::popPage,
                    titleOpacity = progress,
                    elevated = progress > 0.01f,
                ) {
                    if (canSelect || selectMode) {
                        GlyphIconButton(
                            if (selectMode) "close" else "checklist",
                            onClick = ::toggleSelectMode,
                        )
                    }
                    Box {
                        GlyphIconButton("more_vert", onClick = { overflowOpen = true })
                        MiuixMenu(
                            expanded = overflowOpen,
                            onDismissRequest = { overflowOpen = false },
                            entries = overflowEntries(),
                        )
                    }
                }
            }
        }
    }

    MiuixDialog(
        show = deleteOpen,
        onDismissRequest = { deleteOpen = false },
        title = bridge.text("playlist.delete.title"),
        text = bridge.text("playlist.delete.body", detail.title),
        icon = "delete",
        acceptText = bridge.text("common.delete"),
        rejectText = bridge.text("common.cancel"),
        onAccept = {
            if (hasSource) bridge.library.deleteMediaPlaylist(sourceId)
            else bridge.library.deletePlaylist(playlistId)
            host.popPage()
        },
    )
}
