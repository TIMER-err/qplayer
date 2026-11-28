package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.DesktopLyricBridge
import dev.t1m3.qplayer.app.bridge.DesktopLyricState
import dev.t1m3.qplayer.settings.SettingsCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [DesktopLyricBridge] for the desktop floating-lyrics window: playback and the click-through
 * lock come from the core, pointer and palette from [host].
 */
internal class ControllerDesktopLyricBridge(
    private val core: ControllerBridge,
    private val host: HostDesktopLyric,
) : DesktopLyricBridge {
    private val c = core.controller
    private val sc = core.settingsCore
    private val mutable = MutableStateFlow(DesktopLyricState())
    override val state: StateFlow<DesktopLyricState> = mutable.asStateFlow()

    /** Owner thread, under the controller lock. */
    fun publish() {
        val window = host.state.value
        val passthrough = sc.bool(SettingsCatalog.DESKTOP_LYRIC_LOCKED_KEY)
        mutable.value = DesktopLyricState(
            playing = c.playing.peek() == true,
            mousePassthrough = passthrough,
            // A locked window ignores the pointer, so its chrome stays hidden.
            pointerInside = window.pointerInside && !passthrough,
            surfaceColor = window.surfaceColor,
            outlineColor = window.outlineColor,
            primaryColor = window.primaryColor,
            secondaryContainerColor = window.secondaryContainerColor,
            onSecondaryContainerColor = window.onSecondaryContainerColor,
            onSurfaceVariantColor = window.onSurfaceVariantColor,
        )
    }

    override fun previous() = core.act { c.prev() }
    override fun next() = core.act { c.next() }
    override fun togglePlayback() = core.act { c.toggle() }
    override fun toggleMousePassthrough() = core.act {
        sc.setValue(SettingsCatalog.DESKTOP_LYRIC_LOCKED_KEY, !sc.bool(SettingsCatalog.DESKTOP_LYRIC_LOCKED_KEY))
    }
    override fun openPlayer() = core.onOwner { host.openPlayer() }
    override fun closeDesktopLyric() = core.act { sc.setValue(DESKTOP_LYRIC_ENABLED_KEY, false) }

    private companion object {
        const val DESKTOP_LYRIC_ENABLED_KEY = "desktopLyricEnabled"
    }
}
