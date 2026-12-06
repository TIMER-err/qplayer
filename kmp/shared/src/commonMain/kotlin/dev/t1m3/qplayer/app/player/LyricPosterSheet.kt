package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.LyricRow
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.PlaybackDockedSheet
import dev.t1m3.qplayer.app.design.PlaybackPanelChip
import dev.t1m3.qplayer.app.design.PlaybackPanelDivider
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.NoticeStackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.blur.Backdrop

private const val MaxPosterLines = 6

/**
 * Lyric poster / quote card composer & exporter sheet inside [LyricOverlay].
 * Allows picking 1..6 lyric lines, toggling dark/light theme, previewing live,
 * and exporting a crisp PNG via [renderLyricPosterPng] + [dev.t1m3.qplayer.app.bridge.SystemBridge.saveImagePng].
 */
@Composable
fun LyricPosterSheet(
    bridge: PlayerBridge,
    playback: PlaybackState,
    rows: List<LyricRow>,
    activeLyricIndex: Int,
    open: Boolean,
    toasts: NoticeStackState,
    topPad: Dp,
    bottomInset: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
) {
    val selectableRows = remember(rows) {
        rows.filter { it.text.isNotBlank() }
    }
    var selectedIndices by remember(rows) { mutableStateOf<Set<Int>>(emptySet()) }
    val initialDark = Ui.colors.dark
    var darkTheme by remember(initialDark) { mutableStateOf(initialDark) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(open, selectableRows) {
        if (open && selectableRows.isNotEmpty() && selectedIndices.isEmpty()) {
            val anchor = activeLyricIndex.coerceIn(0, selectableRows.lastIndex)
            val end = (anchor + 1).coerceAtMost(selectableRows.lastIndex)
            selectedIndices = (anchor..end).toSet()
        }
    }

    val selectedLines = remember(selectableRows, selectedIndices) {
        selectedIndices.sorted().mapNotNull { idx ->
            selectableRows.getOrNull(idx)?.let { it.text.trim() to it.translation.trim() }
        }
    }
    val seedArgb = Ui.colors.accent.toArgb()
    val palette = remember(seedArgb, darkTheme) { posterPalette(seedArgb, darkTheme) }
    val atLimit = selectedIndices.size >= MaxPosterLines

    PlaybackDockedSheet(
        open = open,
        title = bridge.text("poster.title"),
        subtitle = bridge.text("poster.selectHint", selectedLines.size),
        topPad = topPad,
        onDismiss = onDismiss,
        modifier = modifier,
        bottomInset = bottomInset,
        backdrop = backdrop,
        headerActions = {
            PlaybackPanelChip(
                label = bridge.text("poster.themeDark"),
                selected = darkTheme,
                compact = true,
                onClick = { darkTheme = true },
            )
            PlaybackPanelChip(
                label = bridge.text("poster.themeLight"),
                selected = !darkTheme,
                compact = true,
                onClick = { darkTheme = false },
            )
        },
    ) { _, _ ->
        // Live poster preview card
        PosterPreviewCard(
            title = playback.title,
            artist = playback.artist,
            coverSource = playback.coverPath.ifEmpty { playback.coverUrl },
            lines = selectedLines,
            palette = palette,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
        )

        PlaybackPanelDivider()

        // Lyric line selector
        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item { Spacer(Modifier.height(6.dp)) }
            itemsIndexed(selectableRows, key = { idx, row -> "${idx}_${row.startMs}" }) { idx, row ->
                val selected = idx in selectedIndices
                val rowEnabled = selected || !atLimit
                val rowShape = RoundedCornerShape(Ui.radiusMd)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = if (rowEnabled) 1f else 0.45f }
                        .clip(rowShape)
                        .background(if (selected) Ui.colors.accentSoft else Color.Transparent, rowShape)
                        .then(
                            if (selected) {
                                Modifier.border(1.dp, Ui.colors.accent.copy(alpha = 0.35f), rowShape)
                            } else Modifier,
                        )
                        .clickable(enabled = rowEnabled) {
                            selectedIndices = if (selected) {
                                selectedIndices - idx
                            } else {
                                selectedIndices + idx
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (selected) Ui.colors.accent else Color.Transparent)
                            .border(1.5.dp, if (selected) Ui.colors.accent else Ui.colors.textSecondary, CircleShape),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            text = row.text.trim(),
                            style = uiText(
                                Ui.textCallout,
                                bold = selected,
                                color = if (selected) Ui.colors.accent else Ui.colors.textPrimary,
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (row.translation.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            BasicText(
                                text = row.translation.trim(),
                                style = uiText(Ui.textMicro, color = Ui.colors.textSecondary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }

        // Footer save button
        PlaybackPanelDivider()
        Box(
            Modifier
                .fillMaxWidth()
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp,
                    bottom = bottomInset + 16.dp,
                ),
        ) {
            MiuixButton(
                text = bridge.text("poster.save"),
                enabled = selectedLines.isNotEmpty() && !saving,
                type = ButtonType.Filled,
                cornerRadius = Ui.radiusFull,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (saving || selectedLines.isEmpty()) return@MiuixButton
                    saving = true
                    val snapshotTitle = playback.title
                    val snapshotArtist = playback.artist
                    val snapshotCover = playback.cover
                    val snapshotLines = selectedLines
                    val snapshotDark = darkTheme
                    scope.launch {
                        val png = withContext(Dispatchers.Default) {
                            renderLyricPosterPng(
                                title = snapshotTitle,
                                artist = snapshotArtist,
                                lines = snapshotLines,
                                coverBytes = snapshotCover,
                                seedArgb = seedArgb,
                                dark = snapshotDark,
                            )
                        }
                        if (png == null || png.isEmpty()) {
                            saving = false
                            toasts.show(bridge.text("poster.saveFailed"))
                            return@launch
                        }
                        val safeBase = snapshotTitle
                            .ifBlank { "qplayer_lyric" }
                            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                            .trim()
                            .take(48)
                            .ifBlank { "qplayer_lyric" }
                        bridge.system.saveImagePng("${safeBase}_poster.png", png) { ok ->
                            saving = false
                            toasts.show(bridge.text(if (ok) "poster.saved" else "poster.saveFailed"))
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun PosterPreviewCard(
    title: String,
    artist: String,
    coverSource: String,
    lines: List<Pair<String, String>>,
    palette: PosterPalette,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(Ui.radiusLg)
    val bgBrush = Brush.linearGradient(
        colors = listOf(Color(palette.bgTop), Color(palette.bgBottom)),
    )
    Column(
        modifier
            .clip(cardShape)
            .background(bgBrush, cardShape)
            .border(1.dp, Color(palette.cardBorder), cardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverImage(
                source = coverSource,
                modifier = Modifier.size(44.dp),
                radius = 8.dp,
                iconSize = 20.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = title.ifBlank { "QPlayer" },
                    style = uiText(Ui.textCallout, bold = true, color = Color(palette.textPrimary)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (artist.isNotBlank()) {
                    BasicText(
                        text = artist,
                        style = uiText(Ui.textMicro, color = Color(palette.textSecondary)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(palette.divider)))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((main, trans) in lines.take(MaxPosterLines)) {
                BasicText(
                    text = main,
                    style = uiText(Ui.textCallout, bold = true, color = Color(palette.textPrimary)),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (trans.isNotEmpty()) {
                    BasicText(
                        text = trans,
                        style = uiText(Ui.textMicro, color = Color(palette.textSecondary)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            BasicText(
                text = "QPLAYER",
                style = uiText(Ui.textMicro, bold = true, color = Color(palette.textMuted)),
            )
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color(palette.accent)),
            )
        }
    }
}
