package dev.t1m3.qplayer.app.pages

import dev.t1m3.qplayer.app.components.smoothWheel
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Path
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import dev.t1m3.qplayer.app.bridge.PlaylistItem
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.HomeDailyHero
import dev.t1m3.qplayer.app.components.PullToRefresh
import dev.t1m3.qplayer.app.components.PlaylistCard
import dev.t1m3.qplayer.app.components.SectionHeader
import dev.t1m3.qplayer.app.components.SongRow
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.pages.root.CardGrid
import dev.t1m3.qplayer.app.pages.root.rootTabVisible
import dev.t1m3.qplayer.app.pages.root.skeletonAlpha
import dev.t1m3.qplayer.app.resources.Res
import dev.t1m3.qplayer.app.resources.claude_mono_regular
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RootTab
import dev.t1m3.qplayer.app.shell.RouteType
import dev.t1m3.qplayer.app.shell.ShellNavigator
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import org.jetbrains.compose.resources.Font
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

private val GreetH = 24.dp
private val HdrTop = Ui.space2
private val HdrH = HdrTop + 40.dp + Ui.space2

/** One block of the home viewport, top to bottom (the QML's absolute positions, as lazy items). */
private sealed interface HomeBlock {
    val key: String

    data class Greeting(val height: Dp) : HomeBlock {
        override val key = "greeting"
    }

    data object Hero : HomeBlock {
        override val key = "hero"
    }

    data class Header(
        override val key: String,
        val title: String,
        val playAll: Boolean = false,
        val itemCount: Int = 0,
    ) : HomeBlock

    /** One playlist tile; the grid lays these out one cell each. */
    data class Card(override val key: String, val playlist: PlaylistItem) : HomeBlock

    /** A whole row of Anthropic editorial cards, spanning the grid's full width. */
    data class CardRow(
        override val key: String,
        val cards: List<PlaylistItem>,
        val startIndex: Int = 0,
        val columns: Int = 0,
    ) : HomeBlock

    data class Daily(val index: Int, val song: SongItem) : HomeBlock {
        override val key = "daily-$index"
    }

    data class Gap(override val key: String, val height: Dp) : HomeBlock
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

    val iosHome = LocalIosDetailPages.current != null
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
        val emptyHeight = max(0.dp, maxHeight - host.bottomContentInset)

        val greeting = bridge.text(greetingKey())
        val greetingText = if (loggedIn) bridge.text("home.greeting.user", greeting, userName) else greeting
        val recommendTitle = bridge.text("home.recommendPlaylists")
        val dailyTitle = bridge.text("home.dailyRecommend")

        val openPlaylist: (PlaylistItem) -> Unit = { p ->
            bridge.navigation.openMediaPlaylist(p.id)
            host.replacePage(RouteType.Detail, p.id)
        }
        if (iosHome && hasContent) {
            val state = rememberLazyListState()
            PullToRefresh(
                refreshing = loadingFeedback, onRefresh = refresh, scrollState = state,
                enabled = !setupRequired, modifier = Modifier.fillMaxSize(),
                refreshTexts = listOf("refresh.pull", "refresh.release", "refresh.loading", "refresh.complete").map { bridge.text(it) },
            ) {
                IosHomePage(host, home, state, width, dailyFirst, openPlaylist)
            }
            return@BoxWithConstraints
        }

        val claude = dev.t1m3.qplayer.app.LocalClaudeDesign.current
        val claudeCols = when {
            width >= 1140.dp -> 5
            width >= 860.dp -> 4
            width >= 600.dp -> 3
            else -> 2
        }
        val featuredRadarId = remember(claude, playlists, sectionCards) {
            if (!claude) null
            else (playlists.firstOrNull { it.name.contains("私人雷达") }
                ?: sectionCards.firstOrNull { it.name.contains("私人雷达") }
                ?: playlists.firstOrNull { it.name.contains("雷达") }
                ?: sectionCards.firstOrNull { it.name.contains("雷达") })?.id
        }
        val blocks = remember(hasContent, claude, claudeCols, featuredRadarId, songs, playlists, sections, sectionCards, dailyFirst, recommendTitle, dailyTitle) {
            if (!hasContent) return@remember emptyList<HomeBlock>()
            buildList {
                add(HomeBlock.Greeting(if (claude) 64.dp else GreetH))
                if (!claude && dailyCount > 0) add(HomeBlock.Hero)
                if (dailyFirst && dailyCount > 0) {
                    songs.forEachIndexed { i, s -> add(HomeBlock.Daily(i, s)) }
                    add(HomeBlock.Gap("daily-gap", Ui.space2))
                }
                // Ordinary mode: one grid cell per card. Anthropic mode: full-width editorial rows.
                fun addCards(prefix: String, cards: List<PlaylistItem>) {
                    if (claude) {
                        cards.chunked(claudeCols).forEachIndexed { r, row ->
                            add(HomeBlock.CardRow("$prefix-row-$r", row, startIndex = r * claudeCols, columns = claudeCols))
                        }
                    } else {
                        cards.forEachIndexed { i, card -> add(HomeBlock.Card("$prefix-$i-${card.id}", card)) }
                    }
                }
                sections.forEachIndexed { si, section ->
                    val end = (section.start + section.count).coerceAtMost(sectionCards.size)
                    val rawCards = if (section.start < end) sectionCards.subList(section.start, end) else emptyList()
                    val cards = if (featuredRadarId != null) rawCards.filter { it.id != featuredRadarId } else rawCards
                    if (claude && cards.isEmpty()) return@forEachIndexed
                    add(HomeBlock.Header("section-$si", section.title, itemCount = cards.size))
                    addCards("section-$si", cards)
                }
                val displayPlaylists = if (featuredRadarId != null) playlists.filter { it.id != featuredRadarId } else playlists
                if (displayPlaylists.isNotEmpty()) {
                    add(HomeBlock.Header("recommend", recommendTitle, itemCount = displayPlaylists.size))
                    addCards("rec", displayPlaylists)
                }
                if (!dailyFirst && dailyCount > 0) {
                    add(HomeBlock.Header("daily-header", dailyTitle, playAll = true, itemCount = dailyCount))
                    songs.forEachIndexed { i, s -> add(HomeBlock.Daily(i, s)) }
                }
                add(HomeBlock.Gap("trailing", Ui.space4))
            }
        }

        val gridState = rememberLazyGridState()
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current
        val visible = rootTabVisible(host, RootTab.Home)
        val targetPx = with(density) { (GreetH + 144.dp).toPx() }
        val rawScrollProgress by remember(blocks, targetPx) {
            derivedStateOf {
                val first = gridState.firstVisibleItemIndex
                val greetingHeight = (blocks.firstOrNull() as? HomeBlock.Greeting)?.height ?: 0.dp
                val px = when (first) {
                    0 -> gridState.firstVisibleItemScrollOffset.toFloat()
                    1 -> with(density) { greetingHeight.toPx() } + gridState.firstVisibleItemScrollOffset
                    else -> targetPx
                }
                val t = (px / targetPx).coerceIn(0f, 1f)
                t * t * (3f - 2f * t)
            }
        }
        val scrollProgress by animateFloatAsState(
            targetValue = rawScrollProgress,
            animationSpec = tween(durationMillis = Ui.motionFast, easing = Ui.easeEnter),
            label = "homeHeaderGlass",
        )
        LaunchedEffect(visible, scrollProgress) {
            if (visible) (host as? ShellNavigator)?.rootScrollProgress = scrollProgress
        }
        val scrollToDaily: () -> Unit = {
            scope.launch {
                val targetKey = if (dailyFirst) "daily-0" else "daily-header"
                val targetIndex = blocks.indexOfFirst { it.key == targetKey }
                if (targetIndex >= 0) gridState.animateScrollToItem(targetIndex)
            }
        }

        val contentAlpha by animateFloatAsState(if (hasContent) 1f else 0f, tween(Ui.motionSlow, easing = Ui.easeEnter))
        val openPlaylist: (PlaylistItem) -> Unit = { p ->
            bridge.navigation.openMediaPlaylist(p.id)
            host.replacePage(RouteType.Detail, p.id)
        }

        val settings by bridge.settings.state.collectDerived { it }
        val liquidGlass = settings.bool("liquidGlassNavigation") && isRuntimeShaderSupported()
        val topInset = if (liquidGlass) 56.dp else 0.dp

        PullToRefresh(
            refreshing = loadingFeedback,
            onRefresh = refresh,
            scrollState = gridState,
            enabled = !setupRequired && !refreshBusy,
            topPadding = topInset,
            modifier = Modifier.fillMaxSize(),
            refreshTexts = listOf(
                bridge.text("refresh.pull"),
                bridge.text("refresh.release"),
                bridge.text("refresh.loading"),
                bridge.text("refresh.complete"),
            ),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(grid.cols),
                modifier = Modifier.fillMaxSize().smoothWheel(gridState).graphicsLayer {
                    alpha = if (hasContent) contentAlpha else 1f
                },
                state = gridState,
                horizontalArrangement = Arrangement.spacedBy(grid.colGap),
                contentPadding = PaddingValues(start = pad, top = topInset, end = pad, bottom = host.bottomContentInset),
            ) {
                items(
                    count = blocks.size,
                    key = { blocks[it].key },
                    span = { GridItemSpan(if (blocks[it] is HomeBlock.Card) 1 else maxLineSpan) },
                    contentType = { blocks[it]::class },
                ) { i ->
                    when (val block = blocks[i]) {
                        // The grid already pads the content by `pad`; full-width blocks draw within it.
                        is HomeBlock.Greeting -> androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth().height(block.height)) {
                                if (claude) androidx.compose.foundation.layout.Row(
                                    Modifier.fillMaxWidth().align(Alignment.CenterStart),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                                ) {
                                    BasicText("✦", style = uiText(28.sp, color = colors.brandAccent))
                                    BasicText(greetingText, style = uiText(36.sp, color = colors.textPrimary))
                                } else if (hasContent) {
                                    BasicText(
                                        greetingText,
                                        modifier = Modifier.align(Alignment.CenterStart).offset(y = (-2).dp),
                                        style = uiText(Ui.textCallout, color = colors.textSecondary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            dev.t1m3.qplayer.app.shell.LocalHomeAiDailyShelf.current?.invoke(0.dp)
                            if (claude) {
                                dev.t1m3.qplayer.app.shell.LocalHomeClaudeAlbumPosters.current?.invoke(host, 0.dp)
                            }
                        }
                        HomeBlock.Hero -> Box(Modifier.fillMaxWidth().height(heroH + Ui.space2)) {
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
                        is HomeBlock.Header -> if (claude) {
                            ClaudeEditorialSectionHeader(
                                title = block.title,
                                itemCount = block.itemCount,
                                actionText = if (block.playAll) bridge.text("playlist.playAll") else null,
                                onAction = if (block.playAll) { { bridge.home.playRecommendation(0) } } else null,
                                pad = 0.dp,
                            )
                        } else {
                            Box(Modifier.fillMaxWidth().height(HdrH).padding(top = HdrTop)) {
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
                        }
                        is HomeBlock.Card -> PlaylistCard(
                            bridge = bridge,
                            playlist = block.playlist,
                            tile = grid.tile,
                            onClick = { openPlaylist(block.playlist) },
                            modifier = Modifier.padding(bottom = Ui.space5),
                        )
                        is HomeBlock.CardRow -> {
                            val cols = block.columns.coerceAtLeast(1)
                            val desktopClaudeCard = dev.t1m3.qplayer.app.shell.LocalHomeClaudePlaylistCard.current
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                block.cards.forEachIndexed { j, card ->
                                    if (desktopClaudeCard != null) {
                                        desktopClaudeCard(card, { openPlaylist(card) }, Modifier.weight(1f))
                                    } else {
                                        ClaudeEditorialPlaylistCard(
                                            playlist = card,
                                            index = block.startIndex + j + 1,
                                            onClick = { openPlaylist(card) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                repeat(cols - block.cards.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        is HomeBlock.Daily -> SongRow(
                            bridge = bridge,
                            song = block.song,
                            modifier = Modifier.fillMaxWidth().height(Ui.rowHeight),
                            contentInset = max(0.dp, 12.dp - pad),
                            onClick = { bridge.home.playRecommendation(block.index) },
                        )
                        is HomeBlock.Gap -> Box(Modifier.fillMaxWidth().height(block.height))
                    }
                }
                if (!setupRequired && !refreshBusy && !hasContent) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                        EmptyState(
                            icon = "cloud_off",
                            title = bridge.text("home.empty.title"),
                            message = bridge.text("home.empty.message"),
                            modifier = Modifier.fillMaxWidth().height(emptyHeight),
                            actionText = bridge.text("common.retry"),
                            onAction = refresh,
                        )
                    }
                }
            }
        }

        if (refreshBusy && !hasContent) {
            val alpha = skeletonAlpha()
            Box(Modifier.fillMaxSize().padding(top = topInset).alpha(alpha)) {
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
    }
}

private fun formatCompactMetric(count: Long): String = when {
    count >= 100_000_000L -> {
        val tenths = (count / 10_000_000L)
        "${tenths / 10}.${tenths % 10}亿"
    }
    count >= 10_000L -> {
        val tenths = (count / 1_000L)
        "${tenths / 10}.${tenths % 10}万"
    }
    count > 0L -> count.toString()
    else -> ""
}

@Composable
private fun ClaudeEditorialSectionHeader(
    title: String,
    itemCount: Int,
    actionText: String?,
    onAction: (() -> Unit)?,
    pad: Dp,
) {
    val dark = Ui.colors.dark
    val fgPrimary = if (dark) Color(0xFFF4F2EC) else Color(0xFF141413)
    val fgSecondary = if (dark) Color(0xFFD2D0C8) else Color(0xFF30302E)
    val fgQuaternary = if (dark) Color(0xFF77756D) else Color(0xFF87867F)
    val borderColor = if (dark) Color(0xFF3B3A35) else Color(0xFFDEDCD1)
    val btnBg = if (dark) Color(0xFF34332E) else Color(0xFFE8E6DC)
    val mono = dev.t1m3.qplayer.app.design.claudeMono()

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = pad)
            .padding(top = 18.dp, bottom = 14.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawLine(borderColor, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                    drawLine(borderColor, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            BasicText(
                text = title,
                style = uiText(13.sp, bold = true, color = fgPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (actionText != null && onAction != null) {
                val hover = remember { MutableInteractionSource() }
                val hovered by hover.collectIsHoveredAsState()
                val shape = RoundedCornerShape(8.dp)
                Row(
                    Modifier
                        .height(26.dp)
                        .clip(shape)
                        .background(if (hovered) borderColor else btnBg)
                        .border(1.dp, borderColor, shape)
                        .hoverable(hover)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = hover, indication = null, onClick = onAction)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    BasicText(
                        text = actionText,
                        style = uiText(12.sp, color = fgSecondary),
                        maxLines = 1,
                    )
                    Canvas(Modifier.size(11.dp)) {
                        val sw = 1.3.dp.toPx()
                        val cy = size.height / 2f
                        val x0 = size.width * 0.18f
                        val x1 = size.width * 0.82f
                        val head = size.width * 0.26f
                        drawLine(fgSecondary, Offset(x0, cy), Offset(x1, cy), sw, StrokeCap.Round)
                        drawLine(fgSecondary, Offset(x1 - head, cy - head), Offset(x1, cy), sw, StrokeCap.Round)
                        drawLine(fgSecondary, Offset(x1 - head, cy + head), Offset(x1, cy), sw, StrokeCap.Round)
                    }
                }
            } else if (itemCount > 0) {
                BasicText(
                    text = "${itemCount.toString().padStart(2, '0')} CURATED",
                    style = uiText(11.sp, color = fgQuaternary).copy(fontFamily = mono, letterSpacing = 0.7.sp),
                )
            }
        }
    }
}

/**
 * Row 3+ Anthropic framed vinyl-sleeve element card for recommended playlists:
 * artwork-first square gallery frame inside a warm ivory hairline box, with a subtle
 * corner play-count badge, hover play mark, and concise 1–2 line title (no audiobook prose).
 */
@Composable
private fun ClaudeEditorialPlaylistCard(
    playlist: PlaylistItem,
    index: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = Ui.colors.dark
    val bgCard = if (dark) Color(0xFF282723) else Color(0xFFF5F4ED)
    val bgCardHover = if (dark) Color(0xFF2F2E29) else Color(0xFFEEECE3)
    val borderIdle = if (dark) Color(0xFF3B3A35) else Color(0xFFDEDCD1)
    val borderHover = if (dark) Color(0xFF56544C) else Color(0xFFC2C0B6)
    val fgPrimary = if (dark) Color(0xFFF4F2EC) else Color(0xFF141413)
    val fgQuaternary = if (dark) Color(0xFF8A8880) else Color(0xFF7D7C75)
    val mono = dev.t1m3.qplayer.app.design.claudeMono()

    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val coverZoom by animateFloatAsState(if (hovered) 1.045f else 1f, tween(280, easing = Ui.easeEnter))
    val playAlpha by animateFloatAsState(if (hovered) 1f else 0f, tween(180, easing = Ui.easeEnter))
    val shape = RoundedCornerShape(14.dp)

    val playBadge = remember(playlist.playCount) { formatCompactMetric(playlist.playCount) }
    val microCaption = remember(playlist.trackCount, playlist.ownerName, playlist.sourceName) {
        when {
            playlist.trackCount > 0L -> "${playlist.trackCount} 首"
            playlist.ownerName.isNotBlank() -> playlist.ownerName.trim()
            playlist.sourceName.isNotBlank() -> playlist.sourceName.trim()
            else -> ""
        }
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(if (hovered) bgCardHover else bgCard)
            .border(1.dp, if (hovered) borderHover else borderIdle, shape)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        // 1:1 音乐专辑封套大图主体
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(9.dp))
                .border(1.dp, borderIdle.copy(alpha = 0.7f), RoundedCornerShape(9.dp)),
        ) {
            CoverImage(
                source = playlist.cover,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = coverZoom
                    scaleY = coverZoom
                },
                radius = 9.dp,
                icon = "queue_music",
                crop = true,
            )

            // 右上角极简等宽播放量角标
            if (playBadge.isNotEmpty()) {
                BasicText(
                    text = playBadge,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(CircleShape)
                        .background(Color(0x9E141413))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    style = uiText(10.sp, color = Color(0xFFF6F5EF)).copy(fontFamily = mono),
                    maxLines = 1,
                )
            }

            // 悬停右下角圆形黑白播放徽章
            if (playAlpha > 0.02f) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(32.dp)
                        .graphicsLayer { alpha = playAlpha }
                        .clip(CircleShape)
                        .background(Color(0xEB141413)),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(11.dp)) {
                        val path = Path().apply {
                            moveTo(size.width * 0.22f, size.height * 0.12f)
                            lineTo(size.width * 0.88f, size.height * 0.50f)
                            lineTo(size.width * 0.22f, size.height * 0.88f)
                            close()
                        }
                        drawPath(path, Color(0xFFFAF9F5))
                    }
                }
            }
        }

        // 底部极简音乐标题（最多两行）+ 极细曲目/来源标注
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp)
                .padding(bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            BasicText(
                text = playlist.name.trim(),
                style = uiText(13.5.sp, bold = true, color = fgPrimary).copy(lineHeight = 18.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (microCaption.isNotEmpty()) {
                BasicText(
                    text = microCaption,
                    style = uiText(11.sp, color = fgQuaternary).copy(fontFamily = mono),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
