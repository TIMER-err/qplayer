package dev.t1m3.qplayer.app.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.LocalPlaylistSort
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
import dev.t1m3.qplayer.app.design.Ui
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
import kotlinx.coroutines.launch

private val SortFields = listOf(
    LocalPlaylistSort.CUSTOM to "playlist.local.sort.custom",
    LocalPlaylistSort.TITLE to "playlist.local.sort.title",
    LocalPlaylistSort.ARTIST to "playlist.local.sort.artist",
    LocalPlaylistSort.DURATION to "playlist.local.sort.duration",
)

/**
 * Drill-in source playlist (`PlaylistDetailPage.qml`, route `detail`): one scrolling
 * surface whose header is the hero plus the in-playlist filter, a floating RouteHeader
 * whose title fades in as the hero title scrolls under it, select mode with a batch bar,
 * drag reorder, subscribe / follow-into-local / intelligence actions and delete.
 */
@Composable
fun PlaylistDetailPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val detail by bridge.playlistDetail.state.collectDerived { it }
    val sourceId by bridge.navigation.state.collectDerived { it.openSourcePlaylistId }
    val playlistId by bridge.navigation.state.collectDerived { it.openPlaylistId }
    val accounts by bridge.account.state.collectDerived { it.sourceAccounts }
    val actions by bridge.songActions.state.collectDerived { it }
    val state = rememberVirtualListState()
    val selection = rememberSongSelection()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var filterText by remember { mutableStateOf("") }
    var sortField by remember { mutableStateOf(LocalPlaylistSort.CUSTOM) }
    var sortDescending by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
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
        sortField = LocalPlaylistSort.CUSTOM
        sortDescending = false
        exitSelectMode()
    }

    val loading = detail.loading
    val allTracks = detail.tracks
    val query = filterText.trim().lowercase()
    val displayed: List<SongItem> = remember(allTracks, query, sortField, sortDescending) {
        val base = if (query.isEmpty()) allTracks
        else allTracks.filter { it.title.lowercase().contains(query) || it.artist.lowercase().contains(query) }
        val sorted = when (sortField) {
            LocalPlaylistSort.TITLE -> base.sortedBy { it.title.lowercase() }
            LocalPlaylistSort.ARTIST -> base.sortedBy { it.artist.lowercase() }
            LocalPlaylistSort.DURATION -> base.sortedBy { it.durationMs }
            else -> base
        }
        if (sortDescending && sortField.isNotEmpty()) sorted.reversed() else sorted
    }
    val total = allTracks.size
    val hasSource = sourceId.isNotEmpty()
    val canHeart = !loading && hasSource && detail.canHeart && total > 0
    val canFollow = !loading && hasSource
    val canSubscribe = !loading && !detail.owned && hasSource && detail.canMutate
    val canChangeCover = !loading && detail.owned && detail.coverAvailable && hasSource && detail.providerLoggedIn
    val canDelete = !loading && detail.deletable && hasSource && detail.canMutate
    val canSelect = !loading && displayed.isNotEmpty()

    val sourceName = if (!hasSource) {
        if (playlistId > 0) bridge.text("source.netease") else ""
    } else {
        val prefix = sourceId.substringBefore(':')
        accounts.firstOrNull { it.providerId == prefix }?.sourceName.orEmpty()
    }
    val sortLabel = if (sortField.isEmpty()) ""
    else bridge.text("playlist.local.sort.$sortField") + if (sortDescending) " ↓" else " ↑"
    val heroMeta = if (total > 0) {
        bridge.text("common.songCount", total) + if (sortLabel.isNotEmpty()) " · $sortLabel" else ""
    } else ""
    val showFilter = !loading && (total > 8 || filterText.isNotEmpty())
    val toolbarHeight = if (showFilter) 76.dp else 8.dp

    fun playVisible(visibleIndex: Int) {
        val row = displayed.getOrNull(visibleIndex) ?: return
        val i = allTracks.indexOfFirst { it === row }
        if (i >= 0) bridge.playlistDetail.playPlaylistTrack(i)
    }
    fun startHeart() {
        if (hasSource) bridge.playlistDetail.startMediaIntelligenceMode(sourceId)
        else bridge.playlistDetail.startIntelligenceMode(playlistId)
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Ui.colors.background).swallowTaps()) {
        val width = maxWidth
        val gutter = Ui.gutter(width)
        val heroHeight = heroHeaderHeight(width, sourceName, heroMeta)
        val headerHeight = if (loading) Ui.headerHeight else heroHeight + toolbarHeight
        val contentY = with(density) { state.contentY.toDp() }
        val progress = if (loading) 1f else titleProgress(contentY, heroTitleBottom(width, sourceName, heroMeta))
        val alpha = listAlpha(loading && displayed.isEmpty())

        VirtualSongList(
            bridge = bridge,
            songs = displayed,
            modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
            state = state,
            selection = selection,
            header = {
                if (!loading) {
                    Box(Modifier.fillMaxSize()) {
                        HeroHeader(
                            coverSource = detail.coverPath,
                            title = detail.title,
                            coverIcon = "queue_music",
                            kind = bridge.text("playlist.title"),
                            subtitle = sourceName,
                            meta = heroMeta,
                        ) {
                            MiuixButton(
                                text = bridge.text("list.playAll"),
                                onClick = { playVisible(0) },
                                icon = "play_arrow",
                                type = ButtonType.Filled,
                                enabled = displayed.isNotEmpty(),
                                cornerRadius = Ui.radiusFull,
                            )
                            if (total > 0) {
                                Box {
                                    GlyphIconButton(
                                        "sort",
                                        onClick = { sortOpen = true },
                                        type = IconButtonType.FilledTonal,
                                        contentColor = if (sortField.isNotEmpty()) Ui.colors.accent else Color.Unspecified,
                                    )
                                    MiuixMenu(
                                        expanded = sortOpen,
                                        onDismissRequest = { sortOpen = false },
                                        entries = SortFields.map { (key, label) ->
                                            val active = sortField == key
                                            MenuEntry.Item(
                                                text = bridge.text(label),
                                                icon = when {
                                                    !active || key.isEmpty() -> ""
                                                    sortDescending -> "arrow_downward"
                                                    else -> "arrow_upward"
                                                },
                                                selected = active,
                                            ) {
                                                val flip = if (active && key.isNotEmpty()) !sortDescending else false
                                                sortField = key
                                                sortDescending = flip
                                            }
                                        },
                                    )
                                }
                            }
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
                                    contentColor = if (detail.subscribed) Ui.colors.accent else Color.Unspecified,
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
                                enabled = contentY <= fieldY - Ui.headerHeight + 4.dp,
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
            scrollBarTopInset = Ui.headerHeight,
            reorderable = !selectMode && detail.reorderable && filterText.isEmpty() && sortField.isEmpty(),
            onActivated = ::playVisible,
            onMove = { from, to -> bridge.playlistDetail.moveSourcePlaylistTrack(from, to) },
            onReorderCommitted = { bridge.playlistDetail.commitSourcePlaylistOrder() },
        )

        if (loading && displayed.isEmpty()) LoadingIndicator(Modifier.align(Alignment.Center))

        if (!loading && filterText.isNotEmpty() && displayed.isEmpty()) {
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
                onSelectAll = { selection.selectAll(displayed) },
                onUnlike = {
                    bridge.songActions.unlikeMediaMany(selection.idsText)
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
                        onClick = {
                            selectMode = !selectMode
                            if (!selectMode) selection.clear()
                        },
                    )
                }
                Box {
                    GlyphIconButton("more_vert", onClick = { overflowOpen = true })
                    MiuixMenu(
                        expanded = overflowOpen,
                        onDismissRequest = { overflowOpen = false },
                        entries = buildList {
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
                        },
                    )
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
