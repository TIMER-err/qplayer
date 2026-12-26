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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import dev.t1m3.qplayer.app.components.MenuEntry
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.MiuixMenu
import dev.t1m3.qplayer.app.components.PlaylistGrid
import dev.t1m3.qplayer.app.components.ScrollBarLazyColumn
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
import dev.t1m3.qplayer.app.shell.SourceSetupPrompt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import kotlin.math.floor
import kotlin.math.max as fmax

private enum class LibraryTab { MyPlaylists, LocalPlaylists, SavedAlbums }

private const val HiddenPlaylistsKey = "hiddenPlaylistIds"
private const val DisplaySortKey = "libraryPlaylistDisplaySort"

private enum class PlaylistDisplaySort(val label: String, val comparator: Comparator<PlaylistItem>? = null) {
    Source("library.sort.source"),
    Custom("library.sort.custom"),
    NameAsc("library.sort.nameAsc", Comparator { a, b -> a.name.compareTo(b.name, ignoreCase = true) }),
    NameDesc("library.sort.nameDesc", Comparator { a, b -> b.name.compareTo(a.name, ignoreCase = true) }),
    CountDesc("library.sort.trackCount", compareByDescending { it.trackCount }),
}

private fun hiddenIds(raw: String): Set<String> =
    if (raw.isEmpty()) emptySet() else raw.lineSequence().filter(String::isNotEmpty).toSet()

private fun PlaylistItem.hideId(): String =
    if (':' in id) id else "netease:playlist:$id"

private fun actionLabel(label: String): Modifier =
    Modifier.semantics { contentDescription = label }

/** Root tab "我的": the user's online playlists, local playlists, and saved albums. */
@Composable
fun LibraryPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val colors = Ui.colors
    val library by bridge.library.state.collectDerived { it }
    val loggedIn by bridge.account.state.collectDerived { it.loggedIn }
    val sourceAccounts by bridge.account.state.collectDerived { it.sourceAccounts }
    val setupRequired by bridge.plugins.state.collectDerived { it.sourceSetupRequired }
    val listView by bridge.settings.state.collectDerived { it.bool("libraryListView") }
    val cardSize by bridge.settings.state.collectDerived { it.int("libraryCardSize", 200).takeIf { v -> v != 0 } ?: 200 }
    val hiddenSetting by bridge.settings.state.collectDerived { it.string(HiddenPlaylistsKey) }
    val displaySortSetting by bridge.settings.state.collectDerived { it.string(DisplaySortKey) }
    val hidden = remember(hiddenSetting) { hiddenIds(hiddenSetting) }
    val visible = rootTabVisible(host, RootTab.Library)

    var tab by rememberSaveable { mutableStateOf(if (setupRequired) LibraryTab.LocalPlaylists else LibraryTab.MyPlaylists) }
    val showMyPlaylists = tab == LibraryTab.MyPlaylists
    val showLocal = tab == LibraryTab.LocalPlaylists
    val showSavedAlbums = tab == LibraryTab.SavedAlbums
    val savedAlbumsProvider = library.savedAlbumsProviderId
    val savedAlbumsSignedIn = sourceAccounts.any { it.providerId == savedAlbumsProvider && it.loggedIn }
    LaunchedEffect(showSavedAlbums, savedAlbumsProvider, savedAlbumsSignedIn, setupRequired) {
        if (showSavedAlbums && savedAlbumsSignedIn && !setupRequired) bridge.library.loadSavedAlbums()
    }
    val hasPlaylists = library.playlistCount > 0
    val creatableSources = remember(sourceAccounts) { sourceAccounts.filter { it.loggedIn && it.canCreatePlaylist } }
    val canCreate = showLocal || (showMyPlaylists && !setupRequired && creatableSources.isNotEmpty())
    val canImport = showLocal && library.playlistTransferAvailable
    val tabHasContent = when (tab) {
        LibraryTab.MyPlaylists -> !setupRequired && (loggedIn || hasPlaylists)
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
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    var filterText by rememberSaveable { mutableStateOf("") }
    var hiddenDialogOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(hidden.isEmpty()) {
        if (hidden.isEmpty()) hiddenDialogOpen = false
    }
    val filterFocus = remember { FocusRequester() }
    val localGridState = rememberVirtualListState()
    val localListState = rememberVirtualListState()
    val gridState = rememberVirtualListState()
    val listState = rememberVirtualListState()
    val activeListState = if (showLocal) {
        if (listView) localListState else localGridState
    } else if (listView) listState else gridState

    fun updateFilter(text: String) {
        if (text.trim() != filterText.trim()) activeListState.lazyListState.requestScrollToItem(0)
        filterText = text
    }

    fun selectTab(next: LibraryTab) {
        if (tab == next) return
        tab = next
        filterOpen = false
        filterText = ""
    }

    val displaySort = PlaylistDisplaySort.entries.firstOrNull {
        it.comparator != null && it.name == displaySortSetting
    } ?: if (library.sortMode == LibrarySortMode.CUSTOM) PlaylistDisplaySort.Custom else PlaylistDisplaySort.Source

    fun selectSort(sort: PlaylistDisplaySort) {
        bridge.settings.setValue(DisplaySortKey, if (sort.comparator != null) sort.name else "")
        when (sort) {
            PlaylistDisplaySort.Source -> bridge.library.setLibrarySortMode(LibrarySortMode.SOURCE)
            PlaylistDisplaySort.Custom -> bridge.library.setLibrarySortMode(LibrarySortMode.CUSTOM)
            else -> Unit
        }
    }

    fun updateHidden(id: String, hide: Boolean) {
        val current = hiddenIds(bridge.settings.state.value.string(HiddenPlaylistsKey))
        val next = if (hide) current + id else current - id
        bridge.settings.setValue(HiddenPlaylistsKey, next.joinToString("\n"))
    }

    val allMine = library.myPlaylists
    val (shownMine, hiddenMine) = remember(allMine, hidden) {
        if (hidden.isEmpty()) allMine to emptyList()
        else allMine.partition { it.hideId() !in hidden }
    }
    val orderedMine = remember(shownMine, displaySort) {
        displaySort.comparator?.let { shownMine.sortedWith(it) } ?: shownMine
    }
    val query = filterText.trim()
    val myList = remember(orderedMine, query) {
        if (query.isEmpty()) orderedMine else orderedMine.filter {
            it.name.contains(query, ignoreCase = true) || it.sourceName.contains(query, ignoreCase = true)
        }
    }
    val localList = remember(library.localPlaylists, query) {
        if (query.isEmpty()) library.localPlaylists
        else library.localPlaylists.filter { it.name.contains(query, ignoreCase = true) }
    }
    val customOrder = displaySort == PlaylistDisplaySort.Custom && query.isEmpty() && allMine === library.sourcePlaylists

    fun moveOnline(from: Int, to: Int) {
        val fromId = myList[from].id
        val toId = myList[to].id
        bridge.library.moveMyPlaylist(
            allMine.indexOfFirst { it.id == fromId },
            allMine.indexOfFirst { it.id == toId },
        )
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
        val canRefresh = showSavedAlbums && !setupRequired && savedAlbumsSignedIn && !library.savedAlbumsLoading
        val canSort = showMyPlaylists && tabHasContent
        val canRestore = showMyPlaylists && !setupRequired && hidden.isNotEmpty()
        val showFilter = filterOpen && tabHasContent
        val actionCount = (if (canImport || canRefresh) 1 else 0) +
            (if (tabHasContent) 2 else 0) + (if (canSort) 1 else 0) + (if (canRestore) 1 else 0)
        val actionWidth = Ui.iconButton + 2.dp
        val actionsWidth = actionWidth * actionCount
        val maxActionsWidth = actionsWidth + if (canSort && !canRestore) actionWidth else 0.dp
        val separateActions = actionCount > 1 && width - gutter * 2 - maxActionsWidth < 320.dp
        val tabsEnd = Ui.space1 + Ui.pillHeight
        val filterTop = tabsEnd + Ui.space2 + if (separateActions) Ui.iconButton + Ui.space2 else 0.dp

        // ---- tab pills ----
        Row(
            Modifier.fillMaxWidth().offset(y = Ui.space1).height(Ui.pillHeight)
                .padding(start = gutter, end = gutter + if (separateActions) 0.dp else actionsWidth)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Ui.space2),
        ) {
            ChoiceChip(
                label = bridge.text("library.tab.mine"), active = showMyPlaylists, onClick = { selectTab(LibraryTab.MyPlaylists) },
                height = Ui.pillHeight, hPad = Ui.space4, minWidth = 64.dp, count = shownMine.size,
            )
            ChoiceChip(
                label = bridge.text("playlist.local.title"), active = showLocal, onClick = { selectTab(LibraryTab.LocalPlaylists) },
                height = Ui.pillHeight, hPad = Ui.space4, minWidth = 64.dp, count = library.localPlaylistCount,
            )
            ChoiceChip(
                label = bridge.text("library.tab.saved"), active = showSavedAlbums, onClick = { selectTab(LibraryTab.SavedAlbums) },
                height = Ui.pillHeight, hPad = Ui.space4, minWidth = 64.dp,
            )
        }

        // ---- toolbar actions ----
        Row(
            Modifier.align(Alignment.TopEnd)
                .padding(end = gutter)
                .offset(y = if (separateActions) tabsEnd + Ui.space2 else Ui.space1 + (Ui.pillHeight - Ui.iconButton) / 2)
                .height(Ui.iconButton),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (canImport) {
                GlyphIconButton(
                    "file_download", onClick = { bridge.library.requestLocalPlaylistImport() },
                    modifier = actionLabel(bridge.text("playlist.local.import")),
                )
            }
            if (canRefresh) {
                GlyphIconButton(
                    "refresh", onClick = { bridge.library.loadSavedAlbums() },
                    modifier = actionLabel(bridge.text("common.refresh")),
                )
            }
            if (canRestore) {
                GlyphIconButton(
                    "visibility_off", onClick = { hiddenDialogOpen = true },
                    modifier = actionLabel(bridge.text("library.hidden.title", hidden.size)),
                )
            }
            if (tabHasContent) {
                GlyphIconButton(
                    if (filterOpen) "close" else "search",
                    onClick = {
                        filterOpen = !filterOpen
                        if (!filterOpen) updateFilter("")
                    },
                    modifier = actionLabel(bridge.text(if (filterOpen) "common.close" else "nav.search")),
                )
                GlyphIconButton(
                    if (listView) "grid_view" else "view_list",
                    onClick = { bridge.settings.setValue("libraryListView", !listView) },
                    modifier = actionLabel(bridge.text(if (listView) "library.view.grid" else "library.view.list")),
                )
            }
            if (canSort) {
                Box {
                    GlyphIconButton(
                        "sort", onClick = { sortMenuOpen = true },
                        modifier = actionLabel(bridge.text("library.sort.title")),
                    )
                    MiuixMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                        entries = if (!sortMenuOpen) emptyList() else PlaylistDisplaySort.entries.map { sort ->
                            MenuEntry.Item(
                                text = bridge.text(sort.label),
                                selected = displaySort == sort,
                                action = {
                                    if (displaySort != sort) {
                                        activeListState.lazyListState.requestScrollToItem(0)
                                        selectSort(sort)
                                    }
                                },
                            )
                        },
                    )
                }
            }
        }

        if (showFilter) {
            FilterField(
                bridge = bridge,
                text = filterText,
                onTextChange = ::updateFilter,
                enabled = true,
                width = filterWidth(width),
                modifier = Modifier.offset(x = gutter, y = filterTop).focusRequester(filterFocus),
                label = bridge.text(if (showLocal) "library.filter.localHint" else "library.filter.hint"),
                clearable = true,
            )
            LaunchedEffect(visible) { if (visible) filterFocus.requestFocus() }
        }

        // ---- content ----
        val contentTop = filterTop + if (showFilter) 56.dp + Ui.space2 else 0.dp
        val contentHeight = max(0.dp, maxHeight - contentTop)
        val bottomInset = host.bottomContentInset
        val mineVisible = loggedIn || hasPlaylists
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.offset(y = contentTop).fillMaxWidth().height(contentHeight),
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
            label = "Library tab",
        ) { contentTab ->
            val showLocal = contentTab == LibraryTab.LocalPlaylists
            val showMyPlaylists = contentTab == LibraryTab.MyPlaylists
            val showSavedAlbums = contentTab == LibraryTab.SavedAlbums
            val emptyModifier = Modifier.fillMaxWidth().height(max(0.dp, contentHeight - host.bottomContentInset))
            if (!showLocal && setupRequired) {
                SourceSetupPrompt(bridge, emptyModifier)
                return@AnimatedContent
            }
            val reserveFab = showLocal || (showMyPlaylists && creatableSources.isNotEmpty())
            val trailingInset = bottomInset + if (reserveFab) Ui.space4 + 60.dp else 0.dp
            if (showLocal && !listView && gridLoaded) {
                PlaylistGrid(
                    bridge = bridge, playlists = localList, onOpen = openLocalPlaylist,
                    modifier = Modifier.fillMaxSize(), state = localGridState, bottomContentInset = trailingInset,
                    pad = gutter, topPadding = Ui.space2, minTile = cardSize.dp, pageActive = visible, reorderable = query.isEmpty(),
                    onDelete = requestLocalDelete, onMove = { from, to -> bridge.library.moveLocalPlaylistCard(from, to) },
                )
            }
            if (showLocal && listView && listLoaded) {
                VirtualPlaylistList(
                    bridge = bridge, playlists = localList, onOpen = openLocalPlaylist,
                    modifier = Modifier.fillMaxSize(), state = localListState, bottomContentInset = trailingInset,
                    rowInset = gutter, reorderable = query.isEmpty(),
                    onDelete = requestLocalDelete, onMove = { from, to -> bridge.library.moveLocalPlaylistCard(from, to) },
                )
            }
            if (showMyPlaylists && !listView && mineVisible && gridLoaded) {
                PlaylistGrid(
                    bridge = bridge, playlists = myList, onOpen = openPlaylist,
                    modifier = Modifier.fillMaxSize(), state = gridState, bottomContentInset = trailingInset,
                    pad = gutter, topPadding = Ui.space2, minTile = cardSize.dp, pageActive = visible, reorderable = customOrder,
                    onDelete = requestDelete, onUnsubscribe = unsubscribe, onHide = { updateHidden(it.hideId(), true) },
                    onMove = ::moveOnline,
                )
            }
            if (showMyPlaylists && listView && mineVisible && listLoaded) {
                VirtualPlaylistList(
                    bridge = bridge, playlists = myList, onOpen = openPlaylist,
                    modifier = Modifier.fillMaxSize(), state = listState, bottomContentInset = trailingInset,
                    rowInset = gutter, reorderable = customOrder,
                    onDelete = requestDelete, onUnsubscribe = unsubscribe, onHide = { updateHidden(it.hideId(), true) },
                    onMove = ::moveOnline,
                )
            }

            val noMatches = query.isNotEmpty() && when (contentTab) {
                LibraryTab.LocalPlaylists -> library.localPlaylistCount > 0 && localList.isEmpty()
                LibraryTab.MyPlaylists -> shownMine.isNotEmpty() && myList.isEmpty()
                LibraryTab.SavedAlbums -> false
            }
            if (noMatches) {
                EmptyState(
                    icon = "search",
                    title = bridge.text("search.noResults.title"),
                    message = bridge.text("library.filter.noMatches"),
                    modifier = emptyModifier,
                )
            } else if (showMyPlaylists && shownMine.isEmpty() && hiddenMine.isNotEmpty()) {
                val hiddenTitle = bridge.text("library.hidden.title", hidden.size)
                EmptyState(
                    icon = "visibility_off",
                    title = hiddenTitle,
                    message = "",
                    modifier = emptyModifier,
                    actionText = bridge.text("library.hidden.manage"),
                    onAction = { hiddenDialogOpen = true },
                )
            }
            if (showLocal && library.localPlaylistCount == 0) {
                EmptyState(
                    icon = "queue_music",
                    title = bridge.text("playlist.local.empty.title"),
                    message = bridge.text("playlist.local.empty.desc"),
                    modifier = emptyModifier,
                    actionText = if (canImport) bridge.text("playlist.local.import") else "",
                    onAction = bridge.library::requestLocalPlaylistImport,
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
                    onAction = {
                        val providerId = (sourceAccounts.firstOrNull { it.primary && !it.loggedIn }
                            ?: sourceAccounts.firstOrNull { !it.loggedIn }
                            ?: sourceAccounts.firstOrNull { it.primary }
                            ?: sourceAccounts.firstOrNull())?.providerId
                        if (providerId.isNullOrEmpty()) {
                            host.openDialog(AppDialog.Login)
                        } else {
                            scope.launch {
                                if (bridge.account.beginSourceLogin(providerId)) {
                                    host.openDialog(AppDialog.Login)
                                }
                            }
                        }
                    },
                )
            }

            if (showSavedAlbums) {
                SavedAlbumsContent(host, library, savedAlbumsSignedIn, cardSize.dp, emptyModifier)
            }

            if (contentLoading && ((showLocal && localList.isNotEmpty()) || (showMyPlaylists && myList.isNotEmpty()))) {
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
        show = hiddenDialogOpen && hidden.isNotEmpty(),
        onDismissRequest = { hiddenDialogOpen = false },
        icon = "visibility_off",
        title = bridge.text("library.hidden.title", hidden.size),
        text = if (hiddenMine.isEmpty()) bridge.text("library.hidden.unavailable") else "",
        acceptText = bridge.text("library.hidden.restoreAll"),
        rejectText = bridge.text("common.close"),
        onAccept = { bridge.settings.setValue(HiddenPlaylistsKey, "") },
    ) {
        if (hiddenMine.isNotEmpty()) {
            ScrollBarLazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 280.dp),
                state = rememberLazyListState(),
                verticalArrangement = Arrangement.spacedBy(Ui.space2),
            ) {
                items(hiddenMine, key = { it.hideId() }) { playlist ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = Ui.space1),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Ui.space3),
                    ) {
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                text = playlist.name,
                                style = uiText(Ui.textBody, color = colors.textPrimary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (playlist.sourceName.isNotEmpty()) {
                                BasicText(
                                    text = playlist.sourceName,
                                    style = uiText(Ui.textCaption, color = colors.textSecondary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        MiuixButton(
                            text = bridge.text("library.hidden.restore"),
                            onClick = {
                                updateHidden(playlist.hideId(), false)
                                if (hidden.size == 1) hiddenDialogOpen = false
                            },
                            type = ButtonType.FilledTonal,
                            cornerRadius = Ui.radiusFull,
                        )
                    }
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
