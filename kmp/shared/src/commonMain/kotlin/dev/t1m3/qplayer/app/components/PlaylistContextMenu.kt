package dev.t1m3.qplayer.app.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpOffset
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.PlaylistItem

/**
 * The QML `PlaylistContextMenu` (an outlined [MiuixMenu]) for playlist cards and rows:
 * play now, open, the "add playlist to local playlist" follow submenu (source playlists
 * only: an id with `:` that is not `local:playlist:`), a separator, copy link, and
 * unsubscribe / delete when the playlist is [subscribed][PlaylistItem.subscribed] /
 * [deletable][PlaylistItem.deletable]. The model is built when the menu opens, from the
 * live local playlists and their follow state.
 *
 * [onOpen], [onDelete] and [onUnsubscribe] are raised for the page (delete needs its
 * confirmation dialog). Place inside the anchor's layout; [offset] from its top-left.
 */
@Composable
fun PlaylistContextMenu(
    bridge: PlayerBridge,
    playlist: PlaylistItem?,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onOpen: () -> Unit,
    offset: DpOffset = DpOffset.Zero,
    onDelete: () -> Unit = {},
    onUnsubscribe: () -> Unit = {},
) {
    val open by rememberUpdatedState(onOpen)
    val delete by rememberUpdatedState(onDelete)
    val unsubscribe by rememberUpdatedState(onUnsubscribe)
    var entries by remember { mutableStateOf<List<MenuEntry>?>(null) }
    LaunchedEffect(expanded, playlist) {
        // Rebuilt on every open; kept while closing so the exit animation shows the same rows.
        if (expanded && playlist != null && playlist.id.isNotEmpty()) {
            entries = null
            entries = buildPlaylistMenu(bridge, playlist, { open() }, { delete() }, { unsubscribe() })
        }
    }
    val model = entries
    MiuixMenu(
        expanded = expanded && model != null,
        onDismissRequest = onDismissRequest,
        entries = model.orEmpty(),
        offset = offset,
        outlined = true,
    )
}

private suspend fun buildPlaylistMenu(
    bridge: PlayerBridge,
    playlist: PlaylistItem,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onUnsubscribe: () -> Unit,
): List<MenuEntry> {
    val pid = playlist.id
    val items = mutableListOf<MenuEntry>(
        MenuEntry.Item(bridge.text("menu.playNow"), "play_arrow") { bridge.library.playMediaPlaylist(pid) },
        MenuEntry.Item(bridge.text("menu.openPlaylist"), "queue_music", action = onOpen),
    )
    if (!pid.startsWith("local:playlist:") && pid.contains(':')) {
        items += MenuEntry.Item(
            bridge.text("playlist.local.addPlaylistTo"),
            "library_add",
            subItems = followSubItems(bridge, pid),
        )
    }
    items += MenuEntry.Separator
    items += MenuEntry.Item(bridge.text("menu.copyLink"), "link") {
        if (pid.contains(':')) bridge.songActions.shareMedia(pid)
        else pid.toLongOrNull()?.let { bridge.library.copyPlaylistLink(it) }
    }
    if (playlist.subscribed) {
        items += MenuEntry.Item(bridge.text("menu.unsubscribePlaylist"), "bookmark_remove", action = onUnsubscribe)
    }
    if (playlist.deletable) {
        items += MenuEntry.Item(bridge.text("menu.deletePlaylist"), "delete", action = onDelete)
    }
    return items
}

private suspend fun followSubItems(bridge: PlayerBridge, sourceId: String): List<MenuEntry> {
    val lists = bridge.library.state.value.localPlaylists
    val subs = mutableListOf<MenuEntry>()
    for (pl in lists) {
        val localId = pl.id
        val followed = bridge.library.isSourcePlaylistFollowed(localId, sourceId)
        subs += MenuEntry.Item(pl.name, if (followed) "check" else "queue_music") {
            if (followed) bridge.library.unfollowSourcePlaylist(localId, sourceId)
            else bridge.library.followSourcePlaylist(localId, sourceId)
        }
    }
    if (lists.isNotEmpty()) subs += MenuEntry.Separator
    subs += MenuEntry.Item(bridge.text("playlist.local.newPlaylist"), "playlist_add") {
        bridge.library.followSourcePlaylistInNewLocalPlaylist(sourceId)
    }
    return subs
}
