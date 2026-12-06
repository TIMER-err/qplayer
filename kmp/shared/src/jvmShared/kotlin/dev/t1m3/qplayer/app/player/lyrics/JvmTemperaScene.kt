package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.lyric.tempera.TemperaFrame
import dev.t1m3.qplayer.lyric.tempera.TemperaGraphics
import dev.t1m3.qplayer.lyric.tempera.TemperaHostPage
import dev.t1m3.qplayer.lyric.tempera.TemperaTuning
import dev.t1m3.qplayer.settings.SettingsCatalog
import kotlinx.coroutines.flow.first

/** Shares the render loop, settings and fade. Each host binds only its native canvas. */
class JvmTemperaScene<G : TemperaGraphics>(
    private val bridge: ControllerBridge,
    private val createGraphics: () -> G,
    private val draw: DrawScope.(G, TemperaHostPage, TemperaFrame, Boolean, Long) -> Unit,
) {
    private val page = TemperaHostPage()
    private var graphics: G? = null
    private var motion: LyricMotion? = null
    private var frame by mutableLongStateOf(0L)
    private var hostActive by mutableStateOf(true)

    val content: @Composable (Boolean, LyricMotion) -> Unit = { open, motion -> Layer(open, motion) }

    @Composable
    private fun Layer(open: Boolean, motion: LyricMotion) {
        DisposableEffect(motion) {
            this@JvmTemperaScene.motion = motion
            onDispose {
                dispose()
                this@JvmTemperaScene.motion = null
            }
        }
        val started = hostActive
        val playing by bridge.playback.state.collectDerived { it.playing }
        val latestPlaying by rememberUpdatedState(playing)
        val staticBg by bridge.settings.state.collectDerived { it.int(SettingsCatalog.BG_MODE_KEY, 0) == 1 }
        val latestStatic by rememberUpdatedState(staticBg)
        LaunchedEffect(open, started, motion) {
            if (!started) return@LaunchedEffect
            // The exit still completes while playback is paused; active playback runs at native VSync.
            while (hostActive && (open || page.opacity() > 0f)) {
                if (latestStatic && open && page.opacity() >= 1f && !latestPlaying) {
                    snapshotFlow { latestPlaying || !latestStatic || !hostActive }.first { it }
                    continue
                }
                withFrameNanos {
                    if (hostActive) {
                        page.advanceFade(open, it)
                        motion.temperaOpacity = page.opacity()
                        frame = it
                    }
                }
            }
            releaseRenderer()
        }
        if (!started || !open && !motion.temperaVisible) return

        val settings by bridge.settings.state.collectAsState()
        val settle = (settings.int("temperaGlyphSettleStretch", 50) / 100f).coerceIn(0f, 1f)
        val whole = settings.bool("temperaWholeLine")
        val images = settings.bool("temperaImages")
        val scale = settings.int("lyricFontSize", 28) / 28f
        val static = settings.int(SettingsCatalog.BG_MODE_KEY, 0) == 1
        val tuning = remember(settle, whole, images) {
            TemperaTuning().apply {
                glyphSettleStretch = settle
                wholeLineLyrics = whole
                layerImagesEnabled = images
            }
        }
        SideEffect { page.configure(tuning, scale, static) }

        Canvas(Modifier.fillMaxSize()) {
            if (!hostActive || frame == 0L || page.opacity() <= 0f || size.width < 1f || size.height < 1f) return@Canvas
            val backend = graphics ?: createGraphics().also { graphics = it }
            draw(backend, page, bridge.temperaFrame.value, settings.resolvedDark, System.nanoTime())
        }
    }

    /** Called synchronously on the UI thread when the Android activity starts or stops. */
    fun setActive(on: Boolean) {
        hostActive = on
        if (!on) dispose()
    }

    private fun releaseRenderer() {
        page.reset()
        graphics?.close()
        graphics = null
        frame = 0L
    }

    fun dispose() {
        releaseRenderer()
        motion?.temperaOpacity = 0f
    }
}
