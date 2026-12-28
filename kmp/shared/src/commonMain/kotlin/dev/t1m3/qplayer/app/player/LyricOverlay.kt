package dev.t1m3.qplayer.app.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.LocalClaudeDesign
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SettingValue
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.MarqueeText
import dev.t1m3.qplayer.app.components.pop
import dev.t1m3.qplayer.app.components.rememberPop
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.BackPriority
import dev.t1m3.qplayer.app.shell.NoticeStack
import dev.t1m3.qplayer.app.shell.NoticeStackState
import dev.t1m3.qplayer.app.shell.ShellBackHandler
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import kotlin.math.roundToLong

// Chrome palette: white on dark backdrops, dark charcoal on light paper (e.g. Claude resolve/couplet).
private val ChromeFg = Color(0xFFFFFFFF)
private val ChromeFgSecondary = Color(0xB3FFFFFF)
private val ChromeFgTertiary = Color(0x80FFFFFF)
private val ChromeActiveFill = Color(0x2EFFFFFF)
private val LightChromeFg = Color(0xFF262420)
private val LightChromeFgSecondary = Color(0xB3262420)
private val LightChromeFgTertiary = Color(0x80262420)
private val LightChromeActiveFill = Color(0x1F262420)

private const val FullWidthKey = "lyricFullWidth"
internal val LyricCreditBand = 48.dp

/** Lyric-page progress style: `lyricProgressStyle == 0` is the wave. */
private fun wavyProgress(values: Map<String, SettingValue>): Boolean =
    (values["lyricProgressStyle"] as? SettingValue.Integer)?.value == 0

/** `lyricCoverStyle == 1` is the vinyl record. */
private fun vinylCover(values: Map<String, SettingValue>): Boolean =
    (values["lyricCoverStyle"] as? SettingValue.Integer)?.value == 1

private fun canOpenArtist(playback: PlaybackState): Boolean =
    playback.playingArtistIdsCsv.isNotEmpty() || playback.playingArtistId != 0L

private fun canOpenAlbum(playback: PlaybackState): Boolean =
    playback.playingAlbumMediaId.isNotEmpty() || playback.currentMediaId.contains(':')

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
    captionStage: Boolean = false,
    stageBackdrop: Backdrop? = null,
    onSleepTimerRequested: () -> Unit,
) {
    val playback by bridge.playback.state.collectAsState()
    val lyrics by bridge.lyrics.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val system by bridge.system.state.collectAsState()
    val coverOnly = lyrics.lyricsCoverOnly || lyrics.coverModeManual
    val wavy = wavyProgress(settings.values)
    val vinyl = vinylCover(settings.values)
    val bottomInset = system.insets.bottom.dp
    val credit = lyrics.attribution?.takeIf { captionStage || !coverOnly }
    val creditBand = if (credit == null) 0.dp else LyricCreditBand
    val interactive = LocalLyricInteractive.current
    val shown by remember(motion) { derivedStateOf { motion.slide > 0.001f } }

    var offsetPanelOpen by remember { mutableStateOf(false) }
    var queuePanelOpen by remember { mutableStateOf(false) }
    var panelSynced by remember { mutableStateOf(false) }
    LaunchedEffect(offsetPanelOpen) {
        if (panelSynced || offsetPanelOpen) bridge.lyrics.setLyricOffsetPanelOpen(offsetPanelOpen)
        panelSynced = true
    }
    // Host actions can close the page too; drop the local panel with it.
    LaunchedEffect(lyrics.lyricsOpen) {
        if (!lyrics.lyricsOpen) {
            offsetPanelOpen = false
            queuePanelOpen = false
            if (lyrics.songCommentsPanelOpen) bridge.lyrics.setSongCommentsPanelOpen(false)
        }
    }
    ShellBackHandler(
        BackPriority.LyricOverlay,
        enabled = (offsetPanelOpen || lyrics.songCommentsPanelOpen || queuePanelOpen) && interactive,
    ) {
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
        val lightChrome = motion.lightChrome
        val claudeMonochrome = LocalClaudeDesign.current
        val immersive = LocalImmersiveLyrics.current
        val fg = if (lightChrome) LightChromeFg else ChromeFg
        val fgSecondary = if (lightChrome) LightChromeFgSecondary else ChromeFgSecondary
        val fgTertiary = if (lightChrome) LightChromeFgTertiary else ChromeFgTertiary
        val activeFill = if (lightChrome) LightChromeActiveFill else ChromeActiveFill

        // Portrait only has a cover endpoint in cover mode. Otherwise the small
        // MiniPlayer art flies toward the centre and fades on its own.
        val pCoverAlpha = animateFloatAsState(if (coverOnly) 1f else 0f, tween(260, easing = Ui.easeEnter))
        val pCoverScale = animateFloatAsState(if (coverOnly) 1f else 0.95f, tween(260, easing = Ui.easePop))
        val coverFading by remember(pCoverAlpha) { derivedStateOf { pCoverAlpha.value > 0.01f } }
        if (!captionStage && !landscape && (coverOnly || coverFading)) {
            val coverSize = minOf(w, h, maxOf(160.dp, minOf(w - 96.dp, h - 360.dp, 420.dp)))
            val coverTap = if (interactive) Modifier.clickable(interactionSource = null, indication = null) {
                bridge.lyrics.setCoverMode(false)
            } else Modifier
            PlaybackCoverImage(
                playback = playback,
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
            contentColor = fg,
        )
        if (settings.has(KeepAwakeKey)) {
            val awake = settings.bool(KeepAwakeKey)
            KeepAwakeButton(
                bridge = bridge,
                awake = awake,
                foreground = fg,
                activeColor = when {
                    claudeMonochrome -> fg
                    lightChrome -> Color(0xFFB36B16)
                    else -> Color(0xFFFFDA92)
                },
                modifier = Modifier.offset(52.dp, topPad).lyricChrome(motion),
                enabled = interactive,
                onChanged = { next ->
                    toasts.show(bridge.text(if (next) "lyric.keepAwake.on" else "lyric.keepAwake.off"))
                },
            )
        }
        var rightSlot = 1
        GlyphIconButton(
            icon = "sync",
            onClick = {
                val next = !offsetPanelOpen
                offsetPanelOpen = next
                if (next) {
                    queuePanelOpen = false
                    if (lyrics.songCommentsPanelOpen) bridge.lyrics.setSongCommentsPanelOpen(false)
                }
            },
            modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion),
            enabled = interactive,
            containerColor = if (offsetPanelOpen || lyrics.lyricOffsetMs != 0) activeFill else Color.Transparent,
            contentColor = fg,
        )
        GlyphIconButton(
            icon = "queue_music",
            onClick = {
                val next = !queuePanelOpen
                queuePanelOpen = next
                if (next) {
                    offsetPanelOpen = false
                    if (lyrics.songCommentsPanelOpen) bridge.lyrics.setSongCommentsPanelOpen(false)
                }
            },
            modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion),
            enabled = interactive,
            containerColor = if (queuePanelOpen) activeFill else Color.Transparent,
            contentColor = fg,
        )
        if (immersive != null && (!lyrics.lyricsCoverOnly || immersive.active)) {
            GlyphIconButton(
                icon = "auto_awesome",
                onClick = {
                    if (!immersive.active && lyrics.coverModeManual) bridge.lyrics.setCoverMode(false)
                    immersive.onToggle()
                },
                modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion),
                enabled = interactive,
                containerColor = if (immersive.active) activeFill else Color.Transparent,
                contentColor = fg,
            )
        }
        if (!captionStage && !coverOnly) {
            GlyphIconButton(
                icon = "image",
                onClick = { bridge.lyrics.setCoverMode(true) },
                modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion),
                enabled = interactive,
                contentColor = fg,
            )
        }
        val showFullWidth = !captionStage && landscape && !coverOnly && settings.has(FullWidthKey)
        if (showFullWidth) {
            val wide = settings.bool(FullWidthKey)
            GlyphIconButton(
                icon = if (wide) "fullscreen_exit" else "fullscreen",
                onClick = { bridge.settings.setValue(FullWidthKey, !wide) },
                modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion),
                enabled = interactive,
                containerColor = if (wide) activeFill else Color.Transparent,
                contentColor = fg,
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
                    }
                    bridge.lyrics.setSongCommentsPanelOpen(next)
                },
                modifier = Modifier.offset(w - 46.dp * rightSlot++, topPad).lyricChrome(motion),
                enabled = interactive,
                containerColor = if (lyrics.songCommentsPanelOpen) activeFill else Color.Transparent,
                contentColor = fg,
            )
        }
        val sleepTimerActive = playback.sleepTimerRemainingMinutes > 0 || playback.sleepTimerWaitingTrackEnd
        if (sleepTimerActive) {
            val pillLeft = if (settings.has(KeepAwakeKey)) 98.dp else 52.dp
            val pillRightReserve = 46.dp * (rightSlot - 1) + 12.dp
            val pillMaxW = (w - pillLeft - pillRightReserve).coerceAtLeast(0.dp)
            if (pillMaxW >= 44.dp) {
                val label = if (playback.sleepTimerWaitingTrackEnd) {
                    bridge.text("sleepTimer.waitingTrackEndShort")
                } else {
                    bridge.text("sleepTimer.remainingShort", playback.sleepTimerRemainingMinutes)
                }
                val pillShape = RoundedCornerShape(14.dp)
                val showLabel = pillMaxW >= 80.dp
                Box(
                    modifier = Modifier
                        .offset(pillLeft, topPad)
                        .height(44.dp)
                        .widthIn(min = 44.dp, max = pillMaxW)
                        .lyricChrome(motion)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .semantics { if (!showLabel) contentDescription = label }
                        .clickable(
                            enabled = interactive,
                            role = Role.Button,
                            onClickLabel = bridge.text("sleepTimer.title"),
                            onClick = onSleepTimerRequested,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier.height(28.dp)
                            .background(activeFill, pillShape)
                            .border(1.dp, fg.copy(alpha = 0.16f), pillShape)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Glyph("bedtime", size = 15.dp, color = fg)
                        if (showLabel) {
                            BasicText(
                                text = label,
                                style = uiText(Ui.textCaption, color = fg),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (captionStage) {
            if (!landscape || w < 620.dp) {
                Column(Modifier.offset(0.dp, topPad + 42.dp).fillMaxWidth().padding(horizontal = 28.dp).lyricChrome(motion)) {
                    TitleLine(
                        bridge = bridge,
                        playback = playback,
                        style = uiText(Ui.textTitle1, bold = true, color = fg),
                        centered = false,
                    )
                    Spacer(Modifier.height(4.dp))
                    ArtistLine(bridge, playback, uiText(Ui.textBody, color = fgSecondary), centered = false)
                }
            }
            CaptionStageCapsuleChrome(
                bridge = bridge,
                playback = playback,
                motion = motion,
                wavy = wavy,
                pageWidth = w,
                stageBackdrop = stageBackdrop,
                onSeek = if (interactive) ::seekRatio else null,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomInset + 18.dp + creditBand),
            )
        } else if (!landscape) {
            // ---- portrait title / artist ----------------------------------------------
            Column(Modifier.offset(0.dp, topPad + 42.dp).fillMaxWidth().padding(horizontal = 28.dp).lyricChrome(motion)) {
                TitleLine(
                    bridge = bridge,
                    playback = playback,
                    style = uiText(Ui.textTitle1, bold = true, color = fg),
                    centered = false,
                )
                Spacer(Modifier.height(4.dp))
                ArtistLine(bridge, playback, uiText(Ui.textBody, color = fgSecondary), centered = false)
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
                    .padding(start = 28.dp, end = 28.dp, bottom = bottomInset + 12.dp + creditBand)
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
                    modifier = Modifier.offset(0.dp, h - (152.dp + creditBand) * fullWidthK),
                )
            }
        }

        if (credit != null) {
            LyricCredit(
                name = credit.name,
                color = fgSecondary,
                enabled = interactive,
                modifier = Modifier
                    .align(if (landscape && !captionStage) Alignment.BottomEnd else Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = bottomInset)
                    .lyricChrome(motion),
                onClick = { bridge.lyrics.openAttribution(credit) },
            )
        }

        // ---- offset panel ------------------------------------------------------------
        if (offsetPanelOpen && interactive) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = null, indication = null) { offsetPanelOpen = false },
            )
        }
        if (interactive) {
            LyricOffsetPanel(
                bridge = bridge,
                open = offsetPanelOpen,
                offsetMs = lyrics.lyricOffsetMs,
                parentWidth = w,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = topPad + 48.dp, end = 6.dp),
            )
            SongCommentsPanel(
                bridge = bridge,
                lyrics = lyrics,
                topPad = topPad,
                bottomInset = bottomInset,
                onDismiss = { bridge.lyrics.setSongCommentsPanelOpen(false) },
                modifier = Modifier.fillMaxSize(),
            )
            LyricQueuePanel(
                bridge = bridge,
                open = queuePanelOpen,
                topPad = topPad,
                bottomInset = bottomInset,
                onDismiss = { queuePanelOpen = false },
                modifier = Modifier.fillMaxSize(),
            )
        }

        NoticeStack(toasts, Modifier.fillMaxSize().lyricChrome(motion), bottomInset = 24.dp)
    }
}

@Composable
internal fun LyricCredit(
    name: String,
    color: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier.heightIn(min = LyricCreditBand).widthIn(min = LyricCreditBand)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = name,
            style = uiText(Ui.textCaption, color = color).copy(textDecoration = TextDecoration.Underline),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The title line: opens the playing album when the track has a provider identity. */
@Composable
private fun TitleLine(
    bridge: PlayerBridge,
    playback: PlaybackState,
    style: androidx.compose.ui.text.TextStyle,
    centered: Boolean,
    modifier: Modifier = Modifier,
) {
    val link = LocalLyricInteractive.current && canOpenAlbum(playback)
    MarqueeText(
        text = playback.title,
        style = style,
        centered = centered,
        modifier = if (!link) modifier else modifier
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = null, indication = null) { bridge.lyrics.openPlayingAlbum() },
    )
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
private fun TimeLabels(playback: PlaybackState, modifier: Modifier, color: Color = ChromeFgTertiary) {
    val style = uiText(Ui.textMicro, color = color)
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
    val light = motion.lightChrome
    Box(modifier) {
        PlayerProgress(
            motion = motion,
            indeterminate = playback.loading,
            wavy = wavy,
            modifier = Modifier.offset(0.dp, 18.dp - 10.dp).fillMaxWidth().lyricChrome(motion),
            seekSlop = 10.dp,
            onSeek = onSeek,
        )
        TimeLabels(
            playback,
            Modifier.offset(0.dp, 18.dp + barH + 6.dp).lyricChrome(motion),
            color = if (light) LightChromeFgTertiary else ChromeFgTertiary,
        )
        LyricTransportRow(
            bridge = bridge,
            modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 8.dp),
            gap = 18.dp,
            lightChrome = light,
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
                    playback = playback,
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
                TitleLine(
                    bridge = bridge,
                    playback = playback,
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
    fg: Color = ChromeFg,
    fgSecondary: Color = ChromeFgSecondary,
    fgTertiary: Color = ChromeFgTertiary,
) {
    val titleW = maxOf(140.dp, pageWidth * 0.24f)
    Box(modifier.fillMaxWidth().height(152.dp)) {
        Column(Modifier.offset(28.dp, 18.dp).width(titleW).lyricChrome(motion)) {
            TitleLine(
                bridge = bridge,
                playback = playback,
                style = uiText(Ui.textTitle2, bold = true, color = fg),
                centered = false,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(3.dp))
            ArtistLine(
                bridge, playback, uiText(Ui.textCallout, color = fgSecondary), centered = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val rowH = lyricTransportHeight(pageWidth - 56.dp)
        LyricTransportRow(
            bridge = bridge,
            modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 16.dp),
            gap = 20.dp,
            lightChrome = motion.lightChrome,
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
                style = uiText(Ui.textCaption, color = fgTertiary).copy(textAlign = TextAlign.End),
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

/**
 * Claude 模式底部居中磨砂悬浮圆胶囊（支持空格键或单击左侧圆形封面暂停/播放）：
 * 同心圆布局（外半圆 22dp = 内部 32dp 正圆封面半径 16dp + 均匀边距 6dp），
 * 从左到右依次为圆形封面、xx:xx / xx:xx 播放进度、白色可拖动进度条。
 */
@Composable
private fun CaptionStageCapsuleChrome(
    bridge: PlayerBridge,
    playback: PlaybackState,
    motion: LyricMotion,
    wavy: Boolean,
    pageWidth: Dp,
    stageBackdrop: Backdrop?,
    onSeek: ((Float) -> Unit)?,
    modifier: Modifier,
) {
    val interactive = LocalLyricInteractive.current
    val coverPop = rememberPop()
    val capsuleWidth = minOf(maxOf(232.dp, pageWidth - 96.dp), 312.dp)
    val capsuleShape = RoundedCornerShape(22.dp)
    val glassTint = if (motion.lightChrome) Color(0xAD1F1E1B) else Color(0x78121815)
    val borderColor = if (motion.lightChrome) Color(0x26FFFFFF) else Color(0x2EFFFFFF)
    val glassModifier = if (stageBackdrop != null && isRuntimeShaderSupported()) {
        Modifier.drawBackdrop(
            backdrop = stageBackdrop,
            shape = { capsuleShape },
            effects = { blur(20.dp.toPx()) },
            highlight = { null },
            onDrawSurface = { drawRect(glassTint) },
        )
    } else {
        Modifier.background(glassTint, capsuleShape)
    }

    Row(
        modifier = modifier
            .width(capsuleWidth)
            .height(44.dp)
            .lyricChrome(motion)
            .then(glassModifier)
            .border(1.dp, borderColor, capsuleShape)
            .clip(capsuleShape)
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(
            source = playback.coverPath.ifEmpty { playback.coverUrl },
            modifier = Modifier
                .size(32.dp)
                .pop(coverPop)
                .then(
                    if (interactive) {
                        Modifier
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(interactionSource = null, indication = null) {
                                coverPop.play(0.90f)
                                bridge.playback.toggle()
                            }
                    } else Modifier,
                ),
            radius = 16.dp,
            icon = "music_note",
            crop = true,
        )
        Spacer(Modifier.width(10.dp))
        BasicText(
            text = Ui.formatTime(playback.positionMs) + " / " + Ui.formatTime(playback.durationMs),
            style = uiText(Ui.textMicro, color = Color(0xF2FFFFFF)),
        )
        Spacer(Modifier.width(10.dp))
        LyricProgress(
            value = motion.progress,
            indeterminate = playback.loading,
            wavy = wavy,
            modifier = Modifier.weight(1f),
            seekSlop = 10.dp,
            onSeek = onSeek,
            lightChrome = false,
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
) = LyricProgress(motion.progress, indeterminate, wavy, modifier, seekSlop, onSeek, motion.lightChrome)
