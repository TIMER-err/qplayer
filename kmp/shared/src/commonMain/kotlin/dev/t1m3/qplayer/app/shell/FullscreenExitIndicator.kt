package dev.t1m3.qplayer.app.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** How long entering fullscreen shows the hint (`_entryHint`). */
private const val ENTRY_HINT_MS = 2400L

/**
 * The desktop hold-to-exit-fullscreen hint (`FullscreenExitIndicator.qml`), 128 dp tall:
 * shown for a moment on entering fullscreen and while Esc is held, with the hold
 * progress ringing the badge. It fades out cleanly when released.
 */
@Composable
fun FullscreenExitIndicator(
    bridge: PlayerBridge,
    fullscreen: Boolean,
    holding: Boolean,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    var entryHint by remember { mutableStateOf(false) }
    var entrySerial by remember { mutableStateOf(0) }
    var visible by remember { mutableStateOf(false) }
    val opacity = remember { Animatable(0f) }
    val scale = remember { Animatable(0.9f) }

    // Entering fullscreen (also when already fullscreen at start) starts the timed hint.
    LaunchedEffect(fullscreen) {
        if (fullscreen) {
            entryHint = true
            entrySerial++
        } else {
            entryHint = false
        }
    }
    LaunchedEffect(holding) {
        if (holding) entryHint = false
    }
    LaunchedEffect(entrySerial) {
        if (entrySerial == 0) return@LaunchedEffect
        delay(ENTRY_HINT_MS)
        entryHint = false
    }

    val shouldShow = holding || entryHint
    LaunchedEffect(shouldShow) {
        if (shouldShow) {
            if (!visible) {
                opacity.snapTo(0f)
                scale.snapTo(0.9f)
                visible = true
            }
            coroutineScope {
                launch { opacity.animateTo(1f, tween(Ui.motionFast, easing = Ui.easeEnter)) }
                launch { scale.animateTo(1f, tween(Ui.motionBase, easing = Ui.easePop)) }
            }
        } else if (visible) {
            coroutineScope {
                launch { opacity.animateTo(0f, tween(Ui.motionFast, easing = Ui.easeLeave)) }
                launch { scale.animateTo(0.94f, tween(Ui.motionFast, easing = Ui.easeLeave)) }
            }
            visible = false
        }
    }
    if (!visible) return

    val colors = Ui.colors
    val shape = RoundedCornerShape(Ui.radiusXl)
    val exitHintY by animateDpAsState(if (holding) 73.dp else 84.dp, tween(140, easing = Ui.easeMove))
    val releaseAlpha by animateFloatAsState(if (holding) 1f else 0f, tween(140, easing = Ui.easeEnter))
    Box(
        modifier
            .graphicsLayer {
                alpha = opacity.value
                scaleX = scale.value
                scaleY = scale.value
            }
            .shadow(6.dp, shape)
            .background(MiuixTheme.colorScheme.surfaceContainerHigh, shape)
            .border(1.dp, colors.hairline, shape),
    ) {
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = 14.dp).size(52.dp)
                .background(colors.accentSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph("fullscreen_exit", size = 24.dp, color = colors.accent)
        }
        CircularProgressIndicator(
            progress = progress.coerceIn(0f, 1f),
            modifier = Modifier.align(Alignment.TopCenter).offset(y = 12.dp),
            strokeWidth = 4.dp,
            size = 56.dp,
        )
        BasicText(
            text = bridge.text("fullscreen.exitHint"),
            modifier = Modifier.offset(y = exitHintY).fillMaxWidth().height(24.dp).padding(horizontal = 16.dp)
                .wrapContentHeight(Alignment.CenterVertically),
            style = uiText(Ui.textHeadline, bold = true, color = colors.textPrimary).copy(textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BasicText(
            text = bridge.text("fullscreen.releaseHint"),
            modifier = Modifier.offset(y = 98.dp).fillMaxWidth().height(18.dp).padding(horizontal = 16.dp)
                .graphicsLayer { alpha = releaseAlpha }
                .wrapContentHeight(Alignment.CenterVertically),
            style = uiText(Ui.textCaption, color = colors.textSecondary).copy(textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
