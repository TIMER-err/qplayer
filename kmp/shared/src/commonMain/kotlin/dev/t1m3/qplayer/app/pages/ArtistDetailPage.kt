package dev.t1m3.qplayer.app.pages

import dev.t1m3.qplayer.app.components.smoothWheel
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import dev.t1m3.qplayer.app.pages.detail.HeaderTapBlocker
import dev.t1m3.qplayer.app.pages.detail.LoadingIndicator
import dev.t1m3.qplayer.app.pages.detail.heroTitleBottom
import dev.t1m3.qplayer.app.pages.detail.listAlpha
import dev.t1m3.qplayer.app.pages.detail.swallowTaps
import dev.t1m3.qplayer.app.pages.detail.titleProgress
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import kotlin.math.floor
import kotlin.math.max

private const val SongPreview = 10
private val SectionH = 44.dp

/**
 * Drill-in artist (`ArtistDetailPage.qml`, route `artist`): round-avatar hero, the
 * expandable bio, top songs (first ten, expandable) and the album grid in one windowed
 * scroller, under a floating RouteHeader.
 */
@OptIn(ExperimentalScrollBarApi::class)
@Composable
fun ArtistDetailPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val artist by bridge.artistAlbum.state.collectDerived { it.artist }
    val currentMediaId by bridge.playback.state.collectDerived { it.currentMediaId }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    var bioExpanded by remember { mutableStateOf(false) }
    var songsExpanded by remember { mutableStateOf(false) }
    var bioOverflows by remember { mutableStateOf(false) }
    val loading = artist.loading
    LaunchedEffect(loading) {
        if (loading) {
            listState.scrollToItem(0)
            bioExpanded = false
            songsExpanded = false
        }
    }

    val songs = artist.songs
    val albums = artist.albums
    val songCount = songs.size
    val albumCount = albums.size
    val heroMeta = if (albumCount > 0 || songCount > 0) bridge.text("artist.counts", albumCount, songCount) else ""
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
        val shownSongs = if (songsExpanded) songCount else minOf(songCount, SongPreview)

        if (alpha > 0.01f) {
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .smoothWheel(listState)
                    .graphicsLayer { this.alpha = alpha }
                    .verticalScrollBar(
                        listState,
                        trackPadding = PaddingValues(top = Ui.headerHeight, bottom = host.bottomContentInset + Ui.headerHeight),
                    ),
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
                if (songCount > 0) {
                    item(key = "songsHeader", contentType = "section") {
                        SectionHeader(
                            title = bridge.text("artist.topSongs"),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = gutter).height(SectionH),
                            actionText = if (songCount > SongPreview) {
                                if (songsExpanded) bridge.text("common.collapse")
                                else bridge.text("detail.showAllSongs", songCount)
                            } else null,
                            onAction = { songsExpanded = !songsExpanded },
                        )
                    }
                    items(shownSongs, key = { "song$it" }, contentType = { "song" }) { index ->
                        val song = songs[index]
                        SongRow(
                            bridge = bridge,
                            song = song,
                            onClick = { bridge.artistAlbum.playArtistSong(index) },
                            highlighted = currentMediaId.isNotEmpty() && song.key == currentMediaId,
                            contentInset = gutter,
                        )
                    }
                    item(key = "songsEnd") { Spacer(Modifier.height(24.dp)) }
                }
                if (albumCount > 0) {
                    item(key = "albumsHeader", contentType = "section") {
                        SectionHeader(
                            title = bridge.text("artist.albums"),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = gutter).height(SectionH),
                        )
                    }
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
