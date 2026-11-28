package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.settings.parseColor
import dev.t1m3.qplayer.app.shell.PageHost
import top.yukonga.miuix.kmp.basic.ColorPicker
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * `ColorPickerDialog.qml`: one dialog for every COLOR setting row, open while
 * `colorPickerKey` is non-empty. The choice is held until accept (`#rrggbb`, alpha
 * dropped: the desktop-lyric renderer owns opacity); "auto" writes an empty value back.
 */
@Composable
internal fun ColorPickerDialog(host: PageHost) {
    val bridge = host.bridge
    val settingKey by bridge.settings.state.collectDerived { it.colorPickerKey }
    val primary = MiuixTheme.colorScheme.primary
    val variant = MiuixTheme.colorScheme.onSurfaceContainerVariant
    var shown by remember { mutableStateOf(false) }
    // The key being edited, kept until the dialog has closed (QML `settingKey`).
    var editingKey by remember { mutableStateOf("") }
    var pendingHex by remember { mutableStateOf("") }
    var initial by remember { mutableStateOf(Color.Unspecified) }
    var session by remember { mutableIntStateOf(0) }

    OnChange(settingKey.isNotEmpty()) { active ->
        if (active) {
            val key = bridge.settings.state.value.colorPickerKey
            val stored = bridge.settings.state.value.string(key)
            editingKey = key
            pendingHex = stored
            initial = parseColor(stored) ?: if (key == "desktopLyricSungColor") primary else variant
            session++
            shown = true
        } else if (shown) {
            shown = false
        }
    }

    MiuixDialog(
        show = shown,
        onDismissRequest = { shown = false },
        title = bridge.text("color.picker.title"),
        acceptText = bridge.text("common.confirm"),
        rejectText = bridge.text("common.cancel"),
        neutralText = bridge.text("color.picker.auto"),
        showNeutralButton = true,
        onAccept = {
            if (editingKey.isNotEmpty() && pendingHex.isNotEmpty()) bridge.settings.setValue(editingKey, pendingHex)
        },
        onNeutral = { if (editingKey.isNotEmpty()) bridge.settings.setValue(editingKey, "") },
        onClosed = { bridge.settings.closeColorPicker() },
    ) {
        key(session) {
            var color by remember { mutableStateOf(initial) }
            ColorPicker(
                color = color,
                onColorChanged = {
                    color = it
                    pendingHex = it.toRgbHex()
                },
                modifier = Modifier.fillMaxWidth(),
                showPreview = true,
            )
        }
    }
}

private fun Color.toRgbHex(): String {
    fun byte(v: Float) = (v * 255f).roundToInt().coerceIn(0, 255).toString(16).padStart(2, '0')
    return "#" + byte(red) + byte(green) + byte(blue)
}
