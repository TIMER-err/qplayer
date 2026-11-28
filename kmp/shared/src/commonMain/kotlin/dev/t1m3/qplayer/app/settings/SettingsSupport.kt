package dev.t1m3.qplayer.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import kotlin.math.roundToLong

/** `i18n.t(key)`, with "" for an empty key (catalog rows without a desc/button). */
internal fun PlayerBridge.tr(key: String): String = if (key.isEmpty()) "" else text(key)

/** Slider/stepper display: `scale > 1 ? (v / scale).toFixed(2) : v`, plus the unit. */
internal fun displaySettingValue(value: Int, scale: Int, unit: String): String {
    val shown = if (scale > 1) {
        val hundredths = (value.toDouble() / scale * 100.0).roundToLong()
        val sign = if (hundredths < 0) "-" else ""
        val abs = kotlin.math.abs(hundredths)
        "$sign${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
    } else value.toString()
    return shown + unit
}

/** Measured single-line width of [text] in [style]. */
@Composable
internal fun measuredWidth(text: String, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val px = measurer.measure(text, style, softWrap = false, maxLines = 1).size.width
    return with(density) { px.toDp() }
}

/** A QML colour string ("#rgb", "#rrggbb", "#aarrggbb"); null when it does not parse. */
internal fun parseColor(value: String): Color? {
    val hex = value.trim().removePrefix("#")
    val argb = when (hex.length) {
        3 -> hex.map { "$it$it" }.joinToString("").toLongOrNull(16)?.or(0xFF000000)
        6 -> hex.toLongOrNull(16)?.or(0xFF000000)
        8 -> hex.toLongOrNull(16)
        else -> null
    } ?: return null
    return Color(argb.toInt())
}
