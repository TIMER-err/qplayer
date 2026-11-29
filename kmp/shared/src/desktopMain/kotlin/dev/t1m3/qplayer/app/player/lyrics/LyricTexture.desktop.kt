package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.SamplingMode

internal actual fun lyricTexture(image: ImageBitmap): Shader {
    val bitmap = image.asSkiaBitmap()
    bitmap.setImmutable()
    return Image.makeFromBitmap(bitmap).use {
        it.makeShader(FilterTileMode.DECAL, FilterTileMode.DECAL, SamplingMode.LINEAR).asComposeShader()
    }
}

internal actual fun writeLyricHaloPixels(image: ImageBitmap, argb: IntArray) {
    val premultiplied = ByteArray(argb.size * 4)
    for (i in argb.indices) {
        val alpha = (argb[i] ushr 24).toByte()
        val p = i * 4
        premultiplied[p] = alpha
        premultiplied[p + 1] = alpha
        premultiplied[p + 2] = alpha
        premultiplied[p + 3] = alpha
    }
    val bitmap = image.asSkiaBitmap()
    check(bitmap.installPixels(bitmap.imageInfo, premultiplied, image.width * 4))
}
