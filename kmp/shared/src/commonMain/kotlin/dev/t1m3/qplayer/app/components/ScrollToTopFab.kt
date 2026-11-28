package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.FloatingActionButton

/** [ScrollToTopFab] for a [VirtualSongList] / [VirtualPlaylistList] / [PlaylistGrid]. */
@Composable
fun ScrollToTopFab(state: VirtualListState, modifier: Modifier = Modifier) {
    ScrollToTopFab(
        contentY = { state.contentY },
        viewportHeight = { state.viewportHeight },
        onScrollToTop = { state.animateToTop() },
        modifier = modifier,
    )
}

/** [ScrollToTopFab] for a plain `verticalScroll` page; [viewportHeightPx] is the scroller's height. */
@Composable
fun ScrollToTopFab(state: ScrollState, viewportHeightPx: Float, modifier: Modifier = Modifier) {
    ScrollToTopFab(
        contentY = { state.value.toFloat() },
        viewportHeight = { viewportHeightPx },
        onScrollToTop = { state.animateScrollTo(0, tween(Ui.motionBase, easing = Ui.easeEnter)) },
        modifier = modifier,
    )
}

/**
 * The QML `ScrollToTopFab`: a small (40 dp) miuix FAB with `vertical_align_top`, a quiet
 * `surfaceRaised` container and `textPrimary` icon. Revealed once [contentY] passes
 * clamp(viewport / 2, 128, 240) dp, fading over 140 ms; hidden (and not hittable) while
 * concealed. A click runs [onScrollToTop] (contentY → 0 in 200 ms OutCubic).
 */
@Composable
fun ScrollToTopFab(
    contentY: () -> Float,
    viewportHeight: () -> Float,
    onScrollToTop: suspend () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val revealed by remember(density) {
        derivedStateOf {
            val reveal = (viewportHeight() / 2f).coerceIn(with(density) { 128.dp.toPx() }, with(density) { 240.dp.toPx() })
            contentY() > reveal
        }
    }
    val alpha by animateFloatAsState(
        if (revealed) 1f else 0f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "scrollToTopFab",
    )
    if (alpha <= 0.01f && !revealed) return
    val scope = rememberCoroutineScope()
    FloatingActionButton(
        onClick = { if (revealed) scope.launch { onScrollToTop() } },
        modifier = modifier.size(40.dp).graphicsLayer { this.alpha = alpha },
        shape = CircleShape,
        containerColor = Ui.colors.surfaceRaised,
        minWidth = 40.dp,
        minHeight = 40.dp,
    ) {
        Glyph("vertical_align_top", size = 24.dp, color = Ui.colors.textPrimary)
    }
}
