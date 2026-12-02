package dev.t1m3.qplayer.app.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.graphics.skiaPaint
import androidx.compose.ui.graphics.skiaShader
import dev.t1m3.qplayer.lyric.AMLLMeshGradient
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.VertexMode
import top.yukonga.miuix.kmp.shader.RuntimeShader
import top.yukonga.miuix.kmp.shader.asSkikoRuntimeShader

@Composable
internal actual fun PlatformLyricFluidBackdrop(
    state: LyricFluidState, style: Int, staticMode: Boolean, saturation: Float, modifier: Modifier,
    active: Boolean,
) {
    LyricFluidRuntime(state, style, staticMode, saturation, modifier, active)
}

internal actual fun decodeFluidThumbnail(encoded: ByteArray): IntArray? {
    val size = FLUID_TEXTURE_SIZE
    val info = fluidImageInfo().withColorAlphaType(ColorAlphaType.PREMUL)
    Image.makeFromEncoded(encoded).use { source ->
        Bitmap().use { thumb ->
            if (!thumb.allocPixels(info)) return null
            // The 32px result is reused; caching the full source raster is not useful.
            val scaled = thumb.peekPixels()?.use { pixels ->
                source.scalePixels(pixels, SamplingMode.LINEAR, false)
            } ?: false
            if (!scaled) return null
            val rgba = thumb.readPixels(info) ?: return null
            return IntArray(size * size) { i ->
                val j = i * 4
                val inverseAlpha = 255 - (rgba[j + 3].toInt() and 255)
                // Composite the premultiplied sample over the same opaque neutral backdrop.
                val r = compositeFluidChannel(rgba[j], FLUID_NEUTRAL ushr 16, inverseAlpha)
                val g = compositeFluidChannel(rgba[j + 1], FLUID_NEUTRAL ushr 8, inverseAlpha)
                val b = compositeFluidChannel(rgba[j + 2], FLUID_NEUTRAL, inverseAlpha)
                FLUID_NEUTRAL and -0x1000000 or (r shl 16) or (g shl 8) or b
            }
        }
    }
}

private fun compositeFluidChannel(source: Byte, background: Int, inverseAlpha: Int): Int =
    (source.toInt() and 255) + ((background and 255) * inverseAlpha + 127) / 255

private fun fluidImageInfo() = ImageInfo(FLUID_TEXTURE_SIZE, FLUID_TEXTURE_SIZE,
    ColorType.RGBA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB)

internal actual fun createFluidTextureShader(rgba: ByteArray): Shader =
    Image.makeRaster(fluidImageInfo(), rgba, FLUID_TEXTURE_SIZE * 4).use { image ->
        image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR).asComposeShader()
    }

internal actual fun closeFluidShader(shader: Shader) = shader.skiaShader.close()

internal actual fun closeFluidRuntime(shader: RuntimeShader) = shader.asSkikoRuntimeShader().close()

internal actual fun Canvas.drawFluidMesh(mesh: AMLLMeshGradient.Data, w: Float, h: Float, paint: Paint) {
    skiaCanvas.drawVertices(VertexMode.TRIANGLES, mesh.points(w, h), null, mesh.textureCoordinates,
        mesh.indices, BlendMode.SRC_OVER, paint.skiaPaint)
}
