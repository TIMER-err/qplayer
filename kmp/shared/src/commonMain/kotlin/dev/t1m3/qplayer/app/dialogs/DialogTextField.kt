package dev.t1m3.qplayer.app.dialogs

import dev.t1m3.qplayer.app.components.textInputFocus
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.LocalNativeTextClipboard
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.LocalUiFontFamily
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The QML miuix `TextField` as the dialogs use it, on top of the Compose miuix [TextField]:
 * 56 tall, radius 16, secondaryContainer fill, floating [label], a 24 dp [leadingIcon] at
 * x = 12, a 1 dp outline at rest when [outlined], a 2 dp primary (error: error-coloured)
 * border while focused or in error, the trailing 40 dp action (password visibility, clear,
 * or the error mark) and the [errorText] 6 below in 14 sp error colour. Enter runs
 * [onAccepted].
 */
@Composable
fun DialogTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    leadingIcon: String = "",
    outlined: Boolean = false,
    isPassword: Boolean = false,
    errorText: String = "",
    enabled: Boolean = true,
    allowPasteButton: Boolean = false,
    onAccepted: () -> Unit = {},
) {
    val scheme = MiuixTheme.colorScheme
    val clipboard = LocalNativeTextClipboard.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var passwordVisible by remember { mutableStateOf(false) }
    var selectAllPending by remember { mutableStateOf(false) }
    val error = errorText.isNotEmpty()
    val shape = RoundedCornerShape(16.dp)
    val border = when {
        enabled && error && !focused -> Modifier.border(2.dp, scheme.error, shape)
        outlined && !focused && !error -> Modifier.border(1.dp, scheme.outline, shape)
        else -> Modifier
    }
    val action = when {
        isPassword -> "password"
        error -> "error"
        value.isNotEmpty() && enabled -> "clear"
        else -> ""
    }
    val showPaste = allowPasteButton && enabled && clipboard != null
    fun pasteFromClipboard(replaceAll: Boolean) {
        val raw = clipboard?.getText() ?: return
        val clean = raw.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
        onValueChange(if (replaceAll || value.isEmpty()) clean else value + clean)
        selectAllPending = false
    }
    Column(modifier.fillMaxWidth()) {
        TextField(
            value = value,
            onValueChange = {
                selectAllPending = false
                onValueChange(it)
            },
            modifier = Modifier
                .textInputFocus()
                .fillMaxWidth()
                .then(border)
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val mod = ev.isCtrlPressed || ev.isMetaPressed
                    when {
                        ev.key == Key.Enter || ev.key == Key.NumPadEnter -> {
                            selectAllPending = false
                            onAccepted()
                            true
                        }
                        mod && ev.key == Key.A -> {
                            selectAllPending = true
                            false
                        }
                        mod && ev.key == Key.V && enabled && clipboard != null -> {
                            pasteFromClipboard(replaceAll = selectAllPending)
                            true
                        }
                        mod && ev.key == Key.C && clipboard != null && (!isPassword || passwordVisible) -> {
                            if (value.isNotEmpty()) clipboard.setText(value)
                            true
                        }
                        mod && ev.key == Key.X && enabled && clipboard != null && (!isPassword || passwordVisible) -> {
                            if (value.isNotEmpty()) clipboard.setText(value)
                            onValueChange("")
                            selectAllPending = false
                            true
                        }
                        else -> {
                            if (!mod) selectAllPending = false
                            false
                        }
                    }
                },
            colors = TextFieldDefaults.textFieldColors(
                borderColor = if (error) scheme.error else scheme.primary,
            ),
            label = label,
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (isPassword) KeyboardType.Password else KeyboardType.Text,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onAccepted() }),
            leadingIcon = if (leadingIcon.isEmpty()) null else {
                {
                    Box(Modifier.padding(start = 12.dp, end = 12.dp)) {
                        Glyph(
                            leadingIcon,
                            size = 24.dp,
                            color = if (enabled) scheme.onSurface else scheme.disabledOnSecondaryVariant,
                        )
                    }
                }
            },
            trailingIcon = if (action.isEmpty() && !showPaste) null else {
                {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
                        if (showPaste) {
                            GlyphIconButton(
                                icon = "content_paste",
                                onClick = { pasteFromClipboard(replaceAll = true) },
                                enabled = enabled,
                                width = 34.dp,
                                height = 34.dp,
                                iconSize = 18.dp,
                                contentColor = scheme.onSurfaceVariantSummary,
                            )
                        }
                        if (action.isNotEmpty()) {
                            GlyphIconButton(
                                icon = when (action) {
                                    "password" -> if (passwordVisible) "visibility_off" else "visibility"
                                    "error" -> "error"
                                    else -> "close"
                                },
                                onClick = {
                                    when (action) {
                                        "password" -> passwordVisible = !passwordVisible
                                        "clear" -> onValueChange("")
                                    }
                                },
                                enabled = enabled && action != "error",
                                width = 36.dp,
                                height = 36.dp,
                                iconSize = 20.dp,
                                contentColor = when {
                                    action == "error" -> scheme.error
                                    enabled -> scheme.onSurface
                                    else -> scheme.disabledOnSecondaryVariant
                                },
                            )
                        }
                    }
                }
            },
            visualTransformation = if (isPassword && !passwordVisible) PasswordVisualTransformation() else VisualTransformation.None,
            interactionSource = source,
        )
        if (error) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                errorText,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                style = TextStyle(fontFamily = LocalUiFontFamily.current, fontSize = 14.sp, color = scheme.error),
            )
        }
    }
}
