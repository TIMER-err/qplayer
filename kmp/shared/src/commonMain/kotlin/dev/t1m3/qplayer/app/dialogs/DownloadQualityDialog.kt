package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.DownloadQualities
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * `DownloadQualityDialog.qml`: the quality picker the song menu's Download entry opens
 * (`requestDownloadQuality`). Follows `downloadQualityOpen`; five full-width buttons, the
 * "exhigh" default filled and the others tonal. Closing without a choice cancels.
 */
@Composable
internal fun DownloadQualityDialog(host: PageHost) {
    val bridge = host.bridge
    val open by bridge.songActions.state.collectDerived { it.downloadQualityOpen }
    val title by bridge.songActions.state.collectDerived { it.downloadQualityTitle }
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
