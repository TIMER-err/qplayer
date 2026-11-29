package dev.t1m3.qplayer.app.player.lyrics

import android.annotation.TargetApi
import android.graphics.BitmapShader
import android.graphics.Shader.TileMode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asAndroidBitmap

@TargetApi(33)
internal actual fun lyricTexture(image: ImageBitmap): Shader =
    BitmapShader(image.asAndroidBitmap(), TileMode.DECAL, TileMode.DECAL).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }
