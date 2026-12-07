package dev.t1m3.qplayer.app.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.text.BasicText as ComposeBasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SongCommentItem
import dev.t1m3.qplayer.app.bridge.SongCommentRepliesState
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.pages.detail.LoadingIndicator
import dev.t1m3.qplayer.app.shell.BackPriority
import dev.t1m3.qplayer.app.shell.ShellBackHandler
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
    var previewImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var previewIndex by remember { mutableIntStateOf(0) }
    var fontBarOpen by remember { mutableStateOf(false) }
    val mediaId by bridge.playback.state.collectDerived { it.currentMediaId }
    val listState = rememberLazyListState()
    val commentFontSize by bridge.settings.state.collectDerived {
        it.int(COMMENT_FONT_SIZE_KEY, DEFAULT_COMMENT_FONT_SIZE)
            .coerceIn(MIN_COMMENT_FONT_SIZE, MAX_COMMENT_FONT_SIZE)
    }
    val expandedTexts = remember(mediaId, lyrics.songCommentsSort) { mutableStateMapOf<String, Boolean>() }
    val overflowingTexts = remember(mediaId, lyrics.songCommentsSort, commentFontSize) { mutableStateMapOf<String, Boolean>() }
    val expandedReplies = remember(mediaId, lyrics.songCommentsSort) { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(open, mediaId, lyrics.songCommentsSort) {
        if (open) listState.scrollToItem(0)
        if (!open) {
            previewImages = emptyList()
            fontBarOpen = false
        }
    }
    LaunchedEffect(mediaId) {
        previewImages = emptyList()
    }

    ShellBackHandler(BackPriority.Overlay, enabled = previewImages.isNotEmpty()) {
        previewImages = emptyList()
    }

    if (!open && k <= 0.005f && previewImages.isEmpty()) return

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

        if (open || k > 0.005f) {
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
                    SortPill(
                        label = "Aa",
                        selected = fontBarOpen,
                        onClick = { fontBarOpen = !fontBarOpen },
                    )
                    Spacer(Modifier.width(6.dp))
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

                AnimatedVisibility(
                    visible = fontBarOpen,
                    enter = expandVertically(tween(Ui.motionBase, easing = Ui.easeEnter)) +
                        fadeIn(tween(Ui.motionFast, easing = Ui.easeEnter)),
                    exit = shrinkVertically(tween(Ui.motionFast, easing = Ui.easeLeave)) +
                        fadeOut(tween(Ui.motionFast, easing = Ui.easeLeave)),
                ) {
                    CommentFontSizeBar(
                        bridge = bridge,
                        fontSize = commentFontSize,
                        onFontSizeChange = { next ->
                            bridge.settings.setValue(
                                COMMENT_FONT_SIZE_KEY,
                                next.coerceIn(MIN_COMMENT_FONT_SIZE, MAX_COMMENT_FONT_SIZE),
                            )
                        },
                    )
                }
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
                        EmptyState(
                            icon = "chat_bubble_outline",
                            title = bridge.text("lyric.comments.empty"),
                            message = "",
                            modifier = Modifier.fillMaxSize().padding(24.dp),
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
                                bottom = if (landscape) 20.dp else bottomInset + 20.dp,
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
                                    item = item,
                                    commentKey = commentKey,
                                    repliesSupported = lyrics.songCommentRepliesSupported,
                                    repliesState = if (item.id.isNotEmpty()) lyrics.songCommentReplies[item.id] else null,
                                    expandedMap = expandedTexts,
                                    overflowingMap = overflowingTexts,
                                    repliesExpandedMap = expandedReplies,
                                    commentFontSize = commentFontSize,
                                    onImageClick = { imgs, index ->
                                        previewImages = imgs
                                        previewIndex = index.coerceIn(0, (imgs.size - 1).coerceAtLeast(0))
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
        }

        CommentImageLightboxHost(
            images = previewImages,
            index = previewIndex,
            topPad = topPad,
            bottomInset = bottomInset,
            onIndexChange = { previewIndex = it },
            onDismiss = { previewImages = emptyList() },
        )
    }
}

@Composable
private fun SortPill(label: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    val bg = if (selected) MiuixTheme.colorScheme.secondaryVariant else Color.Transparent
    val fg = when {
        !enabled -> Ui.colors.textTertiary
        selected -> MiuixTheme.colorScheme.onSecondaryVariant
        else -> Ui.colors.textSecondary
    }
    val shape = RoundedCornerShape(Ui.radiusFull)
    Box(
        Modifier
            .height(30.dp)
            .clip(shape)
            .background(bg, shape)
            .clickable(enabled = enabled, onClick = onClick)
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

private const val COMMENT_FONT_SIZE_KEY = "commentFontSize"
private const val DEFAULT_COMMENT_FONT_SIZE = 14
private const val MIN_COMMENT_FONT_SIZE = 11
private const val MAX_COMMENT_FONT_SIZE = 22
private const val COLLAPSED_COMMENT_LINES = 4
private const val COLLAPSED_QUOTE_LINES = 3
private const val COLLAPSED_REPLY_LINES = 3
private const val QQ_EMOJI_URL_PREFIX = "https://y.qq.com/mediastyle/global/emoji/img/"

private val QuoteChainRegex = Regex("""//@([^:\n：]{1,32})([:：])""")
private val RichTokenRegex = Regex(
    """\[em](e\d+)\[/em]|https?://\S+|#([^#\n]{1,30})#|@([^\s@:：,，。!?！？()（）\[\]【】]{1,24})""",
    RegexOption.IGNORE_CASE,
)

private data class CommentRichContent(
    val text: AnnotatedString,
    val emojiCodes: Set<String>,
)

private fun buildCommentRichText(
    raw: String,
    baseColor: Color,
    quoteColor: Color,
    accentColor: Color,
): CommentRichContent {
    val emojiCodes = LinkedHashSet<String>()
    val annotated = buildAnnotatedString {
        fun appendSegment(segment: String, segmentColor: Color) {
            if (segment.isEmpty()) return
            var cursor = 0
            for (match in RichTokenRegex.findAll(segment)) {
                val start = match.range.first
                if (start > cursor) {
                    withStyle(SpanStyle(color = segmentColor)) {
                        append(segment.substring(cursor, start))
                    }
                }
                val emojiCode = match.groups[1]?.value?.lowercase()
                val hashtag = match.groups[2]?.value
                val mention = match.groups[3]?.value
                when {
                    emojiCode != null -> {
                        emojiCodes += emojiCode
                        appendInlineContent(id = "em:$emojiCode", alternateText = " ")
                    }
                    hashtag != null -> {
                        withStyle(SpanStyle(color = accentColor)) {
                            append(match.value)
                        }
                    }
                    mention != null -> {
                        val prev = if (start > 0) segment[start - 1] else null
                        val isEmailOrWord = prev != null &&
                            (prev.isLetterOrDigit() || prev == '_' || prev == '.' || prev == '@')
                        if (isEmailOrWord) {
                            withStyle(SpanStyle(color = segmentColor)) {
                                append(match.value)
                            }
                        } else {
                            withStyle(SpanStyle(color = accentColor)) {
                                append(match.value)
                            }
                        }
                    }
                    else -> {
                        withStyle(SpanStyle(color = segmentColor)) {
                            append(match.value)
                        }
                    }
                }
                cursor = match.range.last + 1
            }
            if (cursor < segment.length) {
                withStyle(SpanStyle(color = segmentColor)) {
                    append(segment.substring(cursor))
                }
            }
        }

        val quoteMatches = QuoteChainRegex.findAll(raw).toList()
        if (quoteMatches.isEmpty()) {
            appendSegment(raw, baseColor)
        } else {
            var pos = 0
            for ((idx, qm) in quoteMatches.withIndex()) {
                val segColor = if (idx == 0) baseColor else quoteColor
                if (qm.range.first > pos) {
                    appendSegment(raw.substring(pos, qm.range.first), segColor)
                }
                withStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.SemiBold)) {
                    append(qm.value)
                }
                pos = qm.range.last + 1
            }
            if (pos < raw.length) {
                appendSegment(raw.substring(pos), quoteColor)
            }
        }
    }
    return CommentRichContent(annotated, emojiCodes)
}

@Composable
private fun CommentRichText(
    raw: String,
    fontSizeSp: Float,
    baseColor: Color,
    quoteColor: Color = Ui.colors.textSecondary,
    accentColor: Color = Ui.colors.accent,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val rich = remember(raw, baseColor, quoteColor, accentColor) {
        buildCommentRichText(raw, baseColor, quoteColor, accentColor)
    }
    val emojiSize = (fontSizeSp * 1.25f).sp
    val inlineContent = remember(rich.emojiCodes, fontSizeSp) {
        if (rich.emojiCodes.isEmpty()) {
            emptyMap()
        } else {
            rich.emojiCodes.associate { code ->
                "em:$code" to InlineTextContent(
                    placeholder = Placeholder(
                        width = emojiSize,
                        height = emojiSize,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                    ),
                ) {
                    AsyncImage(
                        model = "$QQ_EMOJI_URL_PREFIX$code.png",
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        }
    }
    val style = uiText(fontSizeSp.sp, color = baseColor).copy(lineHeight = (fontSizeSp * 1.45f).sp)
    ComposeBasicText(
        text = rich.text,
        modifier = modifier,
        style = style,
        onTextLayout = onTextLayout,
        overflow = overflow,
        maxLines = maxLines,
        inlineContent = inlineContent,
    )
}

@Composable
private fun CommentFontSizeBar(
    bridge: PlayerBridge,
    fontSize: Int,
    onFontSizeChange: (Int) -> Unit,
) {
    val barShape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .background(Ui.colors.surfaceRaised, barShape)
            .border(0.5.dp, Ui.colors.hairline, barShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BasicText(
            text = bridge.text("lyric.comments.fontSize"),
            style = uiText(Ui.textCaption, bold = true, color = Ui.colors.textSecondary),
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        GlyphIconButton(
            icon = "remove",
            onClick = { onFontSizeChange(fontSize - 1) },
            enabled = fontSize > MIN_COMMENT_FONT_SIZE,
            width = 30.dp,
            height = 30.dp,
            iconSize = 16.dp,
            containerColor = Ui.colors.surfaceSunken,
            contentColor = Ui.colors.textPrimary,
        )
        Box(
            modifier = Modifier.width(42.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = "${fontSize}sp",
                style = uiText(Ui.textCaption, bold = true, color = Ui.colors.textPrimary),
                maxLines = 1,
            )
        }
        GlyphIconButton(
            icon = "add",
            onClick = { onFontSizeChange(fontSize + 1) },
            enabled = fontSize < MAX_COMMENT_FONT_SIZE,
            width = 30.dp,
            height = 30.dp,
            iconSize = 16.dp,
            containerColor = Ui.colors.surfaceSunken,
            contentColor = Ui.colors.textPrimary,
        )
        SortPill(
            label = bridge.text("lyric.comments.fontReset"),
            selected = false,
            enabled = fontSize != DEFAULT_COMMENT_FONT_SIZE,
            onClick = { onFontSizeChange(DEFAULT_COMMENT_FONT_SIZE) },
        )
    }
}

@Composable
private fun SongCommentCard(
    bridge: PlayerBridge,
    item: SongCommentItem,
    commentKey: String,
    repliesSupported: Boolean,
    repliesState: SongCommentRepliesState?,
    expandedMap: MutableMap<String, Boolean>,
    overflowingMap: MutableMap<String, Boolean>,
    repliesExpandedMap: MutableMap<String, Boolean>,
    commentFontSize: Int,
    onImageClick: (List<String>, Int) -> Unit,
) {
    val scale = commentFontSize / DEFAULT_COMMENT_FONT_SIZE.toFloat()
    val bodySp = commentFontSize.toFloat()
    val authorSp = (Ui.textCallout.value * scale).coerceIn(11f, 21f)
    val captionSp = (Ui.textCaption.value * scale).coerceIn(10.5f, 20f)
    val microSp = (Ui.textMicro.value * scale).coerceIn(9.5f, 17f)

    val cardColor = Ui.colors.surfaceRaised
    val quoteColor = Ui.colors.surfaceSunken
    val cardShape = RoundedCornerShape(18.dp)
    val displayReplies = if (repliesState != null && repliesState.items.isNotEmpty()) repliesState.items else item.replies
    val replyTotal = maxOf(item.replyCount, repliesState?.totalCount ?: 0L, displayReplies.size.toLong())
    val hasRepliesEntry = item.replies.isNotEmpty() || item.replyCount > 0L || repliesState != null
    val repliesOpen = repliesExpandedMap[commentKey] == true

    Column(
        Modifier
            .fillMaxWidth()
            .background(cardColor, cardShape)
            .padding(14.dp)
            .animateContentSize(),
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
                    style = uiText(authorSp.sp, bold = true, color = Ui.colors.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = commentMetaText(item)
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(1.dp))
                    BasicText(
                        text = meta,
                        style = uiText(microSp.sp, color = Ui.colors.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            CommentLikesBadge(likeCount = item.likeCount, liked = item.liked, iconSize = 15.dp, textSp = microSp)
        }
        Spacer(Modifier.height(8.dp))
        CollapsibleCommentText(
            bridge = bridge,
            text = item.content,
            textKey = "body:$commentKey",
            collapsedMaxLines = COLLAPSED_COMMENT_LINES,
            fontSizeSp = bodySp,
            baseColor = Ui.colors.textPrimary,
            toggleSp = captionSp,
            expandedMap = expandedMap,
            overflowingMap = overflowingMap,
        )
        if (item.images.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            CommentImageGrid(
                images = item.images,
                onImageClick = onImageClick,
            )
        }
        if (item.replyToContent.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            val quoteShape = RoundedCornerShape(12.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(quoteColor, quoteShape)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (item.replyToAuthor.isNotEmpty()) {
                    BasicText(
                        text = bridge.text("lyric.comments.replyPrefix") + item.replyToAuthor,
                        style = uiText(captionSp.sp, bold = true, color = Ui.colors.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                }
                CollapsibleCommentText(
                    bridge = bridge,
                    text = item.replyToContent,
                    textKey = "quote:$commentKey",
                    collapsedMaxLines = COLLAPSED_QUOTE_LINES,
                    fontSizeSp = captionSp,
                    baseColor = Ui.colors.textSecondary,
                    toggleSp = captionSp,
                    expandedMap = expandedMap,
                    overflowingMap = overflowingMap,
                )
            }
        }
        if (hasRepliesEntry) {
            Spacer(Modifier.height(8.dp))
            val chipShape = RoundedCornerShape(Ui.radiusFull)
            Row(
                modifier = Modifier
                    .clip(chipShape)
                    .background(quoteColor, chipShape)
                    .clickable {
                        val nextOpen = !repliesOpen
                        repliesExpandedMap[commentKey] = nextOpen
                        val needsRemoteLoad = item.replies.isEmpty() || item.replies.size < item.replyCount
                        if (nextOpen && repliesSupported && item.id.isNotEmpty() && repliesState == null && needsRemoteLoad) {
                            bridge.lyrics.loadSongCommentReplies(item.id, append = false)
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = if (repliesOpen) {
                        bridge.text("lyric.comments.hideReplies")
                    } else {
                        bridge.text("lyric.comments.viewReplies", replyTotal)
                    },
                    style = uiText(captionSp.sp, bold = true, color = Ui.colors.accent),
                    maxLines = 1,
                )
                Spacer(Modifier.width(2.dp))
                Glyph(
                    name = "expand_more",
                    modifier = Modifier.rotate(if (repliesOpen) 180f else 0f),
                    size = 15.dp,
                    color = Ui.colors.accent,
                )
            }
            if (repliesOpen) {
                Spacer(Modifier.height(8.dp))
                val repliesShape = RoundedCornerShape(12.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp)
                        .background(quoteColor, repliesShape)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    displayReplies.forEachIndexed { rIdx, reply ->
                        if (rIdx > 0) {
                            Box(Modifier.fillMaxWidth().height(0.5.dp).background(Ui.colors.hairline))
                        }
                        SongCommentReplyRow(
                            bridge = bridge,
                            reply = reply,
                            replyKey = "reply:$commentKey:${reply.id.ifEmpty { rIdx.toString() }}",
                            expandedMap = expandedMap,
                            overflowingMap = overflowingMap,
                            captionSp = captionSp,
                            microSp = microSp,
                            onImageClick = onImageClick,
                        )
                    }
                    when {
                        repliesState?.loading == true -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                LoadingIndicator()
                                BasicText(
                                    text = bridge.text("lyric.comments.loading"),
                                    style = uiText(captionSp.sp, color = Ui.colors.textSecondary),
                                    maxLines = 1,
                                )
                            }
                        }
                        repliesState?.error?.isNotEmpty() == true -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                BasicText(
                                    text = repliesState.error.ifBlank { bridge.text("lyric.comments.repliesFailed") },
                                    modifier = Modifier.weight(1f),
                                    style = uiText(captionSp.sp, color = Ui.colors.textSecondary),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (item.id.isNotEmpty()) {
                                    BasicText(
                                        text = bridge.text("lyric.comments.retry"),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                bridge.lyrics.loadSongCommentReplies(
                                                    item.id,
                                                    append = repliesState.hasMore,
                                                )
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = uiText(captionSp.sp, bold = true, color = Ui.colors.accent),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        displayReplies.isEmpty() -> {
                            BasicText(
                                text = bridge.text("lyric.comments.noReplies"),
                                style = uiText(captionSp.sp, color = Ui.colors.textSecondary),
                                maxLines = 1,
                            )
                        }
                        repliesState?.hasMore == true && item.id.isNotEmpty() -> {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        bridge.lyrics.loadSongCommentReplies(item.id, append = true)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    text = bridge.text("lyric.comments.loadMoreReplies"),
                                    style = uiText(captionSp.sp, bold = true, color = Ui.colors.accent),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongCommentReplyRow(
    bridge: PlayerBridge,
    reply: SongCommentItem,
    replyKey: String,
    expandedMap: MutableMap<String, Boolean>,
    overflowingMap: MutableMap<String, Boolean>,
    captionSp: Float,
    microSp: Float,
    onImageClick: (List<String>, Int) -> Unit,
) {
    val textPrimary = Ui.colors.textPrimary
    val textSecondary = Ui.colors.textSecondary
    val accentColor = Ui.colors.accent
    val replyPrefix = bridge.text("lyric.comments.replyPrefix")
    val authorAnnotated = remember(reply.author, reply.replyToAuthor, replyPrefix, textPrimary, textSecondary, accentColor) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = textPrimary, fontWeight = FontWeight.Bold)) {
                append(reply.author)
            }
            if (reply.replyToAuthor.isNotEmpty()) {
                val hasAt = replyPrefix.endsWith("@")
                val verb = if (hasAt) replyPrefix.dropLast(1) else replyPrefix
                val target = (if (hasAt) "@" else "") + reply.replyToAuthor
                withStyle(SpanStyle(color = textSecondary)) {
                    append(" ")
                    append(verb)
                }
                withStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.SemiBold)) {
                    append(target)
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CoverImage(
                source = reply.avatarUrl,
                modifier = Modifier.size(24.dp),
                radius = 12.dp,
                icon = "person",
                iconSize = 14.dp,
                crop = true,
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                ComposeBasicText(
                    text = authorAnnotated,
                    style = uiText(captionSp.sp, color = textPrimary).copy(lineHeight = (captionSp * 1.35f).sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = commentMetaText(reply)
                if (meta.isNotEmpty()) {
                    BasicText(
                        text = meta,
                        style = uiText(microSp.sp, color = textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            CommentLikesBadge(likeCount = reply.likeCount, liked = reply.liked, iconSize = 13.dp, textSp = microSp)
        }
        Spacer(Modifier.height(4.dp))
        CollapsibleCommentText(
            bridge = bridge,
            text = reply.content,
            textKey = replyKey,
            collapsedMaxLines = COLLAPSED_REPLY_LINES,
            fontSizeSp = captionSp,
            baseColor = textPrimary,
            toggleSp = captionSp,
            expandedMap = expandedMap,
            overflowingMap = overflowingMap,
        )
        if (reply.replyToContent.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            val snippetShape = RoundedCornerShape(8.dp)
            val snippetText = if (reply.replyToAuthor.isNotEmpty()) {
                "${reply.replyToAuthor}: ${reply.replyToContent}"
            } else {
                reply.replyToContent
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Ui.colors.surfaceRaised, snippetShape)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                CommentRichText(
                    raw = snippetText,
                    fontSizeSp = microSp,
                    baseColor = textSecondary,
                    quoteColor = textSecondary,
                    accentColor = accentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (reply.images.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            CommentImageGrid(
                images = reply.images,
                onImageClick = onImageClick,
            )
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

@Composable
private fun CollapsibleCommentText(
    bridge: PlayerBridge,
    text: String,
    textKey: String,
    collapsedMaxLines: Int,
    fontSizeSp: Float,
    baseColor: Color,
    toggleSp: Float,
    expandedMap: MutableMap<String, Boolean>,
    overflowingMap: MutableMap<String, Boolean>,
    modifier: Modifier = Modifier,
) {
    val expanded = expandedMap[textKey] == true
    val isOverflowing = overflowingMap[textKey] == true
    Column(modifier.fillMaxWidth().animateContentSize(animationSpec = tween(Ui.motionBase, easing = Ui.easeEnter))) {
        CommentRichText(
            raw = text,
            fontSizeSp = fontSizeSp,
            baseColor = baseColor,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedMaxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded && (result.hasVisualOverflow || result.lineCount > collapsedMaxLines)) {
                    overflowingMap[textKey] = true
                }
            },
        )
        if (isOverflowing || expanded) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { expandedMap[textKey] = !expanded }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = bridge.text(if (expanded) "common.collapse" else "common.expand"),
                    style = uiText(toggleSp.sp, bold = true, color = Ui.colors.accent),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CommentLikesBadge(likeCount: Long, liked: Boolean, iconSize: Dp, textSp: Float = Ui.textMicro.value) {
    if (likeCount <= 0L && !liked) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Glyph(
            name = "thumb_up",
            size = iconSize,
            color = if (liked) Ui.colors.accent else Ui.colors.textSecondary,
        )
        if (likeCount > 0L) {
            Spacer(Modifier.width(4.dp))
            BasicText(
                text = likeCount.toString(),
                style = uiText(
                    textSp.sp,
                    color = if (liked) Ui.colors.accent else Ui.colors.textSecondary,
                ),
                maxLines = 1,
            )
        }
    }
}

private fun commentMetaText(item: SongCommentItem): String = buildString {
    if (item.timeText.isNotEmpty()) append(item.timeText)
    if (item.ipLocation.isNotEmpty()) {
        if (isNotEmpty()) append(" · ")
        append(item.ipLocation)
    }
}
