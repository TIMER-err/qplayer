package dev.t1m3.qplayer.app.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** How long a notice stays before it fades out (`NoticeStack.timeout`). */
private const val NOTICE_TIMEOUT_MS = 3200L

/**
 * Transient notices (`NoticeStack.qml`): three fixed slots stacked upward. A notice
 * keeps its slot until it has faded out, so nothing reflows mid-fade; a new notice
 * takes the lowest free slot, or reuses the bottom one when all three are busy.
 */
@Stable
class NoticeStackState {
    internal val slots = List(3) { NoticeSlot() }

    fun show(message: String) {
        if (message.isEmpty()) return
        val slot = slots.firstOrNull { !it.occupied } ?: slots[0]
        slot.occupied = true
        slot.text = message
        slot.postedAt = TimeSource.Monotonic.markNow()
        slot.showSerial++
    }
}

@Stable
internal class NoticeSlot {
    var text by mutableStateOf("")
    var occupied by mutableStateOf(false)
    var visible by mutableStateOf(false)
    var showSerial by mutableIntStateOf(0)

    // A stack is composed only while its page is on screen (the main stack while the
    // lyric page is closed, the lyric stack while it is open), so a card re-enters
    // composition with an old serial. Each notice plays once, and its timeout runs from
    // when it was posted, as the QML timers did whether or not the stack was visible.
    var playedSerial = 0
    var postedAt: TimeMark = TimeSource.Monotonic.markNow()
    val dismissRequests = MutableStateFlow(0)
    val opacity = Animatable(0f)
    val offsetY = Animatable(12f)
    val scale = Animatable(0.94f)
}

@Composable
fun rememberNoticeStackState(): NoticeStackState = remember { NoticeStackState() }

/**
 * The notice slots, anchored to the bottom of [modifier]'s box with 16 dp side margins
 * and [bottomInset] below the lowest slot.
 */
@Composable
fun NoticeStack(state: NoticeStackState, modifier: Modifier = Modifier, bottomInset: Dp = 24.dp) {
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = bottomInset),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (i in state.slots.indices.reversed()) NoticeCard(state.slots[i])
        }
    }
}

/** One slot (`NoticeCard.qml`): an inverse-surface pill hugging up to three lines of text. */
@Composable
private fun NoticeCard(slot: NoticeSlot) {
    LaunchedEffect(slot.showSerial) {
        val serial = slot.showSerial
        if (serial == 0 || serial == slot.playedSerial) return@LaunchedEffect
        slot.playedSerial = serial
        val remainingMs = NOTICE_TIMEOUT_MS - slot.postedAt.elapsedNow().inWholeMilliseconds
        try {
            if (remainingMs <= 0L) return@LaunchedEffect
            if (!slot.visible) {
                slot.opacity.snapTo(0f)
                slot.offsetY.snapTo(12f)
                slot.scale.snapTo(0.94f)
                slot.visible = true
            }
            val dismissBase = slot.dismissRequests.value
            coroutineScope {
                launch { slot.opacity.animateTo(1f, tween(Ui.motionFast, easing = Ui.easeEnter)) }
                launch { slot.offsetY.animateTo(0f, tween(Ui.motionSlow, easing = Ui.easeEnter)) }
                launch { slot.scale.animateTo(1f, tween(Ui.motionSlow, easing = Ui.easePop)) }
                withTimeoutOrNull(remainingMs) { slot.dismissRequests.first { it != dismissBase } }
            }
            coroutineScope {
                launch { slot.opacity.animateTo(0f, tween(Ui.motionFast, easing = Ui.easeLeave)) }
                launch { slot.offsetY.animateTo(6f, tween(Ui.motionFast, easing = Ui.easeLeave)) }
            }
        } finally {
            // Done, expired, or the stack left the screen mid-notice: free the slot,
            // unless a newer notice has already taken it over.
            if (slot.showSerial == serial) {
                slot.occupied = false
                slot.visible = false
            }
        }
    }

    val colors = Ui.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val textMax = (min(440.dp, maxWidth) - 40.dp).coerceAtLeast(0.dp)
        Box(
            Modifier.align(Alignment.TopCenter)
                .graphicsLayer {
                    alpha = if (slot.visible) slot.opacity.value else 0f
                    translationY = slot.offsetY.value * density
                    scaleX = slot.scale.value
                    scaleY = slot.scale.value
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .heightIn(min = 44.dp)
                // Radius min(22, h / 2): a capsule for one line, 22 dp corners when taller.
                .clip(RoundedCornerShape(22.dp))
                .background(colors.inverseSurface)
                .then(
                    if (slot.occupied) {
                        Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { slot.dismissRequests.value++ }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = slot.text,
                modifier = Modifier.widthIn(max = textMax),
                style = uiText(Ui.textCallout, color = colors.inverseOnSurface).copy(textAlign = TextAlign.Center),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
