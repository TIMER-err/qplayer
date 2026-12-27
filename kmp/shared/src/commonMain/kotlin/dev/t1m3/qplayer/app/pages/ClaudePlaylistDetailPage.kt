package dev.t1m3.qplayer.app.pages

import dev.t1m3.qplayer.app.components.textInputFocus
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.bridge.SongKind
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.MenuEntry
import dev.t1m3.qplayer.app.components.MiuixMenu
import dev.t1m3.qplayer.app.components.ScrollBarLazyColumn
import dev.t1m3.qplayer.app.components.SongContextMenu
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.rememberSongSelection
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.claudeMono
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import dev.t1m3.qplayer.app.pages.detail.HeaderTapBlocker
import dev.t1m3.qplayer.app.pages.detail.LoadingIndicator
import dev.t1m3.qplayer.app.pages.detail.SelectBar
import dev.t1m3.qplayer.app.pages.detail.followMenuEntries
import dev.t1m3.qplayer.app.pages.detail.selectBarWidth
import dev.t1m3.qplayer.app.pages.detail.swallowTaps
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import kotlinx.coroutines.launch

private fun formatTotalDurationZh(totalMs: Long): String {
    if (totalMs <= 0L) return ""
    val totalMinutes = (totalMs / 60_000L).toInt()
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return when {
        hours > 0 && mins > 0 -> "${hours} 小时 ${mins} 分钟"
        hours > 0 -> "${hours} 小时"
        totalMinutes > 0 -> "${totalMinutes} 分钟"
        else -> "1 分钟内"
    }
}

/**
 * Claude 模式歌单详情页（图四 Spotify 经典排版 + 纯正 Claude 暖纸色、Anthropic 字体与黑白/陶土配色）：
 * - 顶部渐变纸色横幅：左侧大号方正带阴影封面，右侧底部对齐的「歌单」标签、Anthropic Serif 大标题、来源/曲数/总时长；
 * - 独立操作工具栏（每个按钮均有实装功能）：播放、随机播放、收藏/取消收藏、同步至本地歌单、心动模式、多选管理、更多菜单；
 *   右侧提供实时歌单内搜索框与「列表 / 紧凑」视图切换；
 * - 表格化曲目列表（`#` | `标题` | `专辑` | `喜欢` | `时长`），支持悬停播放、点歌手跳转、点专辑跳转、单曲红心喜欢及右键完整菜单。
 */
@Composable
internal fun ClaudePlaylistDetailPage(
    host: PageHost,
    modifier: Modifier = Modifier,
) {
    val bridge = host.bridge
    val colors = Ui.colors
    val dark = colors.dark
    val mono = claudeMono()

    val detail by bridge.playlistDetail.state.collectDerived { it }
    val sourceId by bridge.navigation.state.collectDerived { it.openSourcePlaylistId }
    val transferAvailable by bridge.library.state.collectDerived { it.playlistTransferAvailable }
    val playlistId by bridge.navigation.state.collectDerived { it.openPlaylistId }
    val accounts by bridge.account.state.collectDerived { it.sourceAccounts }
    val actions by bridge.songActions.state.collectDerived { it }
    val currentMediaId by bridge.playback.state.collectDerived { it.currentMediaId }
    val playing by bridge.playback.state.collectDerived { it.playing }

    val listState = rememberLazyListState()
    val selection = rememberSongSelection()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var filterText by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    var compactList by remember { mutableStateOf(false) }
    var selectMode by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var followEntries by remember { mutableStateOf<List<MenuEntry>?>(null) }
    var deleteOpen by remember { mutableStateOf(false) }

    fun exitSelectMode() {
        selectMode = false
        selection.clear()
    }

    LaunchedEffect(sourceId.ifEmpty { playlistId.toString() }) {
        listState.scrollToItem(0)
        filterText = ""
        searchExpanded = false
        exitSelectMode()
    }

    val loading = detail.loading
    val allTracks = detail.tracks
    val query = filterText.trim().lowercase()
    val filtered: List<SongItem> = remember(allTracks, query) {
        if (query.isEmpty()) allTracks
        else allTracks.filter {
            it.title.lowercase().contains(query) ||
                it.artist.lowercase().contains(query) ||
                it.album.lowercase().contains(query)
        }
    }
    val total = allTracks.size
    val totalDurationText = remember(allTracks) {
        formatTotalDurationZh(allTracks.sumOf { it.durationMs.coerceAtLeast(0L) })
    }

    val hasSource = sourceId.isNotEmpty()
    val canHeart = !loading && hasSource && detail.canHeart && total > 0
    val canFollow = !loading && hasSource
    val canSubscribe = !loading && !detail.owned && hasSource && detail.canMutate
    val canChangeCover = !loading && detail.owned && detail.coverAvailable && hasSource && detail.providerLoggedIn
    val canDelete = !loading && detail.deletable && hasSource && detail.canMutate
    val canSelect = !loading && filtered.isNotEmpty()

    val sourceName = if (!hasSource) {
        if (playlistId > 0) bridge.text("source.netease") else ""
    } else {
        val prefix = sourceId.substringBefore(':')
        accounts.firstOrNull { it.providerId == prefix }?.sourceName.orEmpty()
    }

    fun playVisible(visibleIndex: Int) {
        val row = filtered.getOrNull(visibleIndex) ?: return
        val i = allTracks.indexOfFirst { it === row }
        if (i >= 0) bridge.playlistDetail.playPlaylistTrack(i)
    }

    fun playShuffle() {
        if (filtered.isEmpty()) return
        playVisible(filtered.indices.random())
    }

    fun startHeart() {
        if (hasSource) bridge.playlistDetail.startMediaIntelligenceMode(sourceId)
        else bridge.playlistDetail.startIntelligenceMode(playlistId)
    }

    // Claude paper palette
    val bgPage = if (dark) Color(0xFF1F1E1B) else Color(0xFFF3F4EF)
    val bgBannerTop = if (dark) Color(0xFF2D2B25) else Color(0xFFE7E4D8)
    val bgSurface = if (dark) Color(0xFF282723) else Color(0xFFFAF9F5)
    val bgRowHover = if (dark) Color(0xFF2B2A25) else Color(0xFFEAE8DF)
    val fgPrimary = if (dark) Color(0xFFF4F2EC) else Color(0xFF141413)
    val fgSecondary = if (dark) Color(0xFFC5C2B8) else Color(0xFF4F4E49)
    val fgMuted = if (dark) Color(0xFF8C8A81) else Color(0xFF7A7971)
    val hairline = if (dark) Color(0xFF3A3934) else Color(0xFFDFDDD2)
    val clay = if (dark) Color(0xFFE08667) else Color(0xFFD97757)
    val btnPrimaryBg = if (dark) Color(0xFFF4F2EC) else Color(0xFF141413)
    val btnPrimaryFg = if (dark) Color(0xFF141413) else Color(0xFFFAF9F5)
    val btnSubtleBg = if (dark) Color(0xFF32312C) else Color(0xFFE8E6DC)
    val btnSubtleHover = if (dark) Color(0xFF3E3D37) else Color(0xFFDCD9CE)

    val headerScrollPx by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat() else 9999f
        }
    }
    val headerProgress = (with(density) { headerScrollPx.toDp() } / 220.dp).coerceIn(0f, 1f)

    BoxWithConstraints(modifier.fillMaxSize().background(bgPage).swallowTaps()) {
        val width = maxWidth
        val compact = width < Ui.compactMax
        val showAlbumCol = width >= 760.dp
        val gutter = Ui.gutter(width)

        if (!loading || allTracks.isNotEmpty()) {
            ScrollBarLazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                trackPadding = PaddingValues(top = Ui.headerHeight, bottom = host.bottomContentInset + Ui.headerHeight),
                contentPadding = PaddingValues(bottom = host.bottomContentInset + if (selectMode) 84.dp else 28.dp),
            ) {
                // ---- Spotify 布局 + Claude 纸色顶部大横幅 ----
                item(key = "claude-playlist-hero", contentType = "hero") {
                    val coverSize = if (compact) 144.dp else 204.dp
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    0f to bgBannerTop,
                                    0.78f to bgPage.copy(alpha = 0.96f),
                                    1f to bgPage,
                                ),
                            )
                            .padding(start = gutter, end = gutter, top = Ui.headerHeight + 12.dp, bottom = 22.dp),
                    ) {
                        if (compact) {
                            Column(
                                Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                ClaudePlaylistCover(
                                    coverPath = detail.coverPath,
                                    size = coverSize,
                                    canChangeCover = canChangeCover,
                                    borderColor = hairline,
                                    onChangeCover = { bridge.playlistDetail.pickPlaylistCover() },
                                )
                                ClaudePlaylistHeaderText(
                                    eyebrow = sourceName.ifBlank { bridge.text("playlist.title") },
                                    title = detail.title.ifBlank { bridge.text("playlist.title") },
                                    trackCount = total,
                                    durationText = totalDurationText,
                                    compact = true,
                                    fgPrimary = fgPrimary,
                                    fgSecondary = fgSecondary,
                                    fgMuted = fgMuted,
                                    mono = mono,
                                )
                            }
                        } else {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(26.dp),
                            ) {
                                ClaudePlaylistCover(
                                    coverPath = detail.coverPath,
                                    size = coverSize,
                                    canChangeCover = canChangeCover,
                                    borderColor = hairline,
                                    onChangeCover = { bridge.playlistDetail.pickPlaylistCover() },
                                )
                                ClaudePlaylistHeaderText(
                                    eyebrow = sourceName.ifBlank { bridge.text("playlist.title") },
                                    title = detail.title.ifBlank { bridge.text("playlist.title") },
                                    trackCount = total,
                                    durationText = totalDurationText,
                                    compact = false,
                                    fgPrimary = fgPrimary,
                                    fgSecondary = fgSecondary,
                                    fgMuted = fgMuted,
                                    mono = mono,
                                    modifier = Modifier.weight(1f).padding(bottom = 4.dp),
                                )
                            }
                        }
                    }
                }

                // ---- Spotify 风格操作工具栏（每个按钮均有实装功能）----
                item(key = "claude-playlist-toolbar", contentType = "toolbar") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = gutter, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // 左侧主功能按钮组
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // 1. 主播放圆钮（Claude 黑白高对比）
                            val playHover = remember { MutableInteractionSource() }
                            val isPlayHover by playHover.collectIsHoveredAsState()
                            val playScale by animateFloatAsState(if (isPlayHover) 1.05f else 1f, tween(160))
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .graphicsLayer {
                                        scaleX = playScale
                                        scaleY = playScale
                                        alpha = if (filtered.isNotEmpty()) 1f else 0.42f
                                    }
                                    .shadow(if (isPlayHover) 8.dp else 4.dp, CircleShape, clip = false, ambientColor = Color(0x28000000), spotColor = Color(0x30000000))
                                    .clip(CircleShape)
                                    .background(btnPrimaryBg)
                                    .hoverable(playHover)
                                    .pointerHoverIcon(if (filtered.isNotEmpty()) PointerIcon.Hand else PointerIcon.Default)
                                    .clickable(enabled = filtered.isNotEmpty(), interactionSource = playHover, indication = null) {
                                        playVisible(0)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Glyph("play_arrow", size = 26.dp, color = btnPrimaryFg)
                            }

                            // 2. 随机播放
                            ClaudeToolbarCircleButton(
                                icon = "shuffle",
                                enabled = filtered.isNotEmpty(),
                                bgIdle = btnSubtleBg,
                                bgHover = btnSubtleHover,
                                fg = fgPrimary,
                                border = hairline,
                                onClick = ::playShuffle,
                            )

                            // 3. 收藏/取消收藏歌单
                            if (canSubscribe) {
                                ClaudeToolbarCircleButton(
                                    icon = if (detail.subscribed) "check_circle" else "bookmark_border",
                                    enabled = true,
                                    bgIdle = btnSubtleBg,
                                    bgHover = btnSubtleHover,
                                    fg = if (detail.subscribed) clay else fgPrimary,
                                    border = hairline,
                                    onClick = { bridge.playlistDetail.togglePlaylistSubscribe() },
                                )
                            }

                            // 4. 收藏/同步至本地歌单
                            if (canFollow) {
                                Box {
                                    ClaudeToolbarCircleButton(
                                        icon = "library_add",
                                        enabled = true,
                                        bgIdle = btnSubtleBg,
                                        bgHover = btnSubtleHover,
                                        fg = fgPrimary,
                                        border = hairline,
                                        onClick = { scope.launch { followEntries = followMenuEntries(bridge, sourceId) } },
                                    )
                                    MiuixMenu(
                                        expanded = followEntries != null,
                                        onDismissRequest = { followEntries = null },
                                        entries = followEntries.orEmpty(),
                                    )
                                }
                            }

                            // 5. 心动模式
                            if (canHeart) {
                                ClaudeToolbarCircleButton(
                                    icon = "auto_awesome",
                                    enabled = !detail.intelligenceLoading,
                                    bgIdle = btnSubtleBg,
                                    bgHover = btnSubtleHover,
                                    fg = clay,
                                    border = hairline,
                                    onClick = ::startHeart,
                                )
                            }

                            // 6. 批量多选管理
                            if (canSelect || selectMode) {
                                ClaudeToolbarCircleButton(
                                    icon = if (selectMode) "close" else "checklist",
                                    enabled = true,
                                    bgIdle = if (selectMode) btnPrimaryBg else btnSubtleBg,
                                    bgHover = if (selectMode) btnPrimaryBg else btnSubtleHover,
                                    fg = if (selectMode) btnPrimaryFg else fgPrimary,
                                    border = hairline,
                                    onClick = {
                                        selectMode = !selectMode
                                        if (!selectMode) selection.clear()
                                    },
                                )
                            }

                            // 7. 更多菜单（播放队列 / 复制链接 / 更换封面 / 删除歌单）
                            Box {
                                ClaudeToolbarCircleButton(
                                    icon = "more_horiz",
                                    enabled = true,
                                    bgIdle = btnSubtleBg,
                                    bgHover = btnSubtleHover,
                                    fg = fgPrimary,
                                    border = hairline,
                                    onClick = { overflowOpen = true },
                                )
                                MiuixMenu(
                                    expanded = overflowOpen,
                                    onDismissRequest = { overflowOpen = false },
                                    entries = buildList {
                                        add(MenuEntry.Item(bridge.text("queue.tab.queue"), "queue_music") { host.openQueue() })
                                        if (hasSource || playlistId > 0) {
                                            add(
                                                MenuEntry.Item(bridge.text("menu.copyLink"), "link") {
                                                    if (hasSource) bridge.songActions.shareMedia(sourceId)
                                                    else bridge.library.copyPlaylistLink(playlistId)
                                                },
                                            )
                                        }
                                        if (transferAvailable) {
                                            add(MenuEntry.Item(bridge.text("playlist.local.export"), "file_upload") {
                                                bridge.playlistDetail.exportPlaylist()
                                            })
                                        }
                                        if (canChangeCover) {
                                            add(MenuEntry.Item(bridge.text("playlist.local.pickCover"), "image") {
                                                bridge.playlistDetail.pickPlaylistCover()
                                            })
                                        }
                                        if (canDelete) {
                                            add(MenuEntry.Separator)
                                            add(MenuEntry.Item(bridge.text("common.delete"), "delete") { deleteOpen = true })
                                        }
                                    },
                                )
                            }
                        }

                        // 右侧：歌单内搜索 + 列表/紧凑视图切换（1:1 复刻图四右侧「列表 ☰」）
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (searchExpanded || filterText.isNotEmpty()) {
                                Row(
                                    Modifier
                                        .width(if (compact) 140.dp else 210.dp)
                                        .height(34.dp)
                                        .clip(CircleShape)
                                        .background(bgSurface)
                                        .border(1.dp, hairline, CircleShape)
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Glyph("search", size = 15.dp, color = fgMuted)
                                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                        if (filterText.isEmpty()) {
                                            BasicText(
                                                text = "搜索歌单内歌曲",
                                                style = uiText(12.sp, color = fgMuted),
                                                maxLines = 1,
                                            )
                                        }
                                        BasicTextField(
                                            value = filterText,
                                            onValueChange = { filterText = it },
                                            singleLine = true,
                                            textStyle = uiText(12.5.sp, color = fgPrimary),
                                            cursorBrush = SolidColor(fgPrimary),
                                            modifier = Modifier.textInputFocus().fillMaxWidth(),
                                        )
                                    }
                                    Box(
                                        Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .clickable {
                                                filterText = ""
                                                searchExpanded = false
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Glyph("close", size = 13.dp, color = fgMuted)
                                    }
                                }
                            } else if (total > 0) {
                                ClaudeToolbarCircleButton(
                                    icon = "search",
                                    enabled = true,
                                    bgIdle = Color.Transparent,
                                    bgHover = btnSubtleBg,
                                    fg = fgSecondary,
                                    border = Color.Transparent,
                                    size = 34.dp,
                                    onClick = { searchExpanded = true },
                                )
                            }

                            // 列表 / 紧凑 切换按钮
                            val viewHover = remember { MutableInteractionSource() }
                            val isViewHover by viewHover.collectIsHoveredAsState()
                            Row(
                                Modifier
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isViewHover) btnSubtleBg else Color.Transparent)
                                    .hoverable(viewHover)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(interactionSource = viewHover, indication = null) {
                                        compactList = !compactList
                                    }
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BasicText(
                                    text = if (compactList) "紧凑" else "列表",
                                    style = uiText(12.5.sp, color = if (isViewHover) fgPrimary else fgSecondary),
                                    maxLines = 1,
                                )
                                Glyph(
                                    name = if (compactList) "view_headline" else "format_list_bulleted",
                                    size = 16.dp,
                                    color = if (isViewHover) fgPrimary else fgSecondary,
                                )
                            }
                        }
                    }
                }

                // ---- Spotify 风格表格表头（# | 标题 | 专辑 | 喜欢 | 时长）----
                if (filtered.isNotEmpty()) {
                    item(key = "claude-playlist-table-header", contentType = "tableHeader") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = gutter)
                                .padding(top = 6.dp, bottom = 4.dp)
                                .drawBehind {
                                    drawLine(hairline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                text = "#",
                                modifier = Modifier.width(38.dp),
                                style = uiText(11.sp, color = fgMuted).copy(fontFamily = mono, textAlign = TextAlign.Center),
                            )
                            Spacer(Modifier.width(8.dp))
                            BasicText(
                                text = "标题",
                                modifier = Modifier.weight(1.45f),
                                style = uiText(11.sp, color = fgMuted).copy(fontFamily = mono),
                            )
                            if (showAlbumCol) {
                                BasicText(
                                    text = "专辑",
                                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                                    style = uiText(11.sp, color = fgMuted).copy(fontFamily = mono),
                                )
                            }
                            Spacer(Modifier.width(36.dp)) // 喜欢列占位
                            Box(Modifier.width(56.dp), contentAlignment = Alignment.CenterEnd) {
                                Glyph("schedule", size = 14.dp, color = fgMuted)
                            }
                            Spacer(Modifier.width(32.dp)) // 更多菜单占位
                        }
                    }

                    // ---- 曲目行 ----
                    items(filtered.size, key = { idx -> "${filtered[idx].key}-$idx" }, contentType = { "trackRow" }) { idx ->
                        val song = filtered[idx]
                        val isCurrent = currentMediaId.isNotEmpty() && song.key == currentMediaId
                        val isSelected = selectMode && selection.isSelected(song)
                        val likeable = song.kind == SongKind.Media && actions.isMediaLikeable(song.mediaId)
                        val liked = likeable && actions.isMediaLiked(song.mediaId)

                        ClaudePlaylistTrackRow(
                            bridge = bridge,
                            index = idx + 1,
                            song = song,
                            compact = compactList,
                            showAlbumCol = showAlbumCol,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && playing,
                            selectMode = selectMode,
                            selected = isSelected,
                            likeable = likeable,
                            liked = liked,
                            ownedPlaylist = detail.owned,
                            gutter = gutter,
                            bgRowHover = bgRowHover,
                            fgPrimary = fgPrimary,
                            fgSecondary = fgSecondary,
                            fgMuted = fgMuted,
                            clay = clay,
                            mono = mono,
                            onRowClick = {
                                if (selectMode) selection.toggle(song)
                                else playVisible(idx)
                            },
                            onToggleLike = {
                                if (likeable) bridge.songActions.toggleLikeMedia(song.mediaId)
                            },
                            onArtistClick = {
                                if (song.artistIdsCsv.isNotEmpty() || song.artistLinkId.isNotEmpty()) {
                                    bridge.navigation.openSongArtists(song)
                                }
                            },
                            onAlbumClick = {
                                if (song.albumId.isNotEmpty()) {
                                    bridge.navigation.openMediaAlbum(song.albumId)
                                }
                            },
                        )
                    }
                } else if (!loading && filterText.isNotEmpty()) {
                    item(key = "claude-playlist-no-matches") {
                        Box(
                            Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                text = "未找到匹配「$filterText」的歌曲",
                                style = uiText(14.sp, color = fgMuted),
                            )
                        }
                    }
                }
            }
        }

        if (loading && allTracks.isEmpty()) {
            LoadingIndicator(Modifier.align(Alignment.Center))
        }

        if (selectMode) {
            SelectBar(
                bridge = bridge,
                count = selection.count,
                allLiked = selection.allLiked(actions),
                showDelete = detail.owned,
                onSelectAll = { selection.selectAll(filtered) },
                onUnlike = {
                    bridge.songActions.unlikeMediaMany(selection.idsText)
                    exitSelectMode()
                },
                onDownload = {
                    bridge.songActions.requestDownloadQualityMany(selection.idsText)
                    exitSelectMode()
                },
                onDelete = {
                    bridge.playlistDetail.removeMediaManyFromCurrentPlaylist(selection.idsText)
                    exitSelectMode()
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = host.bottomContentInset + 4.dp)
                    .width(selectBarWidth(width)),
            )
        }

        // 顶部浮层返回栏（滚过横幅后渐显歌单标题）
        Box(Modifier.align(Alignment.TopStart).fillMaxWidth()) {
            HeaderTapBlocker()
            RouteHeader(
                title = detail.title.ifEmpty { bridge.text("playlist.title") },
                onBack = host::popPage,
                titleOpacity = headerProgress,
                elevated = headerProgress > 0.05f,
            )
        }
    }

    MiuixDialog(
        show = deleteOpen,
        onDismissRequest = { deleteOpen = false },
        title = bridge.text("playlist.delete.title"),
        text = bridge.text("playlist.delete.body", detail.title),
        icon = "delete",
        acceptText = bridge.text("common.delete"),
        rejectText = bridge.text("common.cancel"),
        onAccept = {
            if (hasSource) bridge.library.deleteMediaPlaylist(sourceId)
            else bridge.library.deletePlaylist(playlistId)
            host.popPage()
        },
    )
}

@Composable
private fun ClaudePlaylistCover(
    coverPath: String,
    size: Dp,
    canChangeCover: Boolean,
    borderColor: Color,
    onChangeCover: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .size(size)
            .shadow(16.dp, shape, clip = false, ambientColor = Color(0x28000000), spotColor = Color(0x32000000))
            .clip(shape)
            .border(1.dp, borderColor, shape)
            .then(
                if (canChangeCover) {
                    Modifier
                        .hoverable(hover)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = hover, indication = null, onClick = onChangeCover)
                } else Modifier,
            ),
    ) {
        CoverImage(
            source = coverPath,
            modifier = Modifier.fillMaxSize(),
            radius = 10.dp,
            icon = "queue_music",
            crop = true,
        )
        if (canChangeCover && hovered) {
            Box(
                Modifier.fillMaxSize().background(Color(0x88141413)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Glyph("image", size = 24.dp, color = Color.White)
                    BasicText("更换封面", style = uiText(12.sp, bold = true, color = Color.White))
                }
            }
        }
    }
}

@Composable
private fun ClaudePlaylistHeaderText(
    eyebrow: String,
    title: String,
    trackCount: Int,
    durationText: String,
    compact: Boolean,
    fgPrimary: Color,
    fgSecondary: Color,
    fgMuted: Color,
    mono: androidx.compose.ui.text.font.FontFamily,
    modifier: Modifier = Modifier,
) {
    val align = if (compact) Alignment.CenterHorizontally else Alignment.Start
    Column(
        modifier = modifier,
        horizontalAlignment = align,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BasicText(
            text = eyebrow.uppercase(),
            style = uiText(11.sp, bold = true, color = fgMuted).copy(fontFamily = mono, letterSpacing = 1.sp),
            maxLines = 1,
        )
        BasicText(
            text = title,
            style = uiText(if (compact) 28.sp else 46.sp, bold = true, color = fgPrimary).copy(
                lineHeight = if (compact) 34.sp else 52.sp,
                letterSpacing = (-0.8).sp,
                textAlign = if (compact) TextAlign.Center else TextAlign.Start,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val metaLine = buildString {
            if (trackCount > 0) append("$trackCount 首歌曲")
            if (trackCount > 0 && durationText.isNotEmpty()) append(" · ")
            if (durationText.isNotEmpty()) append(durationText)
        }
        if (metaLine.isNotEmpty()) {
            BasicText(
                text = metaLine,
                style = uiText(13.sp, color = fgSecondary),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ClaudeToolbarCircleButton(
    icon: String,
    enabled: Boolean,
    bgIdle: Color,
    bgHover: Color,
    fg: Color,
    border: Color,
    onClick: () -> Unit,
    size: Dp = 38.dp,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Box(
        Modifier
            .size(size)
            .graphicsLayer { alpha = if (enabled) 1f else 0.42f }
            .clip(CircleShape)
            .background(if (hovered && enabled) bgHover else bgIdle)
            .then(if (border != Color.Transparent) Modifier.border(1.dp, border, CircleShape) else Modifier)
            .hoverable(hover)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(enabled = enabled, interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, size = 18.dp, color = fg)
    }
}

@Composable
private fun ClaudePlaylistTrackRow(
    bridge: dev.t1m3.qplayer.app.bridge.PlayerBridge,
    index: Int,
    song: SongItem,
    compact: Boolean,
    showAlbumCol: Boolean,
    isCurrent: Boolean,
    isPlaying: Boolean,
    selectMode: Boolean,
    selected: Boolean,
    likeable: Boolean,
    liked: Boolean,
    ownedPlaylist: Boolean,
    gutter: Dp,
    bgRowHover: Color,
    fgPrimary: Color,
    fgSecondary: Color,
    fgMuted: Color,
    clay: Color,
    mono: androidx.compose.ui.text.font.FontFamily,
    onRowClick: () -> Unit,
    onToggleLike: () -> Unit,
    onArtistClick: () -> Unit,
    onAlbumClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var menuOpen by remember { mutableStateOf(false) }
    val rowHeight = if (compact) 42.dp else 56.dp
    val rowShape = RoundedCornerShape(8.dp)

    Box(Modifier.fillMaxWidth().padding(horizontal = gutter)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(rowHeight)
                .clip(rowShape)
                .background(
                    when {
                        selected -> clay.copy(alpha = 0.14f)
                        hovered -> bgRowHover
                        else -> Color.Transparent
                    },
                )
                .hoverable(hover)
                .pointerHoverIcon(PointerIcon.Hand)
                .pointerInput(song.key) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                                ev.changes.forEach { it.consume() }
                                menuOpen = true
                            }
                        }
                    }
                }
                .clickable(interactionSource = hover, indication = null, onClick = onRowClick)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 列 1：序号 / 悬停播放 / 正在播放 / 多选框
            Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) {
                when {
                    selectMode -> Glyph(
                        name = if (selected) "check_circle" else "radio_button_unchecked",
                        size = 18.dp,
                        color = if (selected) clay else fgMuted,
                    )
                    hovered -> Glyph(
                        name = if (isPlaying) "pause" else "play_arrow",
                        size = 18.dp,
                        color = fgPrimary,
                    )
                    isCurrent -> Glyph(
                        name = "graphic_eq",
                        size = 16.dp,
                        color = clay,
                    )
                    else -> BasicText(
                        text = index.toString(),
                        style = uiText(12.5.sp, color = fgMuted).copy(fontFamily = mono),
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            // 列 2：封面 + 标题 + 歌手
            Row(
                Modifier.weight(1.45f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!compact) {
                    CoverImage(
                        source = song.cover,
                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)),
                        radius = 6.dp,
                        icon = "music_note",
                        crop = true,
                    )
                }
                if (compact) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BasicText(
                            text = song.title,
                            style = uiText(13.5.sp, bold = isCurrent, color = if (isCurrent) clay else fgPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (song.artist.isNotBlank()) {
                            BasicText(
                                text = song.artist,
                                style = uiText(12.sp, color = fgMuted),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(onClick = onArtistClick),
                            )
                        }
                    }
                } else {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BasicText(
                            text = song.title,
                            style = uiText(14.sp, bold = isCurrent, color = if (isCurrent) clay else fgPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (song.artist.isNotBlank()) {
                            BasicText(
                                text = song.artist,
                                style = uiText(12.sp, color = if (hovered) fgSecondary else fgMuted),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(onClick = onArtistClick),
                            )
                        }
                    }
                }
            }

            // 列 3：专辑名（宽屏显示，可点击跳转专辑页）
            if (showAlbumCol) {
                Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                    if (song.album.isNotBlank()) {
                        BasicText(
                            text = song.album,
                            style = uiText(12.5.sp, color = if (hovered) fgSecondary else fgMuted),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .then(
                                    if (song.albumId.isNotEmpty()) {
                                        Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onAlbumClick)
                                    } else Modifier,
                                ),
                        )
                    }
                }
            }

            // 列 4：单曲喜欢按钮
            Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
                if (likeable && (liked || hovered)) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(onClick = onToggleLike),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph(
                            name = if (liked) "favorite" else "favorite_border",
                            size = 16.dp,
                            color = if (liked) clay else fgMuted,
                        )
                    }
                }
            }

            // 列 5：曲目时长
            BasicText(
                text = if (song.durationMs > 0L) Ui.formatTime(song.durationMs) else "",
                modifier = Modifier.width(56.dp),
                style = uiText(12.sp, color = fgMuted).copy(fontFamily = mono, textAlign = TextAlign.End),
                maxLines = 1,
            )

            // 列 6：单曲更多操作菜单按钮
            Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                if (hovered || menuOpen) {
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { menuOpen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph("more_horiz", size = 16.dp, color = fgSecondary)
                    }
                }
                SongContextMenu(
                    bridge = bridge,
                    song = song,
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    inOwnedPlaylist = ownedPlaylist,
                )
            }
        }
    }
}
