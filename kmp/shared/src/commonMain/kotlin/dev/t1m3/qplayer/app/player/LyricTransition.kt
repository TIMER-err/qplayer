package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.toIntSize
import dev.t1m3.qplayer.app.design.Ui

internal val LocalLyricTransition = compositionLocalOf<LyricTransition?> { null }
internal val LocalLyricInteractive = compositionLocalOf { true }

internal enum class LyricPart { Cover, Mode, Previous, Play, Next, Like }

/** Source is never moved by the transition. Keep its bounds and the already loaded, small cover recording. */
internal class LyricTransition(val motion: LyricMotion, val coverLayer: GraphicsLayer) {
    val bar = LyricAnchor()
    val coverTarget = LyricAnchor()
    var barRadius by mutableStateOf(0.dp)
    var barUsesGlass by mutableStateOf(false)
    private val sources = LyricPart.entries.map { LyricAnchor() }
    fun source(part: LyricPart): LyricAnchor = sources[part.ordinal]
    val fraction: Float get() = lyricEase(motion.slide)
    val atMiniPlayer by derivedStateOf { motion.slide == 0f }
}

internal class LyricAnchor {
    var bounds by mutableStateOf<Rect?>(null)
    fun place(coordinates: LayoutCoordinates) {
        val topLeft = coordinates.positionInRoot()
        bounds = Rect(topLeft, coordinates.size.toSize()).takeUnless { it.isEmpty }
    }
}

@Composable
internal fun Modifier.lyricSource(part: LyricPart): Modifier {
    val transition = LocalLyricTransition.current ?: return this
    val anchor = transition.source(part)
    DisposableEffect(anchor) { onDispose { anchor.bounds = null } }
    val positioned = onGloballyPositioned(anchor::place)
    if (part == LyricPart.Cover) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        return positioned.graphicsLayer().drawWithCache {
            val cover = transition.coverLayer
            onDrawWithContent {
                // Reuse the MiniPlayer's decoded art, crop and placeholder. This
                // recording is made at the bar-cover size, never at viewport size.
                val sourceScope = this
                cover.record(density, direction, size.toIntSize()) {
                    sourceScope.draw(density, direction, drawContext.canvas, size, drawContext.graphicsLayer) {
                        sourceScope.drawContent()
                    }
                }
                if (transition.atMiniPlayer || anchor.bounds == null) drawLayer(cover)
            }
        }
    }
    return positioned.graphicsLayer {
        alpha = 1f - transition.fraction.reveal(0.02f, 0.22f)
    }
}

@Composable
internal fun Modifier.lyricTarget(part: LyricPart): Modifier {
    val motion = LocalLyricTransition.current?.motion ?: return this
    return lyricTarget(part, motion)
}

/** Map a destination's actual painted controls from their MiniPlayer counterpart, not the bar centre. */
@Composable
internal fun Modifier.lyricTarget(part: LyricPart, motion: LyricMotion): Modifier {
    val transition = LocalLyricTransition.current
    val source = transition?.source(part)
    val anchor = remember(transition, part) {
        if (part == LyricPart.Cover) transition?.coverTarget ?: LyricAnchor() else LyricAnchor()
    }
    if (part == LyricPart.Cover) {
        DisposableEffect(anchor) { onDispose { anchor.bounds = null } }
    }
    return onPlaced(anchor::place).graphicsLayer {
        val p = lyricEase(motion.slide)
        if (p >= 1f) {
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            translationY = 0f
        } else {
            val from = source?.bounds
            val to = anchor.bounds
            if (from != null && to != null) {
                scaleX = 1f + (from.width / to.width - 1f) * (1f - p)
                scaleY = 1f + (from.height / to.height - 1f) * (1f - p)
                translationX = (from.center.x - to.center.x) * (1f - p)
                translationY = (from.center.y - to.center.y) * (1f - p)
                alpha = if (part == LyricPart.Cover) p.reveal(0.18f, 0.56f) else p.reveal(0.03f, 0.24f)
            } else {
                scaleX = 1f
                scaleY = 1f
                translationX = 0f
                translationY = 18.dp.toPx() * (1f - p)
                alpha = p.reveal(0.20f, 0.76f)
            }
        }
    }
}

/** Crossfade the background only; the cover, lyrics and controls have their own motion. */
@Composable
internal fun Modifier.lyricBackdropTransition(): Modifier {
    val transition = LocalLyricTransition.current ?: return this
    if (transition.barUsesGlass) {
        // Leave the real glass and its sampled backdrop visible at the collapsed
        // end rather than replacing them with a solid approximation.
        return graphicsLayer {
            alpha = transition.fraction
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    }
    val barColor = Ui.colors.surfaceRaised
    return drawWithContent {
        val fraction = transition.fraction
        if (fraction > 0f) drawContent()
        // Tint the fluid background in place, without an offscreen crossfade.
        if (fraction < 1f) drawRect(barColor, alpha = 1f - fraction)
    }
}

/** Reveal the lyric scene inside the card expanding out of the placed bar. No viewport-sized saveLayer. */
@Composable
internal fun Modifier.lyricContainer(motion: LyricMotion, viewport: LyricAnchor): Modifier {
    val transition = LocalLyricTransition.current
    return onPlaced(viewport::place).drawWithCache {
        val outline = Path()
        onDrawWithContent {
            val p = lyricEase(motion.slide)
            if (p >= 1f) {
                drawContent()
            } else if (p > 0f) {
                val bar = transition?.bar?.bounds
                val root = viewport.bounds
                if (transition == null || bar == null || root == null || !bar.overlaps(root)) {
                    // Standalone lyrics (or a not-yet-placed bar) keep the ordinary bottom reveal.
                    clipRect { translate(top = size.height * (1f - p)) { this@onDrawWithContent.drawContent() } }
                } else {
                    val from = bar.translate(-root.topLeft)
                    val to = Rect(Offset.Zero, size)
                    val radius = transition.barRadius.toPx() * (1f - p)
                    outline.rewind()
                    outline.addRoundRect(RoundRect(lerp(from, to, p), CornerRadius(radius)))
                    clipPath(outline) { this@onDrawWithContent.drawContent() }
                }
            }
        }
    }
}

/** The source art bridges to the page's larger cover; in a lyrics-only layout it fades on its way in. */
@Composable
internal fun LyricCoverFlight(viewport: LyricAnchor, modifier: Modifier = Modifier) {
    val transition = LocalLyricTransition.current ?: return
    val layer = transition.coverLayer
    Box(modifier.graphicsLayer {
        val p = transition.fraction
        alpha = if (p > 0f && p < 1f) {
            1f - if (transition.coverTarget.bounds == null) p.reveal(0.35f, 0.78f) else p.reveal(0.18f, 0.56f)
        } else 0f
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }.drawWithCache {
        onDrawBehind {
            val from = transition.source(LyricPart.Cover).bounds ?: return@onDrawBehind
            val root = viewport.bounds ?: return@onDrawBehind
            val sourceSize = layer.size
            if (!from.overlaps(root) || sourceSize.width <= 0 || sourceSize.height <= 0) return@onDrawBehind
            val to = transition.coverTarget.bounds ?: Rect(
                center = root.center,
                radius = (root.width.coerceAtMost(root.height) * 0.28f).coerceAtMost(180.dp.toPx()),
            )
            val rect = lerp(from, to, transition.fraction).translate(-root.topLeft)
            withTransform({
                translate(rect.left, rect.top)
                scale(rect.width / sourceSize.width, rect.height / sourceSize.height, Offset.Zero)
            }) { drawLayer(layer) }
        }
    })
}

private fun Float.reveal(start: Float, end: Float): Float = ((this - start) / (end - start)).coerceIn(0f, 1f)

/** Unmatched chrome fades in after the card starts expanding, without a large alpha layer. */
internal fun Modifier.lyricChrome(motion: LyricMotion): Modifier = graphicsLayer {
    val p = lyricEase(motion.slide)
    alpha = p.reveal(0.16f, 0.76f)
    translationY = 24.dp.toPx() * (1f - p)
    compositingStrategy = CompositingStrategy.ModulateAlpha
}
