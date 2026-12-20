package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.bridge.SongKind

/**
 * The QML `SongContextMenu` ([MiuixMenu]) for a song row, built when it opens from the
 * live playlists, by [SongItem.kind]:
 * - local file: play next, queue moves, add to local playlist (toggle submenu), download;
 * - media id: view artist, play next, queue moves, add to playlist (mutable source
 *   playlists with the song's provider prefix), remove from playlist (in an owned
 *   playlist of the same provider), add to local playlist, cache / remove cache,
 *   download (quality dialog), copy link;
 * - legacy NetEase id: view artist, play next, queue moves, add to / remove from owned
 *   NetEase playlists (signed in only), add to local playlist, cache / remove cache,
 *   download, copy link.
 *
 * [inOwnedPlaylist] unlocks "remove from playlist", [inCacheList] turns cache into
 * "remove cache", [inQueue] + [queueIndex] add move to top / bottom. [onDownloadChosen]
 * fires after a download entry. Place inside the anchor's layout; [point] is local to it.
 */
@Composable
fun SongContextMenu(
    bridge: PlayerBridge,
    song: SongItem?,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    point: DpOffset? = null,
    inOwnedPlaylist: Boolean = false,
    inCacheList: Boolean = false,
    inQueue: Boolean = false,
    queueIndex: Int = -1,
    onDownloadChosen: () -> Unit = {},
) {
    val entries = if (expanded && song != null) {
        val downloadChosen by rememberUpdatedState(onDownloadChosen)
        var built by remember(bridge, song, inOwnedPlaylist, inCacheList, inQueue, queueIndex) {
            mutableStateOf<List<MenuEntry>>(emptyList())
        }
        LaunchedEffect(bridge, song, inOwnedPlaylist, inCacheList, inQueue, queueIndex) {
            built = buildSongMenu(
                bridge, song, inOwnedPlaylist, inCacheList, inQueue, queueIndex,
            ) { downloadChosen() }
        }
        built
    } else {
        emptyList()
    }
    MiuixMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        entries = entries,
        point = point,
    )
}

@Composable
internal fun SongPlaylistButton(
    bridge: PlayerBridge,
    song: SongItem,
    contentColor: Color,
) {
    val localKey = song.localPlaylistKey() ?: return
    var expanded by remember(song.key) { mutableStateOf(false) }
    val label = bridge.text("menu.addToPlaylist")
    Box {
        GlyphIconButton(
            "playlist_add",
            onClick = { expanded = true },
            modifier = Modifier.semantics { contentDescription = label },
            contentColor = contentColor,
        )
        val entries = if (expanded) {
            var built by remember(bridge, song) { mutableStateOf<List<MenuEntry>>(emptyList()) }
            LaunchedEffect(bridge, song) {
                val online = sourcePlaylistItems(bridge, song)
                val local = localSubItems(bridge, localKey)
                built = if (online.isEmpty()) local else {
                    val backLabel = bridge.text("common.back")
                    listOf(
                        MenuEntry.Item(
                            label, "playlist_add", submenu = MenuEntry.Submenu(backLabel, online),
                        ),
                        MenuEntry.Item(
                            bridge.text("playlist.local.addTo"), "playlist_add",
                            submenu = MenuEntry.Submenu(backLabel, local),
                        ),
                    )
                }
            }
            built
        } else emptyList()
        MiuixMenu(expanded, onDismissRequest = { expanded = false }, entries = entries)
    }
}

private fun sourcePlaylistItems(bridge: PlayerBridge, song: SongItem): List<MenuEntry> {
    val library = bridge.library.state.value
    val actions = bridge.songActions
    return when (song.kind) {
        SongKind.Media -> {
            val prefix = song.mediaId.substringBefore(':') + ":"
            library.sourcePlaylists.mapNotNull { playlist ->
                if (!playlist.mutable || !playlist.id.startsWith(prefix)) null
                else MenuEntry.Item(playlist.name, "queue_music") {
                    actions.addMediaToPlaylist(playlist.id, song.mediaId)
                }
            }
        }
        SongKind.NeteaseSong -> if (!bridge.account.state.value.loggedIn) emptyList() else {
            library.neteasePlaylists.mapNotNull { playlist ->
                if (!playlist.owned) return@mapNotNull null
                val id = playlist.id.toLongOrNull() ?: return@mapNotNull null
                MenuEntry.Item(playlist.name, "queue_music") { actions.addToPlaylist(id, song.songId) }
            }
        }
        else -> emptyList()
    }
}

private suspend fun buildSongMenu(
    bridge: PlayerBridge,
    s: SongItem,
    inOwnedPlaylist: Boolean,
    inCacheList: Boolean,
    inQueue: Boolean,
    queueIndex: Int,
    downloadChosen: () -> Unit,
): List<MenuEntry> {
    val backLabel = bridge.text("common.back")
    val items = mutableListOf<MenuEntry>()
    val actions = bridge.songActions
    fun pushQueueMoves() {
        if (!inQueue || queueIndex < 0) return
        val size = bridge.playback.state.value.queue.size
        val last = if (size > 0) size - 1 else 0
        if (queueIndex > 0) {
            items += MenuEntry.Item(bridge.text("menu.moveToTop"), "vertical_align_top") {
                bridge.playback.moveQueueItem(queueIndex, 0)
            }
        }
        if (queueIndex < last) {
            items += MenuEntry.Item(bridge.text("menu.moveToBottom"), "vertical_align_bottom") {
                bridge.playback.moveQueueItem(queueIndex, bridge.playback.state.value.queue.size - 1)
            }
        }
    }
    when (s.kind) {
        SongKind.LocalFile -> {
            val path = s.filePath
            items += MenuEntry.Item(bridge.text("menu.playNext"), "playlist_play") { actions.playNextLocalFile(path) }
            pushQueueMoves()
            items += MenuEntry.Item(
                bridge.text("playlist.local.addTo"), "playlist_add",
                submenu = MenuEntry.Submenu(backLabel, localSubItems(bridge, LocalKey.File(path))),
            )
            items += MenuEntry.Item(bridge.text("menu.downloadSong"), "download") {
                actions.downloadLocalFile(path)
                downloadChosen()
            }
        }
        SongKind.Media -> {
            val songId = s.mediaId
            if (s.artistIdsCsv.isNotEmpty() || s.artistLinkId.isNotEmpty()) {
                items += MenuEntry.Item(bridge.text("menu.viewArtist"), "person") {
                    bridge.navigation.openSongArtists(s)
                }
            }
            val prefix = songId.substringBefore(':') + ":"
            val sourceSubs = sourcePlaylistItems(bridge, s)
            items += MenuEntry.Item(bridge.text("menu.playNext"), "playlist_play") { actions.playNextMedia(songId) }
            pushQueueMoves()
            if (sourceSubs.isNotEmpty()) {
                items += MenuEntry.Item(
                    bridge.text("menu.addToPlaylist"), "playlist_add",
                    submenu = MenuEntry.Submenu(backLabel, sourceSubs),
                )
            }
            val openSource = bridge.navigation.state.value.openSourcePlaylistId
            if (inOwnedPlaylist && openSource.isNotEmpty() && openSource.startsWith(prefix)) {
                items += MenuEntry.Item(bridge.text("menu.removeFromPlaylist"), "playlist_remove") {
                    actions.removeMediaFromCurrentPlaylist(songId)
                }
            }
            items += MenuEntry.Item(
                bridge.text("playlist.local.addTo"), "playlist_add",
                submenu = MenuEntry.Submenu(backLabel, localSubItems(bridge, LocalKey.Media(songId))),
            )
            items += if (inCacheList) {
                MenuEntry.Item(bridge.text("menu.removeCache"), "delete") { actions.removeMediaCache(songId) }
            } else {
                MenuEntry.Item(bridge.text("menu.cacheSong"), "offline_pin") { actions.cacheMediaSong(songId) }
            }
            items += MenuEntry.Item(bridge.text("menu.downloadSong"), "download") {
                actions.requestDownloadQuality(songId)
                downloadChosen()
            }
            items += MenuEntry.Item(bridge.text("menu.copyLink"), "link") { actions.shareMedia(songId) }
        }
        SongKind.NeteaseSong -> {
            val songId = s.songId
            if (s.artistIdsCsv.isNotEmpty() || s.artistLinkId.isNotEmpty()) {
                items += MenuEntry.Item(bridge.text("menu.viewArtist"), "person") {
                    bridge.navigation.openSongArtists(s)
                }
            }
            // The QML passed the bare numeric id here (`"" + songId`).
            items += MenuEntry.Item(bridge.text("menu.playNext"), "playlist_play") { actions.playNextMedia(songId.toString()) }
            pushQueueMoves()
            if (bridge.account.state.value.loggedIn) {
                val subs = sourcePlaylistItems(bridge, s)
                if (subs.isNotEmpty()) {
                    items += MenuEntry.Item(
                        bridge.text("menu.addToPlaylist"), "playlist_add",
                        submenu = MenuEntry.Submenu(backLabel, subs),
                    )
                }
                if (inOwnedPlaylist) {
                    items += MenuEntry.Item(bridge.text("menu.removeFromPlaylist"), "playlist_remove") {
                        actions.removeFromCurrentPlaylist(songId)
                    }
                }
            }
            items += MenuEntry.Item(
                bridge.text("playlist.local.addTo"), "playlist_add",
                submenu = MenuEntry.Submenu(backLabel, localSubItems(bridge, LocalKey.Song(songId))),
            )
            items += if (inCacheList) {
                MenuEntry.Item(bridge.text("menu.removeCache"), "delete") { actions.deleteCachedSong(songId) }
            } else {
                MenuEntry.Item(bridge.text("menu.cacheSong"), "offline_pin") { actions.cacheSong(songId) }
            }
            items += MenuEntry.Item(bridge.text("menu.downloadSong"), "download") {
                actions.requestDownloadQuality("netease:song:$songId")
                downloadChosen()
            }
            items += MenuEntry.Item(bridge.text("menu.copyLink"), "link") { actions.copySongLink(songId) }
        }
        SongKind.None -> Unit
    }
    return items
}

/** Which of a row's three identities a local-playlist toggle uses. */
private sealed interface LocalKey {
    data class Media(val id: String) : LocalKey
    data class Song(val id: Long) : LocalKey
    data class File(val path: String) : LocalKey
}

private fun SongItem.localPlaylistKey(): LocalKey? = when (kind) {
    SongKind.Media -> LocalKey.Media(mediaId)
    SongKind.NeteaseSong -> LocalKey.Song(songId)
    SongKind.LocalFile -> LocalKey.File(filePath)
    SongKind.None -> null
}

/** One toggle per local playlist (check = already in it, tapping removes), then "new playlist". */
private suspend fun localSubItems(bridge: PlayerBridge, key: LocalKey): List<MenuEntry> {
    val a = bridge.songActions
    val lists = bridge.library.state.value.localPlaylists
    val subs = mutableListOf<MenuEntry>()
    for (pl in lists) {
        val pid = pl.id
        val has = when (key) {
            is LocalKey.Media -> a.isInLocalPlaylist(pid, key.id)
            is LocalKey.Song -> a.isSongInLocalPlaylist(pid, key.id)
            is LocalKey.File -> a.isLocalFileInLocalPlaylist(pid, key.path)
        }
        subs += MenuEntry.Item(pl.name, "queue_music", selected = has) {
            when (key) {
                is LocalKey.Media -> if (has) a.removeMediaFromLocalPlaylist(pid, key.id) else a.addMediaToLocalPlaylist(pid, key.id)
                is LocalKey.Song -> if (has) a.removeSongFromLocalPlaylist(pid, key.id) else a.addSongToLocalPlaylist(pid, key.id)
                is LocalKey.File -> if (has) a.removeLocalFileFromLocalPlaylist(pid, key.path) else a.addLocalFileToLocalPlaylist(pid, key.path)
            }
        }
    }
    if (lists.isNotEmpty()) subs += MenuEntry.Separator
    subs += MenuEntry.Item(bridge.text("playlist.local.newPlaylist"), "playlist_add") {
        when (key) {
            is LocalKey.Media -> a.addMediaToNewLocalPlaylist(key.id)
            is LocalKey.Song -> a.addSongToNewLocalPlaylist(key.id)
            is LocalKey.File -> a.addLocalFileToNewLocalPlaylist(key.path)
        }
    }
    return subs
}
