package dev.t1m3.qplayer.app.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonColors
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** QML miuix `Button.type`. */
enum class ButtonType { Filled, FilledTonal, Elevated, Outlined, Text;

    companion object {
        /** The QML type string ("filled", "filledTonal", "elevated", "outlined", "text"); unknown → Filled. */
        fun of(name: String?): ButtonType = when (name) {
            "filledTonal" -> FilledTonal
            "elevated" -> Elevated
            "outlined" -> Outlined
            "text" -> Text
            else -> Filled
        }
    }
}

/**
 * The QML miuix `Button` on top of the Compose miuix [Button]: at least 58×40, padding
 * 16 (12 for text) × 13, an optional 18 dp Material Symbol [icon] 8 dp before the 17 sp
 * label (weight 57 ≈ Medium), container/content colours by [type] as the QML computed them
 * (outlined adds a 1 dp outline). [contentColor] overrides the label/icon colour.
 */
@Composable
fun MiuixButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String = "",
    type: ButtonType = ButtonType.Filled,
    enabled: Boolean = true,
    cornerRadius: Dp = 16.dp,
    contentColor: Color = Color.Unspecified,
    interactionSource: MutableInteractionSource? = null,
) {
    val c = MiuixTheme.colorScheme
    val containerTarget = if (!enabled) when (type) {
        ButtonType.Filled -> c.disabledPrimaryButton
        ButtonType.Text, ButtonType.Outlined -> Color.Transparent
        else -> c.disabledSecondaryVariant
    } else when (type) {
        ButtonType.Elevated -> c.surfaceContainer
        ButtonType.Filled -> c.primary
        ButtonType.FilledTonal -> c.secondaryVariant
        ButtonType.Outlined, ButtonType.Text -> Color.Transparent
    }
    val contentTarget = contentColor.takeOrElse {
        if (!enabled) {
            if (type == ButtonType.Filled) c.disabledOnPrimaryButton else c.disabledOnSecondaryVariant
        } else when (type) {
            ButtonType.Elevated, ButtonType.Outlined -> c.primary
            ButtonType.Filled -> c.onPrimary
            ButtonType.FilledTonal, ButtonType.Text -> c.onSecondaryVariant
        }
    }
    val container by animateColorAsState(containerTarget, Ui.springSnappy(), label = "miuixBtnBg")
    val content by animateColorAsState(contentTarget, Ui.springSnappy(), label = "miuixBtnFg")
    val colors = ButtonColors(container, container, content, content)
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(cornerRadius)
    Button(
        onClick = onClick,
        modifier = modifier
            .hyperPressScale(source, enabled = enabled, pressedScale = 0.94f, bouncy = true)
            .then(
                if (type == ButtonType.Outlined) {
                    Modifier.border(1.dp, if (enabled) c.outline else c.disabledSecondaryVariant, shape)
                } else Modifier,
            )
            .stateLayer(source, c.onBackground, shape, enabled),
        enabled = enabled,
        cornerRadius = cornerRadius,
        minWidth = 58.dp,
        minHeight = 40.dp,
        colors = colors,
        insideMargin = PaddingValues(horizontal = if (type == ButtonType.Text) 12.dp else 16.dp, vertical = 13.dp),
        interactionSource = source,
        indication = null,
    ) {
        if (icon.isNotEmpty()) {
            Glyph(icon, size = 18.dp, color = content)
            Spacer(Modifier.width(8.dp))
        }
        BasicText(
            text,
            style = uiText(17.sp, color = content).copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
