package dev.t1m3.qplayer.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Skip icons, which miuix-icons does not provide, on its 24dp grid. */
internal object PlayerIcons {
    val SkipNext: ImageVector by lazy { skip(mirrored = false) }
    val SkipPrevious: ImageVector by lazy { skip(mirrored = true) }

    private fun skip(mirrored: Boolean): ImageVector {
        fun x(value: Float) = if (mirrored) 24f - value else value
        return ImageVector.Builder(
            name = if (mirrored) "SkipPrevious" else "SkipNext",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(fill = SolidColor(Color.Black)) {
            moveTo(x(6f), 6.2f)
            lineTo(x(15.2f), 12f)
            lineTo(x(6f), 17.8f)
            close()
            moveTo(x(16.2f), 6f)
            lineTo(x(18.2f), 6f)
            lineTo(x(18.2f), 18f)
            lineTo(x(16.2f), 18f)
            close()
        }.build()
    }
}
