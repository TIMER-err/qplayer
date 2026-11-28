package dev.t1m3.qplayer.app.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.pages.detail.CompactTrackRoute
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * Offline-cached online songs, the "已下载" route `cachedSongs` (`dialogs/CachedSongsDialog.qml`,
 * a page despite the folder). The opener calls `refreshCachedSongs()` first.
 */
@Composable
fun CachedSongsPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val rows by bridge.localLibrary.state.collectDerived { it.cachedSongs }
    CompactTrackRoute(
        host = host,
        title = bridge.text("nav.downloaded"),
        caption = bridge.text("cache.caption", rows.size),
        rows = rows,
        emptyIcon = "download_done",
        emptyTitle = bridge.text("cache.empty.title"),
        emptyMessage = bridge.text("cache.empty.desc"),
        onPlay = { i -> bridge.localLibrary.playCachedSong(i) },
        modifier = modifier,
        highlightCurrent = false,
        cacheList = true,
    )
}
