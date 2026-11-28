package dev.t1m3.qplayer.app.desktoplyric

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.DesktopLyricBridge
import dev.t1m3.qplayer.app.bridge.DesktopLyricState
import dev.t1m3.qplayer.app.components.GlyphIconButton
import kotlin.math.roundToInt

/** Width of the floating window's design space (`DesktopLyric.qml` root); 1 unit = 1 dp before scaling. */
const val DESKTOP_LYRIC_WIDTH = 900f

/** Height of the design space; the window keeps this 900:180 ratio at every scale. */
const val DESKTOP_LYRIC_HEIGHT = 180f

/** Chrome fade/scale duration (`DesktopLyricChromeMotion.DURATION_NANOS`). */
private const val CHROME_MS = 160

/** Chrome scale while hidden: about 18 units on every edge of the 5:1 window. */
private const val HIDDEN_SCALE_X = 1.04f
private const val HIDDEN_SCALE_Y = 1.20f

/** Background alpha while the chrome is shown; idle alpha comes from `desktopLyricIdleOpacity`. */
private const val BACKGROUND_SHOWN_ALPHA = 0.92f

private const val BACKGROUND_RADIUS = 18f

/** Enter decelerates `1-(1-t)²`; exit accelerates `t²`. Both restart from the current value. */
private val ChromeEnter = Easing { t -> 1f - (1f - t) * (1f - t) }
private val ChromeExit = Easing { t -> t * t }

/**
 * The floating desktop-lyrics window body (`DesktopLyric.qml` plus the background and chrome
 * motion `DesktopLyricRenderThread` drew), laid out in the 900×180 design space and scaled to
 * the width it is given.
 *
 * Draw order: the rounded background (radius 18, surface fill and 1-unit outline, both at the
 * background alpha), the chrome (open player, close, previous / play-pause / next, unlock)
 * faded and scaled around the centre as one layer, the locked-state `lock` button, then
 * [lyrics] on top. The chrome shows while [DesktopLyricState.pointerInside]; the background
 * alpha runs from [idleOpacity] to 0.92 with it.
 *
 * @param idleOpacity background alpha while the chrome is hidden (`desktopLyricIdleOpacity` / 100)
 * @param unlockHovered the pointer is over the unlock button's hit rect; while locked, the
 *   `lock` glyph is drawn only then
 * @param lyrics the lyric text, filling the 900×180 design box (one unit per dp)
 */
@Composable
fun DesktopLyric(
    bridge: DesktopLyricBridge,
    idleOpacity: Float,
    unlockHovered: Boolean,
    modifier: Modifier = Modifier,
    lyrics: @Composable () -> Unit,
) {
    val state by bridge.state.collectAsState()
    val shown = state.pointerInside
    val progress = remember { Animatable(if (shown) 1f else 0f) }
    LaunchedEffect(shown) {
        progress.animateTo(
            if (shown) 1f else 0f,
            tween(CHROME_MS, easing = if (shown) ChromeEnter else ChromeExit),
        )
    }
    val hiddenAlpha = idleOpacity.coerceIn(0f, 1f)

    Box(modifier.designSpace()) {
        Canvas(Modifier.fillMaxSize()) {
            val alpha = hiddenAlpha + (BACKGROUND_SHOWN_ALPHA - hiddenAlpha) * progress.value
            if (alpha > 0.001f) {
                val radius = BACKGROUND_RADIUS.dp.toPx()
                drawRoundRect(Color(state.surfaceColor), cornerRadius = CornerRadius(radius), alpha = alpha)
                val stroke = 1.dp.toPx()
                val inset = stroke / 2f
                drawRoundRect(
                    Color(state.outlineColor),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
                    style = Stroke(stroke),
                    alpha = alpha,
                )
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress.value
                    alpha = p
                    scaleX = 1f + (HIDDEN_SCALE_X - 1f) * (1f - p)
                    scaleY = 1f + (HIDDEN_SCALE_Y - 1f) * (1f - p)
                    compositingStrategy = CompositingStrategy.Offscreen
                },
        ) {
            DesktopLyricControlButton(state, "open_in_new", x = 12, y = 12, onClick = bridge::openPlayer)
            DesktopLyricControlButton(state, "close", x = 850, y = 12, onClick = bridge::closeDesktopLyric)
            // The playback group is one 124×44 unit at (12, 124): left, centred, right.
            DesktopLyricControlButton(state, "skip_previous", x = 12, y = 124, onClick = bridge::previous)
            DesktopLyricControlButton(
                state,
                if (state.playing) "pause" else "play_arrow",
                x = 12 + (124 - 40) / 2,
                y = 124,
                emphasized = true,
                onClick = bridge::togglePlayback,
            )
            DesktopLyricControlButton(state, "skip_next", x = 12 + 124 - 40, y = 124, onClick = bridge::next)
            if (!state.mousePassthrough) {
                DesktopLyricControlButton(state, "lock_open", x = 850, y = 124, onClick = bridge::toggleMousePassthrough)
            }
        }

        // Passthrough must stay reversible: the locked control sits outside the fading chrome
        // at the same position and is drawn only while the pointer is over it.
        if (state.mousePassthrough) {
            DesktopLyricControlButton(
                state,
                "lock",
                x = 850,
                y = 124,
                emphasized = true,
                modifier = Modifier.graphicsLayer { alpha = if (unlockHovered) 1f else 0f },
                onClick = bridge::toggleMousePassthrough,
            )
        }

        lyrics()
    }
}

/**
 * `components/DesktopLyricControlButton.qml`: a 40×44 miuix icon button with corner radius 14;
 * emphasized uses the secondary container, otherwise a transparent container with the
 * onSurfaceVariant glyph.
 */
@Composable
private fun DesktopLyricControlButton(
    state: DesktopLyricState,
    icon: String,
    x: Int,
    y: Int,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    GlyphIconButton(
        icon = icon,
        onClick = onClick,
        modifier = modifier.offset(x.dp, y.dp),
        width = 40.dp,
        height = 44.dp,
        cornerRadius = 14.dp,
        containerColor = if (emphasized) Color(state.secondaryContainerColor) else Color.Transparent,
        contentColor = Color(if (emphasized) state.onSecondaryContainerColor else state.onSurfaceVariantColor),
    )
}

/**
 * Lays the content out as a fixed 900×180 dp box and scales it, from the top-left corner,
 * to the incoming width (the old render thread scaled the whole design onto the framebuffer).
 * Pointer input follows the scale.
 */
private fun Modifier.designSpace(): Modifier = layout { measurable, constraints ->
    val designWidth = DESKTOP_LYRIC_WIDTH.dp.roundToPx()
    val designHeight = DESKTOP_LYRIC_HEIGHT.dp.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(designWidth, designHeight))
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else designWidth
    val scale = width / designWidth.toFloat()
    val height = (designHeight * scale).roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(width, height) {
        placeable.placeWithLayer(0, 0) {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}
