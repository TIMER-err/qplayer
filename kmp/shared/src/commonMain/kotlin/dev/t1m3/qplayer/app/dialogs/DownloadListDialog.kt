package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.currentProgressText

/**
 * Batch download review panel: one row per song with its state (pending / downloading with byte
 * percentage or MB / saved / skipped / failed), opened by clicking the progress badge.
 */
@Composable
internal fun DownloadListDialog(
    bridge: PlayerBridge,
    show: Boolean,
    onDismiss: () -> Unit,
) {
    val actions by bridge.songActions.state.collectDerived { it }
    if (!show || actions.batchEntries.isEmpty()) return
    val colors = Ui.colors
    MiuixDialog(
        show = show,
        onDismissRequest = onDismiss,
        icon = "download",
        title = bridge.text("download.batch.panelTitle"),
        rejectText = bridge.text("common.cancel"),
        onReject = onDismiss,
        showAcceptButton = false,
    ) {
        Column(
            Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            actions.batchEntries.forEach { entry ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        entry.title,
                        Modifier.weight(1f).padding(end = 10.dp),
                        style = uiText(Ui.textBody, color = colors.textPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                        BasicText(
                            downloadEntryStatusText(
                                bridge, entry, actions.batchDownloadCurrentBytes, actions.batchDownloadCurrentTotal),
                            Modifier,
                        style = uiText(
                            Ui.textCaption,
                            bold = entry.state == "downloading",
                            color = when (entry.state) {
                                "failed" -> colors.danger
                                "skipped" -> colors.accent
                                else -> colors.textSecondary
                            },
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Localized state line of one row; the downloading row appends its byte progress. */
internal fun downloadEntryStatusText(
    bridge: PlayerBridge,
    entry: dev.t1m3.qplayer.app.bridge.BatchEntryState,
    currentBytes: Long,
    currentTotal: Long,
): String = when (entry.state) {
    "pending" -> bridge.text("download.batch.statePending")
    "downloading" -> bridge.text("download.batch.stateDownloading") + " " +
        currentProgressText(currentBytes, currentTotal)
    "saved" -> bridge.text("download.batch.stateSaved")
    "skipped" -> bridge.text("download.batch.stateSkipped")
    "failed" -> bridge.text("download.batch.stateFailed")
    else -> entry.state
}
