package dev.t1m3.qplayer.app.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import dev.t1m3.qplayer.app.design.Ui
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** `ManagedPageLoader`'s Behaviors: 200 ms, OutCubic in, InCubic out. */
private const val ROUTE_MOTION_MS = 200

/**
 * One route-backed full-screen page (`ManagedPageLoader.qml`). The route stack lives in
 * [ShellNavigator]; this owns the repeated painting, z-order and transition policy.
 * Forward keeps the underlay static (Zoom moves it to its hidden endpoint); Back
 * animates only the departing page. Must be a direct child of the page wrap so its
 * z-order applies among the route pages.
 *
 * The page is composed once [ShellNavigator.isLoaded] and stays composed; while not
 * painted it is neither measured nor drawn, so it keeps its state at no layout cost.
 */
@Composable
fun ManagedPageLoader(
    nav: ShellNavigator,
    type: RouteType,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!nav.isLoaded(type)) return
    val motion = nav.motion
    val present = nav.pageDepth(type) > 0
    // Zoom is the one depth-producing preset: pages below the top sit at the Zoom Out
    // endpoint, so a push moves the old top out while the new one moves in.
    val zoomUnderlay = motion.preset == 0 && present &&
        nav.currentOverlay != RouteType.Lyrics &&
        nav.pageDepth(type) < nav.stack.size
    val shown = present && !zoomUnderlay
    val animateChange = present || nav.direction == NavDirection.Back ||
        (motion.preset == 0 && nav.transitionActive && nav.leavingType == type)

    // The QML loader existed before its page was built, parked at the hidden endpoint,
    // so even the first open animates in.
    val opacity = remember { Animatable(motion.hiddenOpacity) }
    val scale = remember { Animatable(motion.hiddenScale) }
    val x = remember { Animatable(motion.hiddenX) }
    val y = remember { Animatable(motion.hiddenY) }

    val targetOpacity = if (shown) 1f else motion.hiddenOpacity
    val targetScale = if (shown) 1f else motion.hiddenScale
    val targetX = if (shown) 0f else motion.hiddenX
    val targetY = if (shown) 0f else motion.hiddenY
    val animate = animateChange && motion.duration > 0
    LaunchedEffect(targetOpacity, targetScale, targetX, targetY) {
        if (!animate) {
            opacity.snapTo(targetOpacity)
            scale.snapTo(targetScale)
            x.snapTo(targetX)
            y.snapTo(targetY)
            return@LaunchedEffect
        }
        val spec = tween<Float>(ROUTE_MOTION_MS, easing = if (present) Ui.easeEnter else Ui.easeLeave)
        coroutineScope {
            launch { opacity.animateTo(targetOpacity, spec) }
            launch { scale.animateTo(targetScale, spec) }
            launch { x.animateTo(targetX, spec) }
            launch { y.animateTo(targetY, spec) }
        }
    }

    val enabled = nav.currentOverlay == type
    Box(
        modifier
            .layout { measurable, constraints ->
                // Visibility and z are read here, in the layout phase, because they
                // follow the animated opacity.
                if (!nav.pagePainted(type, opacity.value)) {
                    layout(constraints.maxWidth, constraints.maxHeight) {}
                } else {
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.place(0, 0, zIndex = nav.pageLayer(type, opacity.value))
                    }
                }
            }
            .fillMaxSize()
            .graphicsLayer {
                alpha = opacity.value
                scaleX = scale.value
                scaleY = scale.value
                translationX = x.value * density
                translationY = y.value * density
            }
            .then(if (enabled) Modifier else Modifier.blockInput()),
    ) {
        content()
    }
}
