package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SongCommentItem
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
                            ) { _, item ->
                                SongCommentCard(
                                    bridge = bridge,
                                    item = item,
                                    onImageClick = { imgs, idx ->
                                        lightboxImages = imgs
                                        lightboxIndex = idx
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
            bridge = bridge,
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
    item: SongCommentItem,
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
    }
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
    bridge: PlayerBridge,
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
        bridge = bridge,
        images = activeImages,
        index = activeIndex,
        progress = { kState.value },
        topPad = topPad,
        bottomInset = bottomInset,
        onIndexChange = onIndexChange,
        onDismiss = onDismiss,
    )
}

private const val LightboxMinScale = 1f
private const val LightboxMaxScale = 5f
private const val LightboxDoubleTapScale = 2.5f
private const val LightboxZoomStep = 0.5f

/**
 * Clamp pan [offset] against the actual [ContentScale.Fit] rendered image bounds inside
 * [containerSize], rather than the container itself, so narrow or short images cannot be
 * dragged out of the viewport.
 */
internal fun clampLightboxOffset(
    offset: Offset,
    scale: Float,
    containerSize: IntSize,
    intrinsicSize: Size,
): Offset {
    if (scale <= LightboxMinScale + 0.001f || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    if (!intrinsicSize.isSpecified || intrinsicSize.width <= 0f || intrinsicSize.height <= 0f) {
        return Offset.Zero
    }
    val cw = containerSize.width.toFloat()
    val ch = containerSize.height.toFloat()
    val fit = minOf(cw / intrinsicSize.width, ch / intrinsicSize.height)
    val fittedW = intrinsicSize.width * fit
    val fittedH = intrinsicSize.height * fit
    val maxX = ((fittedW * scale - cw) / 2f).coerceAtLeast(0f)
    val maxY = ((fittedH * scale - ch) / 2f).coerceAtLeast(0f)
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY),
    )
}

/** Target (scale, offset) when double-tapping [tapOffset] in [containerSize]. */
internal fun computeLightboxDoubleTapTarget(
    currentScale: Float,
    tapOffset: Offset,
    containerSize: IntSize,
    intrinsicSize: Size,
): Pair<Float, Offset> {
    if (currentScale > LightboxMinScale + 0.01f) {
        return LightboxMinScale to Offset.Zero
    }
    val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
    val rawOffset = (center - tapOffset) * (LightboxDoubleTapScale - LightboxMinScale)
    val clamped = clampLightboxOffset(rawOffset, LightboxDoubleTapScale, containerSize, intrinsicSize)
    return LightboxDoubleTapScale to clamped
}

private fun resolvedIntrinsicSize(state: AsyncImagePainter.State): Size {
    val success = state as? AsyncImagePainter.State.Success ?: return Size.Unspecified
    val painterSize = success.painter.intrinsicSize
    if (painterSize.isSpecified && painterSize.width > 0f && painterSize.height > 0f) {
        return painterSize
    }
    val w = success.result.image.width
    val h = success.result.image.height
    return if (w > 0 && h > 0) Size(w.toFloat(), h.toFloat()) else Size.Unspecified
}

@Composable
private fun CommentImageLightbox(
    bridge: PlayerBridge,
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
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val intrinsicSize = remember(imageState) { resolvedIntrinsicSize(imageState) }
    val imageLoaded = imageState is AsyncImagePainter.State.Success && intrinsicSize.isSpecified

    val scaleAnim = remember(currentUrl) { Animatable(LightboxMinScale) }
    val offsetXAnim = remember(currentUrl) { Animatable(0f) }
    val offsetYAnim = remember(currentUrl) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var zoomAnimJob by remember(currentUrl) { mutableStateOf<Job?>(null) }
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    fun animateZoomTo(targetScale: Float, targetOffset: Offset, durationMs: Int = Ui.motionBase) {
        val currentIntrinsic = resolvedIntrinsicSize(imageState)
        val clampedScale = targetScale.coerceIn(LightboxMinScale, LightboxMaxScale)
        val clampedOffset = clampLightboxOffset(targetOffset, clampedScale, containerSize, currentIntrinsic)
        zoomAnimJob?.cancel()
        zoomAnimJob = scope.launch {
            val spec = tween<Float>(durationMillis = durationMs, easing = Ui.easeEnter)
            launch { scaleAnim.animateTo(clampedScale, spec) }
            launch { offsetXAnim.animateTo(clampedOffset.x, spec) }
            launch { offsetYAnim.animateTo(clampedOffset.y, spec) }
        }
    }

    fun stepZoom(delta: Float) {
        if (!imageLoaded) return
        val curScale = scaleAnim.value
        val nextScale = (curScale + delta).coerceIn(LightboxMinScale, LightboxMaxScale)
        val ratio = if (curScale > 0f) nextScale / curScale else 1f
        val scaledOffset = if (nextScale <= LightboxMinScale + 0.001f) {
            Offset.Zero
        } else {
            Offset(offsetXAnim.value * ratio, offsetYAnim.value * ratio)
        }
        animateZoomTo(nextScale, scaledOffset, durationMs = Ui.motionFast)
    }

    // Re-clamp pan offset whenever the viewport or decoded image dimensions change.
    LaunchedEffect(containerSize, intrinsicSize) {
        val curOffset = Offset(offsetXAnim.value, offsetYAnim.value)
        val clamped = clampLightboxOffset(curOffset, scaleAnim.value, containerSize, intrinsicSize)
        if (clamped != curOffset) {
            offsetXAnim.snapTo(clamped.x)
            offsetYAnim.snapTo(clamped.y)
        }
    }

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
                    bottom = bottomInset + 64.dp,
                )
                .clipToBounds()
                .onSizeChanged { containerSize = it }
                .pointerInput(currentUrl) {
                    detectTapGestures(
                        onTap = {
                            if (scaleAnim.value <= LightboxMinScale + 0.01f) latestOnDismiss()
                        },
                        onDoubleTap = { tapOffset ->
                            val sizeNow = resolvedIntrinsicSize(imageState)
                            if (imageState !is AsyncImagePainter.State.Success || !sizeNow.isSpecified) {
                                return@detectTapGestures
                            }
                            val (nextScale, nextOffset) = computeLightboxDoubleTapTarget(
                                currentScale = scaleAnim.value,
                                tapOffset = tapOffset,
                                containerSize = containerSize,
                                intrinsicSize = sizeNow,
                            )
                            animateZoomTo(nextScale, nextOffset, durationMs = Ui.motionBase)
                        },
                    )
                }
                .pointerInput(currentUrl) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val sizeNow = resolvedIntrinsicSize(imageState)
                        if (imageState !is AsyncImagePainter.State.Success || !sizeNow.isSpecified) {
                            return@detectTransformGestures
                        }
                        val oldScale = scaleAnim.value
                        val nextScale = (oldScale * zoom).coerceIn(LightboxMinScale, LightboxMaxScale)
                        if (nextScale > LightboxMinScale + 0.001f || oldScale > LightboxMinScale + 0.001f) {
                            zoomAnimJob?.cancel()
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                            val ratio = if (oldScale > 0f) nextScale / oldScale else 1f
                            val focal = centroid - center
                            val rawOffset = if (nextScale <= LightboxMinScale + 0.001f) {
                                Offset.Zero
                            } else {
                                Offset(offsetXAnim.value, offsetYAnim.value) * ratio +
                                    focal * (1f - ratio) + pan
                            }
                            val clamped = clampLightboxOffset(rawOffset, nextScale, containerSize, sizeNow)
                            scope.launch {
                                scaleAnim.snapTo(nextScale)
                                offsetXAnim.snapTo(clamped.x)
                                offsetYAnim.snapTo(clamped.y)
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = currentUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scaleAnim.value
                        scaleY = scaleAnim.value
                        translationX = offsetXAnim.value
                        translationY = offsetYAnim.value
                    },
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

        val currentScale = scaleAnim.value
        val canZoomOut = imageLoaded && currentScale > LightboxMinScale + 0.01f
        val canZoomIn = imageLoaded && currentScale < LightboxMaxScale - 0.01f
        val zoomOutLabel = bridge.text("lyric.comments.zoomOut")
        val zoomInLabel = bridge.text("lyric.comments.zoomIn")
        val zoomResetLabel = bridge.text("lyric.comments.zoomReset")
        val zoomPercent = "${(currentScale * 100f).roundToInt()}%"
        val zoomPillShape = RoundedCornerShape(Ui.radiusFull)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInset + 16.dp)
                .background(Color.Black.copy(alpha = 0.55f), zoomPillShape)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            GlyphIconButton(
                icon = "remove",
                onClick = { stepZoom(-LightboxZoomStep) },
                modifier = Modifier.semantics { contentDescription = zoomOutLabel },
                enabled = canZoomOut,
                width = 32.dp,
                height = 32.dp,
                iconSize = 18.dp,
                containerColor = Color.Transparent,
                contentColor = if (canZoomOut) Color.White else Color.White.copy(alpha = 0.4f),
            )
            Box(
                modifier = Modifier
                    .clip(zoomPillShape)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = "$zoomResetLabel ($zoomPercent)"
                    }
                    .clickable(enabled = canZoomOut) {
                        animateZoomTo(LightboxMinScale, Offset.Zero, durationMs = Ui.motionFast)
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = zoomPercent,
                    style = uiText(Ui.textCaption, bold = true, color = Color.White),
                    maxLines = 1,
                )
            }
            GlyphIconButton(
                icon = "add",
                onClick = { stepZoom(LightboxZoomStep) },
                modifier = Modifier.semantics { contentDescription = zoomInLabel },
                enabled = canZoomIn,
                width = 32.dp,
                height = 32.dp,
                iconSize = 18.dp,
                containerColor = Color.Transparent,
                contentColor = if (canZoomIn) Color.White else Color.White.copy(alpha = 0.4f),
            )
        }
    }
}
