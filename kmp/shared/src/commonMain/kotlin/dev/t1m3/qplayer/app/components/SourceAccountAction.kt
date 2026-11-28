package dev.t1m3.qplayer.app.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The QML `SourceAccountAction`, one action line of the source account sheet (re-login,
 * sign out): a hover / press pill inset 2 dp top and bottom (radius 14, 140 ms), the
 * [icon] glyph at x 16 (danger or secondary) and the `textHeadline` label 14 dp after it
 * (danger or primary). The caller sizes it (the sheet uses its row height). Tap → [onClick].
 */
@Composable
fun SourceAccountAction(
    icon: String,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val pill by animateColorAsState(
        when {
            pressed -> colors.surfacePressed
            hovered -> colors.surfaceHover
            else -> Color.Transparent
        },
        tween(Ui.motionFast, easing = Ui.easeEnter),
        label = "accountActionPill",
    )
    Box(
        modifier
            .fillMaxWidth()
            .hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, indication = null, onClick = onClick),
    ) {
        Box(Modifier.fillMaxSize().padding(vertical = 2.dp).background(pill, RoundedCornerShape(Ui.radiusMd)))
        Row(Modifier.fillMaxSize().padding(horizontal = Ui.space4), verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, color = if (danger) colors.danger else colors.textSecondary)
            Spacer(Modifier.width(14.dp))
            BasicText(
                text,
                Modifier.weight(1f),
                style = uiText(Ui.textHeadline, color = if (danger) colors.danger else colors.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
