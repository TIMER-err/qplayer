package dev.t1m3.qplayer.app.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.PlaybackDockedSheet
import dev.t1m3.qplayer.app.design.PlaybackPanelChip
import dev.t1m3.qplayer.app.design.PlaybackPanelDivider
import dev.t1m3.qplayer.app.design.PlaybackPanelSection
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.blur.Backdrop
import kotlin.math.roundToInt

private const val SpeedKey = "playbackSpeed"
private const val EqKey = "equalizerPreset"
private const val LoudnessKey = "loudnessNormalization"
private const val LoudnessGainKey = "loudnessGainDb"

private val SpeedOptionKeys = listOf(
    "settings.playbackSpeed.0_5x",
    "settings.playbackSpeed.0_75x",
    "settings.playbackSpeed.1_0x",
    "settings.playbackSpeed.1_25x",
    "settings.playbackSpeed.1_5x",
    "settings.playbackSpeed.2_0x",
)

private val EqOptionKeys = listOf(
    "settings.equalizerPreset.off",
    "settings.equalizerPreset.pop",
    "settings.equalizerPreset.rock",
    "settings.equalizerPreset.jazz",
    "settings.equalizerPreset.classical",
    "settings.equalizerPreset.vocal",
    "settings.equalizerPreset.bassBoost",
)

private val QualityOptions = listOf(
    "standard" to "effects.quality.standard",
    "higher" to "effects.quality.higher",
    "exhigh" to "effects.quality.exhigh",
    "lossless" to "effects.quality.lossless",
)

/**
 * Quick audio effects, quality/source switcher, A-B loop, and lyric poster entry panel
 * inside [LyricOverlay]. Styled like [LyricQueuePanel]:
 * - Landscape: docked right drawer.
 * - Portrait: floating bottom sheet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybackEffectsPanel(
    bridge: PlayerBridge,
    playback: PlaybackState,
    open: Boolean,
    canExportPoster: Boolean,
    topPad: Dp,
    bottomInset: Dp,
    onOpenPoster: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
) {
    val settings by bridge.settings.state.collectAsState()
    val hasSpeed = settings.has(SpeedKey)
    val hasEq = settings.has(EqKey)
    val hasLoudness = settings.has(LoudnessKey)
    val hasLoudnessGain = settings.has(LoudnessGainKey)
    val speedIndex = settings.int(SpeedKey, 2)
    val eqIndex = settings.int(EqKey, 0)
    val loudnessOn = settings.bool(LoudnessKey)
    val savedGain = settings.int(LoudnessGainKey, 5)
    var gainSlider by remember { mutableIntStateOf(savedGain) }
    LaunchedEffect(savedGain, open) { if (open) gainSlider = savedGain }

    var pendingStartMs by remember(playback.currentMediaId, playback.currentFilePath) {
        mutableLongStateOf(-1L)
    }
    LaunchedEffect(playback.abLoopStartMs) {
        if (playback.abLoopStartMs >= 0L) pendingStartMs = -1L
    }

    val activeStartMs = if (pendingStartMs >= 0L) pendingStartMs else playback.abLoopStartMs
    val loopActive = playback.abLoopStartMs >= 0L && playback.abLoopEndMs > playback.abLoopStartMs

    PlaybackDockedSheet(
        open = open,
        title = bridge.text("effects.title"),
        topPad = topPad,
        onDismiss = onDismiss,
        modifier = modifier,
        bottomInset = bottomInset,
        backdrop = backdrop,
    ) { _, _ ->
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = 16.dp,
                    bottom = bottomInset + 24.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (hasSpeed) {
                PlaybackPanelSection(bridge.text("effects.speed")) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SpeedOptionKeys.forEachIndexed { idx, key ->
                            PlaybackPanelChip(
                                label = bridge.text(key),
                                selected = speedIndex == idx,
                                onClick = { bridge.settings.setValue(SpeedKey, idx) },
                            )
                        }
                    }
                }
            }

            if (hasEq) {
                PlaybackPanelSection(bridge.text("effects.eq")) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EqOptionKeys.forEachIndexed { idx, key ->
                            PlaybackPanelChip(
                                label = bridge.text(key),
                                selected = eqIndex == idx,
                                onClick = { bridge.settings.setValue(EqKey, idx) },
                            )
                        }
                    }
                }
            }

            if (hasLoudness) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            text = bridge.text("effects.loudness"),
                            style = uiText(Ui.textCallout, bold = true, color = Ui.colors.textPrimary),
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = loudnessOn,
                            onCheckedChange = { bridge.settings.setValue(LoudnessKey, it) },
                        )
                    }
                    if (loudnessOn && hasLoudnessGain) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            BasicText(
                                text = bridge.text("effects.loudnessGain", gainSlider),
                                style = uiText(Ui.textCaption, color = Ui.colors.textSecondary),
                            )
                            Slider(
                                value = gainSlider.toFloat(),
                                onValueChange = { gainSlider = it.roundToInt().coerceIn(1, 12) },
                                onValueChangeFinished = { bridge.settings.setValue(LoudnessGainKey, gainSlider) },
                                valueRange = 1f..12f,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            if (playback.currentProvider.isNotEmpty()) {
                PlaybackPanelSection(bridge.text("effects.quality")) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for ((level, key) in QualityOptions) {
                            PlaybackPanelChip(
                                label = bridge.text(key),
                                selected = playback.currentQuality.equals(level, ignoreCase = true),
                                onClick = { bridge.playback.switchCurrentQuality(level) },
                            )
                        }
                    }
                }

                if (playback.availableCrossSources.isNotEmpty()) {
                    val providers = remember(playback.currentProvider, playback.availableCrossSources) {
                        buildList {
                            add(playback.currentProvider)
                            for (p in playback.availableCrossSources) {
                                if (p.isNotBlank() && p != playback.currentProvider && !contains(p)) add(p)
                            }
                        }
                    }
                    PlaybackPanelSection(bridge.text("effects.source")) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (providerId in providers) {
                                val isCurrent = providerId == playback.currentProvider
                                PlaybackPanelChip(
                                    label = providerId,
                                    selected = isCurrent,
                                    onClick = {
                                        if (!isCurrent) bridge.playback.switchCurrentSource(providerId)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (playback.durationMs > 0L) {
                PlaybackPanelSection(bridge.text("abLoop.title")) {
                    if (loopActive) {
                        BasicText(
                            text = bridge.text(
                                "abLoop.active",
                                Ui.formatTime(playback.abLoopStartMs),
                                Ui.formatTime(playback.abLoopEndMs),
                            ),
                            style = uiText(Ui.textCaption, bold = true, color = Ui.colors.accent),
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val aLabel = if (pendingStartMs >= 0L) {
                            "${bridge.text("abLoop.setA")} (${Ui.formatTime(pendingStartMs)})"
                        } else {
                            bridge.text("abLoop.setA")
                        }
                        PlaybackPanelChip(
                            label = aLabel,
                            selected = pendingStartMs >= 0L || loopActive,
                            onClick = {
                                val pos = bridge.playback.state.value.positionMs.coerceAtLeast(0L)
                                if (playback.abLoopEndMs > pos + 300L) {
                                    bridge.playback.setAbLoop(pos, playback.abLoopEndMs)
                                    pendingStartMs = -1L
                                } else {
                                    pendingStartMs = pos
                                }
                            },
                        )
                        PlaybackPanelChip(
                            label = bridge.text("abLoop.setB"),
                            selected = loopActive,
                            enabled = activeStartMs >= 0L,
                            onClick = {
                                val pos = bridge.playback.state.value.positionMs
                                if (activeStartMs >= 0L && pos > activeStartMs + 300L) {
                                    bridge.playback.setAbLoop(activeStartMs, pos)
                                    pendingStartMs = -1L
                                }
                            },
                        )
                        PlaybackPanelChip(
                            label = bridge.text("abLoop.clear"),
                            selected = false,
                            enabled = loopActive || pendingStartMs >= 0L,
                            onClick = {
                                pendingStartMs = -1L
                                bridge.playback.clearAbLoop()
                            },
                        )
                    }
                }
            }

            if (canExportPoster) {
                PlaybackPanelDivider()
                MiuixButton(
                    text = bridge.text("poster.open"),
                    onClick = onOpenPoster,
                    type = ButtonType.Filled,
                    cornerRadius = Ui.radiusFull,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
