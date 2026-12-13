package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.clip
import dev.t1m3.qplayer.app.bridge.PlaybackState
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.components.CoverImage

val LocalMotionArtwork = staticCompositionLocalOf<(@Composable (PlaybackState, Modifier) -> Unit)?> { null }

/** AMLL pause curve: CSS cubic-bezier(0.4, 0.2, 0.1, 1.0). */
private val PauseEasing = CubicBezierEasing(0.4f, 0.2f, 0.1f, 1.0f)

/** AMLL resume curve with overshoot: CSS cubic-bezier(0.3, 0.2, 0.2, 1.4). */
private val ResumeEasing = CubicBezierEasing(0.3f, 0.2f, 0.2f, 1.4f)

/** Cover drop shadow of the lyric page (the QML MultiEffect: #CC000000, blur 0.65 of 48, y 8, opacity 0.46). */
private val CoverShadow = Shadow(
    radius = 31.dp,
    color = Color(0xCC000000),
    offset = DpOffset(0.dp, 8.dp),
    alpha = 0.46f,
)

/**
 * CoverImage with playback motion (`PlaybackCoverImage.qml`).
 *
 * Normal style: pause shrinks the art to 75 % over 600 ms, resume restores it over
 * 500 ms with a small overshoot (AMLL curves). Vinyl style
 * (`lyricCoverStyle == 1`): a black disc with grooves around a circular label that
 * spins 0.6° per 32 ms while [playing] and [animationActive]; no scale change.
 *
 * @param baseScale extra scale from the caller (the lyric page's zoom on the lyrics↔cover switch)
 * @param shadowAlpha opacity of the soft drop shadow; vinyl draws its own
 */
@Composable
internal fun PlaybackCoverImage(
    playback: PlaybackState,
    vinyl: Boolean,
    modifier: Modifier = Modifier,
    lyricMotion: LyricMotion,
    radius: Dp = 8.dp,
    icon: String = "music_note",
    iconSize: Dp = 26.dp,
    fadeIn: Boolean = false,
    animationActive: Boolean = true,
    baseScale: Float = 1f,
    shadowAlpha: () -> Float,
) {
    val source = playback.coverPath.ifEmpty { playback.coverUrl }
    val playing = playback.playing
    val artwork = if (animationActive) LocalMotionArtwork.current else null
    val playbackScale = remember { Animatable(if (vinyl || playing) 1f else 0.75f) }
    LaunchedEffect(playing, vinyl) {
        if (vinyl) {
            playbackScale.snapTo(1f)
        } else {
            playbackScale.animateTo(
                targetValue = if (playing) 1f else 0.75f,
                animationSpec = tween(if (playing) 500 else 600, easing = if (playing) ResumeEasing else PauseEasing),
            )
        }
    }
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(vinyl) { if (!vinyl) rotation = 0f }
    LaunchedEffect(animationActive, vinyl, playing) {
        if (!(animationActive && vinyl && playing)) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            rotation = (rotation + 0.6f * ((now - last) / 32_000_000f)) % 360f
            last = now
        }
    }

    val latestBaseScale by rememberUpdatedState(baseScale)
    val scale = remember(playbackScale) { { latestBaseScale * playbackScale.value } }
    var ready by remember(source) { androidx.compose.runtime.mutableStateOf(source.isNullOrEmpty()) }
    val readyAlpha = animateFloatAsState(if (ready) 1f else 0f, tween(150, easing = Ui.easeEnter))
    val blend = remember(readyAlpha) { { readyAlpha.value } }
    val onReady: (Boolean) -> Unit = { ready = it }
    BoxWithConstraints(
        modifier.lyricCoverTarget(lyricMotion, scale, vinyl, blend).graphicsLayer {
            val s = scale()
            scaleX = s
            scaleY = s
        }.then(if (vinyl) Modifier else Modifier.lyricCoverClip()),
        contentAlignment = Alignment.Center,
    ) {
        val w = maxWidth
        if (!vinyl) {
            val shape = RoundedCornerShape(radius)
            Box(Modifier.requiredSize(w + 96.dp)
                .graphicsLayer { alpha = shadowAlpha() }
                .padding(48.dp)
                .dropShadow(shape, CoverShadow))
            CoverImage(
                source = source,
                modifier = Modifier.fillMaxSize(),
                radius = radius,
                icon = icon,
                iconSize = iconSize,
                fadeIn = fadeIn,
                onReady = onReady,
            )
            artwork?.invoke(playback, Modifier.fillMaxSize().clip(shape))
            return@BoxWithConstraints
        }
        // Soft circular drop under the disc.
        Box(Modifier.offset(y = 4.dp).requiredSize(w + 10.dp).background(Color(0x66000000), CircleShape))
        Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation }, contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF111111), CircleShape)
                    .border(maxOf(2.dp, w * 0.018f), Color(0xFF2A2A2A), CircleShape),
            )
            for (ring in floatArrayOf(0.92f, 0.84f, 0.76f)) {
                Box(Modifier.size(w * ring).border(1.dp, Color(0xFF1A1A1A), CircleShape))
            }
            val label = w * 0.64f
            CoverImage(
                source = source,
                modifier = Modifier.size(label),
                radius = label / 2,
                icon = icon,
                iconSize = iconSize,
                crop = true,
                fadeIn = fadeIn,
                onReady = onReady,
            )
            artwork?.invoke(playback, Modifier.size(label).clip(CircleShape))
            Box(Modifier.size(label + 2.dp).border(1.dp, Color(0x33FFFFFF), CircleShape))
            Box(
                Modifier
                    .size(maxOf(8.dp, w * 0.055f))
                    .background(Color(0xFF0A0A0A), CircleShape)
                    .border(1.dp, Color(0xFF3A3A3A), CircleShape),
            )
        }
    }
}
