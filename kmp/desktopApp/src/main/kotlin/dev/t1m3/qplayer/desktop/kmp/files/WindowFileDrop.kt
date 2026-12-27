package dev.t1m3.qplayer.desktop.kmp.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.util.Logger
import java.awt.datatransfer.DataFlavor
import java.io.File
import java.util.Locale

/** What a drop onto the main window does with each file it carries. */
internal enum class DroppedKind { Plugin, Playlist }

internal fun droppedKind(path: String): DroppedKind? {
    val name = path.trim().lowercase(Locale.ROOT)
    return when {
        name.endsWith(".qplug") -> DroppedKind.Plugin
        name.endsWith(".qpl.json") || name.endsWith(".qpl") -> DroppedKind.Playlist
        else -> null
    }
}

/**
 * Files dropped onto the window: the first `.qplug` opens the same install warning as
 * Settings → import from file (one dialog per drop, so a folder drop cannot stack them);
 * every `.qpl.json` imports as a local playlist.
 */
internal fun handleDroppedFiles(controller: PlayerController, paths: List<String>) {
    val plugin = paths.firstOrNull { droppedKind(it) == DroppedKind.Plugin }
    val playlists = paths.filter { droppedKind(it) == DroppedKind.Playlist }
    if (plugin == null && playlists.isEmpty()) return
    if (plugin != null) {
        // The lyric page and Tempera cover the dialog layer; close them so the warning shows.
        if (controller.lyricsOpen.peek() == true) controller.setLyricsOpen(false)
        if (controller.temperaOpen.peek() == true) controller.setTemperaOpen(false)
        controller.inspectPluginPackage(plugin)
    }
    for (path in playlists) controller.importLocalPlaylistFile(path)
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.windowFileDrop(controller: PlayerController): Modifier {
    val target = remember(controller) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val paths = droppedPaths(event)
                if (paths.none { droppedKind(it) != null }) return false
                handleDroppedFiles(controller, paths)
                return true
            }
        }
    }
    return dragAndDropTarget(
        shouldStartDragAndDrop = { event -> droppedPaths(event).any { droppedKind(it) != null } },
        target = target,
    )
}

@OptIn(ExperimentalComposeUiApi::class)
private fun droppedPaths(event: DragAndDropEvent): List<String> = try {
    val transferable = event.awtTransferable
    if (transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
        (transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>)
            .orEmpty().mapNotNull { (it as? File)?.absolutePath }
    } else {
        emptyList()
    }
} catch (error: Exception) {
    Logger.warn("read dropped files failed: {}", error.toString())
    emptyList()
}
