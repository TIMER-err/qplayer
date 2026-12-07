package dev.t1m3.qplayer.app.pages

import dev.t1m3.qplayer.app.components.smoothWheel
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import dev.t1m3.qplayer.app.bridge.PlaylistItem
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.HomeDailyHero
import dev.t1m3.qplayer.app.components.PullToRefresh
import dev.t1m3.qplayer.app.components.PlaylistCard
import dev.t1m3.qplayer.app.components.SectionHeader
import dev.t1m3.qplayer.app.components.SongRow
import dev.t1m3.qplayer.app.components.cardHeight
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.pages.root.CardGrid
import dev.t1m3.qplayer.app.pages.root.skeletonAlpha
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

private val GreetH = 36.dp
private val HdrTop = Ui.space4
private val HdrH = Ui.space4 + 40.dp + Ui.space2

/** One block of the home viewport, top to bottom (the QML's absolute positions, as lazy items). */
private sealed interface HomeBlock {
    val key: String
    val height: Dp

    data object Greeting : HomeBlock {
        override val key = "greeting"
        override val height = GreetH
    }

    data class Hero(override val height: Dp) : HomeBlock {
        override val key = "hero"
    }

    data class Header(override val key: String, val title: String, val playAll: Boolean = false) : HomeBlock {
        override val height = HdrH
    }

    data class Card(override val key: String, val playlist: PlaylistItem) : HomeBlock {
        override val height = 0.dp
    }

    data class Daily(val index: Int, val song: SongItem) : HomeBlock {
        override val key = "daily-$index"
        override val height = Ui.rowHeight
    }

    data class Gap(override val key: String, override val height: Dp) : HomeBlock
}

@OptIn(ExperimentalTime::class)
private fun greetingKey(): String {
    val h = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).hour
    return when {
        h < 6 -> "home.greeting.night"
        h < 12 -> "home.greeting.morning"
        h < 14 -> "home.greeting.noon"
        h < 18 -> "home.greeting.afternoon"
        else -> "home.greeting.evening"
    }
}

/** Root tab 0 "推荐" (`pages/HomePage.qml`). */
@Composable
fun HomePage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val colors = Ui.colors
    val home by bridge.home.state.collectDerived { it }
    val setupRequired by bridge.plugins.state.collectDerived { it.sourceSetupRequired }
    val loggedIn by bridge.account.state.collectDerived { it.loggedIn }
    val userName by bridge.account.state.collectDerived { it.userName }
    val dailyFirst by bridge.settings.state.collectDerived { it.bool("homeDailyFirst") }

    val songs = home.songs
    val playlists = home.playlists
    val sections = if (home.sourceContentActive) home.sections else emptyList()
    val sectionCards = if (home.sourceContentActive) home.sectionPlaylists else emptyList()
    val dailyCount = songs.size
    val hasContent = playlists.isNotEmpty() || dailyCount > 0 || sectionCards.isNotEmpty()

    var refreshCooling by remember { mutableStateOf(false) }
    var coolTick by remember { mutableStateOf(0) }
    var startupGrace by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(1500)
        startupGrace = false
    }
    LaunchedEffect(coolTick) {
        if (coolTick == 0) return@LaunchedEffect
        delay(3000)
        refreshCooling = false
    }
    val loadingFeedback = !setupRequired && (refreshCooling || home.loading)
    val refreshBusy = loadingFeedback || (startupGrace && !setupRequired)
    val refresh: () -> Unit = {
        if (!refreshBusy) {
            refreshCooling = true
            coolTick++
            bridge.home.loadHome()
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = maxWidth
        val compact = width < Ui.compactMax
        val pad = Ui.gutter(width)
        val grid = CardGrid(width - pad * 2, compact)
        val heroH = if (compact) 184.dp else 216.dp

        val greeting = bridge.text(greetingKey())
        val greetingText = if (loggedIn) bridge.text("home.greeting.user", greeting, userName) else greeting
        val recommendTitle = bridge.text("home.recommendPlaylists")
        val dailyTitle = bridge.text("home.dailyRecommend")

        val blocks = remember(songs, playlists, sections, sectionCards, dailyFirst, heroH, recommendTitle, dailyTitle) {
            buildList {
                add(HomeBlock.Greeting)
                if (dailyCount > 0) add(HomeBlock.Hero(heroH + Ui.space2))
                if (dailyFirst && dailyCount > 0) {
                    songs.forEachIndexed { i, s -> add(HomeBlock.Daily(i, s)) }
                    add(HomeBlock.Gap("daily-gap", Ui.space2))
                }
                sections.forEachIndexed { si, section ->
                    add(HomeBlock.Header("section-$si", section.title))
                    val end = (section.start + section.count).coerceAtMost(sectionCards.size)
                    if (section.start < end) {
                        for (ci in section.start until end) {
                            add(HomeBlock.Card("section-$si-$ci", sectionCards[ci]))
                        }
                    }
                }
                if (playlists.isNotEmpty()) {
                    add(HomeBlock.Header("recommend", recommendTitle))
                    playlists.forEachIndexed { i, card -> add(HomeBlock.Card("rec-$i", card)) }
                }
                if (!dailyFirst && dailyCount > 0) {
                    add(HomeBlock.Header("daily-header", dailyTitle, playAll = true))
                    songs.forEachIndexed { i, s -> add(HomeBlock.Daily(i, s)) }
                }
                add(HomeBlock.Gap("trailing", Ui.space4))
            }
        }

        val gridState = rememberLazyGridState()
        val scope = rememberCoroutineScope()
        val scrollToDaily: () -> Unit = {
            scope.launch {
                val targetKey = if (dailyFirst) "daily-0" else "daily-header"
                val targetIndex = blocks.indexOfFirst { it.key == targetKey }
                if (targetIndex >= 0) gridState.animateScrollToItem(targetIndex)
            }
        }

        val contentAlphaState = animateFloatAsState(if (hasContent) 1f else 0f, tween(Ui.motionSlow, easing = Ui.easeEnter))
        val openPlaylist: (PlaylistItem) -> Unit = { p ->
            bridge.navigation.openMediaPlaylist(p.id)
            host.replacePage(RouteType.Detail, p.id)
        }
        val contentWidth = max(0.dp, width - pad * 2)
        val rowGap = max(0.dp, grid.stride - cardHeight(grid.tile))

        val list: @Composable () -> Unit = {
            LazyVerticalGrid(
                columns = GridCells.Fixed(grid.cols),
                modifier = Modifier.fillMaxSize().smoothWheel(gridState).graphicsLayer { alpha = contentAlphaState.value },
                state = gridState,
                horizontalArrangement = Arrangement.spacedBy(grid.colGap),
                contentPadding = PaddingValues(start = pad, end = pad, bottom = host.bottomContentInset),
            ) {
                items(
                    count = blocks.size,
                    key = { blocks[it].key },
                    span = { GridItemSpan(if (blocks[it] is HomeBlock.Card) 1 else maxLineSpan) },
                    contentType = { blocks[it]::class },
                ) { i ->
                    when (val block = blocks[i]) {
                        HomeBlock.Greeting -> Box(Modifier.fillMaxWidth().height(GreetH)) {
                            if (hasContent) {
                                BasicText(
                                    greetingText,
                                    modifier = Modifier.align(Alignment.CenterStart).offset(y = (-2).dp),
                                    style = uiText(Ui.textCallout, color = colors.textSecondary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        is HomeBlock.Hero -> Box(Modifier.fillMaxWidth().height(block.height)) {
                            HomeDailyHero(
                                bridge = bridge,
                                songs = songs,
                                compact = compact,
                                onPlay = { bridge.home.playRecommendation(0) },
                                onOpen = scrollToDaily,
                                modifier = Modifier.fillMaxWidth().height(heroH),
                                songCount = dailyCount,
                            )
                        }
                        is HomeBlock.Header -> Box(Modifier.fillMaxWidth().height(HdrH).padding(top = HdrTop)) {
                            if (block.playAll) {
                                SectionHeader(
                                    title = block.title,
                                    actionText = bridge.text("playlist.playAll"),
                                    onAction = { bridge.home.playRecommendation(0) },
                                )
                            } else {
                                SectionHeader(title = block.title)
                            }
                        }
                        is HomeBlock.Card -> PlaylistCard(
                            bridge = bridge,
                            playlist = block.playlist,
                            tile = grid.tile,
                            onClick = { openPlaylist(block.playlist) },
                            modifier = Modifier.padding(bottom = rowGap),
                        )
                        is HomeBlock.Daily -> SongRow(
                            bridge = bridge,
                            song = block.song,
                            modifier = Modifier.fillMaxWidth().height(Ui.rowHeight),
                            onClick = { bridge.home.playRecommendation(block.index) },
                            contentInset = 0.dp,
                            knownWidth = contentWidth,
                        )
                        is HomeBlock.Gap -> Box(Modifier.fillMaxWidth().height(block.height))
                    }
                }
            }
        }

        val refreshTexts = remember(bridge) {
            listOf(
                bridge.text("refresh.pull"),
                bridge.text("refresh.release"),
                bridge.text("refresh.loading"),
                bridge.text("refresh.complete"),
            )
        }
        PullToRefresh(
            refreshing = loadingFeedback && hasContent,
            onRefresh = refresh,
            gridState = gridState,
            enabled = !setupRequired,
            modifier = Modifier.fillMaxSize(),
            refreshTexts = refreshTexts,
        ) { list() }

        if (refreshBusy && !hasContent) {
            val alpha = skeletonAlpha()
            Box(Modifier.fillMaxSize().alpha(alpha)) {
                val bar = colors.surfacePressed
                Box(
                    Modifier.offset(x = pad, y = (GreetH - 12.dp) / 2)
                        .size(min(160.dp, width - pad * 2), 12.dp)
                        .background(bar, RoundedCornerShape(6.dp)),
                )
                Box(
                    Modifier.offset(x = pad, y = GreetH + HdrTop + 10.dp)
                        .size(min(140.dp, width - pad * 2), 20.dp)
                        .background(bar, RoundedCornerShape(Ui.radiusXs)),
                )
                for (i in 0 until grid.cols * 2) {
                    val x = pad + (grid.tile + grid.colGap) * (i % grid.cols)
                    val y = GreetH + HdrH + grid.stride * (i / grid.cols)
                    Box(Modifier.offset(x = x, y = y).width(grid.tile)) {
                        Box(Modifier.size(grid.tile).background(bar, RoundedCornerShape(Ui.radiusMd)))
                        Box(
                            Modifier.offset(y = grid.tile + 10.dp).size(grid.tile * 0.82f, 12.dp)
                                .background(bar, RoundedCornerShape(6.dp)),
                        )
                        Box(
                            Modifier.offset(y = grid.tile + 32.dp).size(grid.tile * 0.42f, 10.dp)
                                .background(bar, RoundedCornerShape(5.dp)),
                        )
                    }
                }
            }
        }

        if (!setupRequired && !refreshBusy && !hasContent) {
            EmptyState(
                icon = "cloud_off",
                title = bridge.text("home.empty.title"),
                message = bridge.text("home.empty.message"),
                modifier = Modifier.fillMaxWidth().height(max(0.dp, maxHeight - host.bottomContentInset)),
                actionText = bridge.text("common.retry"),
                onAction = refresh,
            )
        }
    }
}
