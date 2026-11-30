package dev.t1m3.qplayer.desktop.kmp

import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.player.lyrics.JvmTemperaScene
import dev.t1m3.qplayer.lyric.tempera.SkiaTemperaGraphics
import dev.t1m3.qplayer.lyric.tempera.TemperaCompositor

/** Tempera is independent of the now-playing lyrics and draws above that page. */
internal class DesktopTemperaScene(bridge: ControllerBridge) {
    private val scene = JvmTemperaScene(bridge, ::SkiaTemperaGraphics) { graphics, page, frame, dark, now ->
        drawIntoCanvas { canvas ->
            graphics.bind(canvas.skiaCanvas)
            try {
                TemperaCompositor.composite(graphics, page, frame, density,
                    size.width.toInt(), size.height.toInt(), dark, now) { }
            } finally {
                graphics.bind(null)
            }
        }
    }

    val content get() = scene.content

    fun dispose() = scene.dispose()
}
