package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.bridge.LyricsState
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.lyrics.LyricFluidBackdrop
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.app.player.LyricScene
import dev.t1m3.qplayer.app.player.lyricBackdropTransition
import dev.t1m3.qplayer.settings.SettingsCatalog
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** The same lyric body runs on Android and desktop; only the shader/graphics backend differs. */
val JvmLyricScene = LyricScene(
    interpolatesProgress = true,
    backdrop = { playback, bridge, active, frozen -> JvmLyricBackdrop(playback, bridge as ControllerBridge, active, frozen) },
    content = { playback, lyrics, bridge, motion -> JvmLyricBody(playback, lyrics, bridge as ControllerBridge, motion) },
)

@Composable
private fun JvmLyricBackdrop(playback: PlaybackState, bridge: ControllerBridge, active: Boolean, frozen: Boolean) {
    val settings by bridge.settings.state.collectAsState()
    val trackKey = remember(playback.title, playback.coverUrl) { "${playback.title}|${playback.coverUrl}" }
    LyricFluidBackdrop(
        cover = playback.cover,
        trackKey = trackKey,
        style = settings.int(SettingsCatalog.BG_STYLE_KEY, SettingsCatalog.BG_STYLE_MESH_GRADIENT),
        staticMode = settings.int(SettingsCatalog.BG_MODE_KEY) == 1,
        saturation = settings.int(SettingsCatalog.BG_SATURATION_KEY, 100),
        modifier = Modifier.fillMaxSize().lyricBackdropTransition(),
        active = active,
        frozen = frozen,
    )
}

@Composable
private fun JvmLyricBody(
    playback: PlaybackState,
    lyrics: LyricsState,
    bridge: ControllerBridge,
    motion: LyricMotion,
) {
    val system by bridge.system.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val timeline by bridge.lyricRenderTimeline.collectAsState()
    val insets = system.insets
    val visible by remember(motion) { derivedStateOf { motion.slide > 0.001f } }
    val active = lyrics.lyricsOpen || visible
    val coverOnly = lyrics.lyricsCoverOnly || lyrics.coverModeManual
    val duration by rememberUpdatedState(playback.durationMs)
    val latestPlaying by rememberUpdatedState(playback.playing)
    val latestOffset by rememberUpdatedState(lyrics.lyricOffsetMs)
    val latestTimeline by rememberUpdatedState(timeline)
    val clockSeekRev by bridge.lyricRenderClock.collectDerived { it.seekRevision }
    val latestSeekRev by rememberUpdatedState(clockSeekRev)
    val visual = remember { LyricVisualFrame() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val inWindow = system.hostWindow.available
        val landscape = maxWidth > maxHeight
        val targetWide = !coverOnly && landscape && settings.bool("lyricFullWidth")
        val latestWide by rememberUpdatedState(targetWide)
        val latestCover by rememberUpdatedState(coverOnly)
        LaunchedEffect(active, bridge, motion) {
            if (!active) {
                motion.fullWidth = if (latestWide) 1f else 0f
                visual.show = if (latestCover) 0f else 1f
                return@LaunchedEffect
            }
            // The first warm batch must start at this track's position, not zero
            // (or the position where the previous visit left the viewport).
            visual.warmPositionMs = bridge.lyricRenderClock.value.positionAt(System.nanoTime()) / 1_000L * 1_000L
            var previous = 0L
            var lastActiveNanos = System.nanoTime()
            var seenSeekRev = latestSeekRev
            var seenOffset = latestOffset
            var seenTimeline = latestTimeline
            var seenInteraction = visual.interactionTick
            while (true) {
                val wideTarget = if (latestWide) 1f else 0f
                val showTarget = if (latestCover) 0f else 1f
                val settled = !latestPlaying &&
                    motion.fullWidth == wideTarget &&
                    visual.show == showTarget &&
                    latestSeekRev == seenSeekRev &&
                    latestOffset == seenOffset &&
                    latestTimeline === seenTimeline &&
                    visual.interactionTick == seenInteraction
                if (settled && previous != 0L && System.nanoTime() - lastActiveNanos >= 1_500_000_000L) {
                    snapshotFlow {
                        latestPlaying ||
                            (if (latestWide) 1f else 0f) != motion.fullWidth ||
                            (if (latestCover) 0f else 1f) != visual.show ||
                            latestSeekRev != seenSeekRev ||
                            latestOffset != seenOffset ||
                            latestTimeline !== seenTimeline ||
                            visual.interactionTick != seenInteraction
                    }.first { it }
                    previous = 0L
                    lastActiveNanos = System.nanoTime()
                    continue
                }
                withFrameNanos {
                    // The frame clock's epoch is platform-specific. Use the same
                    // monotonic source as the controller's playback baseline.
                    val now = System.nanoTime()
                    val dt = if (previous == 0L) 0f else ((now - previous) / 1_000_000_000f).coerceIn(0f, .05f)
                    val wide = if (latestWide) 1f else 0f
                    motion.fullWidth = if (motion.slide < .99f || previous == 0L) wide
                        else approach(motion.fullWidth, wide, dt, .14f)
                    val show = if (latestCover) 0f else 1f
                    visual.show = if (previous == 0L) show else approach(visual.show, show, dt, .13f)
                    val clock = bridge.lyricRenderClock.value
                    val position = if (duration > 0L) clock.positionAt(now).coerceIn(0L, duration) else clock.positionAt(now)
                    visual.positionMs = position
                    visual.warmPositionMs = position / 1_000L * 1_000L
                    visual.seekRevision = clock.seekRevision
                    motion.progress = if (duration > 0L) position.toFloat() / duration else 0f
                    visual.now = now
                    if (latestPlaying || motion.fullWidth != wide || visual.show != show ||
                        clock.seekRevision != seenSeekRev || latestOffset != seenOffset ||
                        latestTimeline !== seenTimeline || visual.interactionTick != seenInteraction
                    ) {
                        lastActiveNanos = now
                        seenSeekRev = clock.seekRevision
                        seenOffset = latestOffset
                        seenTimeline = latestTimeline
                        seenInteraction = visual.interactionTick
                    }
                    previous = now
                }
            }
        }

        val columnVisible by remember(active, coverOnly, visual) {
            derivedStateOf { active && (visual.show > 0.001f || !coverOnly) }
        }

        val centered by remember(motion, targetWide, active) {
            derivedStateOf { if (active) motion.fullWidth >= .5f else targetWide }
        }
        val topInset = if (inWindow) 0.dp else insets.top.dp
        val top = topInset + if (landscape) 24.dp else 144.dp
        val bottom = insets.bottom.dp + if (landscape) {
            if (centered) 152.dp else 24.dp
        } else 136.dp
        val landscapeHalf = ((maxWidth - insets.left.dp - insets.right.dp) / 2).coerceAtLeast(0.dp)
        val left = insets.left.dp + if (landscape && !centered) landscapeHalf else 0.dp
        val width = (maxWidth - left - insets.right.dp).coerceAtLeast(0.dp)
        val height = (maxHeight - top - bottom).coerceAtLeast(0.dp)
        LyricColumn(
            timeline = timeline,
            settings = settings,
            width = width,
            height = height,
            left = left,
            top = top,
            centered = centered,
            frame = visual,
            motion = motion,
            visible = columnVisible,
            interactive = lyrics.lyricsOpen && !coverOnly && !lyrics.lyricOffsetPanelOpen,
            lyricOffsetMs = lyrics.lyricOffsetMs,
            landscapeHalf = if (landscape) landscapeHalf else 0.dp,
            seek = bridge.playback::seek,
        )
    }
}

internal class LyricVisualFrame {
    var now by mutableLongStateOf(0L)
    var warmPositionMs by mutableLongStateOf(0L)
    var show by mutableFloatStateOf(1f)
    var interactionTick by mutableLongStateOf(0L)
    var positionMs = 0L
    var seekRevision = 0L
}

internal fun approach(value: Float, target: Float, dt: Float, tau: Float): Float {
    val next = target + (value - target) * exp(-dt / tau)
    return if (abs(next - target) < .002f) target else next
}

internal fun widthSwapAlpha(k: Float): Float = sqrt(abs(2f * k - 1f))
