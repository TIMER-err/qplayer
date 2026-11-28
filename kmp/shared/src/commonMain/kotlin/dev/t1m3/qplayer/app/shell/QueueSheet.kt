package dev.t1m3.qplayer.app.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.pages.QueuePage

/**
 * The play queue as a bottom sheet (`QueueSheet.qml`), not a route: it slides up over
 * whatever page is showing and closing returns to it untouched. Docked to the page
 * pane right of the rail; the rail and the top inset (title bar / status bar) stay
 * uncovered and usable.
 *
 * @param contentLeft left edge of the page pane (right of the rail)
 */
@Composable
fun QueueSheet(
    host: PageHost,
    open: Boolean,
    contentLeft: Dp,
    topInset: Dp,
    rightInset: Dp,
    bottomInset: Dp,
    onDismissRequest: () -> Unit,
) {
    // 0 closed .. 1 open: the panel's y and the scrim's alpha ride this one value.
    val k = remember { Animatable(0f) }
    LaunchedEffect(open) {
        if (open) {
            k.animateTo(1f, tween(Ui.motionSlow, easing = Ui.easeEnter))
        } else {
            k.animateTo(0f, tween(Ui.motionBase, easing = Ui.easeLeave))
        }
    }
    val active = open || k.value > 0.001f
    if (!active) return

    val sheetHost = remember(host, onDismissRequest, bottomInset) {
        QueueSheetHost(host, bottomInset, onDismissRequest)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val paneWidth = max(0.dp, maxWidth - contentLeft - rightInset)
        val paneHeight = max(0.dp, maxHeight - topInset)
        val panelHeight = min(paneHeight - 24.dp, max(320.dp, maxHeight * 0.86f))
        Box(
            Modifier.offset(x = contentLeft, y = topInset).size(paneWidth, paneHeight)
                .graphicsLayer { alpha = 0.45f * k.value }
                .background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    onDismissRequest()
                },
        )
        Box(
            Modifier
                .offset(x = contentLeft)
                .graphicsLayer { translationY = maxHeight.toPx() - panelHeight.toPx() * k.value }
                .size(paneWidth, max(0.dp, panelHeight))
                // Docked to the bottom edge, so only the top corners round.
                .clip(RoundedCornerShape(topStart = Ui.radiusXl, topEnd = Ui.radiusXl))
                .background(Ui.colors.background)
                .swallowInput(),
        ) {
            QueuePage(sheetHost)
        }
    }
}

/**
 * The shell's [PageHost] as the queue page sees it inside the sheet: Back dismisses
 * the sheet and the trailing padding is the system inset (`bottomContentInset:
 * settings.bottomInset`), because no MiniPlayer floats over the sheet.
 */
private class QueueSheetHost(
    private val base: PageHost,
    override val bottomContentInset: Dp,
    private val dismiss: () -> Unit,
) : PageHost by base {

    override fun popPage() = dismiss()
}
