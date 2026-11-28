package dev.t1m3.qplayer.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Pause
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/** Root of the Compose UI shared by every platform. */
@Composable
fun QPlayerApp(bridge: PlayerBridge) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MiuixTheme(colors = colors) {
        val state by bridge.state.collectAsState()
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

@Composable
private fun MiniPlayer(state: PlaybackState, bridge: PlayerBridge) {
    val colors = MiuixTheme.colorScheme
    // Dragging previews locally and seeks once on release, so the 50 ms position
    // updates cannot pull the thumb back mid-drag.
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(0L)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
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
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = bridge::previous) {
                    Icon(PlayerIcons.SkipPrevious, contentDescription = null, tint = colors.onSurface)
                }
                IconButton(onClick = bridge::toggle) {
                    Icon(
                        imageVector = if (state.playing) MiuixIcons.Pause else MiuixIcons.Play,
                        contentDescription = null,
                        tint = colors.onSurface,
                    )
                }
                IconButton(onClick = bridge::next) {
                    Icon(PlayerIcons.SkipNext, contentDescription = null, tint = colors.onSurface)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatDuration(dragPosition?.toLong() ?: state.positionMs),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
            Slider(
                value = (dragPosition ?: state.positionMs.toFloat()).coerceIn(0f, duration.toFloat()),
                onValueChange = { dragPosition = it },
                onValueChangeFinished = {
                    dragPosition?.let { bridge.seek(it.toLong()) }
                    dragPosition = null
                },
                enabled = duration > 0L,
                valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text(
                text = formatDuration(duration),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
        }
    }
}

internal fun formatDuration(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
