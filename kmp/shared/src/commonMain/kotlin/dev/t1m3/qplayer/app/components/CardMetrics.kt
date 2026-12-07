package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.design.Ui
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The geometry PlaylistCard, AlbumCard and ArtistCard share, a pure function of the tile
 * width (200 dp = scale 1): title clamp(round(15·s), 12, 20) sp, subtitle
 * clamp(round(12·s), 10, 14) sp, caption slot max(52, round(72·s)) dp under the cover,
 * gap max(6, round(8·s)) dp, cover glyph max(28, round(44·s)) dp. Card height = tile + [textSlot].
 */
@Immutable
data class CardMetrics(val tile: Dp) {
    private val scale = tile.value / 200f
    val titleSize: TextUnit = max(12, min(20, (15 * scale).roundToInt())).sp
    val subtitleSize: TextUnit = max(10, min(14, (12 * scale).roundToInt())).sp
    val textSlot: Dp = max(52, (72 * scale).roundToInt()).dp
    val textGap: Dp = max(6, (8 * scale).roundToInt()).dp
    val coverIconSize: Dp = max(28, (44 * scale).roundToInt()).dp
    val cardHeight: Dp get() = tile + textSlot
}

/** Card height for a tile, as every grid derives its row height: tile + caption slot. */
fun cardHeight(tile: Dp): Dp = CardMetrics(tile).cardHeight

private data class TitleLinesKey(
    val tile: Float,
    val titleSize: TextUnit,
    val titleFamily: FontFamily?,
    val subtitleSize: TextUnit,
    val subtitleFamily: FontFamily?,
    val density: Float,
    val fontScale: Float,
)

private val titleLinesCache = HashMap<TitleLinesKey, Int>()

/**
 * How many title lines a card's caption slot allows: 2 when the gap, two title lines,
 * 2 dp and one subtitle line fit the slot, else 1 (QML `titleLines`).
 */
@Composable
internal fun cardTitleLines(metrics: CardMetrics, titleStyle: TextStyle, subtitleStyle: TextStyle): Int {
    val density = LocalDensity.current
    val key = TitleLinesKey(
        tile = metrics.tile.value,
        titleSize = titleStyle.fontSize,
        titleFamily = titleStyle.fontFamily,
        subtitleSize = subtitleStyle.fontSize,
        subtitleFamily = subtitleStyle.fontFamily,
        density = density.density,
        fontScale = density.fontScale,
    )
    titleLinesCache[key]?.let { return it }
    val measurer = rememberTextMeasurer()
    return remember(metrics, titleStyle, subtitleStyle, density) {
        val titleLine = measurer.measure("Ag", titleStyle).size.height
        val subLine = measurer.measure("Ag", subtitleStyle).size.height
        val computed = with(density) {
            if (metrics.textGap.toPx() + 2 * titleLine + 2.dp.toPx() + subLine <= metrics.textSlot.toPx()) 2 else 1
        }
        if (titleLinesCache.size > 32) titleLinesCache.clear()
        titleLinesCache[key] = computed
        computed
    }
}

/**
 * The card hover/carried wash: a radius-20 rect from (−6, −6) sized (w + 12, h + 10),
 * painted outside the card into the grid gap; `surfaceHover` on hover, `surfaceRaised`
 * with a 2 dp accent outline while carried; fades over 140 ms.
 */
@Composable
internal fun Modifier.cardWash(hovered: Boolean, dragging: Boolean = false, enabled: Boolean = true): Modifier {
    if (!enabled && !hovered && !dragging) return this
    val colors = Ui.colors
    val alphaState = animateFloatAsState(
        if (dragging || hovered) 1f else 0f,
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "cardWash",
    )
    return drawBehind {
        val alpha = alphaState.value
        if (alpha <= 0f) return@drawBehind
        val o = 6.dp.toPx()
        val topLeft = Offset(-o, -o)
        val s = Size(size.width + 2 * o, size.height + 10.dp.toPx())
        val r = CornerRadius(Ui.radiusLg.toPx())
        drawRoundRect(if (dragging) colors.surfaceRaised else colors.surfaceHover, topLeft, s, r, alpha = alpha)
        if (dragging) {
            val b = 2.dp.toPx()
            drawRoundRect(
                colors.accent,
                Offset(topLeft.x + b / 2, topLeft.y + b / 2),
                Size(s.width - b, s.height - b),
                CornerRadius(r.x - b / 2),
                style = Stroke(b),
                alpha = alpha,
            )
        }
    }
}

/** QML `toFixed(1)`. */
internal fun fixed1(value: Double): String {
    val tenths = kotlin.math.round(value * 10).toLong()
    return "${tenths / 10}.${kotlin.math.abs(tenths % 10)}"
}
