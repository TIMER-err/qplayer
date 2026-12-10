package dev.t1m3.qplayer.app.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import dev.t1m3.qplayer.app.components.hyperPressScale
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * One sidebar destination (`SidebarItem.qml`): icon + label pill, 44 dp tall; an
 * icon-only 56 dp pill on the narrow rail. Selection uses the soft accent wash with
 * accent content; [pillDrawnByParent] leaves the selected wash to the rail's shared pill.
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
) {
    val colors = Ui.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val pillColor by animateColorAsState(
        when {
            selected -> if (pillDrawnByParent) Color.Transparent else colors.accentSoft
            pressed -> colors.surfacePressed
            hovered -> colors.surfaceHover
            else -> Color.Transparent
        },
        Ui.springSnappy(),
    )
    val pressScale by animateFloatAsState(
        if (pressed) 0.90f else 1f,
        if (pressed) Ui.springSnappy(visibilityThreshold = 0.001f) else Ui.springBouncy(visibilityThreshold = 0.001f),
    )
    val glyphColor by animateColorAsState(
        if (selected) colors.accent else colors.textSecondary,
        Ui.springSnappy(),
    )
    val labelColor by animateColorAsState(
        if (selected) colors.accent else colors.textPrimary,
        Ui.springSnappy(),
    )

    BoxWithConstraints(modifier.fillMaxWidth().height(44.dp)) {
        val pillWidth = if (expanded) maxWidth - 24.dp else 56.dp
        val pillX = if (expanded) 12.dp else (maxWidth - pillWidth) / 2
        Box(
            Modifier.offset(x = pillX, y = 2.dp)
                .size(pillWidth.coerceAtLeast(0.dp), 40.dp)
                .hyperPressScale(interaction, pressedScale = 0.96f, bouncy = true)
                .clip(RoundedCornerShape(Ui.radiusMd))
                .background(pillColor)
                .hoverable(interaction)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        ) {
            Glyph(
                name = icon,
                color = glyphColor,
                modifier = Modifier
                    .align(if (expanded) Alignment.CenterStart else Alignment.Center)
                    .offset(x = if (expanded) 14.dp else 0.dp)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    },
            )
            if (expanded) {
                BasicText(
                    text = text,
                    modifier = Modifier.align(Alignment.CenterStart).offset(x = 48.dp)
                        .width((pillWidth - 60.dp).coerceAtLeast(0.dp)),
                    style = uiText(Ui.textBody, bold = selected, color = labelColor),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                )
            }
        }
    }
}
