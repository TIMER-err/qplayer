package dev.t1m3.qplayer.app.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.lyric.AMLLMeshGradient
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos

internal const val FLUID_PIXI = 0
internal const val FLUID_MESH = 1
internal const val FLUID_CLASSIC = 2
private const val HIDDEN_COVER_WARMUP_MS = 300L

@Composable
internal fun LyricFluidBackdrop(
    cover: ByteArray?,
    trackKey: String,
    style: Int,
    staticMode: Boolean,
    saturation: Int,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    frozen: Boolean = false,
    paused: Boolean = false,
) {
    val state = remember { LyricFluidState() }
    state.frozen = frozen
    val selectedStyle = if (style in FLUID_PIXI..FLUID_CLASSIC) style else FLUID_MESH
    val transitionDuration by rememberUpdatedState(if (selectedStyle == FLUID_MESH) 550_000_000L else 600_000_000L)
    val visible by rememberUpdatedState(active)
    val animate by rememberUpdatedState(active && !staticMode)
    val decoder = remember { Dispatchers.Default.limitedParallelism(1) }
    LaunchedEffect(cover, trackKey) {
        val art = cover?.takeIf { it.isNotEmpty() }?.let { encoded ->
            // Warm the settled track, not every intermediate track while the page is closed.
            // Opening the page wakes the same request immediately.
            if (!visible) withTimeoutOrNull(HIDDEN_COVER_WARMUP_MS) { snapshotFlow { visible }.first { it } }
            withContext(decoder) {
                try {
                    FluidCover.decode(encoded, trackKey)
                } catch (error: RuntimeException) {
                    Logger.warn("Unable to prepare lyric cover: {}", error.message)
                    null
                }
            }
        }
        state.setCover(art, animate)
    }

    val needsFrames = active && !staticMode && !frozen &&
        state.artwork.let { it.current != null || it.previous != null } &&
        (!paused || state.artwork.previous != null)
    LaunchedEffect(needsFrames, active, staticMode) {
        if (!active || staticMode) state.finishTransition()
        if (needsFrames) {
            var last = 0L
            while (isActive) {
                val frame = withFrameNanos { it }
                if (last != 0L) {
                    state.timeNanos += frame - last
                    if (state.artwork.previous != null && state.timeNanos - state.artwork.changedAt >= transitionDuration) {
                        state.finishTransition()
                    }
                }
                last = frame
            }
        }
    }

    PlatformLyricFluidBackdrop(
        state,
        selectedStyle,
        staticMode,
        saturation.coerceIn(0, 200) / 100f,
        modifier,
        active,
    )
}

internal class LyricFluidState {
    var timeNanos by mutableLongStateOf(0L)
    var artwork by mutableStateOf(FluidArtwork(null, null, 0L))
        private set
    val bend = if ((System.nanoTime() and 1L) == 0L) 1f else -1f
    var frozen = false

    fun setCover(art: FluidCover?, animate: Boolean) {
        if (art === artwork.current) return
        artwork = FluidArtwork(art, if (animate) artwork.current else null, timeNanos)
    }

    fun finishTransition() {
        if (artwork.previous != null) artwork = artwork.copy(previous = null)
    }
}

internal data class FluidArtwork(val current: FluidCover?, val previous: FluidCover?, val changedAt: Long) {
    fun fraction(style: Int, nowNanos: Long): Float {
        if (previous == null) return 1f
        val elapsed = nowNanos - changedAt
        if (style == FLUID_MESH) return (elapsed / 500_000_000f).coerceIn(0f, 1f)
        val t = (elapsed / 600_000_000f).coerceIn(0f, 1f)
        return 0.5f - 0.5f * cos(PI * t).toFloat()
    }
}

@Composable
internal expect fun PlatformLyricFluidBackdrop(
    state: LyricFluidState,
    style: Int,
    staticMode: Boolean,
    saturation: Float,
    modifier: Modifier,
    active: Boolean,
)

/** Keep the actual effects in the original classpath location for desktop and Android. */
internal object LyricFluidShaders {
    private const val ROOT = "/shaders/fluid/"
    private val pixi by lazy { read("pixi_renderer.sksl") }
    private val pixiFade by lazy { read("pixi_renderer_fade.sksl") }
    private val mesh by lazy { read("meshgradient.sksl") }
    private val classic by lazy { read("classic.sksl") }
    private val classicFade by lazy { read("classic_fade.sksl") }

    fun source(style: Int, fade: Boolean): String = when (style) {
        FLUID_PIXI -> if (fade) pixiFade else pixi
        FLUID_MESH -> mesh
        else -> if (fade) classicFade else classic
    }

    private fun read(file: String): String = checkNotNull(AMLLMeshGradient::class.java.getResourceAsStream(ROOT + file)) {
        "Missing lyric fluid shader: $file"
    }.bufferedReader(Charsets.UTF_8).use { it.readText() }
}
