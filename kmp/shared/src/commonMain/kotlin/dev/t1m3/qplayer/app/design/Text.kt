package dev.t1m3.qplayer.app.design

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.text.BasicText as ComposeBasicText

/**
 * Compose's `BasicText` with QML text geometry. The UI's sizes come from QML, where a
 * text item is never cut at its box: a label in a slot shorter than its line (PingFang's
 * line is 1.4 em) still drew in full. Compose instead clips text to its bounds, which
 * cut the lower half off labels such as the account page's 歌单/红心 and the 17 sp
 * button labels in a 40 dp button (14 dp after padding).
 *
 * The text is measured at its natural height. When the slot is shorter it is centred on
 * the slot and drawn past its edges, as QML layouts centred an overflowing item; a text
 * that fits is placed exactly where Compose would place it.
 */
@Composable
fun BasicText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
) {
    ComposeBasicText(
        text = text,
        modifier = modifier.unclippedHeight(),
        style = style,
        onTextLayout = onTextLayout,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
    )
}

/** Measures at natural height; an overflowing child is centred on the slot instead of clipped. */
private fun Modifier.unclippedHeight(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(maxHeight = Constraints.Infinity))
    val height = placeable.height.coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(placeable.width, height) {
        placeable.place(0, if (placeable.height > height) (height - placeable.height) / 2 else 0)
    }
}
