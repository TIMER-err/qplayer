package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The QML `SectionHeader`: 52 dp tall with a [caption], 40 without. The bold
 * `textTitle2` [title] (top 4 with a caption, else centred) and the caption 2 below it in
 * `textCaption` secondary, both one line. An optional trailing [actionText] in
 * `textCallout`, secondary (accent while hovered), centred on the title line, at 0.4
 * opacity when not [actionEnabled]; it sits 12 dp clear of the title.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    actionText: String? = null,
    actionEnabled: Boolean = true,
    onAction: () -> Unit = {},
) {
    val colors = Ui.colors
    val hasCaption = !caption.isNullOrEmpty()
    Box(modifier.fillMaxWidth().height(if (hasCaption) 52.dp else 40.dp)) {
        Column(
            Modifier
                .align(if (hasCaption) Alignment.TopStart else Alignment.CenterStart)
                .padding(top = if (hasCaption) 4.dp else 0.dp)
                .fillMaxWidth(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    title,
                    Modifier.weight(1f),
                    style = uiText(Ui.textTitle2, bold = true, color = colors.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!actionText.isNullOrEmpty()) {
                    Spacer(Modifier.width(12.dp))
                    val source = remember { MutableInteractionSource() }
                    val hovered by source.collectIsHoveredAsState()
                    BasicText(
                        actionText,
                        Modifier
                            .alpha(if (actionEnabled) 1f else 0.4f)
                            .then(
                                if (actionEnabled) {
                                    Modifier
                                        .hoverable(source)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable(source, indication = null, onClick = onAction)
                                } else Modifier,
                            ),
                        style = uiText(
                            Ui.textCallout,
                            color = if (actionEnabled && hovered) colors.accent else colors.textSecondary,
                        ),
                        maxLines = 1,
                    )
                }
            }
            if (hasCaption) {
                Spacer(Modifier.height(2.dp))
                BasicText(
                    caption,
                    Modifier.fillMaxWidth(),
                    style = uiText(Ui.textCaption, color = colors.textSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
