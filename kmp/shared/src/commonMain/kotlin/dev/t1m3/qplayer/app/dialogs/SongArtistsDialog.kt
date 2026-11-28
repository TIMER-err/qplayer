package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.bridge.ArtistRef
import dev.t1m3.qplayer.app.components.ArtistRow
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * `SongArtistsDialog.qml`: the multi-artist chooser behind SongRow artist clicks and the
 * song menu (`openSongArtistPicker`). Shown while `songArtistPickerOpen` and the lyric
 * page is off screen; closing it (or the lyric page sliding in) closes the core's picker.
 */
@Composable
internal fun SongArtistsDialog(host: PageHost) {
    val bridge = host.bridge
    val pickerOpen by bridge.navigation.state.collectDerived { it.songArtistPickerOpen }
    val artists by bridge.navigation.state.collectDerived { it.songArtistPickerList }
    val active = pickerOpen && !host.lyricPageShown
    var dismissed by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) dismissed = false }
    // Keep the rows through the exit motion after the core clears the list.
    val lastArtists = remember { arrayOf(emptyList<ArtistRef>()) }
    if (artists.isNotEmpty()) lastArtists[0] = artists
    val shownArtists = lastArtists[0]

    MiuixDialog(
        show = active && !dismissed,
        onDismissRequest = { dismissed = true },
        icon = "group",
        title = bridge.text("song.artists.title"),
        showAcceptButton = false,
        rejectText = bridge.text("common.cancel"),
        onClosed = {
            if (bridge.navigation.state.value.songArtistPickerOpen) bridge.navigation.closeSongArtistPicker()
        },
    ) {
        Column(Modifier.fillMaxWidth()) {
            shownArtists.forEach { artist ->
                ArtistRow(
                    artist = artist,
                    onClick = {
                        bridge.navigation.closeSongArtistPicker()
                        if (artist.mediaId.isNotEmpty()) {
                            bridge.navigation.openMediaArtist(artist.mediaId)
                        } else {
                            bridge.navigation.openArtist(artist.id)
                        }
                    },
                )
            }
        }
    }
}
