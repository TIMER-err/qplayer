package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.t1m3.qplayer.app.design.Ui

/**
 * Scroll state of the windowed lists ([VirtualSongList], [VirtualPlaylistList],
 * [PlaylistGrid]): the QML Flickable's `contentY` over a [LazyListState] whose items all
 * share one stride, optionally after one header item.
 *
 * Pages read [contentY] for header fades and the [ScrollToTopFab], and may hand
 * [lazyListState] to a miuix PullToRefresh / nested scroll.
 */
@Stable
class VirtualListState(val lazyListState: LazyListState) {
    internal var hasHeader by mutableStateOf(false)
    internal var headerPx by mutableFloatStateOf(0f)
    internal var stridePx by mutableFloatStateOf(1f)

    /** Viewport height in px, as last laid out. */
    var viewportHeight by mutableFloatStateOf(0f)
        internal set

    /** Content scroll offset in px (QML `contentY`). */
    val contentY: Float
        get() {
            val index = lazyListState.firstVisibleItemIndex
            val offset = lazyListState.firstVisibleItemScrollOffset.toFloat()
            return when {
                !hasHeader -> index * stridePx + offset
                index == 0 -> offset
                else -> headerPx + (index - 1) * stridePx + offset
            }
        }

    /** Moves the content by [delta] px, clamped by the list (auto-scroll during a drag). */
    internal fun scrollBy(delta: Float): Float = lazyListState.dispatchRawDelta(delta)

    /** ScrollToTopFab: contentY → 0 over 200 ms OutCubic. */
    suspend fun animateToTop() {
        lazyListState.animateScrollBy(-contentY, tween(Ui.motionBase, easing = Ui.easeEnter))
    }

    /** QML `scrollToIndex`: centres row [index] (counted after the header). */
    suspend fun scrollToIndex(index: Int) {
        if (index < 0) return
        val rowTop = (if (hasHeader) headerPx else 0f) + index * stridePx
        val target = (rowTop - ((viewportHeight - stridePx) / 2f).coerceAtLeast(0f)).coerceAtLeast(0f)
        lazyListState.scrollBy(target - contentY)
    }
}

@Composable
fun rememberVirtualListState(): VirtualListState {
    val lazy = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    return remember(lazy) { VirtualListState(lazy) }
}
