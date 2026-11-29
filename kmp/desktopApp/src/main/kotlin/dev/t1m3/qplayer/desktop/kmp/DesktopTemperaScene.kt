package dev.t1m3.qplayer.desktop.kmp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.bridge.ControllerLock
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.lyric.tempera.TemperaCompositor
import dev.t1m3.qplayer.lyric.tempera.TemperaHostPage
import dev.t1m3.qplayer.lyric.tempera.TemperaTuning
import dev.t1m3.qplayer.settings.SettingsCore

/** Tempera is independent of the now-playing lyrics and draws above that page. */
internal class DesktopTemperaScene(private val controller: PlayerController, private val settings: SettingsCore) {
    private val page = TemperaHostPage()
    private var tuning: TemperaTuning? = null
    private var fontScale = Float.NaN
    private var staticMode = false

    val content: @Composable (Boolean, LyricMotion) -> Unit = { open, motion -> Layer(open, motion) }

    @Composable
    private fun Layer(open: Boolean, motion: LyricMotion) {
        var frame by remember { mutableLongStateOf(0L) }
        LaunchedEffect(open, motion) {
            // Continue the exit even while playback is paused.
            while (open || page.opacity() > 0f) {
                withFrameNanos {
                    page.advanceFade(open, it)
                    motion.temperaOpacity = page.opacity()
                    frame = it
                }
            }
            page.releaseResources()
        }
        if (!open && !motion.temperaVisible) return
        Canvas(Modifier.fillMaxSize()) {
            val now = frame
            if (now == 0L || page.opacity() <= 0f) return@Canvas
            drawIntoCanvas { canvas ->
                synchronized(ControllerLock.MONITOR) {
                    updateTuning()
                    TemperaCompositor.composite(canvas.skiaCanvas, page, controller, density,
                        size.width.toInt(), size.height.toInt(), settings.resolvedDarkValue(), System.nanoTime()) { }
                }
            }
        }
    }

    private fun updateTuning() {
        val settle = (settings.temperaGlyphSettleStretch() / 100f).coerceIn(0f, 1f)
        val whole = settings.temperaWholeLine()
        val images = settings.temperaImages()
        val scale = settings.lyricFontSize() / 28f
        val static = settings.lyricBgStatic()
        val previous = tuning
        val next = if (previous != null && previous.glyphSettleStretch == settle &&
            previous.wholeLineLyrics == whole && previous.layerImagesEnabled == images) previous else TemperaTuning().apply {
            glyphSettleStretch = settle
            wholeLineLyrics = whole
            layerImagesEnabled = images
        }
        if (next !== previous || scale != fontScale || static != staticMode) {
            page.configure(next, scale, static)
            tuning = next
            fontScale = scale
            staticMode = static
        }
    }

    fun dispose() = page.dispose()
}
