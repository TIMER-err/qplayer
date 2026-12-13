package dev.t1m3.qplayer.desktop.kmp.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.t1m3.qplayer.app.bridge.AlbumItem
import dev.t1m3.qplayer.app.bridge.PlayMode
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.ScrollBarLazyColumn
import dev.t1m3.qplayer.app.components.SongRow
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import dev.t1m3.qplayer.desktop.kmp.artwork.ArtistEditorial
import dev.t1m3.qplayer.desktop.kmp.artwork.DesktopEditorial
import dev.t1m3.qplayer.desktop.kmp.artwork.MotionArtworkVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

private const val CLAUDE_SONGS_PAGE_SIZE = 10

/**
 * Claude 模式电影级歌手详情页：
 * 1. 进入即呈现几乎占满右侧全屏的歌手动态视频画布（无视频时展示高清艺人写真）；
 * 2. 播放 1 秒后平滑覆盖电影暗幕，自上而下阶梯浮现：
 *    - 第 1 行：`This is <歌手名>`（Anthropic Serif 居中大标题）
 *    - 第 2 行：歌手官方透明签名 / Wordmark（无签名时呈现作品数副标）
 *    - 下面：居中精简简介（点击以共享元素动画展开完整可滚动简介对话框）
 *    - 底部并排双按钮（1:1 复刻 Anthropic Hero：左白底「随机播放」，右深炭黑「歌曲与专辑」）
 * 3. 向下滑动时视频画布平滑缩小圆角收束，紧接呈现排满紧凑的热门/全部歌曲分页列表，列表完直接展示专辑网格。
 */
@Composable
internal fun ClaudeArtistDetailPage(
    host: PageHost,
    modifier: Modifier = Modifier,
) {
    val bridge = host.bridge
    val p = anthropicPalette()
    val mono = anthropicMonoFont()
    val artist by bridge.artistAlbum.state.collectDerived { it.artist }
    val currentMediaId by bridge.playback.state.collectDerived { it.currentMediaId }
    val playbackMode by bridge.playback.state.collectDerived { it.playMode }
    val dynamicArtwork by bridge.settings.state.collectDerived { it.bool("desktopDynamicArtwork") }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var songsScopeTab by remember { mutableIntStateOf(0) } // 0 = 热门歌曲, 1 = 全部歌曲
    var songsPage by remember { mutableIntStateOf(0) }
    var pendingNextPage by remember { mutableStateOf(false) }

    // 完整简介共享元素弹窗状态
    var bioBounds by remember { mutableStateOf<Rect?>(null) }
    var bioDialogOpen by remember { mutableStateOf(false) }
    var bioMorphProgress by remember { mutableFloatStateOf(0f) }

    val loading = artist.loading
    val artistName = artist.name.trim()

    // 拉取 Apple Music 艺人视频与官方签名 PNG
    val editorial by produceState<ArtistEditorial?>(null, artistName) {
        value = null
        if (artistName.isBlank()) return@produceState
        try {
            value = withContext(Dispatchers.IO) { DesktopEditorial.artist(artistName) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            value = null
        }
    }

    // 切换歌手时重置状态
    LaunchedEffect(artistName, loading) {
        if (loading) {
            listState.scrollToItem(0)
            songsScopeTab = 0
            songsPage = 0
            pendingNextPage = false
            bioDialogOpen = false
        }
    }

    // 1 秒纯视频展示 -> 覆盖阴影 -> 从上往下文字逐行浮现
    val scrimAnim = remember(artistName) { Animatable(0f) }
    val titleAnim = remember(artistName) { Animatable(0f) }
    val signAnim = remember(artistName) { Animatable(0f) }
    val bioAnim = remember(artistName) { Animatable(0f) }
    val ctaAnim = remember(artistName) { Animatable(0f) }

    LaunchedEffect(artistName, loading) {
        if (loading || artistName.isEmpty()) return@LaunchedEffect
        scrimAnim.snapTo(0f)
        titleAnim.snapTo(0f)
        signAnim.snapTo(0f)
        bioAnim.snapTo(0f)
        ctaAnim.snapTo(0f)
        delay(1000L)
        launch { scrimAnim.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
        delay(120L)
        launch { titleAnim.animateTo(1f, tween(520, easing = FastOutSlowInEasing)) }
        delay(150L)
        launch { signAnim.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }
        delay(150L)
        launch { bioAnim.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }
        delay(150L)
        ctaAnim.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
    }

    val hotSongs = artist.songs
    val allSongs = if (artist.supportsAllSongs) artist.allSongs else hotSongs
    val activeSongPool = if (songsScopeTab == 0 || !artist.supportsAllSongs) hotSongs else allSongs
    val albums = artist.albums
    val totalSongCount = maxOf(artist.totalSongCount, allSongs.size, hotSongs.size)

    val activeTotalCount = if (songsScopeTab == 1 && artist.supportsAllSongs) totalSongCount else activeSongPool.size
    val totalPages = maxOf(1, (activeTotalCount + CLAUDE_SONGS_PAGE_SIZE - 1) / CLAUDE_SONGS_PAGE_SIZE)
    val loadedPages = maxOf(1, (activeSongPool.size + CLAUDE_SONGS_PAGE_SIZE - 1) / CLAUDE_SONGS_PAGE_SIZE)
    val safePage = songsPage.coerceIn(0, (loadedPages - 1).coerceAtLeast(0))
    val pageStart = safePage * CLAUDE_SONGS_PAGE_SIZE
    val pageCount = maxOf(0, minOf(CLAUDE_SONGS_PAGE_SIZE, activeSongPool.size - pageStart))

    LaunchedEffect(allSongs.size, artist.songsLoadingMore) {
        if (pendingNextPage && !artist.songsLoadingMore) {
            if (songsPage + 1 < loadedPages) songsPage += 1
            pendingNextPage = false
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Ui.colors.background)) {
        val viewportW = maxWidth
        val viewportH = maxHeight
        val gutter = Ui.gutter(viewportW)
        val compact = viewportW < Ui.compactMax
        // 几乎占满右侧全屏的视频 Hero 高度（直达底部 MiniPlayer 上方，贴合图一红框比例）
        val heroHeight = (viewportH - 52.dp).coerceAtLeast(520.dp)
        val heroHeightPx = with(density) { heroHeight.toPx().coerceAtLeast(1f) }

        val scrollPx by remember {
            derivedStateOf {
                if (listState.firstVisibleItemIndex == 0) {
                    listState.firstVisibleItemScrollOffset.toFloat()
                } else {
                    heroHeightPx * 2f
                }
            }
        }
        val shrinkProgress = (scrollPx / (heroHeightPx * 0.65f)).coerceIn(0f, 1f)
        val headerReveal = ((scrollPx - heroHeightPx * 0.72f) / (heroHeightPx * 0.20f)).coerceIn(0f, 1f)

        val albumCols = when {
            viewportW >= 1180.dp -> 5
            viewportW >= 880.dp -> 4
            viewportW >= 600.dp -> 3
            else -> 2
        }

        if (!loading || artistName.isNotEmpty()) {
            ScrollBarLazyColumn(
                Modifier.fillMaxSize(),
                trackPadding = PaddingValues(top = Ui.headerHeight, bottom = host.bottomContentInset + Ui.headerHeight),
                state = listState,
                contentPadding = PaddingValues(bottom = host.bottomContentInset + 24.dp),
            ) {
                // ---- Item 0: 全屏视频 Hero（向下滑动时平滑缩小）----
                item(key = "claude-artist-hero", contentType = "hero") {
                    val hPad = lerp(8.dp, maxOf(gutter, 36.dp), shrinkProgress)
                    val corner = lerp(8.dp, 24.dp, shrinkProgress)
                    val videoScale = 1f - 0.08f * shrinkProgress
                    val shape = RoundedCornerShape(corner)
                    val art = editorial?.artwork
                    val heroImage = art?.image?.ifBlank { art.preview }.orEmpty().ifBlank { artist.coverPath }
                    val videoUrl = if (dynamicArtwork) art?.video.orEmpty() else ""

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(heroHeight)
                            .padding(start = hPad, end = hPad, top = 6.dp, bottom = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = videoScale
                                    scaleY = videoScale
                                }
                                .clip(shape)
                                .background(Color(0xFF191918)),
                        ) {
                            // 底层静态高清写真
                            if (heroImage.isNotBlank()) {
                                CoverImage(
                                    source = heroImage,
                                    modifier = Modifier.fillMaxSize(),
                                    radius = 0.dp,
                                    icon = "person",
                                    crop = true,
                                )
                            }
                            // 歌手 16:9 全屏动态视频背景
                            if (videoUrl.isNotBlank()) {
                                key(videoUrl) {
                                    MotionArtworkVideo(
                                        playing = true,
                                        modifier = Modifier.fillMaxSize(),
                                        width = 960,
                                        height = 540,
                                    ) { listOf(videoUrl) }
                                }
                            }

                            // 播放 1 秒后平滑覆盖的电影级暗部渐变阴影
                            val sAlpha = scrimAnim.value
                            if (sAlpha > 0.005f) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { alpha = sAlpha }
                                        .background(
                                            Brush.verticalGradient(
                                                0f to Color(0x52141413),
                                                0.45f to Color(0x88141413),
                                                1f to Color(0xC4141413),
                                            ),
                                        ),
                                )
                            }

                            // 1:1 复刻图二 Anthropic 官网阶梯错落排版：
                            // 第 1 行（略偏左）：This is ...（纤细雅致 Anthropic Serif）
                            // 第 2 行（略偏右）：歌手官方透明签名 PNG（无签名图时展示大号 Serif 歌手名）
                            // 下面（居中纯文字无灰框）：简介（点击以透明->有色共享元素展开完整简介）
                            // 最下方：并排双按钮（白底「随机播放」 / 炭黑「歌曲与专辑」）
                            Column(
                                Modifier
                                    .align(Alignment.Center)
                                    .widthIn(max = 760.dp)
                                    .padding(horizontal = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                // 全部严格水平居中排版（不作左右错落偏移）
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    // 第 1 行：This is ...（居中）
                                    val t1 = titleAnim.value
                                    BasicText(
                                        text = "This is ...",
                                        modifier = Modifier
                                            .graphicsLayer {
                                                alpha = t1
                                                translationY = (1f - t1) * with(density) { 18.dp.toPx() }
                                            },
                                        style = uiText(if (compact) 42.sp else 64.sp, bold = false, color = Color(0xFFFAF9F5))
                                            .copy(
                                                lineHeight = if (compact) 48.sp else 70.sp,
                                                letterSpacing = (-0.8).sp,
                                                textAlign = TextAlign.Center,
                                                shadow = Shadow(Color(0x55000000), Offset(0f, 3f), 14f),
                                            ),
                                        maxLines = 1,
                                    )

                                    // 第 2 行：歌手官方透明签名 / Wordmark（居中）
                                    val t2 = signAnim.value
                                    val logoUrl = art?.logo.orEmpty()
                                    var logoReady by remember(logoUrl) { mutableStateOf(false) }
                                    Box(
                                        Modifier
                                            .graphicsLayer {
                                                alpha = t2
                                                translationY = (1f - t2) * with(density) { 14.dp.toPx() }
                                            }
                                            .heightIn(min = 44.dp, max = 80.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (logoUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = logoUrl,
                                                contentDescription = "$artistName signature",
                                                modifier = Modifier.height(if (compact) 52.dp else 72.dp).widthIn(max = 380.dp),
                                                contentScale = ContentScale.Fit,
                                                onSuccess = { logoReady = true },
                                                onError = { logoReady = false },
                                            )
                                        }
                                        if (!logoReady) {
                                            BasicText(
                                                text = artistName,
                                                style = uiText(if (compact) 42.sp else 64.sp, bold = false, color = Color(0xFFFAF9F5))
                                                    .copy(
                                                        lineHeight = if (compact) 48.sp else 70.sp,
                                                        letterSpacing = (-0.8).sp,
                                                        textAlign = TextAlign.Center,
                                                        shadow = Shadow(Color(0x55000000), Offset(0f, 3f), 14f),
                                                    ),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                // 第 3 行：纯文字居中简介（完全透明无灰框，悬停轻提示，点击透明->有色平滑展开全文）
                                val t3 = bioAnim.value
                                val brief = artist.briefDesc.trim()
                                if (brief.isNotEmpty()) {
                                    val bioHover = remember { MutableInteractionSource() }
                                    val isBioHover by bioHover.collectIsHoveredAsState()
                                    val sourceAlpha = if (bioDialogOpen) (1f - bioMorphProgress * 2.5f).coerceIn(0f, 1f) else 1f
                                    Box(
                                        Modifier
                                            .widthIn(max = 460.dp)
                                            .onGloballyPositioned { bioBounds = it.boundsInWindow() }
                                            .graphicsLayer {
                                                alpha = t3 * sourceAlpha
                                                translationY = (1f - t3) * with(density) { 12.dp.toPx() }
                                            }
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (isBioHover) Color(0x18FFFFFF) else Color.Transparent)
                                            .hoverable(bioHover)
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .clickable(interactionSource = bioHover, indication = null) {
                                                bioDialogOpen = true
                                            }
                                            .padding(horizontal = 14.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BasicText(
                                            text = brief,
                                            style = uiText(14.sp, color = Color(0xF0FAF9F5)).copy(
                                                lineHeight = 22.sp,
                                                textAlign = TextAlign.Center,
                                                shadow = Shadow(Color(0x66000000), Offset(0f, 1f), 8f),
                                            ),
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                // 第 4 行：两个 1:1 复刻图二按钮（左白底「随机播放」，右深炭黑「歌曲与专辑」）
                                val t4 = ctaAnim.value
                                Row(
                                    Modifier
                                        .graphicsLayer {
                                            alpha = t4
                                            translationY = (1f - t4) * with(density) { 12.dp.toPx() }
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ClaudeHeroPillButton(
                                        label = "随机播放",
                                        icon = "shuffle",
                                        primaryLight = true,
                                        enabled = hotSongs.isNotEmpty(),
                                        onClick = {
                                            if (hotSongs.isNotEmpty()) {
                                                bridge.artistAlbum.playArtistSong(hotSongs.indices.random())
                                            }
                                        },
                                    )
                                    ClaudeHeroPillButton(
                                        label = "歌曲与专辑",
                                        icon = "arrow_downward",
                                        primaryLight = false,
                                        enabled = true,
                                        onClick = {
                                            scope.launch {
                                                listState.animateScrollToItem(1)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // ---- Item 1: 歌曲区标题与紧凑筛选栏（参考图二，排满 10 首/页）----
                item(key = "claude-songs-header", contentType = "section") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = gutter)
                            .padding(top = 12.dp, bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val borderColor = p.borderSecondary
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MiuixButton(
                                    text = bridge.text("artist.topSongs"),
                                    onClick = {
                                        songsScopeTab = 0
                                        songsPage = 0
                                    },
                                    type = if (songsScopeTab == 0) ButtonType.FilledTonal else ButtonType.Text,
                                    cornerRadius = Ui.radiusFull,
                                )
                                if (artist.supportsAllSongs) {
                                    MiuixButton(
                                        text = if (totalSongCount > 0) {
                                            bridge.text("artist.allSongsTab", totalSongCount)
                                        } else bridge.text("artist.allSongs"),
                                        onClick = {
                                            songsScopeTab = 1
                                            songsPage = 0
                                        },
                                        type = if (songsScopeTab == 1) ButtonType.FilledTonal else ButtonType.Text,
                                        cornerRadius = Ui.radiusFull,
                                    )
                                }
                            }
                            BasicText(
                                text = "${activeTotalCount} TRACKS",
                                style = uiText(11.sp, color = p.fgQuaternary).copy(fontFamily = mono, letterSpacing = 0.6.sp),
                            )
                        }
                    }
                }

                // 排满的歌曲列表（每页 10 首）
                items(pageCount, key = { "claude-song-$songsScopeTab-${pageStart + it}" }, contentType = { "song" }) { offset ->
                    val realIndex = pageStart + offset
                    val song = activeSongPool[realIndex]
                    SongRow(
                        bridge = bridge,
                        song = song,
                        onClick = {
                            if (songsScopeTab == 1 && artist.supportsAllSongs) {
                                bridge.artistAlbum.playArtistAllSong(realIndex)
                            } else {
                                bridge.artistAlbum.playArtistSong(realIndex)
                            }
                        },
                        highlighted = currentMediaId.isNotEmpty() && song.key == currentMediaId,
                        contentInset = gutter,
                    )
                }

                // 分页栏
                if (totalPages > 1 || (songsScopeTab == 1 && (artist.songsHasMore || artist.songsLoadingMore))) {
                    item(key = "claude-songs-pagination", contentType = "pagination") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MiuixButton(
                                text = bridge.text("artist.prevPage"),
                                onClick = {
                                    pendingNextPage = false
                                    songsPage = maxOf(0, safePage - 1)
                                },
                                icon = "chevron_left",
                                type = ButtonType.FilledTonal,
                                enabled = safePage > 0,
                                cornerRadius = Ui.radiusFull,
                            )
                            BasicText(
                                text = if (songsScopeTab == 1 && artist.songsLoadingMore) {
                                    bridge.text("artist.loadingMore")
                                } else {
                                    bridge.text("artist.pageIndicator", safePage + 1, totalPages)
                                },
                                style = uiText(Ui.textCallout, color = p.fgTertiary).copy(fontFamily = mono),
                                maxLines = 1,
                            )
                            MiuixButton(
                                text = bridge.text("artist.nextPage"),
                                onClick = {
                                    if (safePage + 1 < loadedPages) {
                                        songsPage = safePage + 1
                                    } else if (songsScopeTab == 1 && artist.songsHasMore) {
                                        pendingNextPage = true
                                        bridge.artistAlbum.loadMoreArtistSongs()
                                    }
                                },
                                icon = "chevron_right",
                                type = ButtonType.FilledTonal,
                                enabled = !(songsScopeTab == 1 && artist.songsLoadingMore) &&
                                    (safePage + 1 < loadedPages || (songsScopeTab == 1 && artist.songsHasMore)),
                                cornerRadius = Ui.radiusFull,
                            )
                        }
                    }
                }

                // ---- 列表完紧接呈现「专辑」网格 ----
                if (albums.isNotEmpty()) {
                    item(key = "claude-albums-header", contentType = "section") {
                        val borderColor = p.borderSecondary
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = gutter)
                                .padding(top = 22.dp, bottom = 14.dp)
                                .drawBehind {
                                    drawLine(borderColor, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                                    drawLine(borderColor, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            BasicText(
                                text = bridge.text("artist.albums"),
                                style = uiText(13.sp, bold = true, color = p.fgPrimary),
                            )
                            BasicText(
                                text = "${albums.size.toString().padStart(2, '0')} ALBUMS",
                                style = uiText(11.sp, color = p.fgQuaternary).copy(fontFamily = mono, letterSpacing = 0.7.sp),
                            )
                        }
                    }

                    val rows = (albums.size + albumCols - 1) / albumCols
                    items(rows, key = { "claude-album-row-$it" }, contentType = { "albumRow" }) { rowIndex ->
                        val from = rowIndex * albumCols
                        val slice = albums.subList(from, minOf(albums.size, from + albumCols))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = gutter)
                                .padding(bottom = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            slice.forEach { album ->
                                ClaudeArtistAlbumCard(
                                    album = album,
                                    onClick = { bridge.navigation.openMediaAlbum(album.id) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(albumCols - slice.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // 顶部返回栏：Hero 区浮现半透明白色返回胶囊，滑过后过渡为标准 RouteHeader
        if (headerReveal > 0.05f) {
            Box(Modifier.align(Alignment.TopStart).fillMaxWidth().graphicsLayer { alpha = headerReveal }) {
                RouteHeader(
                    title = artistName,
                    onBack = host::popPage,
                    titleOpacity = headerReveal,
                    elevated = true,
                )
            }
        }
        if (headerReveal < 0.95f) {
            val backHover = remember { MutableInteractionSource() }
            val isBackHover by backHover.collectIsHoveredAsState()
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 24.dp, top = 22.dp)
                    .graphicsLayer { alpha = 1f - headerReveal }
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(if (isBackHover) Color(0xAA141413) else Color(0x78141413))
                    .border(1.dp, Color(0x33FFFFFF), CircleShape)
                    .hoverable(backHover)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = backHover, indication = null, onClick = host::popPage)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Glyph("arrow_back", size = 16.dp, color = Color(0xFFFAF9F5))
                BasicText("返回", style = uiText(12.5.sp, bold = true, color = Color(0xFFFAF9F5)))
            }
        }
    }

    // 完整歌手简介共享元素弹窗（startTransparent = true：展开与收回全程在透明与有色之间平滑过渡）
    if (bioDialogOpen && artist.briefDesc.isNotBlank()) {
        AnthropicSharedSummaryDialog(
            title = artistName.ifBlank { "歌手简介" },
            summary = artist.briefDesc.trim(),
            sourceBounds = bioBounds,
            onProgressChanged = { bioMorphProgress = it },
            onClosed = {
                bioDialogOpen = false
                bioMorphProgress = 0f
            },
            eyebrowLabel = "ARTIST BIO · 完整简介",
            startTransparent = true,
        )
    }
}

/** 1:1 复刻图一中 Anthropic 视频 Hero 底部的左右双按钮（左白底黑字 / 右炭黑底白字）。 */
@Composable
private fun ClaudeHeroPillButton(
    label: String,
    icon: String,
    primaryLight: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val bg = when {
        primaryLight && hovered -> Color(0xFFE8E6DC)
        primaryLight -> Color(0xFFFAF9F5)
        hovered -> Color(0xFF333330)
        else -> Color(0xEB222220)
    }
    val fg = if (primaryLight) Color(0xFF141413) else Color(0xFFFAF9F5)
    val borderColor = if (primaryLight) Color.Transparent else Color(0x40FFFFFF)

    Row(
        Modifier
            .height(38.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.48f }
            .clip(shape)
            .background(bg)
            .then(if (borderColor != Color.Transparent) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .hoverable(hover)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(enabled = enabled, interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Glyph(icon, size = 15.dp, color = fg)
        BasicText(
            text = label,
            style = uiText(13.5.sp, bold = true, color = fg),
            maxLines = 1,
        )
    }
}

@Composable
private fun ClaudeArtistAlbumCard(
    album: AlbumItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = anthropicPalette()
    val mono = anthropicMonoFont()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val coverZoom by animateFloatAsState(if (hovered) 1.045f else 1f, tween(280, easing = Ui.easeEnter))
    val playAlpha by animateFloatAsState(if (hovered) 1f else 0f, tween(180, easing = Ui.easeEnter))
    val shape = RoundedCornerShape(14.dp)

    val year = remember(album.publishTimeMs) {
        if (album.publishTimeMs > 0L) {
            runCatching { Instant.ofEpochMilli(album.publishTimeMs).atZone(ZoneId.systemDefault()).year.toString() }
                .getOrDefault("")
        } else ""
    }
    val meta = remember(year, album.trackCount) {
        buildString {
            if (year.isNotEmpty()) append(year)
            if (year.isNotEmpty() && album.trackCount > 0) append(" · ")
            if (album.trackCount > 0) append("${album.trackCount} 首")
        }
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(if (hovered) p.bgTertiary else p.bgSecondary)
            .border(1.dp, if (hovered) p.borderPrimary else p.borderSecondary, shape)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(9.dp))
                .border(1.dp, p.borderSecondary.copy(alpha = 0.7f), RoundedCornerShape(9.dp)),
        ) {
            CoverImage(
                source = album.cover,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = coverZoom
                    scaleY = coverZoom
                },
                radius = 9.dp,
                icon = "album",
                crop = true,
            )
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
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 1.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            BasicText(
                text = album.name.trim(),
                style = uiText(13.5.sp, bold = true, color = p.fgPrimary).copy(lineHeight = 18.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotEmpty()) {
                BasicText(
                    text = meta,
                    style = uiText(11.sp, color = p.fgQuaternary).copy(fontFamily = mono),
                    maxLines = 1,
                )
            }
        }
    }
}
