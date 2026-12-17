package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.DownloadQueueState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The floating pill above the player bar while songs download, built like
 * [UpdateProgressPill]: "Downloading 3/10", the current title, a 3 dp bar (the run's
 * overall progress plus the active song's share) and a button that cancels the queue.
 */
@Composable
fun DownloadQueuePill(bridge: PlayerBridge, queue: DownloadQueueState, width: Dp, modifier: Modifier = Modifier) {
    val colors = Ui.colors
    val shape = RoundedCornerShape(24.dp)
    val position = (queue.finished + 1).coerceAtMost(queue.total)
    val songShare = if (queue.percent in 0..100) queue.percent / 100f else 0f
    val overall = ((queue.finished + songShare) / queue.total.coerceAtLeast(1)).coerceIn(0f, 1f)
    Box(
        modifier.size(width, 48.dp)
            .clip(shape)
            .background(colors.surfaceRaised)
            .border(1.dp, colors.hairline, shape),
    ) {
        Row(
            Modifier.fillMaxWidth().height(42.dp).padding(start = 20.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                val head = buildString {
                    append(bridge.text("download.queue.progress", position, queue.total))
                    if (queue.percent in 0..100) append("  ").append(queue.percent).append('%')
                    if (queue.failed > 0) append("  ").append(bridge.text("download.queue.failed", queue.failed))
                }
                BasicText(
                    text = head,
                    style = uiText(Ui.textCallout, color = colors.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                )
                if (queue.current.isNotEmpty()) {
                    BasicText(
                        text = queue.current,
                        style = uiText(Ui.textMicro, color = colors.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                    )
                }
            }
            GlyphIconButton(
                "close",
                onClick = { bridge.songActions.cancelDownloads() },
                width = 36.dp,
                height = 36.dp,
                contentColor = colors.textSecondary,
            )
        }
        BoxWithConstraints(
            Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 5.dp)
                .fillMaxWidth().height(3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(colors.surfaceSunken),
        ) {
            Box(
                Modifier.fillMaxHeight()
                    .width(maxWidth * overall)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(colors.accent),
            )
        }
    }
}
