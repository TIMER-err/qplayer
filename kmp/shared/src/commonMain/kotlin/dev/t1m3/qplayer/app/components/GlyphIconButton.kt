package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.t1m3.qplayer.app.design.Glyph
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** QML miuix `IconButton.type`. */
enum class IconButtonType { Standard, Filled, FilledTonal }

/**
 * The QML miuix `IconButton`: a [width]×[height] (40×40) container with corner radius
 * [cornerRadius] clamped to a circle, a Material Symbols [icon] of [iconSize] (24) centred,
 * and the onBackground state layer (+0.06 hover, +0.10 press, +0.08 focus, 160 ms OutCubic).
 *
 * [containerColor] / [contentColor] left Unspecified take the QML defaults for [type]:
 * standard transparent / onSurface, filled primary / onPrimary, filledTonal
 * secondaryVariant / onSecondaryVariant; disabled content disabledOnSecondaryVariant and a
 * disabledPrimary container for filled types. Return/Space click while focused; a pointer
 * press does not take focus.
 */
@Composable
fun GlyphIconButton(
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    type: IconButtonType = IconButtonType.Standard,
    enabled: Boolean = true,
    width: Dp = 40.dp,
    height: Dp = 40.dp,
    iconSize: Dp = 24.dp,
    cornerRadius: Dp = 40.dp,
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val scheme = MiuixTheme.colorScheme
    val container = containerColor.takeOrElse {
        if (!enabled) {
            if (type != IconButtonType.Standard) scheme.disabledPrimary else Color.Transparent
        } else when (type) {
            IconButtonType.Filled -> scheme.primary
            IconButtonType.FilledTonal -> scheme.secondaryVariant
            IconButtonType.Standard -> Color.Transparent
        }
    }
    val content = contentColor.takeOrElse {
        if (!enabled) scheme.disabledOnSecondaryVariant else when (type) {
            IconButtonType.Filled -> scheme.onPrimary
            IconButtonType.FilledTonal -> scheme.onSecondaryVariant
            IconButtonType.Standard -> scheme.onSurface
        }
    }
    val shape = RoundedCornerShape(min(cornerRadius, min(width, height) / 2))
    Box(
        modifier
            .size(width, height)
            .clip(shape)
            .background(container, shape)
            .stateLayer(source, scheme.onBackground, shape, enabled, durationMs = 160)
            .semantics {
                role = Role.Button
                this.onClick(label = null, action = { if (enabled) onClick(); enabled })
            }
            .onKeyEvent {
                if (enabled && it.type == KeyEventType.KeyUp && (it.key == Key.Enter || it.key == Key.Spacebar)) {
                    onClick(); true
                } else false
            }
            .focusable(enabled, source)
            .rippleGestures(source, enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, size = iconSize, color = content)
    }
}
