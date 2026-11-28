package dev.t1m3.qplayer.app.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import dev.t1m3.qplayer.app.resources.Res
import dev.t1m3.qplayer.app.resources.material_symbols_rounded
import org.jetbrains.compose.resources.Font

/** The bundled Material Symbols Rounded subset the QML UI drew every icon with. */
@Composable
fun symbolsFontFamily(): FontFamily = FontFamily(Font(Res.font.material_symbols_rounded))

/**
 * One Material Symbols Rounded icon by ligature name ("play_arrow", "queue_music"),
 * the QML `Glyph`: a square box of [size] with the glyph centred, default
 * `Ui.iconSize` (22) in `textPrimary`.
 */
@Composable
fun Glyph(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = Ui.iconSize,
    color: Color = Ui.colors.textPrimary,
) {
    val family = symbolsFontFamily()
    val fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { size.toSp() }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        BasicText(
            text = name,
            style = TextStyle(
                fontFamily = family,
                fontSize = fontSize,
                lineHeight = 1.em,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                textAlign = TextAlign.Center,
                color = color,
            ),
            softWrap = false,
            maxLines = 1,
        )
    }
}
