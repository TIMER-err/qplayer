package dev.t1m3.qplayer.app.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.VirtualSongList
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import dev.t1m3.qplayer.app.pages.detail.FilterField
import dev.t1m3.qplayer.app.pages.detail.NoMatchesText
import dev.t1m3.qplayer.app.pages.detail.filterWidth
import dev.t1m3.qplayer.app.shell.PageHost
import kotlinx.coroutines.launch

private val HandleHeight = 20.dp

/**
 * The now-playing queue inside the shell's QueueSheet (`pages/QueuePage.qml`). Back
 * ([PageHost.popPage]) dismisses the sheet.
 */
@Composable
fun QueuePage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val colors = Ui.colors
    val queue by bridge.playback.state.collectDerived { it.queue }
    val currentIndex by bridge.playback.state.collectDerived { it.currentIndex }
    val trackCount = queue.size
    val empty = trackCount == 0
    var clearOpen by remember { mutableStateOf(false) }
    var filterText by remember { mutableStateOf("") }
    var pendingScrollIndex by remember { mutableStateOf(-1) }
    val listState = rememberVirtualListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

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

    LaunchedEffect(pendingScrollIndex, filteredSongs.size) {
        if (pendingScrollIndex >= 0 && query.isEmpty()) {
            val target = pendingScrollIndex
            pendingScrollIndex = -1
            listState.scrollToIndex(target)
        }
    }

    BoxWithConstraints(
        modifier.fillMaxSize()
            // Swallow taps on empty areas so they don't reach the page beneath.
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        val width = maxWidth
        val gutter = Ui.gutter(width)
        val listInset = max(0.dp, gutter - 12.dp)
        val compact = width < Ui.compactMax
        val blockHeight = if (compact) 76.dp else 88.dp
        val headerHeight = if (empty) 0.dp else blockHeight + 76.dp
        val contentY = with(density) { listState.contentY.toDp() }

        // Grab handle; tapping it (with a 10 dp margin) closes, like the scrim.
        Box(
            Modifier.align(Alignment.TopCenter)
                .offset(y = 8.dp - 10.dp)
                .size(36.dp + 20.dp, 4.dp + 20.dp)
                .clickable(remember { MutableInteractionSource() }, indication = null) { host.popPage() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(36.dp, 4.dp).background(colors.textTertiary, RoundedCornerShape(2.dp)))
        }

        VirtualSongList(
            bridge = bridge,
            songs = filteredSongs,
            modifier = Modifier.offset(y = HandleHeight).fillMaxWidth()
                .height(max(0.dp, maxHeight - HandleHeight)).padding(horizontal = listInset),
            state = listState,
            header = if (empty) null else {
                {
                    var titleHeight by remember { mutableStateOf(0.dp) }
                    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                        Box(Modifier.fillMaxWidth().height(blockHeight)) {
                            Row(Modifier.fillMaxWidth()) {
                                Column(Modifier.weight(1f).padding(end = Ui.space3)) {
                                    BasicText(
                                        bridge.text("nav.queue"),
                                        modifier = Modifier.onSizeChanged { with(density) { titleHeight = it.height.toDp() } },
                                        style = uiText(if (compact) Ui.textTitle1 else Ui.textDisplay, bold = true, color = colors.textPrimary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    BasicText(
                                        bridge.text("common.songCount", trackCount),
                                        style = uiText(Ui.textCallout, color = colors.textSecondary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(Modifier.offset(y = max(0.dp, (titleHeight - Ui.iconButton) / 2))) {
                                    GlyphIconButton(
                                        "delete_sweep",
                                        onClick = { clearOpen = true },
                                        type = IconButtonType.Standard,
                                        width = Ui.iconButton,
                                        height = Ui.iconButton,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    MiuixButton(
                                        text = bridge.text("queue.locate"),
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
                                        modifier = Modifier.height(Ui.iconButton),
                                        icon = "my_location",
                                        type = ButtonType.FilledTonal,
                                        enabled = currentIndex >= 0,
                                        cornerRadius = Ui.radiusFull,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        FilterField(
                            bridge = bridge,
                            text = filterText,
                            onTextChange = { filterText = it },
                            enabled = true,
                            width = filterWidth(width),
                            label = bridge.text("queue.search"),
                        )
                    }
                }
            },
            headerHeight = headerHeight,
            bottomContentInset = host.bottomContentInset,
            removable = true,
            reorderable = query.isEmpty(),
            queueList = true,
            songMenu = true,
            queueIndexOf = { i -> filteredEntries.getOrNull(i)?.first ?: i },
            onActivated = { i -> filteredEntries.getOrNull(i)?.let { bridge.playback.playQueueIndex(it.first) } },
            onRemove = { i -> filteredEntries.getOrNull(i)?.let { bridge.playback.removeFromQueue(it.first) } },
            onMove = { from, to -> bridge.playback.moveQueueItem(from, to) },
        )

        if (!empty && query.isNotEmpty() && filteredSongs.isEmpty()) {
            NoMatchesText(
                bridge,
                Modifier
                    .offset(gutter, HandleHeight + headerHeight - contentY + 24.dp)
                    .width(width - gutter * 2),
            )
        }

        if (empty) {
            EmptyState(
                icon = "queue_music",
                title = bridge.text("queue.empty.title"),
                message = bridge.text("queue.empty.desc"),
                modifier = Modifier.offset(y = HandleHeight).fillMaxWidth()
                    .height(max(0.dp, maxHeight - HandleHeight - host.bottomContentInset)),
            )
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
