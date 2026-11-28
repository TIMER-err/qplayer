package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.shell.NoticeStackState
import kotlinx.coroutines.flow.collectLatest

/**
 * The lyric (now-playing) page: the platform [scene] (backdrop and lyric column)
 * with the [LyricOverlay] chrome on top, both sliding up from the bottom on the
 * smoothstep of [LyricMotion.slide].
 *
 * Scenes that do not drive the motion get it from here: the slide eases over 420 ms
 * and the progress follows the playback snapshot. While open the page blocks pointer
 * input to the UI below without consuming events. It also holds the screen awake on
 * Android while the lyric or Tempera page is open, a track plays and
 * `keepScreenOnPlayerPage` is on, so keep it composed at all times.
 *
 * @param motion the shell's per-frame lyric values; it gates its own chrome on `slide`
 * @param toasts the lyric page's own notice stack (the QML `lyricSnack`); the shell
 *   fans player toasts out to it
 * @param onCloseRequested the back button; the shell pops the lyric route
 */
@Composable
fun LyricPage(
    bridge: PlayerBridge,
    scene: LyricScene,
    motion: LyricMotion,
    toasts: NoticeStackState,
    onCloseRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playback by bridge.playback.state.collectAsState()
    val lyrics by bridge.lyrics.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val system by bridge.system.state.collectAsState()

    KeepScreenOn(
        (lyrics.lyricsOpen || lyrics.temperaOpen) && playback.playing && settings.bool(KeepAwakeKey),
    )

    if (!scene.drivesMotion) {
        val open by rememberUpdatedState(lyrics.lyricsOpen)
        LaunchedEffect(motion) {
            val slide = Animatable(motion.slide)
            snapshotFlow { open }.collectLatest { target ->
                slide.animateTo(if (target) 1f else 0f, tween(Ui.motionEmphasized, easing = LinearEasing)) {
                    motion.slide = value
                }
            }
        }
        SideEffect {
            motion.progress = if (playback.durationMs > 0) {
                (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f)
            } else 0f
            motion.fullWidth = 0f
        }
    }
    val shown by remember(motion) { derivedStateOf { motion.slide > 0.001f } }
    if (!shown && !lyrics.lyricsOpen && !scene.drivesMotion) return

    Box(modifier.fillMaxSize().blockPointerInputBelow(lyrics.lyricsOpen)) {
        scene.content(playback, lyrics, bridge, motion)
        if (shown || lyrics.lyricsOpen) {
            val insets = system.insets
            LyricOverlay(
                bridge = bridge,
                motion = motion,
                toasts = toasts,
                topPad = if (system.hostWindow.available) 6.dp else insets.top.dp + 6.dp,
                onCloseRequested = onCloseRequested,
                modifier = Modifier
                    .padding(start = insets.left.dp, end = insets.right.dp)
                    .graphicsLayer { translationY = (1f - lyricEase(motion.slide)) * size.height },
            )
        }
    }
}
