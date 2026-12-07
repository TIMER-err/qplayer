package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.design.LocalUiFontFamily
import dev.t1m3.qplayer.app.design.Ui
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.max
import kotlin.math.roundToInt

private val Threshold = 72.dp
private val MaximumPull = 112.dp
private val IndicatorHeight = 64.dp
private const val REBOUND_MS = 260
private const val COMPLETE_HOLD_MS = 500L
private const val COMPLETION_FADE_MS = 350

/**
 * The QML UI's own pull-to-refresh (`miuix/Core/PullToRefresh.qml`) over a lazy list.
 *
 * Touch drags reach it through nested scroll as usual. Mouse drags scroll the list and
 * pull at its top, as the QML Flickable did on desktop; miuix' Compose PullToRefresh
 * ignores mouse presses, which left the desktop with no way to refresh. Wheel input
 * never pulls. A pull only arms when the gesture began at the top of the list;
 * releasing past [Threshold] calls [onRefresh], and the indicator holds at
 * [IndicatorHeight] while [refreshing].
 *
 * @param refreshTexts pull, release, refreshing, complete
 */
@Composable
fun PullToRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    listState: LazyListState,
    refreshTexts: List<String>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) = PullToRefreshImpl(
    refreshing = refreshing,
    onRefresh = onRefresh,
    scrollState = listState,
    isAtTop = { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 },
    refreshTexts = refreshTexts,
    modifier = modifier,
    enabled = enabled,
    content = content,
)

@Composable
fun PullToRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    gridState: LazyGridState,
    refreshTexts: List<String>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) = PullToRefreshImpl(
    refreshing = refreshing,
    onRefresh = onRefresh,
    scrollState = gridState,
    isAtTop = { gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0 },
    refreshTexts = refreshTexts,
    modifier = modifier,
    enabled = enabled,
    content = content,
)

@Composable
private fun PullToRefreshImpl(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    scrollState: ScrollableState,
    isAtTop: () -> Boolean,
    refreshTexts: List<String>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val thresholdPx = with(density) { Threshold.toPx() }
    val maximumPx = with(density) { MaximumPull.toPx() }
    val indicatorPx = with(density) { IndicatorHeight.toPx() }
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(if (refreshing) indicatorPx else 0f) }
    var completed by remember { mutableStateOf(false) }
    val completion = remember { Animatable(0f) }
    var eligible by remember { mutableStateOf(false) }
    var gesture by remember { mutableStateOf(false) }
    val currentOnRefresh by rememberUpdatedState(onRefresh)
    val currentRefreshing by rememberUpdatedState(refreshing)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentIsAtTop by rememberUpdatedState(isAtTop)

    fun atTop() = currentIsAtTop()
    fun pullable() = currentEnabled && !currentRefreshing && !completed

    fun animatePull(to: Float) {
        scope.launch { pull.animateTo(max(0f, to), tween(REBOUND_MS, easing = Ui.easeEnter)) }
    }

    fun settle() {
        val requested = gesture && eligible && pullable() && pull.value >= thresholdPx
        gesture = false
        eligible = false
        if (requested) currentOnRefresh()
        // onRefresh raises `refreshing` on a later frame; the effect below then holds the indicator.
        animatePull(if (currentRefreshing || requested) indicatorPx else 0f)
    }

    /** Applies a downward-positive drag [dy]; returns the part the pull header took. */
    fun pullBy(dy: Float): Float {
        if (!pullable() || !eligible) return 0f
        val current = pull.value
        if (dy > 0f && !atTop()) return 0f
        if (dy < 0f && current <= 0f) return 0f
        // Past the header the Flickable overshoots with resistance.
        val applied = if (dy > 0f && current >= maximumPx) dy * 0.5f else dy
        val next = max(0f, current + applied)
        scope.launch { pull.snapTo(next) }
        return if (dy < 0f) next - current else dy
    }

    LaunchedEffect(refreshing) {
        if (refreshing) {
            completed = false
            completion.snapTo(0f)
            pull.animateTo(indicatorPx, tween(REBOUND_MS, easing = Ui.easeEnter))
        } else if (pull.value > 0f) {
            completed = true
            completion.snapTo(0f)
            launch { completion.animateTo(1f, tween(COMPLETION_FADE_MS, easing = Ui.easeEnter)) }
            delay(COMPLETE_HOLD_MS)
            completed = false
            pull.animateTo(0f, tween(REBOUND_MS, easing = Ui.easeEnter))
        }
    }

    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || pull.value <= 0f) return Offset.Zero
                gesture = true
                return Offset(0f, pullBy(available.y))
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                gesture = true
                return Offset(0f, pullBy(available.y))
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!gesture) return Velocity.Zero
                val consumeAll = pull.value > 0f
                settle()
                return if (consumeAll) available else Velocity.Zero
            }
        }
    }

    Box(
        modifier
            .clipToBounds()
            // Arm a pull only for a gesture that starts at the logical top.
            .pointerInput(scrollState) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    eligible = atTop() || pull.value > 0f
                }
            }
            // Mouse drags: scroll the list, and pull at its top (the QML Flickable).
            .pointerInput(scrollState) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.type != PointerType.Mouse) return@awaitEachGesture
                    val slop = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        ?: return@awaitEachGesture
                    gesture = true
                    fun apply(dy: Float) {
                        val taken = pullBy(dy)
                        val rest = dy - taken
                        if (rest != 0f) scrollState.dispatchRawDelta(-rest)
                    }
                    apply(slop.positionChange().y)
                    drag(slop.id) { change ->
                        apply(change.positionChange().y)
                        change.consume()
                    }
                    settle()
                }
            }
            .nestedScroll(connection),
    ) {
        val stretchPx = if (refreshing || completed) 0f else max(0f, pull.value - thresholdPx)
        val progress = (pull.value / thresholdPx).coerceIn(0f, 1f)
        val color = MiuixTheme.colorScheme.onSurfaceSecondary
        val stretch = with(density) { stretchPx.toDp() }
        // Measure the children's top insets inside the alpha layer. Offsets do
        // not contribute to its height, so the layer would cut the ring and text.
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, (pull.value - indicatorPx - stretchPx).roundToInt()) }
                .graphicsLayer { alpha = progress },
        ) {
            if (refreshing) {
                InfiniteProgressIndicator(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
                    color = color,
                    size = 20.dp,
                    strokeWidth = (20f / 11f).dp,
                    orbitingDotSize = (20f / 11f).dp,
                )
            } else {
                val ringAlpha = if (completed) max(0f, 0.65f - completion.value) else max(0f, progress - 0.2f)
                val ringScale = if (completed) max(0.9f, 1f - completion.value) else 1f
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 4.dp)
                        .size(20.dp, 20.dp + stretch)
                        .graphicsLayer {
                            alpha = ringAlpha
                            scaleX = ringScale
                            scaleY = ringScale
                        }
                        .border((20f / 11f).dp, color, RoundedCornerShape(10.dp)),
                )
            }
            val text = refreshTexts.getOrElse(
                when {
                    refreshing -> 2
                    completed -> 3
                    progress >= 1f -> 1
                    else -> 0
                },
            ) { "" }
            BasicText(
                text = text,
                modifier = Modifier.fillMaxWidth().padding(top = 32.dp + stretch),
                style = TextStyle(
                    fontFamily = LocalUiFontFamily.current,
                    fontSize = 14.sp,
                    color = color,
                    textAlign = TextAlign.Center,
                ),
            )
        }
        Box(Modifier.fillMaxSize().offset { IntOffset(0, pull.value.roundToInt()) }) {
            content()
        }
    }
}
