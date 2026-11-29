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
