package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * Makes this node the top hit target over its whole area, so nothing drawn below it
 * receives pointer input, without consuming anything: a parent that consumes in the
 * Main pass makes every child click see its gesture as taken and cancel.
 */
internal fun Modifier.blockPointerInputBelow(active: Boolean = true): Modifier = if (!active) this else pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

/**
 * Chrome of the host-rendered Tempera page (`TemperaLayer.qml`): a capsule at the
 * bottom right with keep-awake (Android), close, play/pause and next. Shown while
 * Tempera is open or still fading, at the host's Tempera opacity; it blocks input to
 * the page below.
 */
@Composable
fun TemperaLayer(host: PageHost, motion: LyricMotion, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val lyrics by bridge.lyrics.state.collectAsState()
    val fading by remember(motion) { derivedStateOf { motion.temperaVisible } }
    if (!lyrics.temperaOpen && !fading) return
    val playback by bridge.playback.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val system by bridge.system.state.collectAsState()
    val insets = system.insets

    Box(
        modifier.fillMaxSize().blockPointerInputBelow(),
    ) {
        lyrics.attribution?.let { credit ->
            LyricCredit(
                name = credit.name,
                color = Ui.colors.textPrimary,
                enabled = lyrics.temperaOpen,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = insets.top.dp + 18.dp, end = insets.right.dp + 18.dp)
                    .graphicsLayer { alpha = motion.temperaOpacity }
                    .background(Ui.colors.surfaceRaised.copy(alpha = 0.72f), RoundedCornerShape(14.dp)),
                onClick = { bridge.lyrics.openAttribution(credit) },
            )
        }
        val shape = RoundedCornerShape(30.dp)
        Row(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = insets.right.dp + 18.dp, bottom = insets.bottom.dp + 26.dp)
                .graphicsLayer { alpha = motion.temperaOpacity }
                .height(60.dp)
                .background(Ui.colors.surfaceRaised.copy(alpha = 0.72f), shape)
                .border(1.dp, Ui.colors.hairline, shape)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(Ui.space1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (settings.has(KeepAwakeKey)) {
                KeepAwakeButton(
                    bridge = bridge,
                    awake = settings.bool(KeepAwakeKey),
                    foreground = Ui.colors.textPrimary,
                    activeColor = Ui.colors.accent,
                )
            }
            GlyphIconButton(
                icon = "shuffle",
                onClick = { motion.temperaSeedRevision++ },
                contentColor = Ui.colors.textPrimary,
            )
            GlyphIconButton(
                icon = "close",
                onClick = { bridge.lyrics.setTemperaOpen(false) },
                contentColor = Ui.colors.textPrimary,
            )
            GlyphIconButton(
                icon = if (playback.playing) "pause" else "play_arrow",
                onClick = bridge.playback::toggle,
                type = IconButtonType.Filled,
                width = 44.dp,
                height = 44.dp,
            )
            GlyphIconButton(
                icon = "skip_next",
                onClick = bridge.playback::next,
                contentColor = Ui.colors.textPrimary,
            )
        }
    }
}
