package dev.t1m3.qplayer.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Pause
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Previous / play-pause / next. */
@Composable
internal fun TransportButtons(
    playing: Boolean,
    bridge: PlayerBridge,
    tint: Color,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    spacing: Dp = 4.dp,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = bridge::previous) {
            Icon(PlayerIcons.SkipPrevious, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
        }
        IconButton(onClick = bridge::toggle) {
            Icon(
                imageVector = if (playing) MiuixIcons.Pause else MiuixIcons.Play,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
        IconButton(onClick = bridge::next) {
            Icon(PlayerIcons.SkipNext, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
}

/**
 * Elapsed time, seek slider and duration. Dragging previews locally and seeks once
 * on release, so position updates cannot pull the thumb back mid-drag.
 *
 * @param positionMs the playhead to show; a smoother one than the 50 ms snapshot when the caller has it
 */
@Composable
internal fun PlaybackProgress(
    positionMs: Long,
    durationMs: Long,
    bridge: PlayerBridge,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    val duration = durationMs.coerceAtLeast(0L)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = formatDuration(dragPosition?.toLong() ?: positionMs),
            color = textColor,
            style = MiuixTheme.textStyles.footnote1,
        )
        Slider(
            value = (dragPosition ?: positionMs.toFloat()).coerceIn(0f, duration.toFloat()),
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
            color = textColor,
            style = MiuixTheme.textStyles.footnote1,
        )
    }
}

internal fun formatDuration(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
