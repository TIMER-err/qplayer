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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
    LaunchedEffect(open, mediaId, lyrics.songCommentsSort) {
        if (open) listState.scrollToItem(0)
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
                                    item = item,
                                    commentKey = commentKey,
                                    repliesSupported = lyrics.songCommentRepliesSupported,
                                    repliesState = if (item.id.isNotEmpty()) lyrics.songCommentReplies[item.id] else null,
                                    repliesExpandedMap = expandedReplies,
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
    commentKey: String,
    repliesSupported: Boolean,
    repliesState: SongCommentRepliesState?,
    repliesExpandedMap: MutableMap<String, Boolean>,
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
        val displayReplies = if (repliesState != null && repliesState.items.isNotEmpty()) repliesState.items else item.replies
        val replyTotal = maxOf(item.replyCount, repliesState?.totalCount ?: 0L, displayReplies.size.toLong())
        val hasRepliesEntry = item.replies.isNotEmpty() || item.replyCount > 0L || repliesState != null
        val repliesOpen = repliesExpandedMap[commentKey] == true
        if (hasRepliesEntry) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .background(quoteColor, RoundedCornerShape(Ui.radiusFull))
                    .clickable {
                        val nextOpen = !repliesOpen
                        repliesExpandedMap[commentKey] = nextOpen
                        val needsRemoteLoad = item.replies.isEmpty() ||
                            item.replies.size < item.replyCount ||
                            item.replies.any { it.avatarUrl.isEmpty() }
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
                    style = uiText(Ui.textCaption, bold = true, color = Ui.colors.accent),
                    maxLines = 1,
                )
            }
            if (repliesOpen) {
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp)
                        .background(quoteColor, RoundedCornerShape(Ui.radiusSm))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    displayReplies.forEachIndexed { rIdx, reply ->
                        val replyKey = "reply:$commentKey:${reply.id.ifEmpty { rIdx.toString() }}"
                        key(replyKey) {
                            if (rIdx > 0) {
                                Box(Modifier.fillMaxWidth().height(0.5.dp).background(Ui.colors.hairline))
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
                                    BasicText(
                                        text = if (reply.replyToAuthor.isNotEmpty()) {
                                            "${reply.author} ${bridge.text("lyric.comments.replyPrefix")}${reply.replyToAuthor}"
                                        } else reply.author,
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
                                        modifier = Modifier.clickable {
                                            bridge.lyrics.loadSongCommentReplies(item.id, append = repliesState.hasMore)
                                        }.padding(horizontal = 6.dp, vertical = 2.dp),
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
                                modifier = Modifier.clickable {
                                    bridge.lyrics.loadSongCommentReplies(item.id, append = true)
                                }.padding(horizontal = 4.dp, vertical = 2.dp),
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
