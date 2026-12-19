package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.PlaylistItem
import dev.t1m3.qplayer.app.design.Ui
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The QML `VirtualPlaylistList`, the list-view counterpart of [PlaylistGrid]: windowed
 * 64 dp [PlaylistListRow]s ([rowInset] from the edges) with "N songs" / "empty"
 * subtitles and trailing [bottomContentInset].
 *
 * [onOpen] / [onDelete] / [onUnsubscribe] receive the row's playlist (QML
 * `pendingPlaylist` + signal). [reorderable]: hold reveals a row's grip; dragging it lifts
 * the row with the same gap preview, edge auto-scroll and single [onMove] +
 * [onReorderCommitted] on release as [VirtualSongList].
 */
@Composable
fun VirtualPlaylistList(
    bridge: PlayerBridge,
    playlists: List<PlaylistItem>,
    onOpen: (PlaylistItem) -> Unit,
    modifier: Modifier = Modifier,
    state: VirtualListState = rememberVirtualListState(),
    bottomContentInset: Dp = 0.dp,
    rowInset: Dp = 12.dp,
    reorderable: Boolean = false,
    onDelete: (PlaylistItem) -> Unit = {},
    onUnsubscribe: (PlaylistItem) -> Unit = {},
    onHide: ((PlaylistItem) -> Unit)? = null,
    onMove: (from: Int, to: Int) -> Unit = { _, _ -> },
    onReorderCommitted: () -> Unit = {},
) {
    val density = LocalDensity.current
    val rowPx = with(density) { Ui.rowHeight.toPx() }
    val reorder = rememberReorderController()
    var revealedIndex by remember { mutableIntStateOf(-1) }
    val list by rememberUpdatedState(playlists)
    val move by rememberUpdatedState(onMove)
    val committed by rememberUpdatedState(onReorderCommitted)

    fun cancelDrag() {
        reorder.cancel()
        revealedIndex = -1
    }
    LaunchedEffect(reorderable, playlists) { if (reorder.active || revealedIndex >= 0) cancelDrag() }
    SideEffect {
        state.hasHeader = false
        state.headerPx = 0f
        state.stridePx = rowPx
    }

    fun applyTarget(contentPos: Float) {
        val count = list.size
        if (!reorder.active || count <= 0) return
        val maxY = ((count - 1) * rowPx).coerceAtLeast(0f)
        reorder.floatY = (contentPos - reorder.grab.y).coerceIn(0f, maxY)
        reorder.dropIndex = floor((reorder.floatY + rowPx / 2f) / rowPx).toInt().coerceIn(0, count - 1)
    }

    fun endDrag() {
        val from = reorder.dragFrom
        val to = reorder.dropIndex
        val rows = list
        val valid = reorderable && from in rows.indices && to in rows.indices &&
            reorder.identity.isNotEmpty() && rows[from].id == reorder.identity
        cancelDrag()
        if (!valid) return
        if (to != from) move(from, to)
        committed()
    }

    fun subtitleOf(p: PlaylistItem): String =
        if (p.trackCount > 0) bridge.text("common.songCount", p.trackCount) else bridge.text("common.songCountEmpty")

    BoxWithConstraints(modifier.clipToBounds()) {
        val viewport = constraints.maxHeight.toFloat()
        SideEffect { state.viewportHeight = viewport }
        val edge = minOf(with(density) { 64.dp.toPx() }, viewport / 4f)
        ReorderEffects(
            reorder,
            enabled = reorderable,
            scrollBy = { state.scrollBy(it) },
            onScrolled = { applyTarget(reorder.pointerViewport.y + state.contentY) },
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .smoothWheel(state.lazyListState)
                .reorderTracking(
                    reorder,
                    onMove = { pos ->
                        reorder.touch()
                        reorder.pointerViewport = pos
                        reorder.updateAutoScroll(pos.y, viewport, edge)
                        applyTarget(pos.y + state.contentY)
                    },
                    onRelease = { endDrag() },
                ),
            state = state.lazyListState,
            contentPadding = PaddingValues(bottom = bottomContentInset),
            userScrollEnabled = !reorder.active,
        ) {
            items(playlists.size, contentType = { "playlist" }) { index ->
                val playlist = playlists[index]
                val dragging = reorder.active
                val target = when {
                    !dragging || reorder.dropIndex < 0 -> 0f
                    reorder.dragFrom < reorder.dropIndex && index > reorder.dragFrom && index <= reorder.dropIndex -> -rowPx
                    reorder.dragFrom > reorder.dropIndex && index >= reorder.dropIndex && index < reorder.dragFrom -> rowPx
                    else -> 0f
                }
                val shift = reorderShift(target, dragging)
                PlaylistListRow(
                    bridge = bridge,
                    playlist = playlist,
                    subtitle = subtitleOf(playlist),
                    onClick = { onOpen(playlist) },
                    modifier = Modifier.graphicsLayer {
                        translationY = if (reorder.active) shift.value else 0f
                        alpha = if (reorder.dragFrom == index) 0f else 1f
                    },
                    contentInset = rowInset,
                    reorderable = reorderable,
                    controlsRevealed = if (reorderable) revealedIndex == index else true,
                    onRevealToggle = { revealedIndex = if (revealedIndex == index) -1 else index },
                    onReorderStart = { grabY ->
                        reorder.dragFrom = index
                        reorder.identity = playlist.id
                        reorder.dropIndex = index
                        reorder.grab = Offset(0f, grabY)
                        reorder.floatY = index * rowPx
                        reorder.pointerViewport = Offset(0f, reorder.floatY + grabY - state.contentY)
                        reorder.touch()
                    },
                    onDelete = { onDelete(playlist) },
                    onUnsubscribe = { onUnsubscribe(playlist) },
                    onHide = onHide?.let { handler -> { handler(playlist) } },
                )
            }
        }

        val dragRow = playlists.getOrNull(reorder.dragFrom)
        if (reorder.active && dragRow != null) {
            PlaylistListRow(
                bridge = bridge,
                playlist = dragRow,
                subtitle = subtitleOf(dragRow),
                onClick = {},
                modifier = Modifier
                    .zIndex(5f)
                    .offset { IntOffset(0, (reorder.floatY - state.contentY).roundToInt()) },
                contentInset = rowInset,
                reorderable = true,
                dragging = true,
            )
        }
    }
}
