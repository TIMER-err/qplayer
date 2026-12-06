package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.VirtualSongList
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import dev.t1m3.qplayer.app.pages.detail.FilterField
import dev.t1m3.qplayer.app.pages.detail.NoMatchesText
import kotlinx.coroutines.launch

/**
 * Playback queue overlay inside [LyricOverlay], styled identically to [SongCommentsPanel]:
 * - Landscape: docked flush to the top, right, and bottom edges with left corners rounded
 *   and the header padded below [topPad].
 * - Portrait: floating bottom sheet with top corners rounded.
 */
@Composable
fun LyricQueuePanel(
    bridge: PlayerBridge,
    open: Boolean,
    topPad: Dp,
    bottomInset: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val k by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (open) Ui.motionSlow else Ui.motionBase,
            easing = if (open) Ui.easeEnter else Ui.easeLeave,
        ),
    )
    if (!open && k <= 0.005f) return

    val queue by bridge.playback.state.collectDerived { it.queue }
    val currentIndex by bridge.playback.state.collectDerived { it.currentIndex }
    val trackCount = queue.size
    val empty = trackCount == 0
    val listState = rememberVirtualListState()
    val scope = rememberCoroutineScope()
    var clearOpen by remember { mutableStateOf(false) }
    var filterText by remember { mutableStateOf("") }
    var pendingScrollIndex by remember { mutableStateOf(-1) }

    val query = filterText.trim().lowercase()
    val filteredEntries = remember(queue, query) {
        queue.mapIndexedNotNull { idx, s ->
            if (query.isEmpty() ||
                s.title.lowercase().contains(query) ||
                s.artist.lowercase().contains(query) ||
                s.album.lowercase().contains(query)
            ) idx to s else null
        }
    }
    val filteredSongs = remember(filteredEntries) { filteredEntries.map { it.second } }

    LaunchedEffect(open) {
        if (!open) {
            filterText = ""
            pendingScrollIndex = -1
        } else if (currentIndex >= 0) {
            listState.scrollToIndex(currentIndex)
        }
    }

    LaunchedEffect(pendingScrollIndex, filteredSongs.size) {
        if (pendingScrollIndex >= 0 && query.isEmpty()) {
            val target = pendingScrollIndex
            pendingScrollIndex = -1
            listState.scrollToIndex(target)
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
                        text = bridge.text("nav.queue"),
                        style = uiText(Ui.textHeadline, bold = true, color = Ui.colors.textPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        text = bridge.text("common.songCount", trackCount),
                        style = uiText(Ui.textMicro, color = Ui.colors.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                GlyphIconButton(
                    icon = "my_location",
                    onClick = {
                        val idx = bridge.playback.state.value.currentIndex
                        if (idx >= 0) {
                            val visibleIdx = filteredEntries.indexOfFirst { it.first == idx }
                            if (visibleIdx >= 0) {
                                scope.launch { listState.scrollToIndex(visibleIdx) }
                            } else {
                                filterText = ""
                                pendingScrollIndex = idx
                            }
                        }
                    },
                    enabled = currentIndex >= 0,
                    type = IconButtonType.Standard,
                    contentColor = Ui.colors.textSecondary,
                )
                GlyphIconButton(
                    icon = "delete_sweep",
                    onClick = { clearOpen = true },
                    enabled = !empty,
                    type = IconButtonType.Standard,
                    contentColor = Ui.colors.textSecondary,
                )
                GlyphIconButton(
                    icon = "close",
                    onClick = onDismiss,
                    contentColor = Ui.colors.textSecondary,
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(Ui.colors.hairline))

            if (!empty) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    FilterField(
                        bridge = bridge,
                        text = filterText,
                        onTextChange = { filterText = it },
                        enabled = true,
                        width = (sheetW - 32.dp).coerceAtLeast(0.dp),
                        label = bridge.text("queue.search"),
                    )
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (empty) {
                    EmptyState(
                        icon = "queue_music",
                        title = bridge.text("queue.empty.title"),
                        message = bridge.text("queue.empty.desc"),
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                    )
                } else if (query.isNotEmpty() && filteredSongs.isEmpty()) {
                    NoMatchesText(
                        bridge,
                        Modifier.align(Alignment.TopCenter).padding(horizontal = 24.dp, vertical = 24.dp),
                    )
                } else {
                    VirtualSongList(
                        bridge = bridge,
                        songs = filteredSongs,
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        rowInset = 8.dp,
                        bottomContentInset = if (landscape) 20.dp else bottomInset + 20.dp,
                        removable = true,
                        reorderable = query.isEmpty(),
                        queueList = true,
                        songMenu = true,
                        queueIndexOf = { i -> filteredEntries.getOrNull(i)?.first ?: i },
                        onActivated = { i -> filteredEntries.getOrNull(i)?.let { bridge.playback.playQueueIndex(it.first) } },
                        onRemove = { i -> filteredEntries.getOrNull(i)?.let { bridge.playback.removeFromQueue(it.first) } },
                        onMove = { from, to -> bridge.playback.moveQueueItem(from, to) },
                    )
                }
            }
        }
    }

    MiuixDialog(
        show = clearOpen,
        onDismissRequest = { clearOpen = false },
        icon = "delete_sweep",
        title = bridge.text("queue.clear.title"),
        text = bridge.text("queue.clear.body", trackCount),
        acceptText = bridge.text("queue.clear.action"),
        rejectText = bridge.text("common.cancel"),
        onAccept = { bridge.playback.clearQueue() },
    )
}
