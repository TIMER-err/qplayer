package dev.t1m3.qplayer.desktop.kmp.lyric

import dev.t1m3.qplayer.app.DesktopLyricHostState
import dev.t1m3.qplayer.app.HostDesktopLyric
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The floating lyric window's side of `PlayerBridge.desktopLyric`: whether the pointer is
 * over the window and the palette it draws with, both written by [DesktopLyricWindow].
 *
 * @param restorePlayer shows the main window and brings it forward (UI thread)
 */
class DesktopLyricHost(private val restorePlayer: () -> Unit) : HostDesktopLyric {
    private val flow = MutableStateFlow(DesktopLyricHostState())
    override val state: StateFlow<DesktopLyricHostState> = flow.asStateFlow()

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    internal fun update(transform: (DesktopLyricHostState) -> DesktopLyricHostState) {
        flow.update(transform)
    }

    /** Called on the bridge owner thread; the window lives on the UI thread. */
    override fun openPlayer() {
        uiScope.launch { restorePlayer() }
    }
}
