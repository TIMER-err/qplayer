package dev.t1m3.qplayer.app.lyrics

import android.annotation.TargetApi
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorSpace
import android.graphics.Paint as AndroidPaint
import android.graphics.Rect
import android.graphics.Shader.TileMode
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.nativePaint
import dev.t1m3.qplayer.lyric.AMLLMeshGradient
import top.yukonga.miuix.kmp.shader.RuntimeShader
import top.yukonga.miuix.kmp.shader.isRuntimeShaderSupported

@Composable
internal actual fun PlatformLyricFluidBackdrop(
    state: LyricFluidState, style: Int, staticMode: Boolean, saturation: Float, modifier: Modifier,
    active: Boolean,
) {
    if (isRuntimeShaderSupported()) {
        LyricFluidRuntime(state, style, staticMode, saturation, modifier, active, nativeResolutionMesh = true)
    } else if (active) {
        LegacyLyricFluidBackdrop(state, style, staticMode, saturation, modifier)
    }
}

internal actual fun decodeFluidThumbnail(encoded: ByteArray): IntArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(encoded, 0, encoded.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val largest = maxOf(bounds.outWidth, bounds.outHeight)
    var sample = 1
    while (largest / sample > 256) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
    }
    val source = BitmapFactory.decodeByteArray(encoded, 0, encoded.size, options) ?: return null
    try {
        val size = FLUID_TEXTURE_SIZE
        val thumb = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            thumb.eraseColor(FLUID_NEUTRAL)
            AndroidCanvas(thumb).drawBitmap(source, null, Rect(0, 0, size, size), AndroidPaint(AndroidPaint.FILTER_BITMAP_FLAG))
            return IntArray(size * size).also { thumb.getPixels(it, 0, size, 0, 0, size, size) }
        } finally {
            thumb.recycle()
        }
    } finally {
        source.recycle()
    }
}

@TargetApi(33)
internal actual fun createFluidTextureShader(rgba: ByteArray): Shader {
    val size = FLUID_TEXTURE_SIZE
    val argb = IntArray(size * size) { i ->
        val j = i * 4
        (0xff shl 24) or ((rgba[j].toInt() and 255) shl 16) or
            ((rgba[j + 1].toInt() and 255) shl 8) or (rgba[j + 2].toInt() and 255)
    }
    val image = Bitmap.createBitmap(argb, size, size, Bitmap.Config.ARGB_8888)
    return BitmapShader(image, TileMode.CLAMP, TileMode.CLAMP).apply { setFilterMode(BitmapShader.FILTER_MODE_LINEAR) }
}

// Android's graphics wrappers retain their own native peers and do not expose close().
internal actual fun closeFluidShader(shader: Shader) = Unit
internal actual fun closeFluidRuntime(shader: RuntimeShader) = Unit

internal actual fun Canvas.drawFluidMesh(mesh: AMLLMeshGradient.Data, w: Float, h: Float, paint: Paint) {
    val points = mesh.points(w, h)
    nativeCanvas.drawVertices(AndroidCanvas.VertexMode.TRIANGLES, points.size, points, 0,
        mesh.textureCoordinates, 0, null, 0, mesh.indices, 0, mesh.indices.size, paint.nativePaint)
}
