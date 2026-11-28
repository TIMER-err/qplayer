package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** QML MarqueeText: scroll pace (px/s), the pause held at the start of each cycle, the gap. */
private const val MarqueeSpeed = 32f
private const val MarqueePauseMs = 1000L
private const val MarqueeGap = "      "

/**
 * The QML `MarqueeText`: one line of [text] in [style] (its colour included) that elides
 * normally when it fits and, when it overflows, scrolls "text + gap + text" continuously:
 * a 1000 ms hold at the start, then one cycle at 32 dp/s, repeated. The edges fade over
 * [fadeWidth] through an alpha mask, each edge only while a copy actually crosses it.
 * The height is one line. Scrolling restarts when the width or text changes and stops
 * while [scrollingEnabled] is false (the text then rests at its start).
 */
@Composable
fun MarqueeText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    centered: Boolean = false,
    fadeWidth: Dp = 20.dp,
    scrollingEnabled: Boolean = true,
) {
    val measurer = rememberTextMeasurer()
    val single = remember(text, style) {
        measurer.measure(text, style, softWrap = false, maxLines = 1, constraints = Constraints())
    }
    val loop = remember(text, style) {
        measurer.measure(text + MarqueeGap + text, style, softWrap = false, maxLines = 1, constraints = Constraints())
    }
    val lineHeight = with(LocalDensity.current) { single.size.height.toDp() }
    BoxWithConstraints(modifier) {
        val available = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val overflowing = available in 1 until single.size.width
        if (!overflowing) {
            BasicText(
                text,
                Modifier.fillMaxWidth().height(lineHeight),
                style = if (centered) style.copy(textAlign = TextAlign.Center) else style,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            val textWidth = single.size.width.toFloat()
            val cycle = (loop.size.width - single.size.width).coerceAtLeast(0).toFloat()
            val scrollX = remember { Animatable(0f) }
            LaunchedEffect(available, text, style, cycle, scrollingEnabled) {
                scrollX.snapTo(0f)
                if (!scrollingEnabled || cycle <= 0f) return@LaunchedEffect
                while (true) {
                    scrollX.snapTo(0f)
                    delay(MarqueePauseMs)
                    scrollX.animateTo(
                        -cycle,
                        tween((cycle / MarqueeSpeed * 1000f).toInt(), easing = LinearEasing),
                    )
                }
            }
            val fadePx = with(LocalDensity.current) { fadeWidth.toPx() }
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(lineHeight)
                    .clipToBounds()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        val x = scrollX.value
                        translate(left = x, top = (size.height - loop.size.height) / 2f) {
                            drawText(loop)
                        }
                        val w = size.width
                        val edge = (fadePx / w.coerceAtLeast(1f)).coerceAtMost(0.5f)
                        val fadeLeft = x < 0f && x + textWidth > 0f
                        val next = x + cycle
                        val fadeRight = (x < w && x + textWidth > w) || (next < w && next + textWidth > w)
                        val clear = Color.White.copy(alpha = 0f)
                        drawRect(
                            Brush.horizontalGradient(
                                0f to if (fadeLeft) clear else Color.White,
                                edge to Color.White,
                                1f - edge to Color.White,
                                1f to if (fadeRight) clear else Color.White,
                                startX = 0f,
                                endX = w,
                            ),
                            topLeft = Offset.Zero,
                            size = size,
                            blendMode = BlendMode.DstIn,
                        )
                    },
            )
        }
    }
}
