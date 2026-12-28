package dev.t1m3.qplayer.desktop.kmp.lyric

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import dev.t1m3.qplayer.app.desktoplyric.DESKTOP_LYRIC_HEIGHT
import dev.t1m3.qplayer.app.desktoplyric.DESKTOP_LYRIC_WIDTH
import dev.t1m3.qplayer.bridge.ControllerLock
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.lyric.LyricConfig
import dev.t1m3.qplayer.lyric.LyricLine
import dev.t1m3.qplayer.lyric.LyricTimeline
import dev.t1m3.qplayer.lyric.skia.DesktopLyricRenderer

/** Desktop lyrics' own typography (`desktopLyricFont*`, `Shadow`, `Outline`), separate from the lyric page's. */
internal data class DesktopLyricLook(
    val fontFamily: String,
    val fontSize: Int,
    val fontWeight: Int,
    val shadow: Boolean,
    val outline: Boolean,
)

/** The lyric box in the design space: x 160 … 900-112, y 6 … 174 (`DesktopLyricWindow.LYRIC_*`). */
private const val LYRIC_LEFT = 160f
private const val LYRIC_RIGHT_MARGIN = 112f
private const val LYRIC_TOP = 6f

/**
 * The lyric text: [DesktopLyricRenderer] drawn straight into Compose's Skia canvas every frame
 * while [active], from the controller's lyric clock (offset applied) and timeline. With no
 * timed line it shows [idleText] when idle, else `title  ·  artist`.
 *
 * Fills the 900×180 design box; one design unit is one dp. UI thread only.
 */
@Composable
internal fun DesktopLyricText(
    controller: PlayerController,
    look: DesktopLyricLook,
    colors: DesktopLyricRenderer.Colors,
    idleText: String,
    active: Boolean,
) {
    val renderer = remember { DesktopLyricRenderer() }
    DisposableEffect(renderer) { onDispose { renderer.close() } }
    val timeline = remember { TimelineCache() }
    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        while (active) withFrameNanos { frameNanos = it }
    }
    Canvas(Modifier.fillMaxSize()) {
        frameNanos // read so every frame tick invalidates this draw
        val frame: LyricTimeline.Frame?
        val fallback: String
        val positionMs: Long
        synchronized(ControllerLock.MONITOR) {
            val config = LyricConfig.instance
            val prepared = timeline.prepared(controller.lyricsForUncreditedDisplay(), config.linearAnimForPlainLrc.value == true)
            val playback = controller.playbackSnapshot()
            val title = playback.track()?.title().orEmpty()
            val artist = playback.track()?.artist().orEmpty()
            positionMs = (controller.lyricClockPosition() - (config.offsetMs.value ?: 0)).coerceAtLeast(0L)
            frame = if (title.isNotEmpty()) LyricTimeline.frameAt(prepared, positionMs) else null
            fallback = when {
                title.isEmpty() -> if (playback.playing()) "" else idleText
                artist.isEmpty() -> title
                else -> "$title  ·  $artist"
            }
        }
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val save = native.save()
            native.scale(density, density)
            renderer.render(
                native,
                LYRIC_LEFT, LYRIC_TOP,
                DESKTOP_LYRIC_WIDTH - LYRIC_LEFT - LYRIC_RIGHT_MARGIN,
                DESKTOP_LYRIC_HEIGHT - 2 * LYRIC_TOP,
                frame, fallback,
                look.fontFamily, look.fontSize.coerceIn(18, 38), look.fontWeight.coerceIn(0, 3),
                look.shadow, look.outline,
                colors, positionMs, System.nanoTime(),
            )
            native.restoreToCount(save)
        }
    }
}

/** Re-prepares the timeline only when the core replaces the lyric list or the plain-LRC mode flips. */
private class TimelineCache {
    private var lines: List<LyricLine>? = null
    private var linear = false
    private var prepared: LyricTimeline.Prepared? = null

    fun prepared(source: List<LyricLine>?, linearPlainLrc: Boolean): LyricTimeline.Prepared {
        val current = prepared
        if (current != null && source === lines && linearPlainLrc == linear) return current
        lines = source
        linear = linearPlainLrc
        return LyricTimeline.prepare(source, linearPlainLrc).also { prepared = it }
    }
}
