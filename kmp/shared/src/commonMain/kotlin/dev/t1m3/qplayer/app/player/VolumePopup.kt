package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/** The volume glyph for an app volume 0..100, shared by the MiniPlayer buttons and the popup. */
internal fun volumeIcon(volume: Int): String = when {
    volume == 0 -> "volume_off"
    volume < 50 -> "volume_down"
    else -> "volume_up"
}

/** Fills the window from its origin: the popup lays out its own dismiss layer and card. */
private object WindowOriginProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset.Zero
}

/**
 * Desktop volume popup (`VolumePopup.qml`): a full-window dismiss layer and a 64 dp
 * card centred 12 dp above [anchorCenterX], clamped 16 dp from the window edges.
 * The popup is focusable, so Esc / back dismiss it through [onDismiss].
 *
 * @param anchorCenterX horizontal centre of the button that opened it, window px
 * @param barTop top of the MiniPlayer, window px; the card sits 12 dp above it
 */
@Composable
fun VolumePopup(
    bridge: PlayerBridge,
    open: Boolean,
    anchorCenterX: Float,
    barTop: Float,
    onDismiss: () -> Unit,
) {
    val settings by bridge.settings.state.collectAsState()
    val volume = settings.appVolume
    var previousVolume by remember { mutableIntStateOf(if (volume > 0) volume else 80) }
    LaunchedEffect(volume) { if (volume > 0) previousVolume = volume }

    val scale = remember { Animatable(0.8f) }
    val alpha = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) {
            if (!shown) {
                scale.snapTo(0.8f)
                alpha.snapTo(0f)
            }
            shown = true
            coroutineScope {
                launch { scale.animateTo(1f, tween(Ui.motionBase, easing = Ui.easeEnter)) }
                launch { alpha.animateTo(1f, tween(Ui.motionFast, easing = Ui.easeEnter)) }
            }
        } else if (shown) {
            coroutineScope {
                launch { scale.animateTo(0.8f, tween(Ui.motionFast, easing = Ui.easeLeave)) }
                launch { alpha.animateTo(0f, tween(Ui.motionFast, easing = Ui.easeLeave)) }
            }
            shown = false
        }
    }
    if (!shown && !open) return

    var sliderValue by remember { mutableFloatStateOf(volume.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    // Seed on open, then follow the persisted value whenever the thumb is not held.
    LaunchedEffect(open) { if (open) sliderValue = volume.toFloat() }
    LaunchedEffect(volume) { if (!dragging) sliderValue = volume.toFloat() }

    Popup(
        popupPositionProvider = WindowOriginProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val density = LocalDensity.current
        val window = LocalWindowInfo.current.containerSize
        val windowW = with(density) { window.width.toDp() }
        val windowH = with(density) { window.height.toDp() }
        val cardW = (windowW - 32.dp).coerceIn(0.dp, 280.dp)
        val cardH = 64.dp
        val targetX = with(density) { anchorCenterX.toDp() }
        val targetY = with(density) { barTop.toDp() }
        val x = (targetX - cardW / 2).coerceAtMost(windowW - cardW - 16.dp).coerceAtLeast(16.dp)
        val y = (targetY - cardH - 12.dp).coerceAtMost(windowH - cardH - 16.dp).coerceAtLeast(16.dp)
        Box(
            Modifier.size(windowW, windowH).pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    onDismiss()
                }
            },
        ) {
            val shape = RoundedCornerShape(Ui.radiusLg)
            Box(
                Modifier
                    .offset(x, y)
                    .size(cardW, cardH)
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                        this.alpha = alpha.value
                    }
                    .background(MiuixTheme.colorScheme.surfaceContainerHigh, shape)
                    .border(1.dp, Ui.colors.hairline, shape)
                    // The card swallows presses so they never reach the dismiss layer.
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false).consume()
                        }
                    },
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(Ui.space2))
                    GlyphIconButton(
                        icon = volumeIcon(volume),
                        onClick = {
                            if (volume > 0) {
                                previousVolume = volume
                                bridge.settings.setAppVolume(0)
                            } else {
                                bridge.settings.setAppVolume(previousVolume)
                            }
                        },
                        contentColor = if (volume == 0) Ui.colors.textTertiary else Ui.colors.accent,
                    )
                    Slider(
                        value = sliderValue,
                        onValueChange = {
                            dragging = true
                            val stepped = it.roundToInt().toFloat()
                            if (stepped != sliderValue) {
                                sliderValue = stepped
                                bridge.playback.setVolume(stepped / 100f)
                            }
                        },
                        onValueChangeFinished = {
                            dragging = false
                            bridge.settings.setAppVolume(sliderValue.roundToInt())
                        },
                        valueRange = 0f..100f,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    BasicText(
                        text = "${sliderValue.roundToInt()}%",
                        style = uiText(Ui.textCallout, bold = true, color = Ui.colors.textSecondary)
                            .copy(textAlign = TextAlign.End),
                        modifier = Modifier.width(40.dp),
                    )
                    Spacer(Modifier.width(Ui.space4))
                }
            }
        }
    }
}
