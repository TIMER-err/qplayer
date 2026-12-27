package dev.t1m3.qplayer.app.pages.root

import dev.t1m3.qplayer.app.components.textInputFocus
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.LocalUiFontFamily
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RootTab
import dev.t1m3.qplayer.app.shell.ShellNavigator
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max as fmax

/**
 * QML `page.visible` for a root tab: the shell keeps built root pages composed and only
 * shows the current one. A host that is not the shell navigator counts as visible.
 */
internal fun rootTabVisible(host: PageHost, tab: RootTab): Boolean {
    val nav = host as? ShellNavigator ?: return true
    return nav.page == nav.rootTabs.indexOf(tab)
}

/** Shared card-grid geometry of Home and Search (`minTile` 176, `cols ≥ 2`). */
internal class CardGrid(contentWidth: Dp, compact: Boolean, minTile: Dp = 176.dp) {
    val colGap: Dp = if (compact) Ui.space3 else Ui.space4
    val cols: Int = fmax(2, floor((contentWidth + colGap) / (minTile + colGap)).toInt())
    val tile: Dp = max(0.dp, (contentWidth - colGap * (cols - 1)) / cols)
    val cardH: Dp = tile + fmax(52, kotlin.math.round(72 * tile.value / 200).toInt()).dp
    val stride: Dp = cardH + Ui.space5

    fun rows(count: Int): Int = ceil(count / cols.toDouble()).toInt()
}

/** `contentY > 1` of a lazy list (the pinned-header hairline). */
internal fun LazyListState.scrolledPastTop(): Boolean =
    firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 1

/** The pulsing skeleton opacity: `0.55 + 0.45·|1 − phase|`, phase 0→2 over 1600 ms, looping. */
@Composable
internal fun skeletonAlpha(): Float {
    val transition = rememberInfiniteTransition()
    val phase by transition.animateFloat(
        0f, 2f,
        infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
    )
    return 0.55f + 0.45f * abs(1f - phase)
}

/** Width of [text] in the UI font. */
@Composable
internal fun textWidth(text: String, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val family = LocalUiFontFamily.current
    val density = LocalDensity.current
    return remember(text, style, family, density) {
        with(density) { measurer.measure(text, style.copy(fontFamily = family)).size.width.toDp() }
    }
}

/**
 * The pill chip of LocalPage's sort/group rows and LibraryPage's tab row: `accentSoft`
 * when active, `surfacePressed` on hover, else `surfaceSunken` (140 ms OutCubic). The width
 * is measured in the bold face, so selecting never changes it.
 */
@Composable
internal fun ChoiceChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    height: Dp,
    hPad: Dp,
    minWidth: Dp,
    modifier: Modifier = Modifier,
    trailingGlyph: String? = null,
    count: Int = 0,
) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val fill by animateColorAsState(
        when {
            active -> colors.accentSoft
            hovered -> colors.surfacePressed
            else -> colors.surfaceSunken
        },
        tween(Ui.motionFast, easing = Ui.easeEnter),
    )
    val boldWidth = textWidth(label, uiText(Ui.textCallout, bold = true))
    val countText = count.toString()
    val countWidth = if (count > 0) textWidth(countText, uiText(Ui.textCaption)) + 6.dp else 0.dp
    val arrowWidth = if (trailingGlyph != null) 18.dp else 0.dp
    val width = max(minWidth, boldWidth + countWidth + hPad * 2 + arrowWidth)
    val shape = RoundedCornerShape(height / 2)
    Box(
        modifier
            .width(width)
            .height(height)
            .background(fill, shape)
            .hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, indication = null, onClick = onClick),
    ) {
        Box(Modifier.padding(start = hPad).width(boldWidth).align(Alignment.CenterStart), contentAlignment = Alignment.Center) {
            BasicText(
                label,
                style = uiText(Ui.textCallout, bold = active, color = if (active) colors.accent else colors.textPrimary),
                maxLines = 1,
            )
        }
        if (count > 0) {
            BasicText(
                countText,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = hPad + boldWidth + 6.dp),
                style = uiText(Ui.textCaption, color = if (active) colors.accent.copy(alpha = 0.75f) else colors.textTertiary),
                maxLines = 1,
            )
        }
        if (trailingGlyph != null) {
            Glyph(
                trailingGlyph,
                Modifier.align(Alignment.CenterEnd).padding(end = hPad - 2.dp),
                size = 16.dp,
                color = colors.accent,
            )
        }
    }
}

/**
 * The miuix `TextField` as the root pages configured it. [outlined] is the QML `type:
 * "outlined"` (a 1 dp outline while unfocused); [onAccepted] runs on Enter.
 */
@Composable
internal fun PageTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: String? = null,
    outlined: Boolean = false,
    cornerRadius: Dp = TextFieldDefaults.CornerRadius,
    backgroundColor: Color = Color.Unspecified,
    labelColor: Color = Color.Unspecified,
    onAccepted: () -> Unit = {},
) {
    val scheme = MiuixTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val base = TextFieldDefaults.textFieldColors()
    val colors = base.copy(
        backgroundColor = if (backgroundColor == Color.Unspecified) base.backgroundColor else backgroundColor,
        labelColor = if (labelColor == Color.Unspecified) base.labelColor else labelColor,
    )
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .textInputFocus()
            .fillMaxWidth()
            .then(
                if (outlined && !focused) Modifier.border(1.dp, scheme.outline, RoundedCornerShape(cornerRadius))
                else Modifier,
            ),
        colors = colors,
        cornerRadius = cornerRadius,
        label = label,
        useLabelAsPlaceholder = !outlined,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onAccepted() }, onSearch = { onAccepted() }, onGo = { onAccepted() }),
        leadingIcon = leadingIcon?.let { icon ->
            {
                Row {
                    Spacer(Modifier.width(12.dp))
                    Glyph(icon, size = 24.dp, color = Ui.colors.textSecondary)
                    Spacer(Modifier.width(8.dp))
                }
            }
        },
        interactionSource = source,
    )
}
