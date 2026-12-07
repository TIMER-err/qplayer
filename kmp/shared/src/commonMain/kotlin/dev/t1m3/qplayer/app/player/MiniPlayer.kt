package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayMode
import dev.t1m3.qplayer.app.bridge.PlaybackBridge
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.MarqueeText
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.pop
import dev.t1m3.qplayer.app.components.rememberPop
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.playbackGlass
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import kotlinx.coroutines.flow.first
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToLong

/** Bar width from which the MiniPlayer carries the centred wide transport (`wideLayout`). */
private val WideMin: Dp = 720.dp

/** Width the queue button claims at the far right (`queueSlot`). */
private val QueueSlot: Dp = 44.dp

/** The MiniPlayer's own height for a bar [width]: the compact glass pill is 80, every other bar 76. */
fun miniPlayerHeight(width: Dp, liquidGlass: Boolean): Dp =
    if (liquidGlass && width < WideMin) 80.dp else Ui.playerBarHeight

/**
 * QML `onSurfaceVariantColor`, the muted tint of the bar's like and play-mode buttons.
 * Compose miuix names that role `onSurfaceSecondary`.
 */
internal val onSurfaceVariantColor
    @Composable get() = MiuixTheme.colorScheme.onSurfaceSecondary

/**
 * Swallows presses on a disabled control so a tap on it does not fall through to a
 * tappable parent (the MiniPlayer bar opens the lyric page; a greyed-out heart must not).
 */
internal fun Modifier.swallowPresses(active: Boolean): Modifier = if (!active) this else pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false).consume()
    }
}

/**
 * Loading sweep and catch-up. Keep the last drawn phase when loading ends so
 * the ring can settle from the visible arc instead of restarting at the top.
 */
@Stable
private class MiniProgress {
    var sweeping by mutableStateOf(false)
    var phase by mutableFloatStateOf(0f)

    var settled by mutableFloatStateOf(1f)
}

@Composable
private fun rememberMiniProgress(loading: Boolean): MiniProgress {
    val progress = remember { MiniProgress() }
    val loadingNow by rememberUpdatedState(loading)
    LaunchedEffect(progress) {
        while (true) {
            snapshotFlow { loadingNow }.first { it }
            progress.phase = 0f
            progress.settled = 0f
            progress.sweeping = true
            val start = withFrameNanos { it }
            while (loadingNow) {
                val now = withFrameNanos { it }
                if (!loadingNow) break
                progress.phase = ((now - start) % 1_000_000_000L) / 1_000_000_000f
            }
            progress.sweeping = false
            val begin = withFrameNanos { it }
            while (!loadingNow) {
                val now = withFrameNanos { it }
                val f = ((now - begin) / 450_000_000f).coerceIn(0f, 1f)
                progress.settled = Ui.easeEnter.transform(f)
                if (f >= 1f) break
            }
        }
    }
    return progress
}

/**
 * Floating now-playing bar (`MiniPlayer.qml`).
 *
 * Wide (≥ 720 dp): cover + title on the left, centred transport with a scrubbable
 * progress row, volume on the right (desktop). Compact: cover + title, like / play /
 * next on the right and a thin progress line along the bottom edge. Liquid glass:
 * the compact bar becomes an 80 dp pill with a circular cover inside a progress ring;
 * miuix-blur draws the backdrop where runtime shaders are supported (Android 13+
 * and Skiko targets); otherwise the bar uses the theme surface color.
 *
 * The caller places the bar and gives it a width; it sizes its own height
 * ([miniPlayerHeight]).
 */
@Composable
internal fun MiniPlayer(
    host: PageHost,
    liquidGlass: Boolean,
    onLyricsRequested: () -> Unit,
    onQueueRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bridge = host.bridge
    val playback by bridge.playback.state.collectDerived { it.copy(positionMs = 0L) }
    val lyricsOpen by bridge.lyrics.state.collectDerived { it.lyricsOpen }
    val settings by bridge.settings.state.collectAsState()
    val system by bridge.system.state.collectAsState()
    val desktopVolume = system.isDesktop

    val progress = rememberMiniProgress(playback.loading)
    val sweeping = playback.loading || progress.sweeping
    fun seekTo(ratio: Float) {
        if (playback.durationMs > 0) bridge.playback.seek((ratio * playback.durationMs).roundToLong())
    }

    var volumeOpen by remember { mutableStateOf(false) }
    var volumeAnchorX by remember { mutableFloatStateOf(0f) }
    var barTop by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableStateOf(0) }
    val transition = LocalLyricTransition.current

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val w = maxWidth
        val wide = w >= WideMin
        val glassCompact = liquidGlass && !wide
        val h = miniPlayerHeight(w, liquidGlass)

        // The VolumePopup closes when the bar is resized or moves.
        LaunchedEffect(barWidthPx, barTop) { volumeOpen = false }

        Box(
            Modifier
                .width(w)
                .height(h)
                .onGloballyPositioned {
                    barTop = it.positionInWindow().y
                    barWidthPx = it.size.width
                    transition?.bar?.place(it)
                }
                // The whole bar opens the lyric page; controls above consume their own taps.
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = null, indication = null, onClick = onLyricsRequested),
        ) {
            // ---- cover --------------------------------------------------------
            val coverSize = if (glassCompact) 60.dp else if (wide) 52.dp else 48.dp
            val coverY = (h - coverSize) / 2
            val coverX = if (liquidGlass) coverY else 12.dp
            val coverRadius = if (liquidGlass) coverSize / 2 else Ui.radiusSm
            CoverImage(
                source = playback.coverPath.ifEmpty { playback.coverUrl },
                modifier = Modifier.offset(coverX, coverY).size(coverSize).lyricCoverSource(coverRadius, coverSize),
                radius = if (transition == null) coverRadius else 0.dp,
                crop = liquidGlass,
            )
            if (glassCompact) {
                val ringOutset = 3.dp
                ProgressRing(
                    sweeping = sweeping,
                    progress = progress,
                    coverSize = coverSize,
                    durationMs = playback.durationMs,
                    active = !lyricsOpen,
                    playback = bridge.playback,
                    onLyricsRequested = onLyricsRequested,
                    modifier = Modifier.offset(coverX - ringOutset, coverY - ringOutset)
                        .size(coverSize + ringOutset * 2).miniPlayerFade(start = 0f, end = 0.14f),
                )
            }

            // ---- compact / glass transport ---------------------------------------
            val showLike = w >= (if (desktopVolume) 380.dp else 280.dp) + QueueSlot
            val clusterW = (if (desktopVolume) 40.dp else 0.dp) + (if (showLike) 40.dp else 0.dp) + 44.dp + 40.dp + 8.dp
            val clusterX = w - clusterW - 6.dp - QueueSlot
            val clusterY = (h - 44.dp) / 2
            val compactLikePop = rememberPop()
            val compactPlayPop = rememberPop()
            if (!wide) {
                if (desktopVolume) {
                    GlyphIconButton(
                        icon = volumeIcon(settings.appVolume),
                        onClick = { volumeOpen = true },
                        modifier = Modifier
                            .offset(clusterX, clusterY + 2.dp)
                            .miniPlayerFade()
                            .onGloballyPositioned {
                                volumeAnchorX = it.positionInWindow().x + it.size.width / 2f
                            },
                    )
                }
                if (showLike) {
                    GlyphIconButton(
                        icon = if (playback.currentLiked) "favorite" else "favorite_border",
                        onClick = {
                            compactLikePop.play(1.3f)
                            bridge.playback.toggleLike()
                        },
                        modifier = Modifier
                            .offset(clusterX + if (desktopVolume) 40.dp else 0.dp, clusterY + 2.dp)
                            .lyricSource(LyricPart.Like)
                            .swallowPresses(!playback.currentLikeable)
                            .pop(compactLikePop),
                        enabled = playback.currentLikeable,
                        contentColor = if (playback.currentLiked) Ui.colors.like else onSurfaceVariantColor,
                    )
                }
                GlyphIconButton(
                    icon = if (playback.playing) "pause" else "play_arrow",
                    onClick = {
                        compactPlayPop.play(0.86f)
                        bridge.playback.toggle()
                    },
                    modifier = Modifier.offset(clusterX + clusterW - 92.dp, clusterY)
                        .lyricSource(LyricPart.Play).pop(compactPlayPop),
                    type = IconButtonType.Filled,
                    width = 44.dp,
                    height = 44.dp,
                )
                GlyphIconButton(
                    icon = "skip_next",
                    onClick = bridge.playback::next,
                    modifier = Modifier.offset(clusterX + clusterW - 44.dp, clusterY + 2.dp).lyricSource(LyricPart.Next),
                )
                if (!liquidGlass) {
                    CompactProgressBar(
                        playback = bridge.playback,
                        durationMs = playback.durationMs,
                        active = !lyricsOpen,
                        progress = progress,
                        sweeping = sweeping,
                        onSeek = ::seekTo,
                        modifier = Modifier.offset(18.dp, h - 9.dp).width(w - 36.dp).height(8.dp).miniPlayerFade(),
                    )
                }
            }

            // ---- wide transport --------------------------------------------------
            val wideW = minOf(460.dp, w * 0.44f)
            val wideX = (w - wideW) / 2
            if (wide) {
                WideTransport(
                    width = wideW,
                    height = h,
                    active = !lyricsOpen,
                    progress = progress,
                    sweeping = sweeping,
                    onSeek = ::seekTo,
                    host = host,
                    modifier = Modifier.offset(wideX, 0.dp),
                )
                if (desktopVolume) {
                    GlyphIconButton(
                        icon = volumeIcon(settings.appVolume),
                        onClick = { volumeOpen = true },
                        modifier = Modifier
                            .offset(w - 40.dp - 12.dp - QueueSlot, (h - 40.dp) / 2)
                            .miniPlayerFade()
                            .onGloballyPositioned {
                                volumeAnchorX = it.positionInWindow().x + it.size.width / 2f
                            },
                    )
                }
            }

            // ---- queue -------------------------------------------------------------
            GlyphIconButton(
                icon = "queue_music",
                onClick = onQueueRequested,
                modifier = Modifier.offset(w - 40.dp - (if (wide) 12.dp else 6.dp), (h - 44.dp) / 2 + 2.dp).miniPlayerFade(),
            )

            // ---- title / artist ----------------------------------------------------
            val infoX = coverX + coverSize + 12.dp
            val infoW = ((if (wide) wideX - 16.dp else clusterX - 4.dp) - infoX).coerceAtLeast(0.dp)
            val infoH = if (liquidGlass) h else h - (if (wide) 0.dp else 8.dp)
            CenteredPair(
                modifier = Modifier.offset(infoX, 0.dp).width(infoW).height(infoH).miniPlayerFade(),
                first = {
                    MarqueeText(
                        text = playback.title.ifEmpty { bridge.text("player.idle") },
                        style = uiText(Ui.textHeadline, color = Ui.colors.textPrimary),
                        scrollingEnabled = !lyricsOpen,
                    )
                },
                second = {
                    MarqueeText(
                        text = playback.artist,
                        style = uiText(Ui.textCaption, color = Ui.colors.textSecondary),
                        scrollingEnabled = !lyricsOpen,
                    )
                },
            )
        }
    }

    if (desktopVolume) {
        VolumePopup(
            bridge = bridge,
            open = volumeOpen,
            anchorCenterX = volumeAnchorX,
            barTop = barTop,
            onDismiss = { volumeOpen = false },
        )
    }
}

/** Kept below the lyric backdrop; the controls and artwork are separate siblings. */
@Composable
internal fun MiniPlayerSurface(liquidGlass: Boolean, backdrop: Backdrop?, modifier: Modifier) {
    val transition = LocalLyricTransition.current
    BoxWithConstraints(modifier) {
        val radius = if (liquidGlass) maxHeight / 2 else Ui.radiusLg
        val shape = remember(radius) { RoundedCornerShape(radius) }
        if (transition != null) SideEffect {
            transition.barRadius = radius
            transition.barUsesGlass = liquidGlass && backdrop != null
        }
        val surface = if (liquidGlass) Modifier.playbackGlass(backdrop, shape) else Modifier
            .background(Ui.colors.surfaceRaised, shape)
            .border(1.dp, Ui.colors.hairline, shape)
        Box(Modifier.matchParentSize().then(surface))
    }
}

/**
 * Two full-width lines around the vertical centre: [first] ends 1 dp above it,
 * [second] starts 3 dp below it (the bar's title / artist placement).
 */
@Composable
private fun CenteredPair(
    modifier: Modifier,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
) {
    Layout(contents = listOf(first, second), modifier = modifier) { (a, b), constraints ->
        val child = constraints.copy(minWidth = constraints.maxWidth, minHeight = 0)
        val pa = a.first().measure(child)
        val pb = b.first().measure(child)
        val h = constraints.maxHeight
        layout(constraints.maxWidth, h) {
            pa.place(0, h / 2 - pa.height - 1.dp.roundToPx())
            pb.place(0, h / 2 + 3.dp.roundToPx())
        }
    }
}

/** The wide bar's centred transport row and progress row (`miniPlayerWideTransport`). */
@Composable
private fun WideTransport(
    width: Dp,
    height: Dp,
    active: Boolean,
    progress: MiniProgress,
    sweeping: Boolean,
    onSeek: (Float) -> Unit,
    host: PageHost,
    modifier: Modifier,
) {
    val bridge = host.bridge
    val playback by bridge.playback.state.collectDerived { it.copy(positionMs = 0L) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    val playPop = rememberPop()
    val likePop = rememberPop()
    Box(modifier.width(width).height(height)) {
        // play mode, prev, play (44), next, like at spacing 6 → 228 wide
        val rowX = (width - 228.dp) / 2
        GlyphIconButton(
            icon = when (playback.playMode) {
                PlayMode.SHUFFLE -> "shuffle"
                PlayMode.REPEAT_ONE -> "repeat_one"
                else -> "repeat"
            },
            onClick = bridge.playback::cyclePlayMode,
            modifier = Modifier.offset(rowX, 8.dp).lyricSource(LyricPart.Mode),
            contentColor = onSurfaceVariantColor,
        )
        GlyphIconButton(
            icon = "skip_previous",
            onClick = bridge.playback::prev,
            modifier = Modifier.offset(rowX + 46.dp, 8.dp).lyricSource(LyricPart.Previous),
        )
        GlyphIconButton(
            icon = if (playback.playing) "pause" else "play_arrow",
            onClick = {
                playPop.play(0.86f)
                bridge.playback.toggle()
            },
            modifier = Modifier.offset(rowX + 92.dp, 6.dp).lyricSource(LyricPart.Play).pop(playPop),
            type = IconButtonType.Filled,
            width = 44.dp,
            height = 44.dp,
        )
        GlyphIconButton(
            icon = "skip_next",
            onClick = bridge.playback::next,
            modifier = Modifier.offset(rowX + 142.dp, 8.dp).lyricSource(LyricPart.Next),
        )
        GlyphIconButton(
            icon = if (playback.currentLiked) "favorite" else "favorite_border",
            onClick = {
                likePop.play(1.3f)
                bridge.playback.toggleLike()
            },
            modifier = Modifier
                .offset(rowX + 188.dp, 8.dp)
                .lyricSource(LyricPart.Like)
                .swallowPresses(!playback.currentLikeable)
                .pop(likePop),
            enabled = playback.currentLikeable,
            contentColor = if (playback.currentLiked) Ui.colors.like else onSurfaceVariantColor,
        )

        val timeStyle = uiText(Ui.textMicro, color = Ui.colors.textTertiary)
        WideProgressRow(
            playback = bridge.playback,
            durationMs = playback.durationMs,
            active = active,
            width = width,
            progress = progress,
            sweeping = sweeping,
            scrub = scrub,
            onScrub = { scrub = it },
            onSeek = onSeek,
            timeStyle = timeStyle,
        )
    }
}

@Composable
private fun CompactProgressBar(
    playback: PlaybackBridge,
    durationMs: Long,
    active: Boolean,
    progress: MiniProgress,
    sweeping: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier,
) {
    val targetState = playback.state.collectDerived {
        if (!active || durationMs <= 0L) 0f else (it.positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    }
    SeekBar(
        value = { targetState.value * progress.settled },
        onSeek = onSeek,
        modifier = modifier,
        sweeping = sweeping,
        sweepPhase = { progress.phase },
        trackHeight = 2.dp,
        showThumb = false,
    )
}

@Composable
private fun WidePositionLabel(
    playback: PlaybackBridge,
    durationMs: Long,
    active: Boolean,
    scrub: Float?,
    style: androidx.compose.ui.text.TextStyle,
) {
    val positionSec by playback.state.collectDerived { if (active) it.positionMs / 1000L else 0L }
    BasicText(
        text = Ui.formatTime(scrub?.let { (it * durationMs).toLong() } ?: (positionSec * 1000L)),
        style = style.copy(textAlign = TextAlign.End),
        maxLines = 1,
    )
}

@Composable
private fun WideProgressRow(
    playback: PlaybackBridge,
    durationMs: Long,
    active: Boolean,
    width: Dp,
    progress: MiniProgress,
    sweeping: Boolean,
    scrub: Float?,
    onScrub: (Float?) -> Unit,
    onSeek: (Float) -> Unit,
    timeStyle: androidx.compose.ui.text.TextStyle,
) {
    val targetState = playback.state.collectDerived {
        if (!active || durationMs <= 0L) 0f else (it.positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    }
    Box(Modifier.offset(0.dp, 52.dp).width(44.dp).height(16.dp).miniPlayerFade(), contentAlignment = androidx.compose.ui.Alignment.CenterEnd) {
        WidePositionLabel(playback, durationMs, active, scrub, timeStyle)
    }
    SeekBar(
        value = { targetState.value * progress.settled },
        onSeek = onSeek,
        modifier = Modifier.offset(52.dp, 52.dp).width(width - 104.dp).height(16.dp).miniPlayerFade(),
        sweeping = sweeping,
        sweepPhase = { progress.phase },
        onScrub = onScrub,
    )
    Box(Modifier.offset(width - 44.dp, 52.dp).width(44.dp).height(16.dp).miniPlayerFade(), contentAlignment = androidx.compose.ui.Alignment.CenterStart) {
        BasicText(text = Ui.formatTime(durationMs), style = timeStyle, maxLines = 1)
    }
}

/**
 * The compact glass bar's thin progress ring. The centre opens lyrics; the
 * outer band seeks clockwise from twelve o'clock.
 */
@Composable
private fun ProgressRing(
    sweeping: Boolean,
    progress: MiniProgress,
    coverSize: Dp,
    durationMs: Long,
    active: Boolean,
    playback: PlaybackBridge,
    onLyricsRequested: () -> Unit,
    modifier: Modifier,
) {
    val valueState = playback.state.collectDerived {
        if (!active || durationMs <= 0L) 0f else (it.positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    }
    val track = Ui.colors.textPrimary.copy(alpha = 0.20f)
    val arc = Ui.colors.accent
    val duration by rememberUpdatedState(durationMs)
    val openLyrics by rememberUpdatedState(onLyricsRequested)
    Canvas(
        modifier.pointerInput(coverSize) {
            detectTapGestures { p ->
                val dx = p.x - size.width / 2f
                val dy = p.y - size.height / 2f
                val distSq = dx * dx + dy * dy
                val inner = (coverSize.toPx() / 2f - 4.dp.toPx()).coerceAtLeast(0f)
                val outer = size.width / 2f + 4.dp.toPx()
                if (distSq < inner * inner) {
                    openLyrics()
                } else if (distSq <= outer * outer && duration > 0) {
                    var angle = atan2(dy, dx) + PI.toFloat() / 2f
                    if (angle < 0f) angle += 2f * PI.toFloat()
                    playback.seek((angle / (2f * PI.toFloat()) * duration).roundToLong())
                }
            }
        },
    ) {
        if (size.minDimension <= 0f) return@Canvas
        val value = valueState.value
        val stroke = 2.dp.toPx().coerceAtMost(size.minDimension)
        val r = (size.minDimension - stroke) / 2f
        val arcStroke = Stroke(stroke, cap = StrokeCap.Round)
        drawCircle(track, radius = r, style = arcStroke)
        val settled = if (sweeping) 0f else progress.settled
        val angle = if (settled >= 1f) 0f else {
            val phase = progress.phase
            val closestTurn = if (phase > 0.5f) phase - 1f else phase
            closestTurn * 360f * (1f - settled)
        }
        val sweepAngle = 95f + (360f * value.coerceIn(0f, 1f) - 95f) * settled
        if (sweepAngle > 0f) {
            drawArc(
                color = arc,
                startAngle = -90f + angle,
                sweepAngle = sweepAngle,
                useCenter = false,
                topLeft = Offset(size.width / 2f - r, size.height / 2f - r),
                size = Size(2 * r, 2 * r),
                style = arcStroke,
            )
        }
    }
}
