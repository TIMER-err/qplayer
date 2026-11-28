package dev.t1m3.qplayer.app.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.pages.detail.CompactTrackRoute
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * Recently played tracks, newest first (`RecentPlaybackPage.qml`, route `recent`). The
 * history is loaded once, the first time the page is composed.
 */
@Composable
fun RecentPlaybackPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val rows by bridge.localLibrary.state.collectDerived { it.historyTracks }
    LaunchedEffect(Unit) { bridge.localLibrary.loadPlaybackHistory() }
    CompactTrackRoute(
        host = host,
        title = bridge.text("nav.recent"),
        caption = bridge.text("common.songCount", rows.size),
        rows = rows,
        emptyIcon = "history",
        emptyTitle = bridge.text("recent.empty.title"),
        emptyMessage = bridge.text("recent.empty.desc"),
        onPlay = { i -> rows.getOrNull(i)?.let { bridge.localLibrary.playHistoryTrack(it.mediaId) } },
        modifier = modifier,
    )
}
