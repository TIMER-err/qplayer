package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/** Caption above a settings card (`SettingCaption.qml`): 12 sp, bold, textSecondary, one line. */
@Composable
fun SettingCaption(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text,
        modifier,
        style = uiText(Ui.textCaption, bold = true, color = Ui.colors.textSecondary),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * A captioned card block as the QML laid it out: the caption at x = 16, y = 2 inside a
 * 30 dp band, the card below it.
 */
@Composable
internal fun CaptionedCard(caption: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(30.dp)) {
            SettingCaption(caption, Modifier.padding(start = Ui.space4, end = Ui.space4, top = 2.dp))
        }
        SettingCard(content = content)
    }
}
