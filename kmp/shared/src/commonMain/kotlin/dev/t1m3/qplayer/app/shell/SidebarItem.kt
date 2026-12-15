package dev.t1m3.qplayer.app.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

internal fun sidebarSelectedFill(dark: Boolean): Color =
    if (dark) Color(0xFF34332E) else Color(0xFFDBDBD9)

/**
 * One sidebar destination: rounded pill (42 dp tall, full capsule radius).
 * Selected state uses a neutral soft gray capsule with dark/primary foreground,
 * matching the Claude sidebar geometry; smoothly adapts as the rail expands/collapses.
 */
@Composable
fun SidebarItem(
    icon: String,
    text: String,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pillDrawnByParent: Boolean = false,
    monochrome: Boolean = false,
    expandProgress: Float = if (expanded) 1f else 0f,
) {
    val colors = Ui.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val selectedFill = if (monochrome) sidebarSelectedFill(colors.dark) else colors.accentSoft
    val pillColor by animateColorAsState(
        when {
            selected -> if (pillDrawnByParent) Color.Transparent else selectedFill
            pressed -> colors.surfacePressed
            hovered -> colors.surfaceHover
            else -> Color.Transparent
        },
        tween(90, easing = Ui.easeEnter),
    )
    // Press feedback is immediate or it reads as lag: 90 ms, decelerating.
    val pressScale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(90, easing = Ui.easeEnter))
    val glyphColor by animateColorAsState(
        when {
            selected && monochrome -> colors.textPrimary
            selected -> colors.accent
            else -> colors.textSecondary
        },
        tween(90, easing = Ui.easeEnter),
    )
    val labelColor by animateColorAsState(
        when {
            selected && monochrome -> colors.textPrimary
            selected -> colors.accent
            else -> colors.textPrimary
        },
        tween(90, easing = Ui.easeEnter),
    )

    BoxWithConstraints(modifier.fillMaxWidth().height(46.dp)) {
        val t = expandProgress.coerceIn(0f, 1f)
        val collapsedPillW = 46.dp
        val expandedPillW = (maxWidth - 24.dp).coerceAtLeast(collapsedPillW)
        val pillWidth = collapsedPillW + (expandedPillW - collapsedPillW) * t
        val collapsedPillX = (maxWidth - collapsedPillW) / 2
        val pillX = collapsedPillX + (12.dp - collapsedPillX) * t
        val collapsedIconX = (collapsedPillW - Ui.iconSize) / 2
        val iconX = collapsedIconX + (15.dp - collapsedIconX) * t
        val labelAlpha = ((t - 0.25f) / 0.65f).coerceIn(0f, 1f)

        Box(
            Modifier.offset(x = pillX, y = 2.dp)
                .size(pillWidth.coerceAtLeast(0.dp), 42.dp)
                .clip(CircleShape)
                .background(pillColor)
                .hoverable(interaction)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        ) {
            Glyph(
                name = icon,
                color = glyphColor,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = iconX)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    },
            )
            if (labelAlpha > 0.01f && pillWidth > 72.dp) {
                BasicText(
                    text = text,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = 50.dp)
                        .width((pillWidth - 64.dp).coerceAtLeast(0.dp))
                        .graphicsLayer { alpha = labelAlpha },
                    style = uiText(Ui.textBody, bold = selected, color = labelColor),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                )
            }
        }
    }
}
