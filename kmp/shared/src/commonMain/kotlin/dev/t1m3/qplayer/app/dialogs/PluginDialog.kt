package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.components.PluginDialogInputs
import dev.t1m3.qplayer.app.components.PluginDialogNode
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.parsePluginDialogDescription
import dev.t1m3.qplayer.app.shell.PageHost
import kotlinx.coroutines.delay

/** The QML dialog declared ten fixed node slots; later body entries were never drawn. */
private const val MaxNodes = 10

/**
 * `PluginDialog.qml`: the one dialog every plugin contribution renders into, from the
 * validated JSON description in `pluginDialog.json` (no plugin UI code is loaded). Follows
 * `pluginDialog.open`; a new `sessionRevision` reseeds edited fields; the plugin's
 * `refreshMs` (at least 500 ms) drives `pluginDialogRefresh` while open.
 */
@Composable
internal fun PluginDialog(host: PageHost) {
    val bridge = host.bridge
    val dialog by bridge.plugins.state.collectDerived { it.dialog }
    val description = remember(dialog.json) {
        if (dialog.json.isEmpty()) null else parsePluginDialogDescription(dialog.json)
    }
    val body = description?.body.orEmpty()
    val inputs = remember { PluginDialogInputs() }
    var shown by remember { mutableStateOf(false) }

    OnChange(dialog.open) { shown = it }

    val refreshMs = description?.refreshMs ?: 0L
    LaunchedEffect(dialog.open, refreshMs) {
        if (!dialog.open || refreshMs <= 0L) return@LaunchedEffect
        while (true) {
            delay(maxOf(500L, refreshMs))
            bridge.plugins.pluginDialogRefresh()
        }
    }

    MiuixDialog(
        show = shown,
        onDismissRequest = { shown = false },
        icon = description?.icon?.takeIf { it.isNotEmpty() } ?: "extension",
        title = description?.title?.takeIf { it.isNotEmpty() } ?: dialog.title,
        text = when {
            dialog.error.isNotEmpty() -> dialog.error
            body.isEmpty() -> bridge.text("common.loading")
            else -> ""
        },
        showAcceptButton = false,
        rejectText = bridge.text("common.close"),
        onReject = { bridge.plugins.closePluginDialog() },
        onClosed = { bridge.plugins.closePluginDialog() },
        content = if (body.isEmpty()) null else {
            {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    body.take(MaxNodes).forEachIndexed { index, node ->
                        key(index) {
                            PluginDialogNode(
                                node = node,
                                inputs = inputs,
                                sessionRevision = dialog.sessionRevision,
                                busy = dialog.busy,
                                onSubmit = { actionId ->
                                    bridge.plugins.pluginDialogAction(actionId, inputs.toJson(body.take(MaxNodes)))
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}
