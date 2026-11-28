package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The floating pill above the player bar while an app update downloads
 * (`updateProgressPill`): 44 dp, up to 320 dp wide, label and a 3 dp progress bar.
 *
 * @param progress 0..99
 */
@Composable
fun UpdateProgressPill(bridge: PlayerBridge, progress: Int, width: Dp, modifier: Modifier = Modifier) {
    val colors = Ui.colors
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier.size(width, 44.dp)
            .clip(shape)
            .background(colors.surfaceRaised)
            .border(1.dp, colors.hairline, shape),
    ) {
        BasicText(
            text = bridge.text("update.downloading", progress),
            modifier = Modifier.offset(y = 8.dp).padding(horizontal = 20.dp),
            style = uiText(Ui.textCallout, color = colors.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
        BoxWithConstraints(
            Modifier.align(Alignment.TopStart).offset(y = 44.dp - 12.dp).padding(horizontal = 20.dp)
                .fillMaxWidth().height(3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(colors.surfaceSunken),
        ) {
            Box(
                Modifier.fillMaxHeight()
                    .size(width = maxWidth * (progress.coerceIn(0, 100) / 100f), height = 3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(colors.accent),
            )
        }
    }
}
