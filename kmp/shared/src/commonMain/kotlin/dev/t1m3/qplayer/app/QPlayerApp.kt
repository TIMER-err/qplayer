package dev.t1m3.qplayer.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Root of the Compose UI shared by every platform.
 *
 * @param lyricScene how this platform draws the lyric page body
 */
@Composable
fun QPlayerApp(bridge: PlayerBridge, lyricScene: LyricScene = ComposeLyricScene) {
    val state by bridge.state.collectAsState()
    QPlayerTheme(state.appearance, onSystemDark = bridge::setSystemDark) {
        Box(Modifier.fillMaxSize()) {
            val scrollBehavior = MiuixScrollBehavior()
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = bridge.text("queue.tab.queue"),
                        scrollBehavior = scrollBehavior,
                    )
                },
                bottomBar = { MiniPlayer(state, bridge) },
            ) { padding ->
                QueuePage(state, bridge, padding, scrollBehavior)
            }
            LyricPage(state, bridge, lyricScene)
        }
    }
}

@Composable
private fun QueuePage(
    state: PlaybackState,
    bridge: PlayerBridge,
    padding: PaddingValues,
    scrollBehavior: ScrollBehavior,
) {
    if (state.queue.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            BasicComponent(
                title = bridge.text("queue.empty.title"),
                summary = bridge.text("queue.empty.desc"),
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = padding,
    ) {
        itemsIndexed(state.queue, key = { index, entry -> "$index:${entry.key}" }) { index, entry ->
            QueueRow(entry, current = index == state.currentIndex) { bridge.playQueueIndex(index) }
        }
    }
}

@Composable
private fun QueueRow(entry: QueueEntry, current: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    BasicComponent(
        onClick = onClick,
        endActions = {
            Text(
                text = formatDuration(entry.durationMs),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
        },
    ) {
        Text(
            text = entry.title,
            color = if (current) colors.primary else colors.onSurface,
            style = MiuixTheme.textStyles.body1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (entry.artist.isNotEmpty()) {
            Text(
                text = entry.artist,
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Current track, transport and progress. Tapping the track opens the lyric page. */
@Composable
private fun MiniPlayer(state: PlaybackState, bridge: PlayerBridge) {
    val colors = MiuixTheme.colorScheme
    val cover = rememberCoverBitmap(state.cover)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable(enabled = state.currentIndex >= 0) { bridge.setLyricsOpen(true) }
                    .padding(start = 12.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(cover, Modifier.size(44.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        text = state.title,
                        color = colors.onSurface,
                        style = MiuixTheme.textStyles.body1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.artist,
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TransportButtons(state.playing, bridge, colors.onSurface, Modifier.padding(end = 4.dp))
        }
        PlaybackProgress(
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            bridge = bridge,
            textColor = colors.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        )
    }
}
