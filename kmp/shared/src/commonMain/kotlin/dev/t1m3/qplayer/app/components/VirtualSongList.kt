package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import dev.t1m3.qplayer.app.bridge.SongActionsState
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.bridge.SongKind
import dev.t1m3.qplayer.app.design.Ui
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Multi-select state of a [VirtualSongList] (QML `selectedKey`, `selectAll`,
 * `clearSelection`, `selectedN`, `selectionAllLiked`), keyed by [SongItem.key].
 */
@Stable
class SongSelection {
    var keys: Set<String> by mutableStateOf(emptySet())
        private set

    /** Number of selected rows (`selectedN`). */
    val count: Int get() = keys.size

    /** Selected keys joined by "\n" (`selectedKey`), the `idsText` the bulk actions take. */
    val idsText: String get() = keys.joinToString("\n")

    fun isSelected(song: SongItem): Boolean = song.key.isNotEmpty() && song.key in keys

    fun toggle(song: SongItem) {
        val id = song.key
        if (id.isEmpty()) return
        keys = if (id in keys) keys - id else keys + id
    }

    fun selectAll(songs: List<SongItem>) {
        keys = songs.mapNotNullTo(LinkedHashSet()) { it.key.ifEmpty { null } }
    }

    fun clear() {
        keys = emptySet()
    }

    /** Every selected row is a liked song (the batch "unlike" is offered only then). */
    fun allLiked(actions: SongActionsState): Boolean = keys.isNotEmpty() && keys.all { actions.isMediaLiked(it) }
}

@Composable
fun rememberSongSelection(): SongSelection = remember { SongSelection() }

/**
 * The QML `VirtualSongList`: a windowed list of 64 dp [SongRow]s with an optional
 * [header] of the explicit [headerHeight] scrolling ahead of row 0, trailing
 * [bottomContentInset], and a miuix overlay scrollbar kept clear of [scrollBarTopInset]
 * (an overlaid route header) and the bottom inset.
 *
 * - Now playing: rows whose key matches `currentMediaId`, or whose file matches
 *   `currentFilePath` ([highlightByFilePath]: by file only); [highlightCurrent] off disables it.
 * - [selectMode] with [selection]: taps and holds toggle rows.
 * - Song menu on every row ([songMenu]; per row by [SongItem.menuEnabled] when
 *   [menuEligibilityFromModel]); [ownedPlaylist] / [cacheList] / [queueList] select the
 *   menu variants ([queueList] also keeps grip and remove always on).
 * - [showLikeButton] / download button (when the download helper is on) / [removable].
 * - [reorderable]: hold reveals a row's grip; dragging it lifts the row, neighbours glide
 *   aside (140 ms), the list auto-scrolls near the edges, and on release [onMove] (if the
 *   slot changed) then [onReorderCommitted] fire once.
 * - [loadMoreEnabled]: [onLoadMore] when the viewport nears the last
 *   [loadMoreThresholdRows] rows.
 *
 * [state] exposes `contentY` for header fades and the [ScrollToTopFab].
 */
@Composable
fun VirtualSongList(
    bridge: PlayerBridge,
    songs: List<SongItem>,
    modifier: Modifier = Modifier,
    state: VirtualListState = rememberVirtualListState(),
    selection: SongSelection = rememberSongSelection(),
    header: (@Composable () -> Unit)? = null,
    headerHeight: Dp = 0.dp,
    bottomContentInset: Dp = 0.dp,
    highlightCurrent: Boolean = true,
    highlightByFilePath: Boolean = false,
    removable: Boolean = false,
    queueList: Boolean = false,
    selectMode: Boolean = false,
    songMenu: Boolean = true,
    menuEligibilityFromModel: Boolean = false,
    ownedPlaylist: Boolean = false,
    cacheList: Boolean = false,
    showOfflineBadge: Boolean = false,
    showLikeButton: Boolean = false,
    rowInset: Dp = 12.dp,
    horizontalPadding: Dp = 0.dp,
    itemSpacing: Dp = 0.dp,
    cardStyle: Boolean = false,
    scrollBarTopInset: Dp = 0.dp,
    reorderable: Boolean = false,
    loadMoreEnabled: Boolean = false,
    loadMoreThresholdRows: Int = 6,
    onActivated: (index: Int) -> Unit = {},
    onRemove: (index: Int) -> Unit = {},
    onMove: (from: Int, to: Int) -> Unit = { _, _ -> },
    onReorderCommitted: () -> Unit = {},
    onLoadMore: () -> Unit = {},
    onLikeClicked: () -> Unit = {},
    onDownloadClicked: () -> Unit = {},
    sourceIndices: List<Int>? = null,
) {
    val density = LocalDensity.current
    val rowPx = with(density) { Ui.rowHeight.toPx() }
    val spacingPx = with(density) { itemSpacing.toPx() }
    val stridePx = rowPx + spacingPx
    val headerPx = if (header != null) with(density) { headerHeight.toPx() } + spacingPx else 0f
    val currentMediaId by bridge.playback.state.collectDerived { it.currentMediaId }
    val currentFilePath by bridge.playback.state.collectDerived { it.currentFilePath }
    val actionsState by bridge.songActions.state.collectDerived { it }
    val reorder = rememberReorderController()
    var revealedIndex by remember { mutableIntStateOf(-1) }
    val list by rememberUpdatedState(songs)
    val move by rememberUpdatedState(onMove)
    val committed by rememberUpdatedState(onReorderCommitted)
    val loadMore by rememberUpdatedState(onLoadMore)

    fun cancelDrag() {
        reorder.cancel()
        revealedIndex = -1
    }
    LaunchedEffect(reorderable, songs, selectMode) { if (reorder.active || revealedIndex >= 0) cancelDrag() }

    SideEffect {
        state.hasHeader = header != null
        state.headerPx = headerPx
        state.stridePx = stridePx
    }

    fun applyTarget(contentPos: Float) {
        val count = list.size
        if (!reorder.active || count <= 0) return
        val rowPos = contentPos - headerPx
        val maxY = ((count - 1) * stridePx).coerceAtLeast(0f)
        val rowY = (rowPos - reorder.grab.y).coerceIn(0f, maxY)
        reorder.floatY = headerPx + rowY
        reorder.dropIndex = floor((rowY + stridePx / 2f) / stridePx).toInt().coerceIn(0, count - 1)
    }

    fun endDrag() {
        val from = reorder.dragFrom
        val to = reorder.dropIndex
        val rows = list
        val valid = reorderable && !selectMode && from in rows.indices && to in rows.indices &&
            reorder.identity.isNotEmpty() && rows[from].key == reorder.identity
        cancelDrag()
        if (!valid) return
        if (to != from) move(from, to)
        committed()
    }

    if (loadMoreEnabled) {
        LaunchedEffect(state, stridePx, headerPx, loadMoreThresholdRows) {
            snapshotFlow {
                val count = list.size
                val near = headerPx + count * stridePx > 0f &&
                    state.contentY + state.viewportHeight >= headerPx + count * stridePx - loadMoreThresholdRows * stridePx
                near to count
            }.collect { (near, _) -> if (near) loadMore() }
        }
    }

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
        ScrollBarLazyColumn(
            modifier = Modifier
                .fillMaxSize()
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
            trackPadding = PaddingValues(top = scrollBarTopInset, bottom = bottomContentInset),
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                bottom = bottomContentInset,
            ),
            verticalArrangement = if (itemSpacing > 0.dp) Arrangement.spacedBy(itemSpacing) else Arrangement.Top,
            userScrollEnabled = !reorder.active,
        ) {
            if (header != null) {
                item(contentType = "header") {
                    Box(Modifier.fillMaxWidth().height(headerHeight)) { header() }
                }
            }
            items(
                songs.size,
                key = if (queueList) { index -> sourceIndices?.get(index) ?: index } else null,
                contentType = { "song" },
            ) { index ->
                val song = songs[index]
                val sourceIndex = sourceIndices?.get(index) ?: index
                val dragging = reorder.active
                val target = when {
                    !dragging || reorder.dropIndex < 0 -> 0f
                    reorder.dragFrom < reorder.dropIndex && index > reorder.dragFrom && index <= reorder.dropIndex -> -stridePx
                    reorder.dragFrom > reorder.dropIndex && index >= reorder.dropIndex && index < reorder.dragFrom -> stridePx
                    else -> 0f
                }
                val shift = reorderShift(target, dragging)
                val eligible = !menuEligibilityFromModel || song.menuEnabled
                val highlighted = highlightCurrent && if (highlightByFilePath) {
                    currentFilePath.isNotEmpty() && song.filePath == currentFilePath
                } else {
                    (currentMediaId.isNotEmpty() && song.key == currentMediaId) ||
                        (song.filePath.isNotEmpty() && song.filePath == currentFilePath)
                }
                SongRow(
                    bridge = bridge,
                    song = song,
                    modifier = Modifier.graphicsLayer {
                        translationY = if (reorder.active) shift.value else 0f
                        alpha = if (reorder.dragFrom == index) 0f else 1f
                    },
                    onClick = { onActivated(sourceIndex) },
                    highlighted = highlighted,
                    contentInset = rowInset,
                    offlineReady = showOfflineBadge && song.cachedOffline,
                    removable = removable && !selectMode,
                    onRemove = { onRemove(sourceIndex) },
                    hasMenu = songMenu && eligible,
                    menuEnabled = songMenu && !selectMode && eligible,
                    inOwnedPlaylist = ownedPlaylist,
                    inCacheList = cacheList,
                    inQueue = queueList,
                    queueIndex = sourceIndex,
                    selectMode = selectMode,
                    selected = selectMode && selection.isSelected(song),
                    onSelectionToggle = { selection.toggle(song) },
                    reorderable = reorderable && !selectMode,
                    revealOnHold = !queueList,
                    controlsRevealed = if (reorderable) queueList || revealedIndex == index else true,
                    onRevealToggle = { revealedIndex = if (revealedIndex == index) -1 else index },
                    onReorderStart = { grabY ->
                        reorder.dragFrom = index
                        reorder.identity = song.key
                        reorder.dropIndex = index
                        reorder.grab = Offset(0f, grabY)
                        reorder.floatY = headerPx + index * stridePx
                        reorder.pointerViewport = Offset(0f, reorder.floatY + grabY - state.contentY)
                        reorder.touch()
                    },
                    showLikeButton = showLikeButton,
                    likeable = showLikeButton && actionsState.isMediaLikeable(song.key),
                    liked = showLikeButton && actionsState.isMediaLiked(song.key),
                    onLikeToggle = {
                        bridge.songActions.toggleLikeMedia(song.key)
                        onLikeClicked()
                    },
                    showDownloadButton = songMenu && !selectMode && song.kind != SongKind.LocalFile,
                    onDownload = {
                        bridge.songActions.requestDownloadQuality(song.key)
                        onDownloadClicked()
                    },
                    onMenuDownload = onDownloadClicked,
                    cardStyle = cardStyle,
                )
            }
        }

        // The carried row, lifted out of the list and drawn once.
        val dragRow = songs.getOrNull(reorder.dragFrom)
        if (reorder.active && dragRow != null) {
            SongRow(
                bridge = bridge,
                song = dragRow,
                modifier = Modifier
                    .zIndex(5f)
                    .padding(horizontal = horizontalPadding)
                    .offset { IntOffset(0, (reorder.floatY - state.contentY).roundToInt()) },
                dragging = true,
                reorderable = true,
                hasMenu = false,
                menuEnabled = false,
                removable = removable,
                showDownloadButton = songMenu && dragRow.kind != SongKind.LocalFile,
                highlighted = false,
                contentInset = rowInset,
                offlineReady = showOfflineBadge && dragRow.cachedOffline,
                cardStyle = cardStyle,
            )
        }
    }
}
