package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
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
internal fun DialogTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    leadingIcon: String = "",
    outlined: Boolean = false,
    isPassword: Boolean = false,
    errorText: String = "",
    enabled: Boolean = true,
    onAccepted: () -> Unit = {},
) {
    val scheme = MiuixTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var passwordVisible by remember { mutableStateOf(false) }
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
    Column(modifier.fillMaxWidth()) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .then(border)
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)) {
                        onAccepted()
                        true
                    } else {
                        false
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
            trailingIcon = if (action.isEmpty()) null else {
                {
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
                        modifier = Modifier.padding(end = 4.dp),
                        enabled = enabled && action != "error",
                        contentColor = when {
                            action == "error" -> scheme.error
                            enabled -> scheme.onSurface
                            else -> scheme.disabledOnSecondaryVariant
                        },
                    )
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
