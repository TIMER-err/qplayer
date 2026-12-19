package dev.t1m3.qplayer.app.pages

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.t1m3.qplayer.app.bridge.LibrarySortMode
import dev.t1m3.qplayer.app.bridge.LibraryState
import dev.t1m3.qplayer.app.bridge.PlaylistItem
import dev.t1m3.qplayer.app.components.AlbumCard
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.MenuEntry
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.MiuixMenu
import dev.t1m3.qplayer.app.components.PlaylistGrid
import dev.t1m3.qplayer.app.components.VirtualPlaylistList
import dev.t1m3.qplayer.app.components.cardHeight
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import dev.t1m3.qplayer.app.pages.detail.FilterField
import dev.t1m3.qplayer.app.pages.detail.LoadingIndicator
import dev.t1m3.qplayer.app.pages.detail.filterWidth
import dev.t1m3.qplayer.app.pages.root.ChoiceChip
import dev.t1m3.qplayer.app.pages.root.PageTextField
import dev.t1m3.qplayer.app.pages.root.rootTabVisible
import dev.t1m3.qplayer.app.pages.root.skeletonAlpha
import dev.t1m3.qplayer.app.shell.AppDialog
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RootTab
import dev.t1m3.qplayer.app.shell.RouteType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import kotlin.math.floor
import kotlin.math.max as fmax

private enum class LibraryTab { MyPlaylists, LocalPlaylists, SavedAlbums }
private enum class PlaylistDisplaySort { Default, NameAsc, NameDesc, CountDesc }

private const val HIDDEN_PLAYLISTS_KEY = "hiddenPlaylistIds"

private fun parseHiddenPlaylistIds(raw: String): Set<String> =
    raw.split('\n', ',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toCollection(LinkedHashSet())

/** Root tab "我的": the user's online playlists, local playlists, and saved albums. */
@Composable
fun LibraryPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val colors = Ui.colors
    val library by bridge.library.state.collectDerived { it }
    val loggedIn by bridge.account.state.collectDerived { it.loggedIn }
    val sourceAccounts by bridge.account.state.collectDerived { it.sourceAccounts }
    val listView by bridge.settings.state.collectDerived { it.bool("libraryListView") }
    val cardSize by bridge.settings.state.collectDerived { it.int("libraryCardSize", 200).takeIf { v -> v != 0 } ?: 200 }
    val hiddenRaw by bridge.settings.state.collectDerived { it.string(HIDDEN_PLAYLISTS_KEY) }
    val hiddenIds = remember(hiddenRaw) { parseHiddenPlaylistIds(hiddenRaw) }
    val visible = rootTabVisible(host, RootTab.Library)

    var tab by rememberSaveable { mutableStateOf(LibraryTab.MyPlaylists) }
    val showMyPlaylists = tab == LibraryTab.MyPlaylists
    val showLocal = tab == LibraryTab.LocalPlaylists
    val showSavedAlbums = tab == LibraryTab.SavedAlbums
    val savedAlbumsProvider = library.savedAlbumsProviderId
    val savedAlbumsSignedIn = sourceAccounts.any { it.providerId == savedAlbumsProvider && it.loggedIn }
    LaunchedEffect(showSavedAlbums, savedAlbumsProvider, savedAlbumsSignedIn) {
        if (showSavedAlbums && savedAlbumsSignedIn) bridge.library.loadSavedAlbums()
    }
    val hasPlaylists = library.playlistCount > 0
    val creatableSources = remember(sourceAccounts) { sourceAccounts.filter { it.loggedIn && it.canCreatePlaylist } }
    val canCreate = showLocal || (showMyPlaylists && creatableSources.isNotEmpty())
    val canImport = showLocal && library.playlistTransferAvailable
    val tabHasContent = when (tab) {
        LibraryTab.MyPlaylists -> loggedIn || hasPlaylists
        LibraryTab.LocalPlaylists -> library.localPlaylistCount > 0
        LibraryTab.SavedAlbums -> false
    }

    // First visit: the chrome draws first, the grid/list is built 300 ms later (skeleton meanwhile).
    var gridLoaded by remember { mutableStateOf(false) }
    var listLoaded by remember { mutableStateOf(false) }
    var contentLoading by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        if (!gridLoaded && !listLoaded) contentLoading = true
        delay(300)
        if (listView) listLoaded = true else gridLoaded = true
        contentLoading = false
    }
    LaunchedEffect(listView) {
        if (gridLoaded || listLoaded) {
            if (listView) listLoaded = true else gridLoaded = true
        }
    }

    var pendingRemoval by remember { mutableStateOf<PlaylistItem?>(null) }
    var deleteOpen by remember { mutableStateOf(false) }
    var localDeleteOpen by remember { mutableStateOf(false) }
    var createOpen by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var selectedSourceIndex by remember { mutableIntStateOf(0) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var displaySort by rememberSaveable { mutableStateOf(PlaylistDisplaySort.Default) }
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    var filterText by rememberSaveable { mutableStateOf("") }
    var hiddenDialogOpen by remember { mutableStateOf(false) }

    fun saveHiddenIds(next: Set<String>) {
        bridge.settings.setValue(HIDDEN_PLAYLISTS_KEY, next.joinToString("\n"))
    }
    val hidePlaylist: (PlaylistItem) -> Unit = { p ->
        if (p.id.isNotEmpty() && p.id !in hiddenIds) {
            saveHiddenIds(hiddenIds + p.id)
        }
    }
    val unhidePlaylist: (String) -> Unit = { id ->
        if (id in hiddenIds) saveHiddenIds(hiddenIds - id)
    }
    val hiddenPlaylists = remember(library.myPlaylists, hiddenIds) {
        if (hiddenIds.isEmpty()) emptyList()
        else library.myPlaylists.filter { it.id in hiddenIds }
    }
    val query = filterText.trim().lowercase()
    val visibleMyPlaylists = remember(library.myPlaylists, hiddenIds, displaySort, query) {
        var list = library.myPlaylists.filter { p ->
            p.id !in hiddenIds && (query.isEmpty() ||
                p.name.lowercase().contains(query) ||
                p.sourceName.lowercase().contains(query))
        }
        list = when (displaySort) {
            PlaylistDisplaySort.Default -> list
            PlaylistDisplaySort.NameAsc -> list.sortedBy { it.name.lowercase() }
            PlaylistDisplaySort.NameDesc -> list.sortedByDescending { it.name.lowercase() }
            PlaylistDisplaySort.CountDesc -> list.sortedByDescending { it.trackCount }
        }
        list
    }
    val visibleLocalPlaylists = remember(library.localPlaylists, query) {
        if (query.isEmpty()) library.localPlaylists
        else library.localPlaylists.filter { it.name.lowercase().contains(query) }
    }

    val openPlaylist: (PlaylistItem) -> Unit = { p ->
        bridge.navigation.openMediaPlaylist(p.id)
        host.replacePage(RouteType.Detail, p.id)
    }
    val openLocalPlaylist: (PlaylistItem) -> Unit = { p ->
        bridge.navigation.openLocalPlaylist(p.id)
        host.replacePage(RouteType.LocalPlaylist, p.id)
    }
    val requestDelete: (PlaylistItem) -> Unit = { p ->
        pendingRemoval = p
        deleteOpen = true
    }
    val requestLocalDelete: (PlaylistItem) -> Unit = { p ->
        pendingRemoval = p
        localDeleteOpen = true
    }
    val unsubscribe: (PlaylistItem) -> Unit = { p -> bridge.library.setMediaPlaylistSubscribed(p.id, false) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = maxWidth
        val gutter = Ui.gutter(width)
        val compact = width < Ui.compactMax

        val toolbarButtonCount =
            (if (canImport) 1 else 0) +
                (if (showSavedAlbums && savedAlbumsSignedIn && !library.savedAlbumsLoading) 1 else 0) +
                (if (tabHasContent) 2 else 0) +
                (if (showMyPlaylists && tabHasContent) 1 else 0) +
                (if (showMyPlaylists && hiddenPlaylists.isNotEmpty()) 1 else 0)

        // ---- tab pills ----
        Row(
            Modifier.fillMaxWidth().offset(y = Ui.space1).height(Ui.pillHeight)
                .padding(start = gutter, end = gutter + Ui.iconButton * toolbarButtonCount.coerceAtLeast(1))
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Ui.space2),
        ) {
            ChoiceChip(
                label = bridge.text("library.tab.mine"), active = showMyPlaylists, onClick = { tab = LibraryTab.MyPlaylists },
                height = Ui.pillHeight, hPad = Ui.space4, minWidth = 64.dp, count = visibleMyPlaylists.size,
            )
            ChoiceChip(
                label = bridge.text("playlist.local.title"), active = showLocal, onClick = { tab = LibraryTab.LocalPlaylists },
                height = Ui.pillHeight, hPad = Ui.space4, minWidth = 64.dp, count = library.localPlaylistCount,
            )
            ChoiceChip(
                label = bridge.text("library.tab.saved"), active = showSavedAlbums, onClick = { tab = LibraryTab.SavedAlbums },
                height = Ui.pillHeight, hPad = Ui.space4, minWidth = 64.dp,
            )
        }

        // ---- toolbar actions ----
        Row(
            Modifier.align(Alignment.TopEnd)
                .padding(end = max(4.dp, gutter - 12.dp))
                .offset(y = Ui.space1 + (Ui.pillHeight - Ui.iconButton) / 2)
                .height(Ui.iconButton),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (canImport) {
                GlyphIconButton("file_download", onClick = { bridge.library.requestLocalPlaylistImport() }, type = IconButtonType.Standard)
            }
            if (showSavedAlbums && savedAlbumsSignedIn && !library.savedAlbumsLoading) {
                GlyphIconButton("refresh", onClick = { bridge.library.loadSavedAlbums() }, type = IconButtonType.Standard)
            }
            if (showMyPlaylists && hiddenPlaylists.isNotEmpty()) {
                GlyphIconButton(
                    "visibility_off",
                    onClick = { hiddenDialogOpen = true },
                    type = IconButtonType.Standard,
                    contentColor = colors.accent,
                )
            }
            if (tabHasContent) {
                GlyphIconButton(
                    if (filterOpen) "close" else "search",
                    onClick = {
                        filterOpen = !filterOpen
                        if (!filterOpen) filterText = ""
                    },
                    type = IconButtonType.Standard,
                    contentColor = if (filterOpen || filterText.isNotEmpty()) colors.accent else colors.textSecondary,
                )
                GlyphIconButton(
                    if (listView) "grid_view" else "view_list",
                    onClick = { bridge.settings.setValue("libraryListView", !listView) },
                    type = IconButtonType.Standard,
                )
            }
            if (showMyPlaylists && tabHasContent) {
                Box {
                    GlyphIconButton(
                        "sort",
                        onClick = { sortMenuOpen = true },
                        type = IconButtonType.Standard,
                        contentColor = if (displaySort != PlaylistDisplaySort.Default) colors.accent else colors.textSecondary,
                    )
                    MiuixMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                        entries = listOf(
                            MenuEntry.Item(
                                text = bridge.text("library.sort.source"),
                                selected = displaySort == PlaylistDisplaySort.Default && library.sortMode == LibrarySortMode.SOURCE,
                                action = {
                                    displaySort = PlaylistDisplaySort.Default
                                    bridge.library.setLibrarySortMode(LibrarySortMode.SOURCE)
                                },
                            ),
                            MenuEntry.Item(
                                text = bridge.text("library.sort.custom"),
                                selected = displaySort == PlaylistDisplaySort.Default && library.sortMode == LibrarySortMode.CUSTOM,
                                action = {
                                    displaySort = PlaylistDisplaySort.Default
                                    bridge.library.setLibrarySortMode(LibrarySortMode.CUSTOM)
                                },
                            ),
                            MenuEntry.Separator,
                            MenuEntry.Item(
                                text = bridge.text("library.sort.nameAsc"),
                                selected = displaySort == PlaylistDisplaySort.NameAsc,
                                action = { displaySort = PlaylistDisplaySort.NameAsc },
                            ),
                            MenuEntry.Item(
                                text = bridge.text("library.sort.nameDesc"),
                                selected = displaySort == PlaylistDisplaySort.NameDesc,
                                action = { displaySort = PlaylistDisplaySort.NameDesc },
                            ),
                            MenuEntry.Item(
                                text = bridge.text("library.sort.trackCount"),
                                selected = displaySort == PlaylistDisplaySort.CountDesc,
                                action = { displaySort = PlaylistDisplaySort.CountDesc },
                            ),
                        ),
                    )
                }
            }
        }

        val showFilterRow = filterOpen && tabHasContent
        if (showFilterRow) {
            Box(
                Modifier
                    .offset(x = gutter, y = Ui.space1 + Ui.pillHeight + Ui.space2)
                    .fillMaxWidth()
                    .padding(end = gutter * 2),
            ) {
                FilterField(
                    bridge = bridge,
                    text = filterText,
                    onTextChange = { filterText = it },
                    enabled = true,
                    width = filterWidth(width),
                    label = bridge.text("library.filter.hint"),
                )
            }
        }

        // ---- content ----
        val filterExtra = if (showFilterRow) 56.dp + Ui.space2 else 0.dp
        val contentTop = Ui.space1 + Ui.pillHeight + Ui.space2 + filterExtra
        val contentHeight = max(0.dp, maxHeight - contentTop)
        val bottomInset = host.bottomContentInset
        val myList = visibleMyPlaylists
        val mineVisible = loggedIn || hasPlaylists
        val customOrder = library.sortMode == LibrarySortMode.CUSTOM && displaySort == PlaylistDisplaySort.Default && query.isEmpty()
        val localReorderable = query.isEmpty()
        val localGridState = rememberVirtualListState()
        val localListState = rememberVirtualListState()
        val gridState = rememberVirtualListState()
        val listState = rememberVirtualListState()
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.offset(y = contentTop).fillMaxWidth().height(contentHeight),
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
            label = "Library tab",
        ) { contentTab ->
            val showLocal = contentTab == LibraryTab.LocalPlaylists
            val showMyPlaylists = contentTab == LibraryTab.MyPlaylists
            val showSavedAlbums = contentTab == LibraryTab.SavedAlbums
            val reserveFab = showLocal || (showMyPlaylists && creatableSources.isNotEmpty())
            val trailingInset = bottomInset + if (reserveFab) Ui.space4 + 60.dp else 0.dp
            if (showLocal && !listView && gridLoaded) {
                PlaylistGrid(
                    bridge = bridge, playlists = visibleLocalPlaylists, onOpen = openLocalPlaylist,
                    modifier = Modifier.fillMaxSize(), state = localGridState, bottomContentInset = trailingInset,
                    pad = gutter, topPadding = Ui.space2, minTile = cardSize.dp, pageActive = visible, reorderable = localReorderable,
                    onDelete = requestLocalDelete, onMove = { from, to -> bridge.library.moveLocalPlaylistCard(from, to) },
                )
            }
            if (showLocal && listView && listLoaded) {
                VirtualPlaylistList(
                    bridge = bridge, playlists = visibleLocalPlaylists, onOpen = openLocalPlaylist,
                    modifier = Modifier.fillMaxSize(), state = localListState, bottomContentInset = trailingInset,
                    rowInset = gutter, reorderable = localReorderable,
                    onDelete = requestLocalDelete, onMove = { from, to -> bridge.library.moveLocalPlaylistCard(from, to) },
                )
            }
            if (showMyPlaylists && !listView && mineVisible && gridLoaded) {
                PlaylistGrid(
                    bridge = bridge, playlists = myList, onOpen = openPlaylist,
                    modifier = Modifier.fillMaxSize(), state = gridState, bottomContentInset = trailingInset,
                    pad = gutter, topPadding = Ui.space2, minTile = cardSize.dp, pageActive = visible, reorderable = customOrder,
                    onDelete = requestDelete, onUnsubscribe = unsubscribe, onHide = hidePlaylist,
                    onMove = { from, to -> bridge.library.moveMyPlaylist(from, to) },
                )
            }
            if (showMyPlaylists && listView && mineVisible && listLoaded) {
                VirtualPlaylistList(
                    bridge = bridge, playlists = myList, onOpen = openPlaylist,
                    modifier = Modifier.fillMaxSize(), state = listState, bottomContentInset = trailingInset,
                    rowInset = gutter, reorderable = customOrder,
                    onDelete = requestDelete, onUnsubscribe = unsubscribe, onHide = hidePlaylist,
                    onMove = { from, to -> bridge.library.moveMyPlaylist(from, to) },
                )
            }

            val emptyModifier = Modifier.fillMaxWidth().height(max(0.dp, contentHeight - host.bottomContentInset))
            if (showLocal && library.localPlaylistCount == 0) {
                EmptyState(
                    icon = "queue_music",
                    title = bridge.text("playlist.local.empty.title"),
                    message = bridge.text("playlist.local.empty.desc"),
                    modifier = emptyModifier,
                )
            }
            if (showMyPlaylists && !loggedIn && !hasPlaylists) {
                EmptyState(
                    icon = "library_music",
                    title = bridge.text("library.tab.mine"),
                    message = bridge.text("library.signInPrompt"),
                    modifier = emptyModifier,
                    actionText = bridge.text("library.signInButton"),
                    actionIcon = "login",
                    onAction = { host.openDialog(AppDialog.Login) },
                )
            }

            if (showSavedAlbums) {
                SavedAlbumsContent(host, library, savedAlbumsSignedIn, cardSize.dp, emptyModifier)
            }

            if (contentLoading && !showSavedAlbums) {
                // PlaylistGrid's own geometry.
                val gap = if (width >= Ui.expandedMin) Ui.space6 else Ui.space4
                val minTile = cardSize.dp
                val cols = fmax(2, floor((width - gutter * 2 + gap) / (minTile + gap)).toInt())
                val tile = (width - gutter * 2 - gap * (cols - 1)) / cols
                val stride = cardHeight(tile) + gap
                val bar = colors.surfacePressed
                Box(Modifier.fillMaxSize().alpha(skeletonAlpha())) {
                    for (i in 0 until cols * 2) {
                        Box(Modifier.offset(x = gutter + (tile + gap) * (i % cols), y = Ui.space2 + stride * (i / cols)).width(tile)) {
                            Box(Modifier.size(tile).background(bar, RoundedCornerShape(Ui.radiusMd)))
                            Box(Modifier.offset(y = tile + 12.dp).size(tile * 0.7f, 14.dp).background(bar, RoundedCornerShape(7.dp)))
                        }
                    }
                }
            }
        }

        // ---- floating create action ----
        if (canCreate) {
            FloatingActionButton(
                onClick = {
                    createName = ""
                    selectedSourceIndex = 0
                    createOpen = true
                },
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = gutter, bottom = host.bottomContentInset + Ui.space4),
                containerColor = colors.accent,
            ) {
                if (compact) {
                    Glyph("add", size = 24.dp, color = colors.onAccent)
                } else {
                    Row(Modifier.padding(horizontal = Ui.space5), verticalAlignment = Alignment.CenterVertically) {
                        Glyph("add", size = 24.dp, color = colors.onAccent)
                        Spacer(Modifier.width(Ui.space2))
                        BasicText(bridge.text("library.create.title"), style = uiText(Ui.textBody, bold = true, color = colors.onAccent), maxLines = 1)
                    }
                }
            }
        }
    }

    // ---- dialogs ----
    val accept: () -> Unit = {
        if (showLocal) {
            bridge.library.createLocalPlaylist(createName)
        } else if (creatableSources.isNotEmpty()) {
            val idx = selectedSourceIndex.coerceIn(0, creatableSources.size - 1)
            bridge.library.createPlaylist(createName, creatableSources[idx].providerId)
        }
    }
    MiuixDialog(
        show = createOpen,
        onDismissRequest = { createOpen = false },
        icon = "playlist_add",
        title = bridge.text(if (showLocal) "playlist.local.create.title" else "library.create.title"),
        acceptText = bridge.text("library.create.accept"),
        rejectText = bridge.text("common.cancel"),
        onAccept = accept,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space3)) {
            if (!showLocal && creatableSources.size > 1) {
                BasicText(bridge.text("library.create.sourceLabel"), style = uiText(Ui.textCaption, color = colors.textSecondary))
                TabRowWithContour(
                    tabs = creatableSources.map { it.sourceName },
                    selectedTabIndex = selectedSourceIndex.coerceIn(0, creatableSources.size - 1),
                    onTabSelected = { selectedSourceIndex = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            PageTextField(
                value = createName,
                onValueChange = { createName = it },
                label = bridge.text("library.create.hint"),
                outlined = true,
                onAccepted = {
                    accept()
                    createOpen = false
                },
            )
        }
    }
    MiuixDialog(
        show = deleteOpen,
        onDismissRequest = { deleteOpen = false },
        icon = "delete",
        title = bridge.text("playlist.delete.title"),
        text = bridge.text("playlist.delete.body", pendingRemoval?.name ?: ""),
        acceptText = bridge.text("common.delete"),
        rejectText = bridge.text("common.cancel"),
        onAccept = {
            pendingRemoval?.let { target ->
                // Provider-qualified ids carry their source; a bare number is a legacy NetEase id.
                if (':' in target.id) bridge.library.deleteMediaPlaylist(target.id)
                else target.id.toLongOrNull()?.let { bridge.library.deletePlaylist(it) }
            }
        },
    )
    MiuixDialog(
        show = localDeleteOpen,
        onDismissRequest = { localDeleteOpen = false },
        icon = "delete",
        title = bridge.text("playlist.delete.title"),
        text = bridge.text("playlist.local.delete.body", pendingRemoval?.name ?: ""),
        acceptText = bridge.text("common.delete"),
        rejectText = bridge.text("common.cancel"),
        onAccept = { pendingRemoval?.let { bridge.library.deleteLocalPlaylist(it.id) } },
    )
    MiuixDialog(
        show = hiddenDialogOpen && hiddenPlaylists.isNotEmpty(),
        onDismissRequest = { hiddenDialogOpen = false },
        icon = "visibility_off",
        title = bridge.text("library.hidden.title", hiddenPlaylists.size),
        acceptText = bridge.text("library.hidden.restoreAll"),
        rejectText = bridge.text("common.close"),
        onAccept = {
            saveHiddenIds(emptySet())
            hiddenDialogOpen = false
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().height(minOf(300.dp, (hiddenPlaylists.size * 56).dp)),
            verticalArrangement = Arrangement.spacedBy(Ui.space2),
        ) {
            items(hiddenPlaylists, key = { it.id }) { p ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceRaised, RoundedCornerShape(Ui.radiusMd))
                        .padding(horizontal = Ui.space3, vertical = Ui.space2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = Ui.space2)) {
                        BasicText(
                            text = p.name,
                            style = uiText(Ui.textBody, color = colors.textPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (p.sourceName.isNotEmpty()) {
                            BasicText(
                                text = p.sourceName,
                                style = uiText(Ui.textCaption, color = colors.textSecondary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    MiuixButton(
                        text = bridge.text("library.hidden.restore"),
                        onClick = {
                            unhidePlaylist(p.id)
                            if (hiddenPlaylists.size <= 1) hiddenDialogOpen = false
                        },
                        type = ButtonType.FilledTonal,
                        cornerRadius = Ui.radiusFull,
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedAlbumsContent(
    host: PageHost,
    library: LibraryState,
    signedIn: Boolean,
    minTile: Dp,
    emptyModifier: Modifier,
) {
    val bridge = host.bridge
    val scope = rememberCoroutineScope()
    val title = bridge.text("library.saved.title")
    val loadMore = { bridge.library.loadSavedAlbums(append = true) }
    when {
        library.savedAlbumsProviderId.isEmpty() -> EmptyState(
            "album", title, bridge.text("library.saved.unavailable"), emptyModifier,
        )
        !signedIn -> EmptyState(
            "album", title, bridge.text("library.saved.signIn"), emptyModifier,
            actionText = bridge.text("library.signInButton"),
            actionIcon = "login",
            onAction = {
                scope.launch {
                    if (bridge.account.beginSourceLogin(library.savedAlbumsProviderId)) {
                        host.openDialog(AppDialog.Login)
                    }
                }
            },
        )
        library.savedAlbums.isEmpty() && library.savedAlbumsLoading -> Box(
            emptyModifier, contentAlignment = Alignment.Center,
        ) { LoadingIndicator() }
        library.savedAlbums.isEmpty() && !library.savedAlbumsHasMore && library.savedAlbumsFailed -> EmptyState(
            "album", title, bridge.text("library.saved.failed"), emptyModifier,
            actionText = bridge.text("common.retry"),
            onAction = { bridge.library.loadSavedAlbums() },
        )
        library.savedAlbums.isEmpty() && !library.savedAlbumsHasMore -> EmptyState(
            "album", title, bridge.text("library.saved.empty"), emptyModifier,
        )
        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val gutter = Ui.gutter(maxWidth)
            val gap = if (maxWidth >= Ui.expandedMin) Ui.space6 else Ui.space4
            val columns = fmax(2, floor((maxWidth - gutter * 2 + gap) / (minTile + gap)).toInt())
            val tile = (maxWidth - gutter * 2 - gap * (columns - 1)) / columns
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = gutter, end = gutter, top = Ui.space2, bottom = host.bottomContentInset + Ui.space4,
                ),
                verticalArrangement = Arrangement.spacedBy(gap),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                items(library.savedAlbums, key = { it.id }) { album ->
                    AlbumCard(
                        bridge, album, tile,
                        onClick = { bridge.navigation.openMediaAlbum(album.id) },
                        subtitle = album.artistName,
                    )
                }
                if (library.savedAlbumsHasMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            if (library.savedAlbumsLoading) LoadingIndicator()
                            else MiuixButton(
                                text = bridge.text(if (library.savedAlbumsFailed) "common.retry" else "library.saved.more"),
                                onClick = loadMore,
                            )
                        }
                    }
                }
            }
        }
    }
}
