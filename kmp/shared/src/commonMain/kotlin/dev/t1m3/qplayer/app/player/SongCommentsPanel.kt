package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SongCommentItem
import dev.t1m3.qplayer.app.bridge.SongCommentRepliesState
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.pages.detail.LoadingIndicator
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Song comments overlay (`SongCommentsPanel.qml`) inside [LyricOverlay]:
 * - Landscape: docked flush to the top, right, and bottom edges with left corners rounded
 *   and the header padded below [topPad].
 * - Portrait: floating bottom sheet with top corners rounded.
 */
@Composable
fun SongCommentsPanel(
    bridge: PlayerBridge,
    lyrics: LyricsState,
    topPad: Dp,
    bottomInset: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val open = lyrics.songCommentsPanelOpen
    val k by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (open) Ui.motionSlow else Ui.motionBase,
            easing = if (open) Ui.easeEnter else Ui.easeLeave,
        ),
    )
    if (!open && k <= 0.005f) return

    val listState = rememberLazyListState()
    val mediaId by bridge.playback.state.collectDerived { it.currentMediaId }
    val expandedReplies = remember(mediaId, lyrics.songCommentsSort) { mutableStateMapOf<String, Boolean>() }
    var lightboxImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var lightboxIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(open, mediaId, lyrics.songCommentsSort) {
        if (open) {
            listState.scrollToItem(0)
            lightboxImages = emptyList()
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val sheetW = if (landscape) (maxWidth * 0.44f).coerceIn(320.dp, 460.dp) else maxWidth
        val maxSheetH = (maxHeight - topPad - 24.dp).coerceAtLeast(240.dp)
        val sheetH = if (landscape) maxHeight else (maxHeight * 0.76f).coerceIn(320.dp.coerceAtMost(maxSheetH), maxSheetH)
        val shape = if (landscape) {
            RoundedCornerShape(topStart = Ui.radiusXl, topEnd = 0.dp, bottomStart = Ui.radiusXl, bottomEnd = 0.dp)
        } else {
            RoundedCornerShape(topStart = Ui.radiusXl, topEnd = Ui.radiusXl, bottomStart = 0.dp, bottomEnd = 0.dp)
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f * k))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = open,
                    onClick = onDismiss,
                ),
        )

        val cardModifier = if (landscape) {
            Modifier
                .align(Alignment.TopEnd)
                .width(sheetW)
                .fillMaxHeight()
                .graphicsLayer { translationX = sheetW.toPx() * (1f - k) }
        } else {
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetH)
                .graphicsLayer { translationY = sheetH.toPx() * (1f - k) }
        }

        Column(
            cardModifier
                .clip(shape)
                .background(Ui.colors.background, shape)
                .border(1.dp, Ui.colors.hairline, shape)
                .swallowPresses(true),
        ) {
            if (landscape && topPad > 0.dp) {
                Spacer(Modifier.height(topPad))
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(start = 20.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText(
                        text = bridge.text("lyric.comments.title"),
                        style = uiText(Ui.textHeadline, bold = true, color = Ui.colors.textPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (lyrics.songCommentsTotal >= 0L) {
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            text = bridge.text("lyric.comments.count", lyrics.songCommentsTotal),
                            style = uiText(Ui.textMicro, color = Ui.colors.textSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (lyrics.songCommentsSupportsLatest) {
                    SortPill(
                        label = bridge.text("lyric.comments.hot"),
                        selected = lyrics.songCommentsSort != "latest",
                        onClick = { bridge.lyrics.setSongCommentsSort("hot") },
                    )
                    Spacer(Modifier.width(6.dp))
                    SortPill(
                        label = bridge.text("lyric.comments.latest"),
                        selected = lyrics.songCommentsSort == "latest",
                        onClick = { bridge.lyrics.setSongCommentsSort("latest") },
                    )
                    Spacer(Modifier.width(6.dp))
                }
                GlyphIconButton(
                    icon = "close",
                    onClick = onDismiss,
                    contentColor = Ui.colors.textSecondary,
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(Ui.colors.hairline))

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    lyrics.songCommentsLoading && lyrics.songComments.isEmpty() -> {
                        Column(
                            Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LoadingIndicator()
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                text = bridge.text("lyric.comments.loading"),
                                style = uiText(Ui.textCallout, color = Ui.colors.textSecondary),
                            )
                        }
                    }
                    lyrics.songCommentsError.isNotEmpty() && lyrics.songComments.isEmpty() -> {
                        Column(
                            Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BasicText(
                                text = lyrics.songCommentsError,
                                style = uiText(Ui.textCallout, color = Ui.colors.textSecondary)
                                    .copy(textAlign = TextAlign.Center),
                            )
                            Spacer(Modifier.height(12.dp))
                            MiuixButton(
                                text = bridge.text("lyric.comments.retry"),
                                onClick = bridge.lyrics::reloadSongComments,
                                type = ButtonType.FilledTonal,
                                cornerRadius = Ui.radiusFull,
                            )
                        }
                    }
                    lyrics.songComments.isEmpty() && !lyrics.songCommentsHasMore -> {
                        BasicText(
                            text = bridge.text("lyric.comments.empty"),
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                            style = uiText(Ui.textCallout, color = Ui.colors.textSecondary),
                        )
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 12.dp,
                                bottom = (if (landscape) 20.dp else bottomInset + 20.dp),
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            itemsIndexed(
                                lyrics.songComments,
                                key = { idx, item -> "${idx}_${item.id}" },
                            ) { idx, item ->
                                val commentKey = item.id.ifEmpty { "idx_$idx" }
                                SongCommentCard(
                                    bridge = bridge,
                                    mediaId = mediaId,
                                    item = item,
                                    commentKey = commentKey,
                                    repliesSupported = lyrics.songCommentRepliesSupported,
                                    repliesState = if (item.id.isNotEmpty()) lyrics.songCommentReplies[item.id] else null,
                                    repliesExpandedMap = expandedReplies,
                                    onImageClick = { imgs, imgIdx ->
                                        lightboxImages = imgs
                                        lightboxIndex = imgIdx
                                    },
                                )
                            }
                            if (lyrics.songCommentsHasMore || lyrics.songCommentsLoadingMore) {
                                item(key = "load_more") {
                                    Box(
                                        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        MiuixButton(
                                            text = bridge.text(
                                                when {
                                                    lyrics.songCommentsLoadingMore -> "lyric.comments.loading"
                                                    lyrics.songCommentsError.isNotEmpty() -> "lyric.comments.retry"
                                                    else -> "lyric.comments.loadMore"
                                                },
                                            ),
                                            onClick = bridge.lyrics::loadMoreSongComments,
                                            enabled = !lyrics.songCommentsLoadingMore,
                                            type = ButtonType.FilledTonal,
                                            cornerRadius = Ui.radiusFull,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        CommentImageLightboxHost(
            images = lightboxImages,
            index = lightboxIndex,
            topPad = topPad,
            bottomInset = bottomInset,
            onIndexChange = { lightboxIndex = it },
            onDismiss = { lightboxImages = emptyList() },
        )
    }
}

@Composable
private fun SortPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MiuixTheme.colorScheme.secondaryVariant else Color.Transparent
    val fg = if (selected) MiuixTheme.colorScheme.onSecondaryVariant else Ui.colors.textSecondary
    val shape = RoundedCornerShape(Ui.radiusFull)
    Box(
        Modifier
            .height(30.dp)
            .clip(shape)
            .background(bg, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = uiText(Ui.textCaption, bold = selected, color = fg),
            maxLines = 1,
        )
    }
}

@Composable
private fun SongCommentCard(
    bridge: PlayerBridge,
    mediaId: String,
    item: SongCommentItem,
    commentKey: String,
    repliesSupported: Boolean,
    repliesState: SongCommentRepliesState?,
    repliesExpandedMap: MutableMap<String, Boolean>,
    onImageClick: (List<String>, Int) -> Unit,
) {
    val cardColor = MiuixTheme.colorScheme.surfaceContainer
    val quoteColor = MiuixTheme.colorScheme.surfaceContainerHigh
    val cardShape = RoundedCornerShape(Ui.radiusMd)
    Column(
        Modifier
            .fillMaxWidth()
            .background(cardColor, cardShape)
            .padding(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CoverImage(
                source = item.avatarUrl,
                modifier = Modifier.size(34.dp),
                radius = 17.dp,
                icon = "person",
                iconSize = 18.dp,
                crop = true,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = item.author,
                    style = uiText(Ui.textCallout, bold = true, color = Ui.colors.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    if (item.timeText.isNotEmpty()) append(item.timeText)
                    if (item.ipLocation.isNotEmpty()) {
                        if (isNotEmpty()) append(" · ")
                        append(item.ipLocation)
                    }
                }
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(1.dp))
                    BasicText(
                        text = meta,
                        style = uiText(Ui.textMicro, color = Ui.colors.textTertiary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (item.likeCount > 0L || item.liked) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(
                        name = "thumb_up",
                        size = 15.dp,
                        color = if (item.liked) Ui.colors.accent else Ui.colors.textSecondary,
                    )
                    if (item.likeCount > 0L) {
                        Spacer(Modifier.width(4.dp))
                        BasicText(
                            text = item.likeCount.toString(),
                            style = uiText(
                                Ui.textMicro,
                                color = if (item.liked) Ui.colors.accent else Ui.colors.textSecondary,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        BasicText(
            text = item.content,
            style = uiText(Ui.textBody, color = Ui.colors.textPrimary),
        )
        if (item.images.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            CommentImageGrid(images = item.images, onImageClick = onImageClick)
        }
        if (item.replyToContent.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            val quoteShape = RoundedCornerShape(Ui.radiusSm)
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(quoteColor, quoteShape)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (item.replyToAuthor.isNotEmpty()) {
                    BasicText(
                        text = bridge.text("lyric.comments.replyPrefix") + item.replyToAuthor,
                        style = uiText(Ui.textCaption, bold = true, color = Ui.colors.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                }
                BasicText(
                    text = item.replyToContent,
                    style = uiText(Ui.textCaption, color = Ui.colors.textSecondary),
                )
            }
        }
        val effectiveReplyCount = maxOf(
            item.replyCount,
            item.replies.size.toLong(),
            repliesState?.totalCount ?: 0L,
            repliesState?.items?.size?.toLong() ?: 0L,
        )
        val canShowReplies = effectiveReplyCount > 0L || (repliesState != null && (repliesState.loading || repliesState.error.isNotEmpty()))
        if (canShowReplies) {
            val expanded = repliesExpandedMap[commentKey] == true
            val needsRemoteLoad = repliesSupported && item.id.isNotEmpty() && repliesState == null && (
                item.replies.isEmpty() ||
                    item.replyCount > item.replies.size ||
                    item.replies.any { it.avatarUrl.isEmpty() }
                )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(Ui.radiusFull))
                    .clickable {
                        val next = !expanded
                        repliesExpandedMap[commentKey] = next
                        if (next && needsRemoteLoad) {
                            bridge.lyrics.loadSongCommentReplies(item.id, append = false)
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicText(
                    text = if (expanded) {
                        bridge.text("lyric.comments.hideReplies")
                    } else {
                        bridge.text("lyric.comments.viewReplies", effectiveReplyCount.coerceAtLeast(1L))
                    },
                    style = uiText(Ui.textCaption, bold = true, color = Ui.colors.accent),
                    maxLines = 1,
                )
                Glyph(
                    name = if (expanded) "expand_less" else "expand_more",
                    size = 16.dp,
                    color = Ui.colors.accent,
                )
            }
            if (expanded) {
                val displayReplies = when {
                    repliesState != null && repliesState.items.isNotEmpty() -> repliesState.items
                    else -> item.replies
                }
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(quoteColor, RoundedCornerShape(Ui.radiusSm))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    displayReplies.forEachIndexed { idx, reply ->
                        val replyKey = reply.id.ifEmpty { "${commentKey}_r_$idx" }
                        key(replyKey) {
                            Column(Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ProviderBoundAvatar(
                                        bridge = bridge,
                                        mediaId = mediaId,
                                        avatarUrl = reply.avatarUrl,
                                        size = 24.dp,
                                        iconSize = 14.dp,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    BasicText(
                                        text = if (reply.replyToAuthor.isNotEmpty()) {
                                            "${reply.author} ${bridge.text("lyric.comments.replyPrefix")}${reply.replyToAuthor}"
                                        } else {
                                            reply.author
                                        },
                                        style = uiText(Ui.textCaption, bold = true, color = Ui.colors.textPrimary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                BasicText(
                                    text = reply.content,
                                    style = uiText(Ui.textCaption, color = Ui.colors.textPrimary),
                                )
                            }
                        }
                    }
                    when {
                        repliesState?.loading == true -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                LoadingIndicator()
                                BasicText(
                                    text = bridge.text("lyric.comments.loading"),
                                    style = uiText(Ui.textCaption, color = Ui.colors.textSecondary),
                                    maxLines = 1,
                                )
                            }
                        }
                        repliesState?.error?.isNotEmpty() == true -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                BasicText(
                                    text = repliesState.error.ifBlank { bridge.text("lyric.comments.repliesFailed") },
                                    modifier = Modifier.weight(1f),
                                    style = uiText(Ui.textCaption, color = Ui.colors.textSecondary),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (item.id.isNotEmpty()) {
                                    BasicText(
                                        text = bridge.text("lyric.comments.retry"),
                                        modifier = Modifier
                                            .clickable {
                                                bridge.lyrics.loadSongCommentReplies(item.id, append = repliesState.hasMore)
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = uiText(Ui.textCaption, bold = true, color = Ui.colors.accent),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        displayReplies.isEmpty() -> {
                            BasicText(
                                text = bridge.text("lyric.comments.noReplies"),
                                style = uiText(Ui.textCaption, color = Ui.colors.textSecondary),
                                maxLines = 1,
                            )
                        }
                        repliesState?.hasMore == true && item.id.isNotEmpty() -> {
                            BasicText(
                                text = bridge.text("lyric.comments.loadMoreReplies"),
                                modifier = Modifier
                                    .clickable {
                                        bridge.lyrics.loadSongCommentReplies(item.id, append = true)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                style = uiText(Ui.textCaption, bold = true, color = Ui.colors.accent),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Resolves a reply avatar strictly through the owning song provider's host resource boundary
 * so Coil only reads local cached files rather than issuing unrestricted network requests.
 */
@Composable
private fun ProviderBoundAvatar(
    bridge: PlayerBridge,
    mediaId: String,
    avatarUrl: String,
    size: Dp,
    iconSize: Dp,
) {
    val resolvedPath by produceState(initialValue = "", bridge, mediaId, avatarUrl) {
        value = if (mediaId.isNotEmpty() && avatarUrl.isNotEmpty()) {
            bridge.lyrics.resolveCommentAvatar(mediaId, avatarUrl)
        } else {
            ""
        }
    }
    CoverImage(
        source = resolvedPath.ifEmpty { null },
        modifier = Modifier.size(size),
        radius = size / 2,
        icon = "person",
        iconSize = iconSize,
        crop = true,
    )
}

@Composable
private fun CommentImageGrid(
    images: List<String>,
    onImageClick: (List<String>, Int) -> Unit,
) {
    val capped = remember(images) { images.take(9) }
    if (capped.isEmpty()) return
    if (capped.size == 1) {
        val shape = RoundedCornerShape(10.dp)
        Box(
            modifier = Modifier
                .width(180.dp)
                .height(148.dp)
                .clip(shape)
                .border(0.5.dp, Ui.colors.hairline, shape)
                .clickable { onImageClick(capped, 0) },
        ) {
            CoverImage(
                source = capped[0],
                modifier = Modifier.fillMaxSize(),
                radius = 10.dp,
                icon = "image",
                iconSize = 24.dp,
                crop = true,
                fadeIn = true,
            )
        }
    } else {
        val rows = remember(capped) { capped.chunked(3) }
        val cellShape = RoundedCornerShape(8.dp)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEachIndexed { rowIdx, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { colIdx, url ->
                        val imageIdx = rowIdx * 3 + colIdx
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(cellShape)
                                .border(0.5.dp, Ui.colors.hairline, cellShape)
                                .clickable { onImageClick(capped, imageIdx) },
                        ) {
                            CoverImage(
                                source = url,
                                modifier = Modifier.fillMaxSize(),
                                radius = 8.dp,
                                icon = "image",
                                iconSize = 20.dp,
                                crop = true,
                                fadeIn = true,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentImageLightboxHost(
    images: List<String>,
    index: Int,
    topPad: Dp,
    bottomInset: Dp,
    onIndexChange: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var activeImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var activeIndex by remember { mutableIntStateOf(0) }
    val open = images.isNotEmpty()
    if (open) {
        activeImages = images
        activeIndex = index
    }
    val kState = animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (open) Ui.motionBase else Ui.motionFast,
            easing = if (open) Ui.easeEnter else Ui.easeLeave,
        ),
        label = "commentLightboxZoom",
    )
    val visible by remember(kState) { derivedStateOf { kState.value > 0.005f } }
    LaunchedEffect(open, visible) {
        if (!open && !visible) activeImages = emptyList()
    }
    if (activeImages.isEmpty() || (!open && !visible)) return

    CommentImageLightbox(
        images = activeImages,
        index = activeIndex,
        progress = { kState.value },
        topPad = topPad,
        bottomInset = bottomInset,
        onIndexChange = onIndexChange,
        onDismiss = onDismiss,
    )
}

@Composable
private fun CommentImageLightbox(
    images: List<String>,
    index: Int,
    progress: () -> Float,
    topPad: Dp,
    bottomInset: Dp,
    onIndexChange: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val safeIndex = index.coerceIn(0, (images.size - 1).coerceAtLeast(0))
    val currentUrl = images.getOrNull(safeIndex).orEmpty()
    var imageState by remember(currentUrl) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0.88f * progress().coerceIn(0f, 1f) }
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress()
                    val alphaK = p.coerceIn(0f, 1f)
                    val contentScale = 0.90f + 0.10f * p.coerceIn(0f, 1.04f)
                    scaleX = contentScale
                    scaleY = contentScale
                    alpha = alphaK
                }
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = topPad + 56.dp,
                    bottom = bottomInset + 56.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = currentUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                onState = { imageState = it },
            )
            when (imageState) {
                is AsyncImagePainter.State.Loading -> LoadingIndicator()
                is AsyncImagePainter.State.Error -> Glyph(
                    name = "broken_image",
                    size = 36.dp,
                    color = Color.White.copy(alpha = 0.65f),
                )
                else -> Unit
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = topPad + 12.dp, start = 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (images.size > 1) {
                val pillShape = RoundedCornerShape(Ui.radiusFull)
                Box(
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.50f), pillShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    BasicText(
                        text = "${safeIndex + 1} / ${images.size}",
                        style = uiText(Ui.textCaption, bold = true, color = Color.White),
                        maxLines = 1,
                    )
                }
            } else {
                Spacer(Modifier.width(1.dp))
            }
            GlyphIconButton(
                icon = "close",
                onClick = onDismiss,
                width = 36.dp,
                height = 36.dp,
                iconSize = 20.dp,
                containerColor = Color.White.copy(alpha = 0.14f),
                contentColor = Color.White,
            )
        }

        if (images.size > 1) {
            if (safeIndex > 0) {
                GlyphIconButton(
                    icon = "chevron_left",
                    onClick = { onIndexChange(safeIndex - 1) },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 12.dp),
                    width = 40.dp,
                    height = 40.dp,
                    iconSize = 24.dp,
                    containerColor = Color.Black.copy(alpha = 0.45f),
                    contentColor = Color.White,
                )
            }
            if (safeIndex < images.lastIndex) {
                GlyphIconButton(
                    icon = "chevron_right",
                    onClick = { onIndexChange(safeIndex + 1) },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 12.dp),
                    width = 40.dp,
                    height = 40.dp,
                    iconSize = 24.dp,
                    containerColor = Color.Black.copy(alpha = 0.45f),
                    contentColor = Color.White,
                )
            }
        }
    }
}
