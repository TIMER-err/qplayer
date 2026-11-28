package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The QML `PlaylistGrid`: [PlaylistCard]s in a windowed responsive grid.
 *
 * Side padding [pad] (default the page gutter), gap 24 from 840 dp else 16, [topPadding]
 * (default [pad]) and 24 + [bottomContentInset] below. Columns =
 * max(2, ⌊(w − 2·pad + gap) / ([minTile] + gap)⌋); the tile fills the row; card height =
 * tile + caption slot. Cover decodes stagger 24 ms per card from the first visible row
 * (at most 480 ms).
 *
 * [onOpen] / [onDelete] / [onUnsubscribe] receive the card's playlist. [reorderable]
 * (library, custom order): cards show the overflow button, a 480 ms hold picks a card up,
 * the others re-flow to preview the drop slot (140 ms InOutCubic), the grid auto-scrolls
 * near its edges, and on release [onMove] (if the slot changed) then [onReorderCommitted]
 * fire once. Any drag is dropped while [pageActive] is false.
 */
@OptIn(ExperimentalScrollBarApi::class)
@Composable
fun PlaylistGrid(
    bridge: PlayerBridge,
    playlists: List<PlaylistItem>,
    onOpen: (PlaylistItem) -> Unit,
    modifier: Modifier = Modifier,
    state: VirtualListState = rememberVirtualListState(),
    bottomContentInset: Dp = 0.dp,
    pad: Dp? = null,
    topPadding: Dp? = null,
    minTile: Dp = 200.dp,
    pageActive: Boolean = true,
    reorderable: Boolean = false,
    onDelete: (PlaylistItem) -> Unit = {},
    onUnsubscribe: (PlaylistItem) -> Unit = {},
    onMove: (from: Int, to: Int) -> Unit = { _, _ -> },
    onReorderCommitted: () -> Unit = {},
) {
    val density = LocalDensity.current
    val reorder = rememberReorderController()
    val list by rememberUpdatedState(playlists)
    val move by rememberUpdatedState(onMove)
    val committed by rememberUpdatedState(onReorderCommitted)
    LaunchedEffect(reorderable, playlists, pageActive) { if (reorder.active) reorder.cancel() }

    BoxWithConstraints(modifier.clipToBounds()) {
        val w = maxWidth
        val sidePad = pad ?: Ui.gutter(w)
        val top = topPadding ?: sidePad
        val bottomPadding = Ui.space6
        val gap = if (w >= Ui.expandedMin) Ui.space6 else Ui.space4
        val cols = max(2, floor(((w - sidePad * 2 + gap) / (minTile + gap))).toInt())
        val tile = (w - sidePad * 2 - gap * (cols - 1)) / cols
        val cardH = cardHeight(tile)
        val count = playlists.size
        val rows = ceil(count / cols.toFloat()).toInt()

        val tilePx = with(density) { tile.toPx() }
        val gapPx = with(density) { gap.toPx() }
        val padPx = with(density) { sidePad.toPx() }
        val topPx = with(density) { top.toPx() }
        val cardHPx = with(density) { cardH.toPx() }
        val rowStridePx = max(1f, cardHPx + gapPx)
        val widthPx = constraints.maxWidth.toFloat()
        val viewport = constraints.maxHeight.toFloat()
        val bottomPx = with(density) { bottomPadding.toPx() }
        SideEffect {
            state.hasHeader = false
            state.headerPx = 0f
            state.stridePx = rowStridePx
            state.viewportHeight = viewport
        }

        fun indexToX(index: Int): Float = padPx + (index % cols) * (tilePx + gapPx)
        fun indexToY(index: Int): Float = topPx + (index / cols) * rowStridePx
        fun indexAt(cx: Float, cy: Float): Int {
            val col = floor((cx - padPx) / (tilePx + gapPx)).toInt().coerceIn(0, cols - 1)
            val row = floor((cy - topPx) / rowStridePx).toInt().coerceAtLeast(0)
            return (row * cols + col).coerceIn(0, (list.size - 1).coerceAtLeast(0))
        }
        fun applyTarget(px: Float, py: Float) {
            if (!reorder.active || list.isEmpty()) return
            val maxX = (widthPx - tilePx).coerceAtLeast(0f)
            val contentRows = ceil(list.size / cols.toFloat())
            val maxY = (contentRows * rowStridePx - gapPx + topPx + bottomPx - cardHPx).coerceAtLeast(0f)
            reorder.floatX = (px - reorder.grab.x).coerceIn(0f, maxX)
            reorder.floatY = (py - reorder.grab.y).coerceIn(0f, maxY)
            reorder.dropIndex = indexAt(reorder.floatX + tilePx / 2f, reorder.floatY + cardHPx / 2f)
        }
        fun endDrag() {
            val from = reorder.dragFrom
            val to = reorder.dropIndex
            val rowsNow = list
            val valid = pageActive && reorderable && from in rowsNow.indices && to in rowsNow.indices &&
                rowsNow[from].id == reorder.identity
            reorder.cancel()
            if (!valid) return
            if (to != from) move(from, to)
            committed()
        }

        val edge = minOf(with(density) { 64.dp.toPx() }, viewport / 4f)
        ReorderEffects(
            reorder,
            enabled = reorderable,
            scrollBy = { state.scrollBy(it) },
            onScrolled = {
                applyTarget(reorder.floatX + reorder.grab.x, reorder.pointerViewport.y + state.contentY)
            },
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
                        applyTarget(pos.x, pos.y + state.contentY)
                    },
                    onRelease = { endDrag() },
                )
                .verticalScrollBar(state.lazyListState, trackPadding = PaddingValues(bottom = bottomContentInset)),
            state = state.lazyListState,
            contentPadding = PaddingValues(top = top, bottom = bottomPadding + bottomContentInset),
            verticalArrangement = Arrangement.spacedBy(gap),
            userScrollEnabled = !reorder.active,
        ) {
            items(rows, contentType = { "cardRow" }) { row ->
                Box(Modifier.fillMaxWidth().height(cardH)) {
                    for (col in 0 until cols) {
                        val index = row * cols + col
                        if (index >= count) break
                        val playlist = playlists[index]
                        val active = reorder.active
                        val eff = reorder.effectiveIndex(index)
                        val dx = reorderShift(if (active) indexToX(eff) - indexToX(index) else 0f, active)
                        val dy = reorderShift(if (active) indexToY(eff) - indexToY(index) else 0f, active)
                        val deferMs = remember {
                            val first = (state.lazyListState.firstVisibleItemIndex - 1).coerceAtLeast(0) * cols
                            ((index - first).coerceAtLeast(0) * 24).coerceAtMost(480)
                        }
                        PlaylistCard(
                            bridge = bridge,
                            playlist = playlist,
                            tile = tile,
                            onClick = { onOpen(playlist) },
                            modifier = Modifier
                                .offset(sidePad + (tile + gap) * col, 0.dp)
                                .graphicsLayer {
                                    translationX = if (reorder.active) dx.value else 0f
                                    translationY = if (reorder.active) dy.value else 0f
                                    alpha = if (reorder.dragFrom == index) 0f else 1f
                                },
                            onDelete = { onDelete(playlist) },
                            onUnsubscribe = { onUnsubscribe(playlist) },
                            coverDeferMs = deferMs,
                            showOverflow = reorderable,
                            reorderable = reorderable,
                            isScrolling = { state.lazyListState.isScrollInProgress },
                            onReorderStart = { grab ->
                                if (!pageActive || !reorderable || state.lazyListState.isScrollInProgress ||
                                    index !in list.indices
                                ) return@PlaylistCard
                                reorder.identity = playlist.id
                                reorder.dragFrom = index
                                reorder.dropIndex = index
                                reorder.grab = grab
                                reorder.floatX = indexToX(index)
                                reorder.floatY = indexToY(index)
                                reorder.pointerViewport = Offset(reorder.floatX + grab.x, reorder.floatY + grab.y - state.contentY)
                                reorder.touch()
                            },
                        )
                    }
                }
            }
        }

        val dragRow = playlists.getOrNull(reorder.dragFrom)
        if (reorder.active && dragRow != null) {
            PlaylistCard(
                bridge = bridge,
                playlist = dragRow,
                tile = tile,
                onClick = {},
                modifier = Modifier
                    .zIndex(5f)
                    .offset { IntOffset(reorder.floatX.roundToInt(), (reorder.floatY - state.contentY).roundToInt()) },
                dragging = true,
            )
        }
    }
}
