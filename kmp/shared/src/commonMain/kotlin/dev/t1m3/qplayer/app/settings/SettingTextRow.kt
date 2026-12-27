package dev.t1m3.qplayer.app.settings

import dev.t1m3.qplayer.app.components.textInputFocus
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.design.Ui
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * `SettingTextRow.qml`: a string in an outlined miuix TextField under the title with a
 * filledTonal Apply button; committed on Enter or Apply, never per keystroke.
 */
@Composable
fun SettingTextRow(
    spec: SettingSpec,
    settings: SettingsState,
    bridge: PlayerBridge,
    separator: Boolean,
    modifier: Modifier = Modifier,
) {
    val stored = settings.string(spec.key)
    var text by remember(stored) { mutableStateOf(stored) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val commit = { bridge.settings.setValue(spec.key, text) }
    Column(modifier.fillMaxWidth()) {
        SettingRowFrame(
            title = bridge.tr(spec.title),
            summary = bridge.tr(spec.desc),
            separator = separator,
            clickable = false,
            minHeight = 0.dp,
            bottomPadding = 0.dp,
        )
        Spacer(Modifier.height(Ui.space2))
        Row(Modifier.fillMaxWidth().padding(horizontal = Ui.space4), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .textInputFocus()
                    .weight(1f)
                    .then(
                        if (!focused) Modifier.border(1.dp, MiuixTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                        else Modifier,
                    ),
                label = bridge.tr(spec.hint),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }),
                interactionSource = source,
            )
            Spacer(Modifier.width(Ui.space2))
            MiuixButton(bridge.text("common.apply"), onClick = commit, type = ButtonType.FilledTonal)
        }
        Spacer(Modifier.height(Ui.space4))
    }
}
