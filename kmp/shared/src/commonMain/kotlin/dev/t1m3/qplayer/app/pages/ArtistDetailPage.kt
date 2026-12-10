package dev.t1m3.qplayer.app.pages

import dev.t1m3.qplayer.app.components.ScrollBarLazyColumn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.components.AlbumCard
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.HeroHeader
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.SectionHeader
import dev.t1m3.qplayer.app.components.SongRow
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.heroHeaderHeight
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.pages.detail.FilterField
import dev.t1m3.qplayer.app.pages.detail.HeaderTapBlocker
import dev.t1m3.qplayer.app.pages.detail.LoadingIndicator
import dev.t1m3.qplayer.app.pages.detail.NoMatchesText
import dev.t1m3.qplayer.app.pages.detail.filterWidth
import dev.t1m3.qplayer.app.pages.detail.heroTitleBottom
import dev.t1m3.qplayer.app.pages.detail.listAlpha
import dev.t1m3.qplayer.app.pages.detail.swallowTaps
import dev.t1m3.qplayer.app.pages.detail.titleProgress
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import kotlinx.coroutines.delay
import kotlin.math.floor
import kotlin.math.max

private const val TopSongsPreview = 5
private const val SongsPageSize = 5
private val SectionH = 44.dp

/**
 * Drill-in artist (`ArtistDetailPage.qml`, route `artist`): round-avatar hero, the
 * expandable bio, top 5 songs, and a 2-tab switcher between "All songs" (5 tracks per
 * page with incremental pagination) and "Albums" (grid) inside one scroller.
 */
@Composable
fun ArtistDetailPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val artist by bridge.artistAlbum.state.collectDerived { it.artist }
    val currentMediaId by bridge.playback.state.collectDerived { it.currentMediaId }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    var bioExpanded by remember { mutableStateOf(false) }
    var bioOverflows by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) }
    var songsPage by remember { mutableIntStateOf(0) }
    var pendingNextPage by remember { mutableStateOf(false) }
    var filterText by remember { mutableStateOf("") }
    var autoSearchLoads by remember { mutableIntStateOf(0) }
    val loading = artist.loading
    LaunchedEffect(loading) {
        if (loading) {
            listState.scrollToItem(0)
            bioExpanded = false
            activeTab = 0
            songsPage = 0
            pendingNextPage = false
            filterText = ""
            autoSearchLoads = 0
        }
    }

    val songs = artist.songs
    val allSongs = if (artist.supportsAllSongs) artist.allSongs else songs
    val albums = artist.albums
    val songCount = songs.size
    val albumCount = albums.size
    val totalSongCount = maxOf(artist.totalSongCount, allSongs.size)
    val query = filterText.trim().lowercase()
    val searching = query.isNotEmpty()
    val filteredSongs: List<IndexedValue<SongItem>> = remember(allSongs, query) {
        if (query.isEmpty()) emptyList()
        else allSongs.withIndex().filter { (_, s) ->
            s.title.lowercase().contains(query) ||
                s.album.lowercase().contains(query) ||
                s.artist.lowercase().contains(query)
        }
    }
    val songsTotalPages = maxOf(1, (totalSongCount + SongsPageSize - 1) / SongsPageSize)
    val songsLoadedPages = maxOf(1, (allSongs.size + SongsPageSize - 1) / SongsPageSize)
    val currentSongsPage = minOf(songsPage, maxOf(0, songsLoadedPages - 1))
    val pageSongStart = currentSongsPage * SongsPageSize
    val pageSongCount = maxOf(0, minOf(SongsPageSize, allSongs.size - pageSongStart))
    val shownTopSongs = minOf(songCount, TopSongsPreview)
    val heroMeta = if (albumCount > 0 || totalSongCount > 0) bridge.text("artist.counts", albumCount, totalSongCount) else ""

    LaunchedEffect(query) {
        autoSearchLoads = 0
    }

    LaunchedEffect(query, allSongs.size, artist.songsHasMore, artist.songsLoadingMore, filteredSongs.size) {
        if (searching && filteredSongs.isEmpty() && artist.songsHasMore && !artist.songsLoadingMore && autoSearchLoads < 5) {
            delay(300)
            autoSearchLoads += 1
            bridge.artistAlbum.loadMoreArtistSongs()
        }
    }

    LaunchedEffect(allSongs.size, artist.songsLoadingMore) {
        if (pendingNextPage && !artist.songsLoadingMore) {
            if (songsPage + 1 < songsLoadedPages) {
                songsPage += 1
            }
            pendingNextPage = false
        }
    }

    // contentY inside the hero (the only range the title fade needs); past it, saturate.
    val contentYPx by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat() else Float.MAX_VALUE / 4
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Ui.colors.background).swallowTaps()) {
        val width = maxWidth
        val gutter = Ui.gutter(width)
        val compact = width < Ui.compactMax
        val gap = if (compact) 12.dp else 16.dp
        val minTile = if (compact) 132.dp else 160.dp
        val cols = max(2, floor(((width - gutter * 2 + gap) / (minTile + gap))).toInt())
        val tile = (width - gutter * 2 - gap * (cols - 1)) / cols
        val bioWidth = minOf(Ui.readableMax, width - gutter * 2).coerceAtLeast(0.dp)
        val heroHeight = heroHeaderHeight(width, "", heroMeta)
        val progress = if (loading) 1f
        else titleProgress(with(density) { contentYPx.toDp() }, heroTitleBottom(width, "", heroMeta))
        val alpha = listAlpha(loading)

        if (alpha > 0.01f) {
            ScrollBarLazyColumn(
                Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
                trackPadding = PaddingValues(top = Ui.headerHeight, bottom = host.bottomContentInset + Ui.headerHeight),
                state = listState,
                contentPadding = PaddingValues(bottom = host.bottomContentInset),
            ) {
                item(key = "hero", contentType = "hero") {
                    Box(Modifier.fillMaxWidth().height(heroHeight + 8.dp)) {
                        HeroHeader(
                            coverSource = artist.coverPath,
                            title = artist.name,
                            coverIcon = "person",
                            round = true,
                            kind = bridge.text("detail.kind.artist"),
                            meta = heroMeta,
                        ) {
                            MiuixButton(
                                text = bridge.text("detail.playTop"),
                                onClick = { bridge.artistAlbum.playArtistSong(0) },
                                icon = "play_arrow",
                                type = ButtonType.Filled,
                                enabled = songCount > 0,
                                cornerRadius = Ui.radiusFull,
                            )
                        }
                    }
                }
                if (allSongs.isNotEmpty() || songCount > 0 || artist.supportsAllSongs) {
                    item(key = "songsFilter", contentType = "filter") {
                        Box(Modifier.fillMaxWidth().padding(start = gutter, end = gutter, top = 4.dp, bottom = 12.dp)) {
                            FilterField(
                                bridge = bridge,
                                text = filterText,
                                onTextChange = { filterText = it },
                                enabled = !loading,
                                width = filterWidth(width),
                                label = bridge.text("artist.searchInside"),
                            )
                        }
                    }
                }
                if (searching) {
                    if (filteredSongs.isNotEmpty()) {
                        items(filteredSongs, key = { "searchSong${it.index}" }, contentType = { "song" }) { (realIndex, song) ->
                            SongRow(
                                bridge = bridge,
                                song = song,
                                onClick = { bridge.artistAlbum.playArtistAllSong(realIndex) },
                                highlighted = currentMediaId.isNotEmpty() && song.key == currentMediaId,
                                contentInset = gutter,
                            )
                        }
                    } else if (!artist.songsLoadingMore) {
                        item(key = "songsNoMatches", contentType = "empty") {
                            NoMatchesText(
                                bridge,
                                Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 20.dp),
                            )
                        }
                    }
                    if (artist.songsHasMore || artist.songsLoadingMore) {
                        item(key = "songsSearchMore", contentType = "pagination") {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (artist.songsLoadingMore) {
                                    LoadingIndicator()
                                    BasicText(
                                        text = bridge.text("artist.loadingMore"),
                                        style = uiText(Ui.textCallout, color = Ui.colors.textSecondary),
                                        maxLines = 1,
                                    )
                                } else {
                                    BasicText(
                                        text = bridge.text("artist.searchLoadedHint", allSongs.size, totalSongCount),
                                        style = uiText(Ui.textCallout, color = Ui.colors.textSecondary),
                                        maxLines = 1,
                                    )
                                    MiuixButton(
                                        text = bridge.text("artist.searchLoadMore"),
                                        onClick = { bridge.artistAlbum.loadMoreArtistSongs() },
                                        type = ButtonType.FilledTonal,
                                        cornerRadius = Ui.radiusFull,
                                    )
                                }
                            }
                        }
                    } else {
                        item(key = "songsSearchEnd") { Spacer(Modifier.height(24.dp)) }
                    }
                } else {
                    if (artist.briefDesc.isNotEmpty()) {
                        item(key = "bio", contentType = "bio") {
                            Box(Modifier.fillMaxWidth().padding(start = gutter)) {
                                Column(Modifier.width(bioWidth)) {
                                    SectionHeader(
                                        title = bridge.text("detail.bio"),
                                        modifier = Modifier.fillMaxWidth().height(SectionH),
                                        actionText = if (bioOverflows) {
                                            bridge.text(if (bioExpanded) "common.collapse" else "common.expand")
                                        } else null,
                                        onAction = { bioExpanded = !bioExpanded },
                                    )
                                    BasicText(
                                        artist.briefDesc,
                                        Modifier.fillMaxWidth().clickable(
                                            remember { MutableInteractionSource() },
                                            indication = null,
                                            enabled = bioOverflows,
                                        ) { bioExpanded = !bioExpanded },
                                        style = uiText(Ui.textCallout, color = Ui.colors.textSecondary),
                                        maxLines = if (bioExpanded) Int.MAX_VALUE else 3,
                                        overflow = if (bioExpanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                                        onTextLayout = { if (!bioExpanded) bioOverflows = it.hasVisualOverflow },
                                    )
                                    Spacer(Modifier.height(24.dp))
                                }
                            }
                        }
                    }
                    if (shownTopSongs > 0) {
                        item(key = "topSongsHeader", contentType = "section") {
                            SectionHeader(
                                title = bridge.text("artist.topSongs"),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = gutter).height(SectionH),
                            )
                        }
                        items(shownTopSongs, key = { "topSong$it" }, contentType = { "song" }) { index ->
                            val song = songs[index]
                            SongRow(
                                bridge = bridge,
                                song = song,
                                onClick = { bridge.artistAlbum.playArtistSong(index) },
                                highlighted = currentMediaId.isNotEmpty() && song.key == currentMediaId,
                                contentInset = gutter,
                            )
                        }
                        item(key = "topSongsEnd") { Spacer(Modifier.height(20.dp)) }
                    }
                    if (artist.supportsAllSongs || songCount > 0 || albumCount > 0) {
                        item(key = "tabs", contentType = "tabs") {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MiuixButton(
                                    text = when {
                                        !artist.supportsAllSongs -> bridge.text("artist.topSongs")
                                        totalSongCount > 0 -> bridge.text("artist.allSongsTab", totalSongCount)
                                        else -> bridge.text("artist.allSongs")
                                    },
                                    onClick = { activeTab = 0 },
                                    type = if (activeTab == 0) ButtonType.FilledTonal else ButtonType.Text,
                                    cornerRadius = Ui.radiusFull,
                                )
                                MiuixButton(
                                    text = if (albumCount > 0) {
                                        bridge.text("artist.albumsTab", albumCount)
                                    } else bridge.text("artist.albums"),
                                    onClick = { activeTab = 1 },
                                    type = if (activeTab == 1) ButtonType.FilledTonal else ButtonType.Text,
                                    cornerRadius = Ui.radiusFull,
                                )
                            }
                        }
                    }
                    if (activeTab == 0 && (allSongs.isNotEmpty() || artist.supportsAllSongs)) {
                        items(pageSongCount, key = { "pageSong${pageSongStart + it}" }, contentType = { "song" }) { offset ->
                            val realIndex = pageSongStart + offset
                            val song = allSongs[realIndex]
                            SongRow(
                                bridge = bridge,
                                song = song,
                                onClick = { bridge.artistAlbum.playArtistAllSong(realIndex) },
                                highlighted = currentMediaId.isNotEmpty() && song.key == currentMediaId,
                                contentInset = gutter,
                            )
                        }
                        if (songsTotalPages > 1 || artist.songsHasMore || artist.songsLoadingMore) {
                            item(key = "songsPagination", contentType = "pagination") {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    MiuixButton(
                                        text = bridge.text("artist.prevPage"),
                                        onClick = {
                                            pendingNextPage = false
                                            songsPage = maxOf(0, currentSongsPage - 1)
                                        },
                                        icon = "chevron_left",
                                        type = ButtonType.FilledTonal,
                                        enabled = currentSongsPage > 0,
                                        cornerRadius = Ui.radiusFull,
                                    )
                                    BasicText(
                                        text = if (artist.songsLoadingMore) {
                                            bridge.text("artist.loadingMore")
                                        } else {
                                            bridge.text("artist.pageIndicator", currentSongsPage + 1, songsTotalPages)
                                        },
                                        style = uiText(Ui.textCallout, color = Ui.colors.textSecondary),
                                        maxLines = 1,
                                    )
                                    MiuixButton(
                                        text = bridge.text(if (allSongs.isEmpty() && !artist.songsLoadingMore) {
                                            "common.retry"
                                        } else "artist.nextPage"),
                                        onClick = {
                                            if (allSongs.isEmpty() && artist.songsHasMore) {
                                                bridge.artistAlbum.loadMoreArtistSongs()
                                            } else if (currentSongsPage + 1 < songsLoadedPages) {
                                                songsPage = currentSongsPage + 1
                                            } else if (artist.songsHasMore) {
                                                pendingNextPage = true
                                                bridge.artistAlbum.loadMoreArtistSongs()
                                            }
                                        },
                                        icon = "chevron_right",
                                        type = ButtonType.FilledTonal,
                                        enabled = !artist.songsLoadingMore &&
                                            (currentSongsPage + 1 < songsLoadedPages || artist.songsHasMore),
                                        cornerRadius = Ui.radiusFull,
                                    )
                                }
                            }
                        } else {
                            item(key = "songsEnd") { Spacer(Modifier.height(24.dp)) }
                        }
                    }
                    if (activeTab == 1 && albumCount > 0) {
                        val rows = (albumCount + cols - 1) / cols
                        items(rows, key = { "albums$it" }, contentType = { "albumRow" }) { r ->
                            AlbumGridRow(r, cols, albumCount, tile, gap, gutter) { i ->
                                val album = albums[i]
                                AlbumCard(
                                    bridge = bridge,
                                    album = album,
                                    tile = tile,
                                    onClick = { bridge.navigation.openMediaAlbum(album.id) },
                                )
                            }
                        }
                        item(key = "albumsEnd") { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }
        }

        if (loading) LoadingIndicator(Modifier.align(Alignment.Center))

        Box(Modifier.align(Alignment.TopStart).fillMaxWidth()) {
            HeaderTapBlocker()
            RouteHeader(
                title = artist.name,
                onBack = host::popPage,
                titleOpacity = progress,
                elevated = !loading && progress > 0.01f,
            )
        }
    }
}

/** One row of the album grid: [cols] cards of [tile], [gap] apart, then [gap] below. */
@Composable
private fun AlbumGridRow(
    row: Int,
    cols: Int,
    count: Int,
    tile: Dp,
    gap: Dp,
    gutter: Dp,
    card: @Composable (index: Int) -> Unit,
) {
    // Callers pass only valid rows; the last row may be short.
    Row(
        Modifier.fillMaxWidth().padding(start = gutter, end = gutter, bottom = gap),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        for (c in 0 until cols) {
            val i = row * cols + c
            Box(Modifier.width(tile)) { if (i < count) card(i) }
        }
    }
}
