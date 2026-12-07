package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
    var coverSourceRoundness = 0f
    var coverTargetRoundness = 0f
    var coverTargetScale: () -> Float = { 1f }
    var coverTargetBlend by mutableStateOf<() -> Float>({ 1f })
    var barRadius by mutableStateOf(0.dp)
    var screenCornerRadius by mutableStateOf(Ui.radiusMd)
    var barUsesGlass by mutableStateOf(false)
    private val sources = LyricPart.entries.map { LyricAnchor() }
    fun source(part: LyricPart): LyricAnchor = sources[part.ordinal]
    val fraction: Float get() = lyricEase(motion.slide)
    val atMiniPlayer by derivedStateOf { motion.slide == 0f }

    fun coverRoundness(progress: Float): Float {
        val from = coverSourceRoundness
        val to = if (coverTarget.bounds == null) from else coverTargetRoundness
        return from + (to - from) * progress.reveal(0f, 0.56f)
    }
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
    return onGloballyPositioned(anchor::place).graphicsLayer {
        alpha = 1f - transition.fraction.reveal(0.02f, 0.22f)
    }
}

@Composable
internal fun Modifier.miniPlayerFade(start: Float = 0.22f, end: Float = 0.48f): Modifier {
    val transition = LocalLyricTransition.current ?: return this
    return graphicsLayer {
        alpha = 1f - transition.fraction.reveal(start, end)
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

@Composable
internal fun Modifier.lyricCoverSource(radius: Dp, edge: Dp): Modifier {
    val transition = LocalLyricTransition.current ?: return this
    val anchor = transition.source(LyricPart.Cover)
    val roundness = radius / edge
    SideEffect { transition.coverSourceRoundness = roundness }
    DisposableEffect(anchor) { onDispose { anchor.bounds = null } }
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    return onGloballyPositioned(anchor::place).graphicsLayer().drawWithCache {
        val cover = transition.coverLayer
        val path = Path()
        onDrawWithContent {
            // Record the unmasked art at the bar-cover size so the moving clip
            // can morph from a circle to the page's rounded rectangle.
            val sourceScope = this
            cover.record(density, direction, size.toIntSize()) {
                sourceScope.draw(density, direction, drawContext.canvas, size, drawContext.graphicsLayer) {
                    sourceScope.drawContent()
                }
            }
            if (transition.atMiniPlayer || anchor.bounds == null) {
                clipCover(path, Rect(Offset.Zero, size), roundness) { drawLayer(cover) }
            }
        }
    }
}

@Composable
internal fun Modifier.lyricCoverTarget(
    motion: LyricMotion,
    scale: () -> Float,
    vinyl: Boolean,
    blend: () -> Float,
): Modifier {
    val transition = LocalLyricTransition.current
    if (transition != null) SideEffect {
        transition.coverTargetScale = scale
        transition.coverTargetBlend = blend
        transition.coverTargetRoundness = if (vinyl) 0.5f else LyricCoverRoundness
    }
    return lyricTarget(LyricPart.Cover, motion, scale)
}

internal const val LyricCoverRoundness = 0.06f

@Composable
internal fun Modifier.lyricCoverClip(): Modifier {
    val transition = LocalLyricTransition.current ?: return this
    return drawWithCache {
        val path = Path()
        onDrawWithContent {
            val p = transition.fraction
            if (p < 0.56f && transition.source(LyricPart.Cover).bounds != null) {
                clipCover(path, Rect(Offset.Zero, size), transition.coverRoundness(p)) { drawContent() }
            } else {
                drawContent()
            }
        }
    }
}

private inline fun DrawScope.clipCover(path: Path, rect: Rect, roundness: Float, block: () -> Unit) {
    path.rewind()
    path.addRoundRect(RoundRect(rect, CornerRadius(roundness * rect.width.coerceAtMost(rect.height))))
    clipPath(path) { block() }
}

@Composable
internal fun Modifier.lyricTarget(part: LyricPart): Modifier {
    val motion = LocalLyricTransition.current?.motion ?: return this
    return lyricTarget(part, motion)
}

/** Map a destination's actual painted controls from their MiniPlayer counterpart, not the bar centre. */
@Composable
private fun Modifier.lyricTarget(part: LyricPart, motion: LyricMotion, coverScale: (() -> Float)? = null): Modifier {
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
            alpha = if (part == LyricPart.Cover && source?.bounds != null) {
                transition?.coverTargetBlend?.invoke() ?: 1f
            } else 1f
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            translationY = 0f
        } else {
            val from = source?.bounds
            val to = anchor.bounds
            if (from != null && to != null) {
                val intrinsicScale = coverScale?.invoke() ?: 1f
                scaleX = 1f + (from.width / (to.width * intrinsicScale) - 1f) * (1f - p)
                scaleY = 1f + (from.height / (to.height * intrinsicScale) - 1f) * (1f - p)
                translationX = (from.center.x - to.center.x) * (1f - p)
                translationY = (from.center.y - to.center.y) * (1f - p)
                alpha = if (part == LyricPart.Cover) {
                    p.reveal(0.18f, 0.56f) * (transition?.coverTargetBlend?.invoke() ?: 1f)
                } else p.reveal(0.03f, 0.24f)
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

/** Reveal the lyric scene inside the card expanding out of the placed bar. Hardware RRect outline clip. */
@Composable
internal fun Modifier.lyricContainer(motion: LyricMotion, viewport: LyricAnchor): Modifier {
    val transition = LocalLyricTransition.current
    return onPlaced(viewport::place).graphicsLayer {
        val p = lyricEase(motion.slide)
        if (p <= 0f) {
            alpha = 0f
            clip = false
            shape = RectangleShape
            translationY = 0f
        } else if (p >= 1f) {
            alpha = 1f
            clip = false
            shape = RectangleShape
            translationY = 0f
        } else {
            alpha = 1f
            clip = true
            val bar = transition?.bar?.bounds
            val root = viewport.bounds
            if (transition == null || bar == null || root == null || !bar.overlaps(root)) {
                // Standalone lyrics (or a not-yet-placed bar) keep the ordinary bottom reveal.
                translationY = size.height * (1f - p)
                val fallbackRadius = (transition?.screenCornerRadius ?: Ui.radiusMd).toPx()
                shape = LyricClipShape(Rect(Offset.Zero, size), fallbackRadius)
            } else {
                translationY = 0f
                val from = bar.translate(-root.topLeft)
                val to = Rect(Offset.Zero, size)
                val rect = lerp(from, to, p)
                val startRadius = transition.screenCornerRadius.toPx()
                val endRadius = transition.barRadius.toPx()
                val radius = (endRadius + (startRadius - endRadius) * p)
                    .coerceAtMost(minOf(rect.width, rect.height) / 2f)
                shape = LyricClipShape(rect, radius)
            }
        }
    }
}

private data class LyricClipShape(val rect: Rect, val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}

/** The source art bridges to the page's larger cover; in a lyrics-only layout it fades on its way in. */
@Composable
internal fun LyricCoverFlight(viewport: LyricAnchor, modifier: Modifier = Modifier) {
    val transition = LocalLyricTransition.current ?: return
    val layer = transition.coverLayer
    Box(modifier.graphicsLayer {
        val p = transition.fraction
        val target = transition.coverTarget.bounds
        alpha = when {
            p <= 0f -> 0f
            target == null -> 1f - p.reveal(0.35f, 0.78f)
            p.reveal(0.18f, 0.56f) * transition.coverTargetBlend() >= 0.999f -> 0f
            else -> 1f
        }
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }.drawWithCache {
        val clip = Path()
        onDrawBehind {
            val from = transition.source(LyricPart.Cover).bounds ?: return@onDrawBehind
            val root = viewport.bounds ?: return@onDrawBehind
            val sourceSize = layer.size
            if (!from.overlaps(root) || sourceSize.width <= 0 || sourceSize.height <= 0) return@onDrawBehind
            val target = transition.coverTarget.bounds
            val to = if (target == null) {
                Rect(center = root.center, radius = (root.width.coerceAtMost(root.height) * 0.28f).coerceAtMost(180.dp.toPx()))
            } else {
                val half = target.size * (transition.coverTargetScale() * 0.5f)
                Rect(target.center - Offset(half.width, half.height), target.center + Offset(half.width, half.height))
            }
            val p = transition.fraction
            val rect = lerp(from, to, p).translate(-root.topLeft)
            clipCover(clip, rect, transition.coverRoundness(p)) {
                withTransform({
                    translate(rect.left, rect.top)
                    scale(rect.width / sourceSize.width, rect.height / sourceSize.height, Offset.Zero)
                }) { drawLayer(layer) }
            }
        }
    })
}

internal fun Float.reveal(start: Float, end: Float): Float = ((this - start) / (end - start)).coerceIn(0f, 1f)

/** Unmatched chrome fades in after the card starts expanding, without a large alpha layer. */
internal fun Modifier.lyricChrome(motion: LyricMotion): Modifier = graphicsLayer {
    val p = lyricEase(motion.slide)
    alpha = p.reveal(0.16f, 0.76f)
    translationY = 24.dp.toPx() * (1f - p)
    compositingStrategy = CompositingStrategy.ModulateAlpha
}
