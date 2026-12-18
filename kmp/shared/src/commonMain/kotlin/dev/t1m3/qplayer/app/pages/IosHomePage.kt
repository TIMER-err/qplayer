package dev.t1m3.qplayer.app.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.bridge.HomeState
import dev.t1m3.qplayer.app.bridge.PlaylistItem
import dev.t1m3.qplayer.app.components.*
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import kotlinx.coroutines.launch

@Composable
internal fun IosHomePage(
    host: PageHost,
    home: HomeState,
    state: LazyListState,
    width: Dp,
    dailyFirst: Boolean,
    openPlaylist: (PlaylistItem) -> Unit,
) {
    val bridge = host.bridge
    val gutter = Ui.gutter(width)
    val available = (width - gutter * 2).coerceAtLeast(1.dp)
    val gap = if (width < 600.dp) 12.dp else 20.dp
    val playlistsTitle = bridge.text("home.recommendPlaylists")
    val shelves =
        remember(
            home.sections,
            home.sectionPlaylists,
            home.sourceContentActive,
            home.playlists,
            playlistsTitle,
        ) {
            buildList {
                if (home.playlists.isNotEmpty()) add(playlistsTitle to home.playlists)
                if (home.sourceContentActive)
                    for (section in home.sections) {
                        val cards =
                            home.sectionPlaylists
                                .drop(section.start.coerceAtLeast(0))
                                .take(section.count.coerceAtLeast(0))
                        if (cards.isNotEmpty()) add(section.title to cards)
                    }
            }
        }
    val features =
        remember(shelves) {
            shelves
                .flatMap { (title, cards) -> cards.map { title to it } }
                .distinctBy { it.second.id }
                .take(9)
        }
    val dailyTitle = bridge.text("home.dailyRecommend")
    val songs = home.songs
    val daily: @Composable () -> Unit = {
        val groups = remember(songs) { songs.indices.chunked(4) }
        DiscoveryShelf(
            dailyTitle,
            groups.size,
            available,
            gap,
            265.dp,
            4,
            action = {
                GlyphIconButton(
                    "play_arrow",
                    { bridge.home.playRecommendation(0) },
                    width = 32.dp,
                    height = 32.dp,
                )
            },
        ) { group, tile ->
            Column(Modifier.width(tile)) {
                groups[group].forEach { i ->
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Ui.colors.hairline))
                    SongRow(
                        bridge,
                        songs[i],
                        onClick = { bridge.home.playRecommendation(i) },
                        contentInset = 0.dp,
                        showDuration = false,
                    )
                }
            }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().smoothWheel(state),
        state = state,
        contentPadding =
            PaddingValues(
                start = gutter,
                end = gutter,
                top = 8.dp,
                bottom = host.bottomContentInset + 24.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(30.dp),
    ) {
        if (features.isNotEmpty())
            item("features") {
                DiscoveryShelf(null, features.size, available, gap, 310.dp, 3) { index, tile ->
                    val (section, card) = features[index]
                    Column(Modifier.width(tile).clickable { openPlaylist(card) }) {
                        BasicText(
                            section,
                            style = uiText(11.sp, bold = true, color = Ui.colors.textSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BasicText(
                            card.name,
                            style = uiText(17.sp, color = Ui.colors.textPrimary),
                            minLines = 2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(8.dp))
                        CoverImage(
                            card.artworkUrl.ifBlank { card.cover },
                            Modifier.fillMaxWidth().aspectRatio(1.75f),
                            radius = 9.dp,
                            crop = true,
                        )
                    }
                }
            }
        if ((dailyFirst || shelves.isEmpty()) && songs.isNotEmpty()) item("songs") { daily() }
        shelves.forEachIndexed { index, (title, cards) ->
            item("shelf-$index") {
                DiscoveryShelf(title, cards.size, available, gap, 157.dp, 6) { i, tile ->
                    PlaylistCard(bridge, cards[i], tile, { openPlaylist(cards[i]) })
                }
            }
            if (index == 0 && !dailyFirst && songs.isNotEmpty()) item("songs") { daily() }
        }
    }
}

@Composable
private fun DiscoveryShelf(
    title: String?,
    count: Int,
    width: Dp,
    gap: Dp,
    minTile: Dp,
    maxColumns: Int,
    action: (@Composable () -> Unit)? = null,
    content: @Composable (Int, Dp) -> Unit,
) {
    val columns = ((width + gap) / (minTile + gap)).toInt().coerceIn(1, maxColumns)
    val tile = (width - gap * (columns - 1)) / columns
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val arrows: @Composable () -> Unit = {
        if (count > columns) {
            for (direction in listOf(-1, 1)) {
                GlyphIconButton(
                    if (direction < 0) "chevron_left" else "chevron_right",
                    {
                        scope.launch {
                            scroll.animateScrollToItem(
                                (scroll.firstVisibleItemIndex + direction * columns).coerceIn(
                                    0,
                                    count - columns,
                                )
                            )
                        }
                    },
                    width = 30.dp,
                    height = 28.dp,
                    iconSize = 20.dp,
                    enabled =
                        if (direction < 0) scroll.canScrollBackward else scroll.canScrollForward,
                )
            }
        }
    }
    Column {
        if (title != null)
            Row(
                Modifier.fillMaxWidth().height(36.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    title,
                    Modifier.weight(1f),
                    style = uiText(18.sp, bold = true, color = Ui.colors.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                action?.invoke()
                arrows()
            }
        LazyRow(state = scroll, horizontalArrangement = Arrangement.spacedBy(gap)) {
            items(count) { content(it, tile) }
        }
        if (title == null && count > columns) Row(Modifier.align(Alignment.End)) { arrows() }
    }
}
