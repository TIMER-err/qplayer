package dev.t1m3.qplayer.desktop.kmp

import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.desktop.media.DesktopMediaControls
import dev.t1m3.qplayer.desktop.media.DesktopMediaHost
import dev.t1m3.qplayer.desktop.media.MacMediaControls
import dev.t1m3.qplayer.desktop.media.MprisControls
import dev.t1m3.qplayer.desktop.media.WindowsMediaControls
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * The OS now-playing integration: MPRIS on Linux, SMTC on Windows, MediaPlayer on macOS.
 * Commands from the OS run on one daemon thread, in order (the old host's main loop),
 * and reach the controller through its own thread-safe entry points.
 *
 * `-Dqplayer.systemMedia=false` disables it; on Linux `-Dqplayer.mpris=false` does too.
 *
 * @param restore shows the main window (MPRIS `Raise`)
 * @param quit quits through the normal shutdown path (MPRIS `Quit`)
 */
class DesktopSystemMedia(
    controller: PlayerController,
    private val restore: () -> Unit,
    private val quit: () -> Unit,
) : DesktopMediaHost {
    private val commands = Executors.newSingleThreadExecutor { task ->
        Thread(task, "qplayer-media-commands").apply { isDaemon = true }
    }

    @Volatile
    private var windowHandle = 0L

    private val controls: DesktopMediaControls? = create(controller)

    private val enabled: Boolean = System.getProperty("qplayer.systemMedia", "true") != "false" &&
        // The Linux-specific switch of the first MPRIS build stays accepted.
        (controls !is MprisControls || System.getProperty("qplayer.mpris", "true") != "false")

    init {
        // The controller has one playback hook; the tray follows the bridge state instead.
        if (controls != null) controller.setPlaybackListener(controls)
    }

    /**
     * Brings the integration up, after the first frame.
     *
     * @param nativeWindowHandle the main window's HWND on Windows (SMTC binds to it), else 0
     */
    fun start(nativeWindowHandle: Long) {
        val controls = controls ?: return
        if (!enabled) return
        windowHandle = nativeWindowHandle
        // MPRIS runs its own GLib loop thread; SMTC and MediaPlayer set up synchronously.
        post(controls::start)
    }

    fun shutdown() {
        controls?.shutdown()
        commands.shutdownNow()
    }

    override fun post(task: Runnable) {
        try {
            commands.execute(task)
        } catch (_: RejectedExecutionException) {
            // Shut down.
        }
    }

    override fun restore() = restore.invoke()

    override fun quit() = quit.invoke()

    override fun nativeWindowHandle(): Long = windowHandle

    private fun create(controller: PlayerController): DesktopMediaControls? {
        val os = System.getProperty("os.name", "").lowercase(Locale.ROOT)
        return when {
            (os.contains("nux") || os.contains("nix")) && MprisControls.isSupported() -> MprisControls(controller, this)
            os.contains("mac") -> MacMediaControls(controller, this)
            os.contains("win") -> WindowsMediaControls(controller, this)
            else -> null
        }
    }
}
