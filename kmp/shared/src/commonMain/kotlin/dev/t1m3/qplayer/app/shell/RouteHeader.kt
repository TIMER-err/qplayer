package dev.t1m3.qplayer.app.shell

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText

/**
 * The header of every drill-in route (`RouteHeader.qml`), 64 dp: a Back button, a
 * title that can fade in once the page's hero has scrolled away, right-aligned actions.
 *
 * @param titleOpacity 0..1; detail pages bind it to their scroll position.
 * @param elevated draw the background and bottom hairline once content scrolls under.
 */
@Composable
fun RouteHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    titleOpacity: Float = 1f,
    elevated: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = Ui.colors
    val backgroundAlpha by animateFloatAsState(if (elevated) 1f else 0f, tween(140, easing = Ui.easeEnter))
    BoxWithConstraints(modifier.fillMaxWidth().height(Ui.headerHeight)) {
        // The 22 dp glyph is inset 9 dp in the 40 dp button: align the glyph, not the
        // button box, with the page gutter used by the content below.
        val edge = max(4.dp, Ui.gutter(maxWidth) - 9.dp)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = backgroundAlpha }.background(colors.background))
        if (elevated) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(colors.hairline))
        }
        Row(
            Modifier.fillMaxSize().padding(start = edge, end = edge),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphIconButton(icon = "arrow_back", onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f).padding(end = 12.dp)) {
                if (titleOpacity > 0.01f) {
                    BasicText(
                        text = title,
                        modifier = Modifier.graphicsLayer { alpha = titleOpacity },
                        style = uiText(Ui.textTitle2, bold = true, color = colors.textPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                    )
                }
            }
            Row(
                Modifier.height(Ui.iconButton),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}
