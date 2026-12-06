package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.PlaybackPanelTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingValue
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.MarqueeText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.BackPriority
import dev.t1m3.qplayer.app.shell.NoticeStack
import dev.t1m3.qplayer.app.shell.NoticeStackState
import dev.t1m3.qplayer.app.shell.ShellBackHandler
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.blur.Backdrop
import kotlin.math.roundToLong

// Chrome palette: the page always sits on a dark backdrop, so controls are white in both themes.
private val ChromeFg = Color(0xFFFFFFFF)
private val ChromeFgSecondary = Color(0xB3FFFFFF)
private val ChromeFgTertiary = Color(0x80FFFFFF)

/** Translucent white disc behind a toggled-on top-row button. */
private val ChromeActiveFill = Color(0x2EFFFFFF)

private const val FullWidthKey = "lyricFullWidth"

/** Lyric-page progress style: `lyricProgressStyle == 0` is the wave. */
private fun wavyProgress(values: Map<String, SettingValue>): Boolean =
    (values["lyricProgressStyle"] as? SettingValue.Integer)?.value == 0

/** `lyricCoverStyle == 1` is the vinyl record. */
private fun vinylCover(values: Map<String, SettingValue>): Boolean =
    (values["lyricCoverStyle"] as? SettingValue.Integer)?.value == 1

private fun canOpenArtist(playback: PlaybackState): Boolean =
    playback.playingArtistIdsCsv.isNotEmpty() || playback.playingArtistId != 0L

/**
 * Lyric page chrome (`LyricOverlay.qml`) over the scene's backdrop and lyric column.
 *
 * Portrait: title / artist under the top row, a centred cover in cover mode and the
 * transport band at the bottom. Landscape: cover, title, progress and transport in
 * the left half (the whole width in cover mode), sliding off to the left as the
 * full-width layout (desktop) takes over with a 152 dp band along the bottom. The
 * top row holds back, keep-awake (Android), and on the right the lyric offset panel,
 * cover mode and the full-width toggle (desktop, landscape).
 *
 * @param topPad y of the top row: 6 on desktop (the title bar hides), else status bar + 6
 */
@Composable
fun LyricOverlay(
    bridge: PlayerBridge,
    motion: LyricMotion,
    toasts: NoticeStackState,
    topPad: Dp,
    onCloseRequested: () -> Unit,
    modifier: Modifier = Modifier,
    panelBackdrop: Backdrop? = null,
    onPanelBackdropNeededChanged: (Boolean) -> Unit = {},
) {
    val playback by bridge.playback.state.collectAsState()
    val lyrics by bridge.lyrics.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val system by bridge.system.state.collectAsState()
    val coverOnly = lyrics.lyricsCoverOnly || lyrics.coverModeManual
    val wavy = wavyProgress(settings.values)
    val vinyl = vinylCover(settings.values)
    val bottomInset = system.insets.bottom.dp
    val interactive = LocalLyricInteractive.current
    val shown by remember(motion) { derivedStateOf { motion.slide > 0.001f } }

    var offsetPanelOpen by remember { mutableStateOf(false) }
    var queuePanelOpen by remember { mutableStateOf(false) }
    var effectsPanelOpen by remember { mutableStateOf(false) }
    var posterSheetOpen by remember { mutableStateOf(false) }
    var panelSynced by remember { mutableStateOf(false) }
    val anyPanelOpen = offsetPanelOpen || queuePanelOpen || effectsPanelOpen || posterSheetOpen || lyrics.songCommentsPanelOpen
    val rightChromeAlpha by animateFloatAsState(if (anyPanelOpen) 0f else 1f, tween(Ui.motionFast))
    val abLoopActive = playback.abLoopStartMs >= 0L && playback.abLoopEndMs > playback.abLoopStartMs
    var panelBackdropNeeded by remember { mutableStateOf(false) }
    LaunchedEffect(anyPanelOpen, lyrics.lyricsOpen) {
        if (!lyrics.lyricsOpen) {
            panelBackdropNeeded = false
        } else if (anyPanelOpen) {
            panelBackdropNeeded = true
        } else {
            delay(Ui.motionBase.toLong() + 60L)
            panelBackdropNeeded = false
        }
    }
    LaunchedEffect(panelBackdropNeeded) { onPanelBackdropNeededChanged(panelBackdropNeeded) }
    LaunchedEffect(offsetPanelOpen) {
        if (panelSynced || offsetPanelOpen) bridge.lyrics.setLyricOffsetPanelOpen(offsetPanelOpen)
        panelSynced = true
    }
    LaunchedEffect(lyrics.songCommentsPanelOpen) {
        if (lyrics.songCommentsPanelOpen) {
            offsetPanelOpen = false
            queuePanelOpen = false
            effectsPanelOpen = false
            posterSheetOpen = false
        }
    }
    // Host actions can close the page too; drop the local panel with it.
    LaunchedEffect(lyrics.lyricsOpen) {
        if (!lyrics.lyricsOpen) {
            offsetPanelOpen = false
            queuePanelOpen = false
            effectsPanelOpen = false
            posterSheetOpen = false
            if (lyrics.songCommentsPanelOpen) bridge.lyrics.setSongCommentsPanelOpen(false)
        }
    }
    ShellBackHandler(
        BackPriority.LyricOverlay,
        enabled = anyPanelOpen && interactive,
    ) {
        if (posterSheetOpen) posterSheetOpen = false
        if (effectsPanelOpen) effectsPanelOpen = false
        if (offsetPanelOpen) offsetPanelOpen = false
        if (queuePanelOpen) queuePanelOpen = false
        if (lyrics.songCommentsPanelOpen) bridge.lyrics.setSongCommentsPanelOpen(false)
    }

    fun seekRatio(ratio: Float) {
        if (playback.durationMs > 0) bridge.playback.seek((ratio * playback.durationMs).roundToLong())
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        val landscape = w > h
        val fullWidthK = motion.fullWidth

        // Portrait only has a cover endpoint in cover mode. Otherwise the small
        // MiniPlayer art flies toward the centre and fades on its own.
        val pCoverAlpha = animateFloatAsState(if (coverOnly) 1f else 0f, tween(260, easing = Ui.easeEnter))
        val pCoverScale = animateFloatAsState(if (coverOnly) 1f else 0.95f, tween(260, easing = Ui.easePop))
        val coverFading by remember(pCoverAlpha) { derivedStateOf { pCoverAlpha.value > 0.01f } }
        if (!landscape && (coverOnly || coverFading)) {
            val coverSize = minOf(w, h, maxOf(160.dp, minOf(w - 96.dp, h - 360.dp, 420.dp)))
            val coverTap = if (interactive) Modifier.clickable(interactionSource = null, indication = null) {
                bridge.lyrics.setCoverMode(false)
            } else Modifier
            PlaybackCoverImage(
                source = playback.coverPath.ifEmpty { playback.coverUrl },
                playing = playback.playing,
                vinyl = vinyl,
                lyricMotion = motion,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(coverSize)
                    .graphicsLayer { alpha = pCoverAlpha.value }
                    .then(coverTap),
                radius = coverSize * LyricCoverRoundness,
                iconSize = 72.dp,
                animationActive = shown,
                baseScale = pCoverScale.value,
                shadowAlpha = { ((lyricEase(motion.slide) - 0.2f) / 0.75f).coerceIn(0f, 1f) * pCoverAlpha.value },
            )
        }

        // ---- top row ---------------------------------------------------------------
        GlyphIconButton(
            icon = "expand_more",
            onClick = onCloseRequested,
            modifier = Modifier.offset(6.dp, topPad).lyricChrome(motion),
            enabled = interactive,
            contentColor = ChromeFg,
        )
        if (settings.has(KeepAwakeKey)) {
            val awake = settings.bool(KeepAwakeKey)
            KeepAwakeButton(
                bridge = bridge,
                awake = awake,
                foreground = ChromeFg,
                activeColor = Color(0xFFFFDA92),
                modifier = Modifier.offset(52.dp, topPad).lyricChrome(motion),
                enabled = interactive,
                onChanged = { next ->
                    toasts.show(bridge.text(if (next) "lyric.keepAwake.on" else "lyric.keepAwake.off"))
                },
            )
        }
        var rightSlot = 1
        GlyphIconButton(
            icon = "tune",
            onClick = {
                val next = !effectsPanelOpen
                effectsPanelOpen = next
                if (next) {
                    offsetPanelOpen = false
                    queuePanelOpen = false
                    posterSheetOpen = false
                    if (lyrics.songCommentsPanelOpen) bridge.lyrics.setSongCommentsPanelOpen(false)
                }
            },
            modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion).graphicsLayer { alpha = rightChromeAlpha },
            enabled = interactive && !anyPanelOpen,
            containerColor = if (effectsPanelOpen || abLoopActive) ChromeActiveFill else Color.Transparent,
            contentColor = ChromeFg,
        )
        GlyphIconButton(
            icon = "sync",
            onClick = {
                val next = !offsetPanelOpen
                offsetPanelOpen = next
                if (next) {
                    queuePanelOpen = false
                    effectsPanelOpen = false
                    posterSheetOpen = false
                    if (lyrics.songCommentsPanelOpen) bridge.lyrics.setSongCommentsPanelOpen(false)
                }
            },
            modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion).graphicsLayer { alpha = rightChromeAlpha },
            enabled = interactive && !anyPanelOpen,
            containerColor = if (offsetPanelOpen || lyrics.lyricOffsetMs != 0) ChromeActiveFill else Color.Transparent,
            contentColor = ChromeFg,
        )
        GlyphIconButton(
            icon = "queue_music",
            onClick = {
                val next = !queuePanelOpen
                queuePanelOpen = next
                if (next) {
                    offsetPanelOpen = false
                    effectsPanelOpen = false
                    posterSheetOpen = false
                    if (lyrics.songCommentsPanelOpen) bridge.lyrics.setSongCommentsPanelOpen(false)
                }
            },
            modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion).graphicsLayer { alpha = rightChromeAlpha },
            enabled = interactive && !anyPanelOpen,
            containerColor = if (queuePanelOpen) ChromeActiveFill else Color.Transparent,
            contentColor = ChromeFg,
        )
        if (!coverOnly) {
            GlyphIconButton(
                icon = "image",
                onClick = { bridge.lyrics.setCoverMode(true) },
                modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion).graphicsLayer { alpha = rightChromeAlpha },
                enabled = interactive && !anyPanelOpen,
                contentColor = ChromeFg,
            )
        }
        val showFullWidth = landscape && !coverOnly && settings.has(FullWidthKey)
        if (showFullWidth) {
            val wide = settings.bool(FullWidthKey)
            GlyphIconButton(
                icon = if (wide) "fullscreen_exit" else "fullscreen",
                onClick = { bridge.settings.setValue(FullWidthKey, !wide) },
                modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion).graphicsLayer { alpha = rightChromeAlpha },
                enabled = interactive && !anyPanelOpen,
                containerColor = if (wide) ChromeActiveFill else Color.Transparent,
                contentColor = ChromeFg,
            )
        }
        if (lyrics.songCommentsSupported) {
            GlyphIconButton(
                icon = "chat_bubble_outline",
                onClick = {
                    val next = !lyrics.songCommentsPanelOpen
                    if (next) {
                        offsetPanelOpen = false
                        queuePanelOpen = false
                        effectsPanelOpen = false
                        posterSheetOpen = false
                    }
                    bridge.lyrics.setSongCommentsPanelOpen(next)
                },
                modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion).graphicsLayer { alpha = rightChromeAlpha },
                enabled = interactive && !anyPanelOpen,
                containerColor = if (lyrics.songCommentsPanelOpen) ChromeActiveFill else Color.Transparent,
                contentColor = ChromeFg,
            )
        }
        if (abLoopActive) {
            val pillShape = RoundedCornerShape(16.dp)
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topPad + 6.dp)
                    .lyricChrome(motion)
                    .graphicsLayer { alpha = rightChromeAlpha }
                    .clip(pillShape)
                    .background(Color(0x66000000), pillShape)
                    .border(1.dp, Color(0x40FFFFFF), pillShape)
                    .clickable(enabled = interactive && !anyPanelOpen) { bridge.playback.clearAbLoop() }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = bridge.text(
                        "abLoop.active",
                        Ui.formatTime(playback.abLoopStartMs),
                        Ui.formatTime(playback.abLoopEndMs),
                    ),
                    style = uiText(Ui.textMicro, bold = true, color = ChromeFg),
                    maxLines = 1,
                )
                Spacer(Modifier.width(6.dp))
                BasicText(
                    text = "\u00D7",
                    style = uiText(Ui.textCaption, bold = true, color = ChromeFgSecondary),
                )
            }
        }

        if (!landscape) {
            // ---- portrait title / artist ----------------------------------------------
            Column(Modifier.offset(0.dp, topPad + 42.dp).fillMaxWidth().padding(horizontal = 28.dp).lyricChrome(motion)) {
                MarqueeText(
                    text = playback.title,
                    style = uiText(Ui.textTitle1, bold = true, color = ChromeFg),
                )
                Spacer(Modifier.height(4.dp))
                ArtistLine(bridge, playback, uiText(Ui.textBody, color = ChromeFgSecondary), centered = false)
            }
            // ---- portrait transport -----------------------------------------------------
            PortraitTransport(
                bridge = bridge,
                playback = playback,
                motion = motion,
                wavy = wavy,
                onSeek = if (interactive) ::seekRatio else null,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 28.dp, end = 28.dp, bottom = bottomInset + 12.dp)
                    .fillMaxWidth()
                    .height(120.dp),
            )
        } else {
            LandscapeChrome(
                bridge = bridge,
                playback = playback,
                motion = motion,
                coverOnly = coverOnly,
                wavy = wavy,
                vinyl = vinyl,
                pageWidth = w,
                pageHeight = h,
                onSeek = if (interactive) ::seekRatio else null,
                shown = shown,
            )
            if (fullWidthK > 0.005f) {
                WideChrome(
                    bridge = bridge,
                    playback = playback,
                    motion = motion,
                    wavy = wavy,
                    pageWidth = w,
                    onSeek = if (interactive) ::seekRatio else null,
                    modifier = Modifier.offset(0.dp, h - 152.dp * fullWidthK),
                )
            }
        }

        // ---- panels ------------------------------------------------------------------
        if (interactive) {
            PlaybackPanelTheme(settings.appearance) {
                LyricOffsetPanel(
                    bridge = bridge,
                    open = offsetPanelOpen,
                    offsetMs = lyrics.lyricOffsetMs,
                    parentWidth = w,
                    topPad = topPad,
                    onDismiss = { offsetPanelOpen = false },
                    backdrop = panelBackdrop,
                    modifier = Modifier.fillMaxSize(),
                )
                SongCommentsPanel(
                    bridge = bridge,
                    lyrics = lyrics,
                    topPad = topPad,
                    bottomInset = bottomInset,
                    onDismiss = { bridge.lyrics.setSongCommentsPanelOpen(false) },
                    backdrop = panelBackdrop,
                    modifier = Modifier.fillMaxSize(),
                )
                LyricQueuePanel(
                    bridge = bridge,
                    open = queuePanelOpen,
                    topPad = topPad,
                    bottomInset = bottomInset,
                    onDismiss = { queuePanelOpen = false },
                    backdrop = panelBackdrop,
                    modifier = Modifier.fillMaxSize(),
                )
                PlaybackEffectsPanel(
                    bridge = bridge,
                    playback = playback,
                    open = effectsPanelOpen,
                    canExportPoster = lyrics.lyrics.isNotEmpty(),
                    topPad = topPad,
                    bottomInset = bottomInset,
                    onOpenPoster = {
                        effectsPanelOpen = false
                        posterSheetOpen = true
                    },
                    onDismiss = { effectsPanelOpen = false },
                    backdrop = panelBackdrop,
                    modifier = Modifier.fillMaxSize(),
                )
                LyricPosterSheet(
                    bridge = bridge,
                    playback = playback,
                    rows = lyrics.lyrics,
                    activeLyricIndex = lyrics.lyricIndex,
                    open = posterSheetOpen,
                    toasts = toasts,
                    topPad = topPad,
                    bottomInset = bottomInset,
                    onDismiss = { posterSheetOpen = false },
                    backdrop = panelBackdrop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        NoticeStack(toasts, Modifier.fillMaxSize().lyricChrome(motion), bottomInset = 24.dp)
    }
}

/** The artist line: opens the playing artist when the track has a provider identity. */
@Composable
private fun ArtistLine(
    bridge: PlayerBridge,
    playback: PlaybackState,
    style: androidx.compose.ui.text.TextStyle,
    centered: Boolean,
    modifier: Modifier = Modifier,
) {
    val link = LocalLyricInteractive.current && canOpenArtist(playback)
    MarqueeText(
        text = playback.artist,
        style = style,
        centered = centered,
        modifier = if (!link) modifier else modifier
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = null, indication = null) { bridge.lyrics.openPlayingArtist() },
    )
}

/** Two time labels under a progress bar: position left, duration right. */
@Composable
private fun TimeLabels(playback: PlaybackState, modifier: Modifier) {
    val style = uiText(Ui.textMicro, color = ChromeFgTertiary)
    Box(modifier.fillMaxWidth()) {
        BasicText(Ui.formatTime(playback.positionMs), Modifier.align(Alignment.TopStart), style = style)
        BasicText(Ui.formatTime(playback.durationMs), Modifier.align(Alignment.TopEnd), style = style)
    }
}

/** Portrait transport band (120 tall): progress at +18, times 6 below it, transport row 8 above the bottom. */
@Composable
private fun PortraitTransport(
    bridge: PlayerBridge,
    playback: PlaybackState,
    motion: LyricMotion,
    wavy: Boolean,
    onSeek: ((Float) -> Unit)?,
    modifier: Modifier,
) {
    val barH = if (wavy) 16.dp else 4.dp
    Box(modifier) {
        PlayerProgress(
            motion = motion,
            indeterminate = playback.loading,
            wavy = wavy,
            modifier = Modifier.offset(0.dp, 18.dp - 10.dp).fillMaxWidth().lyricChrome(motion),
            seekSlop = 10.dp,
            onSeek = onSeek,
        )
        TimeLabels(playback, Modifier.offset(0.dp, 18.dp + barH + 6.dp).lyricChrome(motion))
        LyricTransportRow(
            bridge = bridge,
            modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 8.dp),
            gap = 18.dp,
        )
    }
}

/**
 * Landscape left column (`lyricLandscapeChrome`): half the page beside the lyrics or
 * the whole page in cover mode (420 ms OutBack), sliding off to the left on the
 * full-width ease and hidden once gone.
 */
@Composable
private fun LandscapeChrome(
    bridge: PlayerBridge,
    playback: PlaybackState,
    motion: LyricMotion,
    coverOnly: Boolean,
    wavy: Boolean,
    vinyl: Boolean,
    pageWidth: Dp,
    pageHeight: Dp,
    onSeek: ((Float) -> Unit)?,
    shown: Boolean,
) {
    val k = motion.fullWidth
    val targetWidth = if (coverOnly) pageWidth else pageWidth / 2
    val width by animateDpAsState(targetWidth, tween(Ui.motionEmphasized, easing = Ui.easePop))
    val targetCover = minOf(targetWidth, pageHeight, maxOf(120.dp, minOf(targetWidth - 96.dp, pageHeight - 248.dp, 360.dp)))
    val cover by animateDpAsState(targetCover, tween(Ui.motionEmphasized, easing = Ui.easePop))
    if (k >= 0.995f) return
    val colW = maxOf(cover, minOf(width - 48.dp, 280.dp))
    val colH = cover + 196.dp
    val interactive = LocalLyricInteractive.current
    val coverTap = if (interactive) Modifier.clickable(interactionSource = null, indication = null) {
        bridge.lyrics.setCoverMode(false)
    } else Modifier
    Box(
        Modifier
            .offset(-width * k, 0.dp)
            .width(width)
            .height(pageHeight),
    ) {
        Box(Modifier.align(Alignment.Center).width(colW).height(colH)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                PlaybackCoverImage(
                    source = playback.coverPath.ifEmpty { playback.coverUrl },
                    playing = playback.playing,
                    vinyl = vinyl,
                    lyricMotion = motion,
                    modifier = Modifier
                        .size(cover)
                        .then(coverTap),
                    radius = cover * LyricCoverRoundness,
                    iconSize = 64.dp,
                    animationActive = shown,
                    shadowAlpha = { ((lyricEase(motion.slide) - 0.2f) / 0.75f).coerceIn(0f, 1f) },
                )
                Spacer(Modifier.height(20.dp))
                MarqueeText(
                    text = playback.title,
                    style = uiText(Ui.textTitle2, bold = true, color = ChromeFg).copy(fontSize = (Ui.textTitle2.value + 2f).sp),
                    centered = true,
                    modifier = Modifier.fillMaxWidth().lyricChrome(motion),
                )
                Spacer(Modifier.height(4.dp))
                ArtistLine(
                    bridge, playback, uiText(Ui.textCallout, color = ChromeFgSecondary), centered = true,
                    modifier = Modifier.fillMaxWidth().lyricChrome(motion),
                )
                Spacer(Modifier.height(22.dp - 10.dp))
                PlayerProgress(
                    motion = motion,
                    indeterminate = playback.loading,
                    wavy = wavy,
                    modifier = Modifier.fillMaxWidth().lyricChrome(motion),
                    seekSlop = 10.dp,
                    onSeek = onSeek,
                )
                TimeLabels(playback, Modifier.offset(0.dp, 6.dp - 10.dp).lyricChrome(motion))
            }
            LyricTransportRow(
                bridge = bridge,
                modifier = Modifier.align(Alignment.BottomStart),
                gap = ((colW - 200.dp) / 4).coerceIn(4.dp, 18.dp),
            )
        }
    }
}

/** Full-width bottom band (`lyricWideChrome`, 152 tall): title, transport, "pos / dur" and progress. */
@Composable
private fun WideChrome(
    bridge: PlayerBridge,
    playback: PlaybackState,
    motion: LyricMotion,
    wavy: Boolean,
    pageWidth: Dp,
    onSeek: ((Float) -> Unit)?,
    modifier: Modifier,
) {
    val titleW = maxOf(140.dp, pageWidth * 0.24f)
    Box(modifier.fillMaxWidth().height(152.dp)) {
        Column(Modifier.offset(28.dp, 18.dp).width(titleW).lyricChrome(motion)) {
            MarqueeText(
                text = playback.title,
                style = uiText(Ui.textTitle2, bold = true, color = ChromeFg),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(3.dp))
            ArtistLine(
                bridge, playback, uiText(Ui.textCallout, color = ChromeFgSecondary), centered = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val rowH = lyricTransportHeight(pageWidth - 56.dp)
        LyricTransportRow(
            bridge = bridge,
            modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 16.dp),
            gap = 20.dp,
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 16.dp, end = 28.dp)
                .height(rowH)
                .lyricChrome(motion),
            contentAlignment = Alignment.CenterEnd,
        ) {
            BasicText(
                text = Ui.formatTime(playback.positionMs) + " / " + Ui.formatTime(playback.durationMs),
                style = uiText(Ui.textCaption, color = ChromeFgTertiary).copy(textAlign = TextAlign.End),
            )
        }
        PlayerProgress(
            motion = motion,
            indeterminate = playback.loading,
            wavy = wavy,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 28.dp, end = 28.dp, bottom = 30.dp - 12.dp)
                .fillMaxWidth()
                .lyricChrome(motion),
            seekSlop = 12.dp,
            onSeek = onSeek,
        )
    }
}

// Playback advances on its own frame clock. Only the progress widget observes it.
@Composable
private fun PlayerProgress(
    motion: LyricMotion,
    indeterminate: Boolean,
    wavy: Boolean,
    modifier: Modifier,
    seekSlop: Dp,
    onSeek: ((Float) -> Unit)?,
) = LyricProgress(motion.progress, indeterminate, wavy, modifier, seekSlop, onSeek)
