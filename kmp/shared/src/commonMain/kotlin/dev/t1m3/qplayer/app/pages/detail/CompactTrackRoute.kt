package dev.t1m3.qplayer.app.pages.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.t1m3.qplayer.app.bridge.PlayMode
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.EmptyState
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.VirtualSongList
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader

/**
 * The shared chrome of RecentPlaybackPage and CachedSongsDialog: a RouteHeader over a
 * list whose scrolling header is a compact title block (title, count caption, Play all
 * and Shuffle), and an EmptyState when there are no rows.
 */
@Composable
internal fun CompactTrackRoute(
    host: PageHost,
    title: String,
    caption: String,
    rows: List<SongItem>,
    emptyIcon: String,
    emptyTitle: String,
    emptyMessage: String,
    onPlay: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    highlightCurrent: Boolean = true,
    cacheList: Boolean = false,
) {
    val bridge = host.bridge
    val playMode by bridge.playback.state.collectDerived { it.playMode }
    val empty = rows.isEmpty()
    val state = rememberVirtualListState()
    val density = LocalDensity.current

    fun playAll() {
        if (rows.isEmpty()) return
        if (playMode == PlayMode.SHUFFLE) bridge.playback.setPlayMode(PlayMode.LIST_LOOP)
        onPlay(0)
    }
    fun shufflePlay() {
        if (rows.isEmpty()) return
        bridge.playback.setPlayMode(PlayMode.SHUFFLE)
        onPlay(rows.indices.random())
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Ui.colors.background).swallowTaps()) {
        val compact = maxWidth < Ui.compactMax
        val listInset = max(0.dp, Ui.gutter(maxWidth) - 12.dp)
        val blockHeight = if (compact) 76.dp else 88.dp
        val contentY = with(density) { state.contentY.toDp() }
        val blockProgress = ((contentY - 16.dp) / 28.dp).coerceIn(0f, 1f)

        VirtualSongList(
            bridge = bridge,
            songs = rows,
            modifier = Modifier
                .padding(top = Ui.headerHeight, start = listInset, end = listInset)
                .fillMaxSize(),
            state = state,
            header = if (empty) null else {
                {
                    Row(Modifier.fillMaxWidth().height(blockHeight)) {
                        TitleCaption(title, caption, compact, Modifier.weight(1f).padding(start = 12.dp, end = Ui.space3))
                        GlyphIconButton("shuffle", ::shufflePlay, type = IconButtonType.FilledTonal)
                        Spacer(Modifier.width(Ui.space2))
                        MiuixButton(
                            text = bridge.text("list.playAll"),
                            onClick = ::playAll,
                            modifier = Modifier.height(Ui.iconButton),
                            icon = "play_arrow",
                            type = ButtonType.Filled,
                            cornerRadius = Ui.radiusFull,
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                }
            },
            headerHeight = if (empty) 0.dp else blockHeight,
            bottomContentInset = host.bottomContentInset,
            highlightCurrent = highlightCurrent,
            cacheList = cacheList,
            onActivated = onPlay,
        )

        if (empty) {
            EmptyState(
                icon = emptyIcon,
                title = emptyTitle,
                message = emptyMessage,
                modifier = Modifier
                    .padding(top = Ui.headerHeight, bottom = host.bottomContentInset)
                    .fillMaxSize(),
            )
        }

        Box(Modifier.align(Alignment.TopStart)) {
            RouteHeader(
                title = title,
                onBack = host::popPage,
                titleOpacity = if (empty) 1f else blockProgress,
                elevated = state.contentY > with(density) { 1.dp.toPx() },
            )
        }
    }
}
