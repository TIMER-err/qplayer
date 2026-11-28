package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The QML `EmptyState`: fills its parent and centres a block min(360, width − 48) wide:
 * a 64 dp `accentSoft` badge (radius 20) with a faint 1 dp outer ring 6 dp out and the
 * [icon] (30, accent); the bold [title] 20 below; the secondary [message] 8 below that;
 * and, when [actionText] is set, a filled pill [MiuixButton] 24 below with [actionIcon].
 * Empty title/message are skipped. A block taller than the parent sticks to the top.
 */
@Composable
fun EmptyState(
    icon: String,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    actionIcon: String? = null,
    onAction: () -> Unit = {},
) {
    val colors = Ui.colors
    Layout(
        modifier = modifier.fillMaxSize(),
        content = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val ringColor = colors.accentAlpha(if (colors.dark) 0.22f else 0.14f)
                Box(
                    Modifier
                        .size(64.dp)
                        .drawBehind {
                            val out = 6.dp.toPx()
                            val stroke = 1.dp.toPx()
                            drawRoundRect(
                                ringColor,
                                topLeft = Offset(-out + stroke / 2, -out + stroke / 2),
                                size = Size(size.width + 2 * out - stroke, size.height + 2 * out - stroke),
                                cornerRadius = CornerRadius((Ui.radiusLg + 6.dp).toPx() - stroke / 2),
                                style = Stroke(stroke),
                            )
                        }
                        .background(colors.accentSoft, RoundedCornerShape(Ui.radiusLg)),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(icon, size = 30.dp, color = colors.accent)
                }
                if (title.isNotEmpty()) {
                    Spacer(Modifier.height(Ui.space5))
                    BasicText(
                        title,
                        style = uiText(Ui.textTitle2, bold = true, color = colors.textPrimary)
                            .copy(textAlign = TextAlign.Center),
                    )
                }
                if (message.isNotEmpty()) {
                    Spacer(Modifier.height(Ui.space2))
                    BasicText(
                        message,
                        style = uiText(Ui.textCallout, color = colors.textSecondary).copy(textAlign = TextAlign.Center),
                    )
                }
                if (!actionText.isNullOrEmpty()) {
                    Spacer(Modifier.height(Ui.space6))
                    MiuixButton(
                        text = actionText,
                        onClick = onAction,
                        icon = actionIcon.orEmpty(),
                        type = ButtonType.Filled,
                        cornerRadius = Ui.radiusFull,
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val copyW = minOf(360.dp.roundToPx(), w - 2 * Ui.space6.roundToPx()).coerceAtLeast(0)
        val p = measurables.first().measure(constraints.copy(minWidth = copyW, maxWidth = copyW, minHeight = 0))
        val h = if (constraints.hasBoundedHeight) constraints.maxHeight else p.height
        layout(w, h) {
            p.place((w - p.width) / 2, ((h - p.height) / 2).coerceAtLeast(0))
        }
    }
}
