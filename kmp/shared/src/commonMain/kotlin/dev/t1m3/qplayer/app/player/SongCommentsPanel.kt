package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SongCommentItem
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.PlaybackDockedSheet
import dev.t1m3.qplayer.app.design.PlaybackPanelChip
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.pages.detail.LoadingIndicator
import top.yukonga.miuix.kmp.blur.Backdrop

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
    backdrop: Backdrop? = null,
) {
    val open = lyrics.songCommentsPanelOpen
    val listState = rememberLazyListState()
    val mediaId by bridge.playback.state.collectDerived { it.currentMediaId }
    LaunchedEffect(open, mediaId, lyrics.songCommentsSort) {
        if (open) listState.scrollToItem(0)
    }

    PlaybackDockedSheet(
        open = open,
        title = bridge.text("lyric.comments.title"),
        subtitle = if (lyrics.songCommentsTotal >= 0L) bridge.text("lyric.comments.count", lyrics.songCommentsTotal) else "",
        topPad = topPad,
        onDismiss = onDismiss,
        modifier = modifier,
        bottomInset = bottomInset,
        backdrop = backdrop,
        headerActions = {
            if (lyrics.songCommentsSupportsLatest) {
                PlaybackPanelChip(
                    label = bridge.text("lyric.comments.hot"),
                    selected = lyrics.songCommentsSort != "latest",
                    compact = true,
                    onClick = { bridge.lyrics.setSongCommentsSort("hot") },
                )
                PlaybackPanelChip(
                    label = bridge.text("lyric.comments.latest"),
                    selected = lyrics.songCommentsSort == "latest",
                    compact = true,
                    onClick = { bridge.lyrics.setSongCommentsSort("latest") },
                )
            }
        },
    ) { _, _ ->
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
                            bottom = bottomInset + 20.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(
                            lyrics.songComments,
                            key = { idx, item -> "${idx}_${item.id}" },
                        ) { _, item ->
                            SongCommentCard(bridge, item)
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

@Composable
private fun SongCommentCard(bridge: PlayerBridge, item: SongCommentItem) {
    val cardColor = Ui.colors.surfaceRaised
    val quoteColor = Ui.colors.surfaceSunken
    val cardShape = RoundedCornerShape(18.dp)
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
                        style = uiText(Ui.textMicro, color = Ui.colors.textSecondary),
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
