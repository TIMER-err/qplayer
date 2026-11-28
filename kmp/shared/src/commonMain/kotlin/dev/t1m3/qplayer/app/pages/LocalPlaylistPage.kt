package dev.t1m3.qplayer.app.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.LocalPlaylistSort
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.PlaylistSubscription
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.HeroHeader
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.MenuEntry
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.MiuixMenu
import dev.t1m3.qplayer.app.components.ScrollToTopFab
import dev.t1m3.qplayer.app.components.SectionHeader
import dev.t1m3.qplayer.app.components.VirtualSongList
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.heroHeaderHeight
import dev.t1m3.qplayer.app.components.rememberSongSelection
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import dev.t1m3.qplayer.app.pages.detail.CoverEditOverlay
import dev.t1m3.qplayer.app.pages.detail.FilterField
import dev.t1m3.qplayer.app.pages.detail.HeaderTapBlocker
import dev.t1m3.qplayer.app.pages.detail.NoMatchesText
import dev.t1m3.qplayer.app.pages.detail.SelectBar
import dev.t1m3.qplayer.app.pages.detail.filterWidth
import dev.t1m3.qplayer.app.pages.detail.heroCoverRect
import dev.t1m3.qplayer.app.pages.detail.heroTitleBottom
import dev.t1m3.qplayer.app.pages.detail.selectBarWidth
import dev.t1m3.qplayer.app.pages.detail.swallowTaps
import dev.t1m3.qplayer.app.pages.detail.titleProgress
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import top.yukonga.miuix.kmp.basic.TextField

private val SortFields = listOf(
    LocalPlaylistSort.CUSTOM to "playlist.local.sort.custom",
    LocalPlaylistSort.TITLE to "playlist.local.sort.title",
    LocalPlaylistSort.ARTIST to "playlist.local.sort.artist",
    LocalPlaylistSort.DURATION to "playlist.local.sort.duration",
    LocalPlaylistSort.ADDED to "playlist.local.sort.added",
    LocalPlaylistSort.SOURCE to "playlist.local.sort.source",
)

/**
 * A local playlist (`LocalPlaylistPage.qml`, route `localPlaylist`): hero with play /
 * sort / sync, a cover menu on the cover, the collapsible followed-sources panel, the
 * filter, select mode, drag reorder in custom order, and rename / export / delete.
 */
@Composable
fun LocalPlaylistPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val local by bridge.localPlaylist.state.collectDerived { it }
    val playlistId by bridge.navigation.state.collectDerived { it.openLocalPlaylistId }
    val transferAvailable by bridge.library.state.collectDerived { it.playlistTransferAvailable }
    val actions by bridge.songActions.state.collectDerived { it }
    val state = rememberVirtualListState()
    val selection = rememberSongSelection()
    val density = LocalDensity.current

    var filterText by remember { mutableStateOf("") }
    var showSources by remember { mutableStateOf(false) }
    var selectMode by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var coverOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var deleteOpen by remember { mutableStateOf(false) }

    fun exitSelectMode() {
        selectMode = false
        selection.clear()
    }

    LaunchedEffect(playlistId) {
        state.lazyListState.scrollToItem(0)
        filterText = ""
        showSources = false
        exitSelectMode()
    }

    val all = local.tracks
    val subs = local.subscriptions
    val query = filterText.trim().lowercase()
    val filtered: List<SongItem> = remember(all, query) {
        if (query.isEmpty()) all
        else all.filter { it.title.lowercase().contains(query) || it.artist.lowercase().contains(query) }
    }
    val total = all.size
    val sourceCount = subs.size

    // The filter hides rows but never reorders them: map a visible row back by identity.
    fun playlistIndexOf(visibleIndex: Int): Int {
        val row = filtered.getOrNull(visibleIndex) ?: return -1
        return all.indexOfFirst { it === row }
    }

    val sortLabel = if (local.sortField.isEmpty()) ""
    else bridge.text("playlist.local.sort.${local.sortField}") + if (local.sortDescending) " ↓" else " ↑"
    val heroSubtitle = if (sourceCount > 0) bridge.text("detail.sourcesCount", sourceCount) else ""
    val heroMeta = if (local.syncing) bridge.text("playlist.local.syncing")
    else (if (total > 0) bridge.text("common.songCount", total) else bridge.text("common.songCountEmpty")) +
        if (sortLabel.isNotEmpty()) " · $sortLabel" else ""
    val showFilter = total > 8 || filterText.isNotEmpty()
    val sourcesHeight = if (showSources && sourceCount > 0) 44.dp + 72.dp * sourceCount else 0.dp
    val toolbarHeight = sourcesHeight + if (showFilter) 76.dp else 8.dp

    val coverEntries = buildList {
        add(MenuEntry.Item(bridge.text("playlist.local.pickCover"), "image") {
            bridge.localPlaylist.pickLocalPlaylistCover(playlistId)
        })
        if (local.customCover) {
            add(MenuEntry.Item(bridge.text("playlist.local.clearCover"), "hide_image") {
                bridge.localPlaylist.clearLocalPlaylistCover(playlistId)
            })
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Ui.colors.background).swallowTaps()) {
        val width = maxWidth
        val gutter = Ui.gutter(width)
        val heroHeight = heroHeaderHeight(width, heroSubtitle, heroMeta)
        val headerHeight = heroHeight + toolbarHeight
        val contentY = with(density) { state.contentY.toDp() }
        val progress = titleProgress(contentY, heroTitleBottom(width, heroSubtitle, heroMeta))

        VirtualSongList(
            bridge = bridge,
            songs = filtered,
            modifier = Modifier.fillMaxSize(),
            state = state,
            selection = selection,
            header = {
                Box(Modifier.fillMaxSize()) {
                    HeroHeader(
                        coverSource = local.cover,
                        title = local.title,
                        coverIcon = "queue_music",
                        kind = bridge.text("detail.kind.localPlaylist"),
                        subtitle = heroSubtitle,
                        subtitleLink = true,
                        meta = heroMeta,
                        onSubtitleClick = { showSources = !showSources },
                    ) {
                        MiuixButton(
                            text = bridge.text("list.playAll"),
                            onClick = { bridge.localPlaylist.playLocalPlaylist(playlistId) },
                            icon = "play_arrow",
                            type = ButtonType.Filled,
                            enabled = total > 0,
                            cornerRadius = Ui.radiusFull,
                        )
                        if (total > 0) {
                            Box {
                                GlyphIconButton(
                                    "sort",
                                    onClick = { sortOpen = true },
                                    type = IconButtonType.FilledTonal,
                                    contentColor = if (local.sortField.isNotEmpty()) Ui.colors.accent else Color.Unspecified,
                                )
                                MiuixMenu(
                                    expanded = sortOpen,
                                    onDismissRequest = { sortOpen = false },
                                    entries = SortFields.map { (key, label) ->
                                        val active = local.sortField == key
                                        val descending = local.sortDescending
                                        MenuEntry.Item(
                                            text = bridge.text(label),
                                            icon = when {
                                                !active -> ""
                                                key.isEmpty() -> "check"
                                                descending -> "arrow_downward"
                                                else -> "arrow_upward"
                                            },
                                        ) {
                                            val flip = if (active && key.isNotEmpty()) !descending else false
                                            bridge.localPlaylist.setLocalPlaylistSort(playlistId, key, flip)
                                        }
                                    },
                                    offset = DpOffset(0.dp, Ui.iconButton),
                                    outlined = true,
                                )
                            }
                        }
                        if (sourceCount > 0) {
                            GlyphIconButton(
                                "sync",
                                onClick = { bridge.localPlaylist.refreshLocalPlaylist(playlistId) },
                                type = IconButtonType.FilledTonal,
                                enabled = !local.syncing,
                            )
                        }
                    }
                    val coverSize = heroCoverRect(width).third
                    CoverEditOverlay(width, onClick = { coverOpen = true }) {
                        MiuixMenu(
                            expanded = coverOpen,
                            onDismissRequest = { coverOpen = false },
                            entries = coverEntries,
                            offset = DpOffset(coverSize / 2, coverSize / 2),
                            outlined = true,
                        )
                    }
                    if (sourcesHeight > 0.dp) {
                        FollowedSources(
                            bridge = bridge,
                            subs = subs,
                            onCollapse = { showSources = false },
                            onUnfollow = { bridge.library.unfollowSourcePlaylist(playlistId, it.sourcePlaylistId) },
                            modifier = Modifier
                                .offset(gutter, heroHeight)
                                .width(width - gutter * 2)
                                .height(sourcesHeight),
                        )
                    }
                    if (showFilter) {
                        val fieldY = heroHeight + sourcesHeight + 8.dp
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
            },
            headerHeight = headerHeight,
            bottomContentInset = host.bottomContentInset + if (selectMode) 72.dp else 0.dp,
            highlightCurrent = true,
            removable = true,
            selectMode = selectMode,
            rowInset = gutter,
            scrollBarTopInset = Ui.headerHeight,
            reorderable = !selectMode && local.reorderable && filterText.isEmpty(),
            onActivated = { v ->
                val i = playlistIndexOf(v)
                if (i >= 0) bridge.localPlaylist.playLocalPlaylistIndex(playlistId, i)
            },
            onRemove = { v ->
                val i = playlistIndexOf(v)
                if (i >= 0) bridge.localPlaylist.removeFromLocalPlaylistAt(playlistId, i)
            },
            onMove = { from, to -> bridge.localPlaylist.moveLocalPlaylistTrack(playlistId, from, to) },
            onReorderCommitted = { bridge.localPlaylist.commitLocalPlaylistOrder(playlistId) },
        )

        // Empty and no-match states sit under the header block, not over the hero.
        if (total == 0) {
            Box(Modifier.offset(0.dp, headerHeight - contentY).fillMaxWidth().height(260.dp)) {
                EmptyState(
                    icon = "queue_music",
                    title = bridge.text("playlist.local.tracksEmpty.title"),
                    message = bridge.text("playlist.local.tracksEmpty.desc"),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (filterText.isNotEmpty() && filtered.isEmpty() && total > 0) {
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
                showDelete = true,
                onSelectAll = { selection.selectAll(filtered) },
                onUnlike = {
                    bridge.songActions.unlikeMediaMany(selection.idsText)
                    exitSelectMode()
                },
                onDelete = {
                    bridge.localPlaylist.removeMediaManyFromLocalPlaylist(playlistId, selection.idsText)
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
                title = local.title.ifEmpty { bridge.text("detail.kind.localPlaylist") },
                onBack = host::popPage,
                titleOpacity = progress,
                elevated = progress > 0.01f,
            ) {
                if (total > 0 || selectMode) {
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
                            if (transferAvailable) {
                                add(MenuEntry.Item(bridge.text("playlist.local.export"), "file_upload") {
                                    bridge.localPlaylist.requestLocalPlaylistExport(playlistId)
                                })
                            }
                            addAll(coverEntries)
                            add(MenuEntry.Separator)
                            add(MenuEntry.Item(bridge.text("playlist.local.rename"), "edit") {
                                renameText = local.title
                                renameOpen = true
                            })
                            add(MenuEntry.Item(bridge.text("common.delete"), "delete") { deleteOpen = true })
                        },
                        offset = DpOffset(0.dp, Ui.iconButton),
                        outlined = true,
                    )
                }
            }
        }
    }

    val acceptRename = { bridge.localPlaylist.renameLocalPlaylist(playlistId, renameText) }
    MiuixDialog(
        show = renameOpen,
        onDismissRequest = { renameOpen = false },
        title = bridge.text("playlist.local.rename.title"),
        icon = "edit",
        acceptText = bridge.text("common.save"),
        rejectText = bridge.text("common.cancel"),
        onAccept = acceptRename,
    ) {
        TextField(
            value = renameText,
            onValueChange = { renameText = it },
            modifier = Modifier.fillMaxWidth(),
            label = bridge.text("library.create.hint"),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                acceptRename()
                renameOpen = false
            }),
        )
    }

    MiuixDialog(
        show = deleteOpen,
        onDismissRequest = { deleteOpen = false },
        title = bridge.text("playlist.delete.title"),
        text = bridge.text("playlist.local.delete.body", local.title),
        icon = "delete",
        acceptText = bridge.text("common.delete"),
        rejectText = bridge.text("common.cancel"),
        onAccept = {
            bridge.library.deleteLocalPlaylist(playlistId)
            host.popPage()
        },
    )
}

/** Followed source playlists panel: SectionHeader + 64 dp cards every 72 dp. */
@Composable
private fun FollowedSources(
    bridge: PlayerBridge,
    subs: List<PlaylistSubscription>,
    onCollapse: () -> Unit,
    onUnfollow: (PlaylistSubscription) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    Column(modifier) {
        SectionHeader(
            title = bridge.text("playlist.local.followedSources"),
            modifier = Modifier.fillMaxWidth().height(44.dp),
            actionText = bridge.text("common.collapse"),
            onAction = onCollapse,
        )
        subs.forEachIndexed { index, sub ->
            if (index > 0) Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().height(64.dp)
                    .clip(RoundedCornerShape(Ui.radiusMd)).background(colors.surfaceRaised),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(12.dp))
                CoverImage(sub.artworkUrl, Modifier.size(40.dp), radius = Ui.radiusSm, icon = "queue_music", iconSize = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(end = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText(
                        sub.name.ifEmpty { sub.sourcePlaylistId },
                        style = uiText(Ui.textBody, color = colors.textPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val error = sub.lastError.isNotEmpty()
                    BasicText(
                        if (error) sub.lastError
                        else sub.providerName.ifEmpty { sub.provider } + " · " +
                            bridge.text("playlist.local.followedCount", sub.trackCount),
                        style = uiText(Ui.textCaption, color = if (error) colors.danger else colors.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                GlyphIconButton("bookmark_remove", onClick = { onUnfollow(sub) }, contentColor = colors.textSecondary)
                Spacer(Modifier.width(12.dp))
            }
        }
    }
}
