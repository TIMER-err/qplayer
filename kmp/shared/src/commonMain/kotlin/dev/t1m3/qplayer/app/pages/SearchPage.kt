package dev.t1m3.qplayer.app.pages

import dev.t1m3.qplayer.app.components.ScrollBarLazyColumn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.t1m3.qplayer.app.bridge.SearchMode
import dev.t1m3.qplayer.app.components.AlbumCard
import dev.t1m3.qplayer.app.components.ArtistCard
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.PlaylistCard
import dev.t1m3.qplayer.app.components.SearchIdleView
import dev.t1m3.qplayer.app.components.SearchModePill
import dev.t1m3.qplayer.app.components.VirtualSongList
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.pages.root.CardGrid
import dev.t1m3.qplayer.app.pages.root.PageTextField
import dev.t1m3.qplayer.app.pages.root.rootTabVisible
import dev.t1m3.qplayer.app.pages.root.scrolledPastTop
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RootTab
import dev.t1m3.qplayer.app.shell.RouteType
import dev.t1m3.qplayer.app.shell.ShellNavigator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator

/** Root tab 1 (`pages/SearchPage.qml`). */
@Composable
fun SearchPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val search = bridge.search
    val colors = Ui.colors
    val state = search.state.collectDerived { it }.value
    val visible = rootTabVisible(host, RootTab.Search)
    val mode = state.mode

    var query by remember { mutableStateOf("") }
    var debounceRunning by remember { mutableStateOf(false) }
    var debounceJob by remember { mutableStateOf<Job?>(null) }
    var historyResetTick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val currentQuery by rememberUpdatedState(query)

    fun runSearch() {
        val text = currentQuery
        if (text.isNotEmpty()) runSearchNowFor(search, search.state.value.mode, text)
    }

    fun stopDebounce() {
        debounceJob?.cancel()
        debounceJob = null
        debounceRunning = false
    }

    fun runSearchNow() {
        stopDebounce()
        runSearch()
    }

    fun onQueryChanged(text: String) {
        if (text == query) return
        query = text
        search.prepareSearch(text)
        stopDebounce()
        if (text.isNotEmpty()) {
            debounceRunning = true
            debounceJob = scope.launch {
                delay(350)
                debounceRunning = false
                runSearch()
            }
        } else {
            historyResetTick++
        }
    }

    fun recordCurrentSearch() {
        if (currentQuery.isNotEmpty()) search.addSearchHistory(currentQuery)
    }

    fun selectMode(value: String) {
        if (search.state.value.mode == value) return
        search.setSearchMode(value)
        if (currentQuery.isNotEmpty()) {
            // The published mode lags the action by a pump; search by the chosen mode.
            stopDebounce()
            runSearchNowFor(search, value, currentQuery)
        }
    }

    var hotRequested by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible && !hotRequested) {
            hotRequested = true
            search.loadHotSearches()
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = maxWidth
        val compact = width < Ui.compactMax
        val pad = Ui.gutter(width)
        val contentW = max(0.dp, width - pad * 2)
        val grid = CardGrid(contentW, compact)
        val density = LocalDensity.current
        val settings by bridge.settings.state.collectDerived { it }
        val liquidGlass = settings.bool("liquidGlassNavigation") && isRuntimeShaderSupported()
        val topInset = if (liquidGlass) 64.dp else 0.dp
        var fieldHeight by remember { mutableStateOf(56.dp) }
        val fieldY = topInset + Ui.space2
        val tabsY = fieldY + fieldHeight + Ui.space3
        val headerH = tabsY + Ui.pillHeight + Ui.space3
        val idle = query.isEmpty()
        val bodyHeight = max(0.dp, maxHeight - headerH)

        val idleScroll = rememberScrollState()
        val songState = rememberVirtualListState()
        val albumState = rememberLazyListState()
        val artistState = rememberLazyListState()
        val playlistState = rememberLazyListState()

        val maxPx = with(density) { 64.dp.toPx() }
        val scrollProgress by remember(idle, mode) {
            derivedStateOf {
                val px = if (idle) {
                    idleScroll.value.toFloat()
                } else {
                    when (mode) {
                        SearchMode.SONG -> songState.contentY
                        SearchMode.ALBUM -> if (albumState.firstVisibleItemIndex > 0) maxPx else albumState.firstVisibleItemScrollOffset.toFloat()
                        SearchMode.ARTIST -> if (artistState.firstVisibleItemIndex > 0) maxPx else artistState.firstVisibleItemScrollOffset.toFloat()
                        else -> if (playlistState.firstVisibleItemIndex > 0) maxPx else playlistState.firstVisibleItemScrollOffset.toFloat()
                    }
                }
                (px / (maxPx * 0.8f)).coerceIn(0f, 1f)
            }
        }
        LaunchedEffect(visible, scrollProgress) {
            if (visible) (host as? ShellNavigator)?.rootScrollProgress = scrollProgress
        }

        // ---- idle: history + hot searches ----
        if (idle) {
            androidx.compose.runtime.key(historyResetTick) {
                SearchIdleView(
                    bridge = bridge,
                    onKeywordChosen = { keyword ->
                        if (keyword.isNotEmpty()) {
                            query = keyword
                            search.prepareSearch(keyword)
                            stopDebounce()
                            runSearchNowFor(search, search.state.value.mode, keyword)
                        }
                    },
                    modifier = Modifier.offset(y = headerH).fillMaxWidth().height(bodyHeight),
                    pad = pad,
                    bottomContentInset = host.bottomContentInset,
                    scrollState = idleScroll,
                )
            }
        } else {
            val resultCount = when (mode) {
                SearchMode.SONG -> state.rows.size
                SearchMode.ALBUM -> state.albums.size
                SearchMode.ARTIST -> state.artists.size
                else -> state.playlists.size
            }
            val reveal by animateFloatAsState(if (resultCount > 0) 1f else 0f, tween(Ui.motionBase, easing = Ui.easeEnter))
            Box(Modifier.offset(y = headerH).fillMaxWidth().height(bodyHeight)) {
                when (mode) {
                    SearchMode.SONG -> VirtualSongList(
                        bridge = bridge,
                        songs = state.rows,
                        modifier = Modifier.fillMaxSize().padding(horizontal = max(0.dp, pad - 12.dp))
                            .graphicsLayer { alpha = reveal },
                        state = songState,
                        bottomContentInset = host.bottomContentInset,
                        songMenu = true,
                        menuEligibilityFromModel = true,
                        showLikeButton = true,
                        loadMoreEnabled = state.hasMore && !state.loading,
                        onLoadMore = { search.loadMoreSearch() },
                        onActivated = { i ->
                            search.playSearchRow(state.rows[i])
                            recordCurrentSearch()
                        },
                        onLikeClicked = { recordCurrentSearch() },
                        onDownloadClicked = { recordCurrentSearch() },
                    )
                    SearchMode.ALBUM -> ResultGrid(
                        results = state.albums, grid = grid, pad = pad, state = albumState,
                        bottomInset = host.bottomContentInset, alpha = reveal, idOf = { it.id },
                    ) { album ->
                        AlbumCard(
                            bridge = bridge, album = album, tile = grid.tile,
                            onClick = { bridge.navigation.openMediaAlbum(album.id) },
                            subtitle = album.artistName,
                        )
                    }
                    SearchMode.ARTIST -> ResultGrid(
                        results = state.artists, grid = grid, pad = pad, state = artistState,
                        bottomInset = host.bottomContentInset, alpha = reveal, idOf = { it.id },
                    ) { artist ->
                        ArtistCard(
                            bridge = bridge, artist = artist, tile = grid.tile,
                            onClick = { bridge.navigation.openMediaArtist(artist.id) },
                        )
                    }
                    else -> {
                        val strideRows = grid.rows(state.playlists.size)
                        val latest by rememberUpdatedState(state)
                        val stridePx = with(density) { grid.stride.toPx() }
                        fun requestMoreIfNeeded() {
                            val s = latest
                            if (!visible || s.mode != SearchMode.PLAYLIST || !s.hasMore || s.loading) return
                            val info = playlistState.layoutInfo
                            val last = info.visibleItemsInfo.lastOrNull() ?: run {
                                if (strideRows == 0) search.loadMoreSearch()
                                return
                            }
                            // contentY + h ≥ contentHeight − bottomInset − 2·stride
                            val viewportEnd = info.viewportEndOffset
                            val remainingPx = (last.offset + last.size - viewportEnd) +
                                (info.totalItemsCount - 1 - last.index) * stridePx
                            if (remainingPx <= 2 * stridePx) search.loadMoreSearch()
                        }
                        LaunchedEffect(playlistState) {
                            snapshotFlow { playlistState.firstVisibleItemIndex to playlistState.firstVisibleItemScrollOffset }
                                .collect { requestMoreIfNeeded() }
                        }
                        LaunchedEffect(state.playlistPageRevision) {
                            delay(1)
                            requestMoreIfNeeded()
                        }
                        ResultGrid(
                            results = state.playlists, grid = grid, pad = pad, state = playlistState,
                            bottomInset = host.bottomContentInset, alpha = reveal, idOf = { it.id },
                        ) { playlist ->
                            PlaylistCard(
                                bridge = bridge, playlist = playlist, tile = grid.tile,
                                onClick = {
                                    recordCurrentSearch()
                                    bridge.navigation.openMediaPlaylist(playlist.id)
                                    host.pushPage(RouteType.Detail, playlist.id)
                                },
                            )
                        }
                    }
                }

                if (resultCount == 0 && (state.loading || debounceRunning)) {
                    InfiniteProgressIndicator(
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = Ui.space10),
                        color = colors.textSecondary,
                    )
                }
                if (resultCount == 0 && !state.loading && !debounceRunning) {
                    EmptyState(
                        icon = "search_off",
                        title = bridge.text("search.noResults.title"),
                        message = bridge.text("search.noResults.message"),
                        modifier = Modifier.fillMaxWidth().height(max(0.dp, bodyHeight - host.bottomContentInset)),
                    )
                }
            }
        }

        // ---- pinned header ----
        PageTextField(
            value = query,
            onValueChange = ::onQueryChanged,
            label = bridge.text(
                when (mode) {
                    SearchMode.ALBUM -> "search.hint.albums"
                    SearchMode.ARTIST -> "search.hint.artists"
                    SearchMode.PLAYLIST -> "search.hint.playlists"
                    else -> "search.hint.songs"
                },
            ),
            modifier = Modifier.offset(x = pad, y = fieldY).width(contentW)
                .onSizeChanged { with(density) { fieldHeight = it.height.toDp() } },
            leadingIcon = "search",
            cornerRadius = fieldHeight / 2,
            backgroundColor = colors.surfaceRaised,
            labelColor = colors.textSecondary,
            onAccepted = {
                if (query.isNotEmpty()) runSearchNow()
                keyboard?.hide()
            },
        )
        Row(Modifier.offset(x = pad, y = tabsY).height(Ui.pillHeight)) {
            val pills = listOf(
                SearchMode.SONG to "search.mode.songs",
                SearchMode.ALBUM to "search.mode.albums",
                SearchMode.ARTIST to "search.mode.artists",
                SearchMode.PLAYLIST to "search.mode.playlists",
            )
            pills.forEachIndexed { i, (value, key) ->
                if (i > 0) Spacer(Modifier.width(Ui.space2))
                SearchModePill(text = bridge.text(key), selected = mode == value, onClick = { selectMode(value) })
            }
        }
        val hairline = if (idle) idleScroll.value > 1 else when (mode) {
            SearchMode.SONG -> songState.contentY > 1f
            SearchMode.ALBUM -> albumState.scrolledPastTop()
            SearchMode.ARTIST -> artistState.scrolledPastTop()
            else -> playlistState.scrolledPastTop()
        }
        if (hairline) {
            Box(Modifier.offset(y = headerH - 1.dp).fillMaxWidth().height(1.dp).background(colors.hairline))
        }
    }
}

/** Runs the search for [keyword] in [mode] at once (an idle-view keyword tap). */
private fun runSearchNowFor(search: dev.t1m3.qplayer.app.bridge.SearchBridge, mode: String, keyword: String) {
    when (mode) {
        SearchMode.ALBUM -> search.searchAlbums(keyword)
        SearchMode.ARTIST -> search.searchArtists(keyword)
        SearchMode.PLAYLIST -> search.searchPlaylists(keyword)
        else -> {
            search.search(keyword)
            search.searchLocal(keyword)
        }
    }
}

/**
 * The windowed catalog card grid: rows every `cardH + 20`, from `gridTop` 8, columns at
 * `pad + j·(tile + colGap)`, with a scroll bar above the bottom inset.
 */
@Composable
private fun <T> ResultGrid(
    results: List<T>,
    grid: CardGrid,
    pad: Dp,
    state: LazyListState,
    bottomInset: Dp,
    alpha: Float,
    idOf: (T) -> String,
    card: @Composable (T) -> Unit,
) {
    // Lazy layout may ask for keys before recomposition. Count, keys and
    // cards must all use the same published list, not read live search state.
    val count = results.size
    ScrollBarLazyColumn(
        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
        trackPadding = PaddingValues(bottom = bottomInset),
        state = state,
        contentPadding = PaddingValues(top = Ui.space2, bottom = bottomInset),
    ) {
        items(grid.rows(count), key = { row ->
            val first = row * grid.cols
            "$first-${idOf(results[first])}"
        }, contentType = { "searchResultRow" }) { r ->
            Box(Modifier.fillMaxWidth().height(grid.stride)) {
                for (j in 0 until grid.cols) {
                    val i = r * grid.cols + j
                    if (i >= count) break
                    Box(Modifier.offset(x = pad + (grid.tile + grid.colGap) * j)) { card(results[i]) }
                }
            }
        }
    }
}
