package dev.t1m3.qplayer.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui

/**
 * The raised surface every settings group sits on (`SettingCard.qml`): radius 20,
 * `surfaceRaised`, rows stacked from y = 4 with 4 dp below. Rows draw their own hover
 * pill and hairline, so the card does not clip.
 */
@Composable
fun SettingCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Ui.colors.surfaceRaised, RoundedCornerShape(Ui.radiusLg))
            .padding(vertical = 4.dp),
        content = content,
    )
}
