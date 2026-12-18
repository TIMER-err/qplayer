package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.DownloadQualities
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import top.yukonga.miuix.kmp.basic.Switch

/** Settings keys behind the dialog's two options (`SettingsCatalog.DOWNLOAD_*_KEY`). */
private const val DownloadCoverKey = "downloadCover"
private const val DownloadLyricsKey = "downloadLyrics"

/**
 * `DownloadQualityDialog.qml`: the quality picker every download entry opens (song menu, row
 * button, multi-select, "download current"). Follows `downloadQualityOpen`; two option
 * switches (cover, lyrics) that write the persisted settings, then five full-width buttons,
 * the "exhigh" default filled and the others tonal. Closing without a choice cancels.
 */
@Composable
internal fun DownloadQualityDialog(host: PageHost) {
    val bridge = host.bridge
    val open by bridge.songActions.state.collectDerived { it.downloadQualityOpen }
    val title by bridge.songActions.state.collectDerived { it.downloadQualityTitle }
    val cover by bridge.songActions.state.collectDerived { it.downloadCover }
    val lyrics by bridge.songActions.state.collectDerived { it.downloadLyrics }
    // Closed locally at once; the core's flag follows on the next publish.
    var dismissed by remember { mutableStateOf(false) }
    LaunchedEffect(open) { if (!open) dismissed = false }

    MiuixDialog(
        show = open && !dismissed,
        onDismissRequest = { dismissed = true },
        icon = "download",
        title = bridge.text("download.quality.title"),
        text = title,
        showAcceptButton = false,
        rejectText = bridge.text("common.cancel"),
        onReject = { bridge.songActions.cancelDownloadQuality() },
        onClosed = {
            if (bridge.songActions.state.value.downloadQualityOpen) bridge.songActions.cancelDownloadQuality()
        },
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Ui.space2)) {
            DownloadOption(bridge.text("download.option.cover"), cover) {
                bridge.settings.setValue(DownloadCoverKey, it)
            }
            DownloadOption(bridge.text("download.option.lyrics"), lyrics) {
                bridge.settings.setValue(DownloadLyricsKey, it)
            }
            Spacer(Modifier.height(Ui.space1))
            DownloadQualities.forEach { quality ->
                MiuixButton(
                    text = bridge.text("menu.download.$quality"),
                    onClick = {
                        bridge.songActions.confirmDownloadQuality(quality)
                        dismissed = true
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    type = if (quality == "exhigh") ButtonType.Filled else ButtonType.FilledTonal,
                )
            }
            // The QML block was 5 × (48 + 8) tall: keep the trailing 8 dp gap.
            Spacer(Modifier.height(0.dp))
        }
    }
}

/** One switch row, styled like the sleep timer's "finish track" row. */
@Composable
private fun DownloadOption(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Ui.colors.surfaceRaised, RoundedCornerShape(Ui.radiusMd))
            .clickable(interactionSource = null, indication = null) { onChange(!checked) }
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = Ui.space3, vertical = Ui.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        BasicText(
            text = label,
            style = uiText(Ui.textBody, color = Ui.colors.textPrimary),
            modifier = Modifier.weight(1f).padding(end = Ui.space2),
        )
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
