package dev.t1m3.qplayer.app.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Chrome shared by every settings row (`SettingRowFrame.qml`): optional leading glyph,
 * wrapping title and summary, an optional trailing value + indicator, the inset hover pill
 * and the hairline separator. Rows that own a trailing control reserve its width through
 * [controlWidth] and draw the control themselves at `width - 16 - controlWidth`.
 *
 * The frame's height is its implicit height, or the incoming minimum height when a row
 * stretches it (e.g. an inline segmented control); labels centre in that height.
 */
@Composable
fun SettingRowFrame(
    title: String,
    modifier: Modifier = Modifier,
    summary: String = "",
    icon: String = "",
    iconColor: Color = Ui.colors.textSecondary,
    value: String = "",
    valueColor: Color = Ui.colors.textSecondary,
    indicator: String = "",
    indicatorColor: Color = Ui.colors.textTertiary,
    controlWidth: Dp = 0.dp,
    clickable: Boolean = true,
    leadingWidth: Dp = 0.dp,
    rowEnabled: Boolean = true,
    separator: Boolean = false,
    topPadding: Dp = 14.dp,
    bottomPadding: Dp = 14.dp,
    minHeight: Dp = 56.dp,
    onClick: () -> Unit = {},
) {
    val colors = Ui.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = clickable && rowEnabled
    val hoverColor by animateColorAsState(
        when {
            pressed -> colors.surfacePressed
            hovered -> colors.surfaceHover
            else -> colors.surfacePressed.copy(alpha = 0f)
        },
        tween(140, easing = Ui.easeEnter),
    )
    val dimmed = if (rowEnabled) 1f else 0.45f

    Layout(
        content = {
            if (active) {
                Box(Modifier.layoutId(IdHover).background(hoverColor, RoundedCornerShape(Ui.radiusLg - 4.dp)))
            }
            if (separator) Box(Modifier.layoutId(IdSeparator).background(colors.hairline))
            if (icon.isNotEmpty()) {
                Glyph(icon, Modifier.layoutId(IdIcon).alpha(dimmed), color = iconColor)
            }
            BasicText(
                title,
                Modifier.layoutId(IdTitle).alpha(dimmed),
                style = uiText(Ui.textHeadline, color = colors.textPrimary),
            )
            if (summary.isNotEmpty()) {
                BasicText(
                    summary,
                    Modifier.layoutId(IdSummary).alpha(dimmed),
                    style = uiText(Ui.textCallout, color = colors.textSecondary),
                )
            }
            if (value.isNotEmpty()) {
                BasicText(
                    value,
                    Modifier.layoutId(IdValue),
                    style = uiText(Ui.textCallout, color = valueColor),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (indicator.isNotEmpty()) {
                Glyph(indicator, Modifier.layoutId(IdIndicator).alpha(dimmed), size = 20.dp, color = indicatorColor)
            }
        },
        modifier = modifier
            .then(
                if (active) {
                    Modifier
                        .hoverable(interaction)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interaction, indication = null, onClick = onClick)
                } else Modifier,
            ),
    ) { measurables, constraints ->
        fun find(id: String) = measurables.firstOrNull { it.layoutId == id }
        val w = constraints.maxWidth
        val pad = 16.dp.roundToPx()
        val textX = when {
            leadingWidth > 0.dp -> pad + leadingWidth.roundToPx() + 14.dp.roundToPx()
            icon.isNotEmpty() -> pad + Ui.iconSize.roundToPx() + 14.dp.roundToPx()
            else -> pad
        }
        val valueM = find(IdValue)
        val valueW = valueM?.let { min(it.maxIntrinsicWidth(Constraints.Infinity), max(0, (w * 0.38f).toInt())) } ?: 0
        val indW = if (indicator.isNotEmpty()) 20.dp.roundToPx() else 0
        val ctlW = controlWidth.roundToPx()
        val trailing = ctlW + valueW + (if (valueW > 0 && indW > 0) 4.dp.roundToPx() else 0) + indW +
            (if (ctlW > 0 && (valueW > 0 || indW > 0)) 8.dp.roundToPx() else 0)
        val textW = max(0, w - textX - pad - (if (trailing > 0) trailing + pad else 0))
        val fixedText = Constraints(minWidth = textW, maxWidth = textW)
        val titleP = find(IdTitle)!!.measure(fixedText)
        val summaryP = find(IdSummary)?.measure(fixedText)
        val gap3 = 3.dp.roundToPx()
        val labelsH = titleP.height + (summaryP?.let { gap3 + it.height } ?: 0)
        val top = topPadding.roundToPx()
        val bottom = bottomPadding.roundToPx()
        val implicitH = max(minHeight.roundToPx(), labelsH + top + bottom)
        val h = max(implicitH, constraints.minHeight).coerceAtMost(constraints.maxHeight)
        val valueP: Placeable? = valueM?.measure(Constraints(maxWidth = valueW))
        val indP = find(IdIndicator)?.measure(Constraints())
        val iconP = find(IdIcon)?.measure(Constraints())
        val hoverP = find(IdHover)?.measure(
            Constraints.fixed(max(0, w - 8.dp.roundToPx()), max(0, h - 4.dp.roundToPx())),
        )
        val sepP = find(IdSeparator)?.measure(Constraints.fixed(max(0, w - textX - pad), max(1, 1.dp.roundToPx())))
        layout(w, h) {
            hoverP?.place(4.dp.roundToPx(), 2.dp.roundToPx())
            sepP?.place(textX, 0)
            val titleY = max(top.toFloat(), (h - top - bottom - labelsH) / 2f + top).roundToInt()
            iconP?.let {
                val y = if (labelsH <= 48.dp.roundToPx()) titleY + (labelsH - it.height) / 2
                else titleY + (titleP.height - it.height) / 2
                it.place(pad, y)
            }
            titleP.place(textX, titleY)
            summaryP?.place(textX, titleY + titleP.height + gap3)
            valueP?.place(w - pad - indW - (if (indW > 0) 4.dp.roundToPx() else 0) - valueP.width, (h - valueP.height) / 2)
            indP?.place(w - pad - indP.width, (h - indP.height) / 2)
        }
    }
}

private const val IdHover = "hover"
private const val IdSeparator = "separator"
private const val IdIcon = "icon"
private const val IdTitle = "title"
private const val IdSummary = "summary"
private const val IdValue = "value"
private const val IdIndicator = "indicator"
