package dev.t1m3.qplayer.app.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator

/**
 * Persistent batch download badge (`TopEnd` of the main scene): shows while a batch download
 * runs (`batchDownloadTotal > 0`), with the running count, the song title currently downloading
 * including its byte percentage (or downloaded MB when the server sends no Content-Length) and
 * the skipped/failed counts. Clicking it opens the review panel.
 */
@Composable
internal fun DownloadProgressBadge(
    bridge: PlayerBridge,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actions by bridge.songActions.state.collectDerived { it }
    val total = actions.batchDownloadTotal
    val active = actions.batchEntries.any { it.state == "pending" || it.state == "downloading" }
    if (total <= 0 && !active) return
    val colors = Ui.colors
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier
            .widthIn(max = 300.dp)
            .clip(shape)
            .background(colors.surfaceRaised)
            .border(1.dp, colors.hairline, shape)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        InfiniteProgressIndicator(modifier = Modifier, color = colors.accent, size = 18.dp, strokeWidth = 2.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val progress = actions.batchDownloadDone + actions.batchDownloadSkipped + actions.batchDownloadFailed
            BasicText(
                if (total > 0) buildString {
                    append(bridge.text("download.batch.badge", progress, total))
                    if (actions.batchDownloadSkipped > 0) {
                        append("  ")
                        append(bridge.text("download.batch.badgeSkipped", actions.batchDownloadSkipped))
                    }
                    if (actions.batchDownloadFailed > 0) {
                        append("  ")
                        append(bridge.text("download.batch.badgeFailed", actions.batchDownloadFailed))
                    }
                } else bridge.text("download.batch.stateDownloading"),
                Modifier,
                style = uiText(Ui.textCallout, bold = true, color = colors.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (actions.batchDownloadCurrent.isNotEmpty()) {
                BasicText(
                    actions.batchDownloadCurrent + " " +
                        currentProgressText(actions.batchDownloadCurrentBytes, actions.batchDownloadCurrentTotal),
                    Modifier,
                    style = uiText(Ui.textCaption, color = colors.textSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "45%" with a known Content-Length, else "3.2 MB"; "" while nothing is in flight. */
internal fun currentProgressText(done: Long, total: Long): String {
    if (done <= 0L) return ""
    return if (total > 0L) "${done * 100L / total}%"
    else "%.1f MB".format(done / 1048576.0)
}
