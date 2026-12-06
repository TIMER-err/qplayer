package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.VirtualSongList
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.PlaybackDockedSheet
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.Backdrop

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
    backdrop: Backdrop? = null,
) {
    val queue by bridge.playback.state.collectDerived { it.queue }
    val currentIndex by bridge.playback.state.collectDerived { it.currentIndex }
    val trackCount = queue.size
    val empty = trackCount == 0
    val listState = rememberVirtualListState()
    val scope = rememberCoroutineScope()
    var clearOpen by remember { mutableStateOf(false) }

    LaunchedEffect(open) {
        if (!open) {
            clearOpen = false
        } else if (currentIndex >= 0) {
            listState.scrollToIndex(currentIndex)
        }
    }

    PlaybackDockedSheet(
        open = open,
        title = bridge.text("nav.queue"),
        subtitle = bridge.text("common.songCount", trackCount),
        topPad = topPad,
        onDismiss = onDismiss,
        modifier = modifier,
        bottomInset = bottomInset,
        backdrop = backdrop,
        headerActions = {
            val locateEnabled = currentIndex >= 0
            GlyphIconButton(
                icon = "my_location",
                onClick = {
                    val idx = bridge.playback.state.value.currentIndex
                    if (idx >= 0) scope.launch { listState.scrollToIndex(idx) }
                },
                enabled = locateEnabled,
                type = IconButtonType.Standard,
                contentColor = if (locateEnabled) Ui.colors.textSecondary else Color.Unspecified,
            )
            val clearEnabled = !empty
            GlyphIconButton(
                icon = "delete_sweep",
                onClick = { clearOpen = true },
                enabled = clearEnabled,
                type = IconButtonType.Standard,
                contentColor = if (clearEnabled) Ui.colors.textSecondary else Color.Unspecified,
            )
        },
    ) { _, _ ->
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (empty) {
                EmptyState(
                    icon = "queue_music",
                    title = bridge.text("queue.empty.title"),
                    message = bridge.text("queue.empty.desc"),
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                )
            } else {
                VirtualSongList(
                    bridge = bridge,
                    songs = queue,
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                    rowInset = 8.dp,
                    bottomContentInset = bottomInset + 20.dp,
                    removable = true,
                    reorderable = true,
                    queueList = true,
                    songMenu = true,
                    onActivated = { i -> bridge.playback.playQueueIndex(i) },
                    onRemove = { i -> bridge.playback.removeFromQueue(i) },
                    onMove = { from, to -> bridge.playback.moveQueueItem(from, to) },
                )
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
