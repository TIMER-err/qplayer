package dev.t1m3.qplayer.app.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.BatchEntryState
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.downloadEntryStatusText
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import dev.t1m3.qplayer.app.shell.currentProgressText
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator

/**
 * Download manager (`RouteType.DownloadManager`, the rail's download action): the live
 * download queue — batch and single downloads alike, with byte percentage — and the
 * persisted download history, newest first. `已下载` (offline cache) stays reachable here.
 */
@Composable
fun DownloadManagerPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val actions by bridge.songActions.state.collectDerived { it }
    val colors = Ui.colors
    val scroll = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current

    val active = actions.batchEntries.filter { it.state == "pending" || it.state == "downloading" }
    val shape = RoundedCornerShape(20.dp)
    val titleProgress = if (scroll.value > with(density) { 72.dp.toPx() }) 1f else 0f

    BoxWithConstraints(modifier.fillMaxSize().background(colors.background)) {
        val width = maxWidth
        val pad = Ui.gutter(width)
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = Ui.headerHeight, start = pad, end = pad)
                .verticalScroll(scroll)
                .padding(bottom = host.bottomContentInset + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---- live queue ----
            BasicText(
                bridge.text("download.manager.active"),
                Modifier.padding(top = 8.dp),
                style = uiText(Ui.textCallout, bold = true, color = colors.textSecondary),
            )
            if (active.isEmpty()) {
                BasicText(
                    bridge.text("download.manager.idle"),
                    Modifier.fillMaxWidth(),
                    style = uiText(Ui.textBody, color = colors.textSecondary),
                )
            } else {
                active.forEach { entry ->
                    DownloadEntryRow(
                        bridge = bridge,
                        entry = entry,
                        bytes = actions.batchDownloadCurrentBytes,
                        total = actions.batchDownloadCurrentTotal,
                    )
                }
            }

            // ---- offline cache shortcut ----
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.surfaceRaised)
                    .border(1.dp, colors.hairline, shape)
                    .clickable { host.replacePage(dev.t1m3.qplayer.app.shell.RouteType.CachedSongs) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph("download_done", size = 22.dp, color = colors.textSecondary)
                Spacer(Modifier.width(12.dp))
                BasicText(
                    bridge.text("nav.downloaded"),
                    Modifier.weight(1f),
                    style = uiText(Ui.textBody, color = colors.textPrimary),
                    maxLines = 1,
                )
                Glyph("chevron_right", size = 20.dp, color = colors.textSecondary)
            }

            // ---- history ----
            BasicText(
                bridge.text("download.manager.history"),
                Modifier.padding(top = 8.dp),
                style = uiText(Ui.textCallout, bold = true, color = colors.textSecondary),
            )
            if (actions.downloadedHistory.isEmpty()) {
                BasicText(
                    bridge.text("download.manager.empty"),
                    Modifier.fillMaxWidth(),
                    style = uiText(Ui.textBody, color = colors.textSecondary),
                )
            } else {
                actions.downloadedHistory.forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            BasicText(
                                row.title,
                                Modifier.fillMaxWidth(),
                                style = uiText(Ui.textBody, color = colors.textPrimary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            BasicText(
                                formatHistoryTime(row.at),
                                Modifier.fillMaxWidth(),
                                style = uiText(Ui.textCaption, color = colors.textSecondary),
                                maxLines = 1,
                            )
                        }
                        Glyph("download_done", size = 18.dp, color = colors.accent)
                    }
                }
            }
        }

        RouteHeader(
            title = bridge.text("download.manager.title"),
            onBack = host::popPage,
            titleOpacity = titleProgress,
            elevated = scroll.value > with(density) { 1.dp.toPx() },
        )
    }
}

/** One live download row: title + localized state (+ byte percentage while streaming). */
@Composable
private fun DownloadEntryRow(
    bridge: dev.t1m3.qplayer.app.bridge.PlayerBridge,
    entry: BatchEntryState,
    bytes: Long,
    total: Long,
) {
    val colors = Ui.colors
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceRaised)
            .border(1.dp, colors.hairline, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(
                entry.title,
                Modifier.fillMaxWidth(),
                style = uiText(Ui.textBody, color = colors.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                downloadEntryStatusText(bridge, entry, bytes, total),
                Modifier.fillMaxWidth(),
                style = uiText(Ui.textCaption, color = colors.textSecondary),
                maxLines = 1,
            )
        }
        if (entry.state == "downloading") {
            InfiniteProgressIndicator(modifier = Modifier, color = colors.accent, size = 16.dp, strokeWidth = 2.dp)
        }
    }
}

/** "2026-12-17 16:14" from epoch millis in the device time zone. */
private fun formatHistoryTime(at: Long): String {
    if (at <= 0L) return ""
    val local = Instant.fromEpochMilliseconds(at).toLocalDateTime(TimeZone.currentSystemDefault())
    return "%04d-%02d-%02d %02d:%02d".format(
        local.year, local.month.number, local.dayOfMonth, local.hour, local.minute,
    )
}
