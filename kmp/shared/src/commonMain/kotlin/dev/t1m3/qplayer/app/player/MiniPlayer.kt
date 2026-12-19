package dev.t1m3.qplayer.app.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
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
import androidx.compose.ui.graphics.graphicsLayer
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
import dev.t1m3.qplayer.app.components.pop
import dev.t1m3.qplayer.app.components.rememberPop
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.playbackBlur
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

/** Desktop uses a 56 dp capsule; the mobile transport keeps its own compact / wide height. */
fun miniPlayerHeight(
    width: Dp,
    liquidGlass: Boolean,
    desktop: Boolean = false,
    compactGlass: Boolean = false,
): Dp = when {
    desktop -> 56.dp
    liquidGlass && compactGlass && width < WideMin -> 60.dp
    liquidGlass && compactGlass -> 66.dp
    liquidGlass && width < WideMin -> 80.dp
    else -> Ui.playerBarHeight
}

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
    compactGlass: Boolean = false,
) {
    val bridge = host.bridge
    val playback by bridge.playback.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val system by bridge.system.state.collectAsState()
    val desktopVolume = system.isDesktop
    val playButtonType = if (desktopVolume && settings.int("desktopInterfaceMode") == 1) IconButtonType.Standard else IconButtonType.Filled

    val target = if (playback.durationMs > 0) {
        (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f)
    } else 0f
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
        val wide = w >= if (desktopVolume) 560.dp else WideMin
        val glassCompact = liquidGlass && !wide
        val slimGlass = !desktopVolume && liquidGlass && compactGlass
        val h = miniPlayerHeight(w, liquidGlass, desktopVolume, compactGlass)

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
            val coverSize = when {
                desktopVolume -> 36.dp
                glassCompact && slimGlass -> 44.dp
                glassCompact -> 60.dp
                wide && slimGlass -> 44.dp
                wide -> 52.dp
                else -> 48.dp
            }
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
                val ringOutset = if (slimGlass) 2.5.dp else 3.dp
                ProgressRing(
                    value = target,
                    sweeping = sweeping,
                    progress = progress,
                    coverSize = coverSize,
                    durationMs = playback.durationMs,
                    playback = bridge.playback,
                    onLyricsRequested = onLyricsRequested,
                    modifier = Modifier.offset(coverX - ringOutset, coverY - ringOutset)
                        .size(coverSize + ringOutset * 2).miniPlayerFade(start = 0f, end = 0.14f),
                )
            }

            // ---- compact / glass transport ---------------------------------------
            val showLike = w >= (if (desktopVolume) 380.dp else 280.dp) + QueueSlot
            val sideBtn = if (slimGlass) 36.dp else 40.dp
            val compactPlayW = if (slimGlass) 42.dp else 46.dp
            val compactPlayH = if (slimGlass) 30.dp else 32.dp
            val nextSlotW = sideBtn + 4.dp
            val clusterPad = if (slimGlass) 8.dp else 12.dp
            val clusterW = (if (desktopVolume) sideBtn else 0.dp) + (if (showLike) sideBtn else 0.dp) + compactPlayW + sideBtn + clusterPad
            val clusterX = w - clusterW - 6.dp - QueueSlot
            val clusterY = if (desktopVolume && !wide && !liquidGlass) 1.dp else (h - 44.dp) / 2
            val sideOffsetY = (44.dp - sideBtn) / 2
            val compactLikePop = rememberPop()
            val compactPlayPop = rememberPop()
            if (!wide) {
                if (desktopVolume) {
                    GlyphIconButton(
                        icon = volumeIcon(settings.appVolume),
                        onClick = { volumeOpen = true },
                        modifier = Modifier
                            .offset(clusterX, clusterY + sideOffsetY)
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
                            .offset(clusterX + if (desktopVolume) sideBtn else 0.dp, clusterY + sideOffsetY)
                            .lyricSource(LyricPart.Like)
                            .swallowPresses(!playback.currentLikeable)
                            .pop(compactLikePop),
                        width = sideBtn,
                        height = sideBtn,
                        enabled = playback.currentLikeable,
                        contentColor = if (playback.currentLiked) Ui.colors.like else onSurfaceVariantColor,
                    )
                }
                MiniPlayerPlayPillButton(
                    playing = playback.playing,
                    onClick = {
                        compactPlayPop.play(0.86f)
                        bridge.playback.toggle()
                    },
                    width = compactPlayW,
                    height = compactPlayH,
                    iconSize = if (slimGlass) 18.dp else 20.dp,
                    modifier = Modifier
                        .offset(clusterX + clusterW - nextSlotW - compactPlayW - 4.dp, clusterY + (44.dp - compactPlayH) / 2)
                        .lyricSource(LyricPart.Play)
                        .pop(compactPlayPop),
                )
                GlyphIconButton(
                    icon = "skip_next",
                    onClick = bridge.playback::next,
                    width = sideBtn,
                    height = sideBtn,
                    modifier = Modifier.offset(clusterX + clusterW - nextSlotW, clusterY + sideOffsetY).lyricSource(LyricPart.Next),
                )
                if (!liquidGlass) {
                    SeekBar(
                        value = target * progress.settled,
                        onSeek = ::seekTo,
                        modifier = Modifier.offset(18.dp, h - 9.dp).width(w - 36.dp).height(8.dp).miniPlayerFade(),
                        sweeping = sweeping,
                        sweepPhase = { progress.phase },
                        trackHeight = 2.dp,
                        showThumb = false,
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
                    target = target,
                    progress = progress,
                    sweeping = sweeping,
                    onSeek = ::seekTo,
                    host = host,
                    playButtonType = playButtonType,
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
                modifier = Modifier.offset(w - 40.dp - (if (wide) 12.dp else 6.dp), clusterY + 2.dp).miniPlayerFade(),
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
                    )
                },
                second = {
                    MarqueeText(
                        text = playback.artist,
                        style = uiText(Ui.textCaption, color = Ui.colors.textSecondary),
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
internal fun MiniPlayerSurface(
    liquidGlass: Boolean,
    backdrop: Backdrop?,
    modifier: Modifier,
    glassEffectStyle: Int = 0,
) {
    val transition = LocalLyricTransition.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val radius = if (backdrop != null || liquidGlass) maxHeight / 2 else Ui.radiusLg
        val shape = remember(radius) { RoundedCornerShape(radius) }
        val samplesGlass = liquidGlass && backdrop != null
        if (transition != null) SideEffect {
            transition.barRadius = radius
            transition.barUsesGlass = samplesGlass
            transition.barUsesBackdrop = backdrop != null
        }
        val surface = when {
            liquidGlass -> Modifier.playbackGlass(backdrop, shape, glassEffectStyle = glassEffectStyle)
            // Desktop: a frosted capsule over the recorded page when liquid glass is off.
            backdrop != null -> Modifier.playbackBlur(backdrop, shape).border(1.dp, Ui.colors.hairline, shape)
            else -> Modifier.background(Ui.colors.surfaceRaised, shape).border(1.dp, Ui.colors.hairline, shape)
        }
        val bounds = if (samplesGlass && transition != null) {
            // An alpha layer clips to its bounds. Include the glass shadow inside those bounds.
            val shadowPad = 24.dp
            Modifier
                .requiredSize(maxWidth + shadowPad * 2, maxHeight + shadowPad * 2)
                .graphicsLayer { alpha = 1f - transition.fraction.reveal(GlassHandoff, 0.28f) }
                .padding(shadowPad)
        } else {
            Modifier.matchParentSize().graphicsLayer {
                val f = transition?.fraction ?: 0f
                alpha = 1f - f.reveal(0f, 0.14f)
            }
        }
        Box(bounds.then(surface))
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
    target: Float,
    progress: MiniProgress,
    sweeping: Boolean,
    onSeek: (Float) -> Unit,
    host: PageHost,
    playButtonType: IconButtonType,
    modifier: Modifier,
) {
    val bridge = host.bridge
    val playback by bridge.playback.state.collectAsState()
    var scrub by remember { mutableStateOf<Float?>(null) }
    val playPop = rememberPop()
    val likePop = rememberPop()
    Box(modifier.width(width).height(height)) {
        val shortBar = height <= 66.dp
        val buttonSize = if (shortBar) 28.dp else 40.dp
        val playW = if (shortBar) 42.dp else 52.dp
        val playH = if (shortBar) 27.dp else 36.dp
        val iconSize = if (shortBar) 17.dp else 22.dp
        val gap = 6.dp
        val step = buttonSize + gap
        val totalW = buttonSize * 4 + playW + gap * 4
        val rowX = (width - totalW) / 2
        val playY = if (height == 56.dp) 7.5.dp else 8.dp
        val buttonY = playY + (playH - buttonSize) / 2
        val progressH = if (shortBar) 12.dp else 16.dp
        val progressY = if (height == 56.dp) (height - 6.dp - progressH) else if (shortBar) (height - 8.dp - progressH) else (height - 24.dp)
        GlyphIconButton(
            icon = when (playback.playMode) {
                PlayMode.SHUFFLE -> "shuffle"
                PlayMode.REPEAT_ONE -> "repeat_one"
                else -> "repeat"
            },
            onClick = bridge.playback::cyclePlayMode,
            width = buttonSize, height = buttonSize, iconSize = iconSize,
            modifier = Modifier.offset(rowX, buttonY).lyricSource(LyricPart.Mode),
            contentColor = onSurfaceVariantColor,
        )
        GlyphIconButton(
            icon = "skip_previous",
            onClick = bridge.playback::prev,
            width = buttonSize, height = buttonSize, iconSize = iconSize,
            modifier = Modifier.offset(rowX + step, buttonY).lyricSource(LyricPart.Previous),
        )
        MiniPlayerPlayPillButton(
            playing = playback.playing,
            onClick = {
                playPop.play(0.86f)
                bridge.playback.toggle()
            },
            width = playW,
            height = playH,
            iconSize = iconSize,
            modifier = Modifier.offset(rowX + step * 2, playY).lyricSource(LyricPart.Play).pop(playPop),
        )
        GlyphIconButton(
            icon = "skip_next",
            onClick = bridge.playback::next,
            width = buttonSize, height = buttonSize, iconSize = iconSize,
            modifier = Modifier.offset(rowX + step * 2 + playW + gap, buttonY).lyricSource(LyricPart.Next),
        )
        GlyphIconButton(
            icon = if (playback.currentLiked) "favorite" else "favorite_border",
            onClick = {
                likePop.play(1.3f)
                bridge.playback.toggleLike()
            },
            modifier = Modifier
                .offset(rowX + step * 3 + playW + gap, buttonY)
                .lyricSource(LyricPart.Like)
                .swallowPresses(!playback.currentLikeable)
                .pop(likePop),
            width = buttonSize, height = buttonSize, iconSize = iconSize,
            enabled = playback.currentLikeable,
            contentColor = if (playback.currentLiked) Ui.colors.like else onSurfaceVariantColor,
        )

        val timeStyle = uiText(Ui.textMicro, color = Ui.colors.textTertiary)
        Box(Modifier.offset(0.dp, progressY).width(44.dp).height(progressH).miniPlayerFade(), contentAlignment = Alignment.CenterEnd) {
            BasicText(
                text = Ui.formatTime(scrub?.let { (it * playback.durationMs).toLong() } ?: playback.positionMs),
                style = timeStyle.copy(textAlign = TextAlign.End),
                softWrap = false,
                maxLines = 1,
            )
        }
        SeekBar(
            value = target * progress.settled,
            onSeek = onSeek,
            modifier = Modifier.offset(50.dp, progressY).width((width - 100.dp).coerceAtLeast(0.dp)).height(progressH).miniPlayerFade(),
            sweeping = sweeping,
            sweepPhase = { progress.phase },
            onScrub = { scrub = it },
        )
        Box(Modifier.offset(width - 44.dp, progressY).width(44.dp).height(progressH).miniPlayerFade(), contentAlignment = Alignment.CenterStart) {
            BasicText(text = Ui.formatTime(playback.durationMs), style = timeStyle, softWrap = false, maxLines = 1)
        }
    }
}

/**
 * The compact glass bar's thin progress ring. The centre opens lyrics; the
 * outer band seeks clockwise from twelve o'clock.
 */
@Composable
private fun ProgressRing(
    value: Float,
    sweeping: Boolean,
    progress: MiniProgress,
    coverSize: Dp,
    durationMs: Long,
    playback: PlaybackBridge,
    onLyricsRequested: () -> Unit,
    modifier: Modifier,
) {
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

/**
 * MiniPlayer 圆扁胶囊形播放/暂停按钮（图三背景色 #E8E6DC + 图四圆扁形）：
 * - 默认态：暖石米色背景 (#E8E6DC) + 纯黑图标 (#141413)；
 * - 悬停态：纯黑背景 (#141413) + 纯白图标 (#FFFFFF)。
 */
@Composable
private fun MiniPlayerPlayPillButton(
    playing: Boolean,
    onClick: () -> Unit,
    width: Dp,
    height: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
) {
    val dark = Ui.colors.dark
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = if (hovered) Color(0xFF141413) else Color(0xFFE8E6DC),
        animationSpec = tween(160),
    )
    val border by animateColorAsState(
        targetValue = when {
            hovered && dark -> Color(0xFF4C4B44)
            hovered -> Color(0xFF141413)
            else -> Color(0xFFDEDCD1)
        },
        animationSpec = tween(160),
    )
    val iconColor by animateColorAsState(
        targetValue = if (hovered) Color(0xFFFFFFFF) else Color(0xFF141413),
        animationSpec = tween(160),
    )

    Box(
        modifier = modifier
            .size(width, height)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(
            name = if (playing) "pause" else "play_arrow",
            size = iconSize,
            color = iconColor,
        )
    }
}
