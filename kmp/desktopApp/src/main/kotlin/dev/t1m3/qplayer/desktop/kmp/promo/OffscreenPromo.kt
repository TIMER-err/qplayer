package dev.t1m3.qplayer.desktop.kmp.promo

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.FrameClock
import dev.t1m3.qplayer.app.HostDirectoryPicker
import dev.t1m3.qplayer.app.HostServices
import dev.t1m3.qplayer.app.JsonSettingsStore
import dev.t1m3.qplayer.app.LocalLyricFontFamily
import dev.t1m3.qplayer.app.QPlayerApp
import dev.t1m3.qplayer.app.QPlayerTheme
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.app.player.lyrics.JvmLyricScene
import dev.t1m3.qplayer.app.shell.ShellInsets
import dev.t1m3.qplayer.audio.AudioBackend
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.desktop.kmp.DesktopLocalLibrary
import dev.t1m3.qplayer.desktop.kmp.SkikoCoverScaler
import dev.t1m3.qplayer.desktop.library.DesktopMetadataReader
import dev.t1m3.qplayer.library.CoverScaler
import dev.t1m3.qplayer.lyric.LyricFontHost
import dev.t1m3.qplayer.lyric.skia.BundledLyricFonts
import dev.t1m3.qplayer.lyric.skia.SkiaLyricFontHost
import dev.t1m3.qplayer.plugin.PluginCompatibility
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.store.AppDirs
import org.jetbrains.skia.Bitmap
import java.io.File
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Renders the real app offscreen on a virtual clock, for promo video.
 *
 * Args: out.mp4 width height density fps profileDir fontFile script
 * The script is one command per line, `seconds command [arg]`:
 *   play <audio> | <startMs>        play a track from the user's library from there
 *   lyrics open|close                open or close the lyric page
 *   tab <index>                      switch root tab (0 推荐 1 搜索 2 本地 3 我的)
 *   click <x> <y>                    pointer click at logical dp coordinates
 *   type <text>                      commit text into the focused field
 *   settings                         open settings
 *   playlist <index>                 open a playlist from 我的
 *   wait <seconds>                   real-time pause before rendering (network)
 *   render <seconds>                 render this many seconds of video
 * Playback advances exactly 1/fps per rendered frame, so picture and song cannot drift.
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
fun main(args: Array<String>) {
    val out = File(args[0])
    val width = args[1].toInt()
    val height = args[2].toInt()
    val density = args[3].toFloat()
    val fps = args[4].toInt()
    AppDirs.setBase(File(args[5]).absolutePath)
    val fontFile = File(args[6])
    val script = File(args[7]).readLines(Charsets.UTF_8).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
    require(!out.exists()) { "refusing to overwrite $out" }
    System.setProperty("java.awt.headless", "true")

    var now = 1_000_000_000_000L
    FrameClock.source = { now }
    val backend = VirtualBackend()

    CoverScaler.install(SkikoCoverScaler)
    // The copied account credentials are DPAPI-protected, as in the installed app.
    dev.t1m3.qplayer.desktop.security.DesktopCredentialProtection.install()
    PluginCompatibility.setHostVersion("3.2.1")
    BundledLyricFonts.install()
    LyricFontHost.install(SkiaLyricFontHost())
    val reader = DesktopMetadataReader()
    val controller = PlayerController(backend, reader)
    controller.setHostPlatform("desktop")
    controller.setCurrentVersion("3.2.1")
    val settings = SettingsCore()
    // The copied profile: account, plugins, playlists and the user's own settings.
    val store = JsonSettingsStore(AppDirs.configFile("settings.json"))
    val library = DesktopLocalLibrary(controller, reader, settings)
    library.install(store)
    val bridge = ControllerBridge(controller, settings, store, SettingsCatalog.DESKTOP, NoHost)
    sync(bridge)
    library.start()
    // No plugin catalog refresh: its update prompt would pop over the filmed pages.

    // Every face in the frame is 华文楷体: UI text, lyrics and the miuix chrome.
    val kai = FontFamily(Font(fontFile, FontWeight.Normal), Font(fontFile, FontWeight.SemiBold),
        Font(fontFile, FontWeight.Bold), Font(fontFile, FontWeight.Medium), Font(fontFile, FontWeight.Light))
    val motion = LyricMotion()
    val scene = ImageComposeScene(width, height, Density(density)) {
        CompositionLocalProvider(LocalLyricFontFamily provides kai) {
            QPlayerTheme(bridge, kai) {
                QPlayerApp(bridge, ShellInsets(), JvmLyricScene, remember { motion })
            }
        }
    }

    val frameNanos = 1_000_000_000L / fps
    val encoder = ProcessBuilder("ffmpeg", "-hide_banner", "-v", "error", "-f", "rawvideo", "-pix_fmt", "bgra",
        "-s", "${width}x$height", "-framerate", "$fps", "-i", "-", "-c:v", "h264_nvenc", "-preset", "p5",
        "-rc", "constqp", "-qp", "14", "-pix_fmt", "yuv420p", out.absolutePath)
        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start()
    val sink = encoder.outputStream.buffered(1 shl 22)
    val bitmap = Bitmap()
    var frames = 0

    /**
     * Lets background work (network, fonts, layout) finish off camera. UI time keeps
     * moving so page transitions complete; the song is held so lyrics cannot drift.
     */
    fun settle(seconds: Double) {
        val wasPlaying = backend.isPlaying()
        backend.hold(true)
        val until = System.nanoTime() + (seconds * 1e9).toLong()
        while (System.nanoTime() < until) {
            now += frameNanos
            sync(bridge)
            scene.render(now).close()
            Thread.sleep(15)
        }
        backend.hold(false)
        if (wasPlaying) {
            // Re-anchor the lyric clock at the held position before filming resumes.
            sync(bridge)
            repeat(3) { now += frameNanos; sync(bridge); scene.render(now).close() }
        }
    }

    for (line in script) {
        val parts = line.split(Regex("\\s+"), limit = 2)
        val command = parts[0]
        val arg = parts.getOrElse(1) { "" }
        println("> $line")
        when (command) {
            "play" -> {
                val parts = arg.split("|").map { it.trim() }
                val (audio, start) = parts
                // The user's library scan supplies the cover the normal way.
                val path = File(audio).absolutePath
                val deadline = System.nanoTime() + 60_000_000_000L
                while (controller.tracks.peek().orEmpty().none { it.filePath == path }) {
                    check(System.nanoTime() < deadline) { "library scan never found $path" }
                    settle(0.5)
                }
                // Optional per-word lyric file kept outside the user's music folder.
                parts.getOrNull(2)?.let { lyric ->
                    controller.tracks.peek().orEmpty().first { it.filePath == path }.lyricFilePath = File(lyric).absolutePath
                }
                controller.playLocalSelection(listOf(path), 0)
                sync(bridge)
                controller.seek(start.toLong())
                backend.startAt(start.toLong())
                sync(bridge)
            }
            "lyrics" -> bridge.lyrics.setLyricsOpen(arg == "open")
            "tab" -> {
                // The debug route takes a rail index (推荐 搜索 本地 我的); load what each tab shows.
                when (arg.toInt()) {
                    0 -> bridge.home.loadHome()
                    3 -> bridge.library.loadMyPlaylists()
                }
                bridge.hostExecutor.execute {
                    controller.debugRouteType.set("tab")
                    controller.debugRouteId.set(arg)
                    controller.debugRouteRevision.set((controller.debugRouteRevision.peek() ?: 0L) + 1L)
                }
            }
            "click" -> {
                // Logical (dp) coordinates, as a user's pointer would land.
                val (x, y) = arg.split(Regex("\\s+")).map { it.toFloat() * density }
                val at = androidx.compose.ui.geometry.Offset(x, y)
                val down = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = true)
                val up = androidx.compose.ui.input.pointer.PointerButtons()
                val primary = androidx.compose.ui.input.pointer.PointerButton.Primary
                scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, at, buttons = up)
                now += frameNanos; scene.render(now).close()
                scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, at, buttons = down, button = primary)
                now += frameNanos * 4; scene.render(now).close()
                scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, at, buttons = up, button = primary)
                now += frameNanos; scene.render(now).close()
            }
            "scroll" -> {
                // Mouse wheel at logical (x, y): `scroll x y notches seconds` spreads the
                // notches over that much rendered video, as a hand on a wheel would.
                val p = arg.split(Regex("\\s+"))
                val at = androidx.compose.ui.geometry.Offset(p[0].toFloat() * density, p[1].toFloat() * density)
                val notches = p[2].toInt()
                val span = Math.round(p[3].toDouble() * fps).toInt()
                val every = maxOf(1, span / maxOf(1, kotlin.math.abs(notches)))
                scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, at)
                repeat(span) { f ->
                    if (f % every == 0 && f / every < kotlin.math.abs(notches)) {
                        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, at,
                            scrollDelta = androidx.compose.ui.geometry.Offset(0f, if (notches > 0) 1f else -1f))
                    }
                    now += frameNanos
                    backend.advance(1000.0 / fps)
                    sync(bridge)
                    val image = scene.render(now)
                    bitmap.allocN32Pixels(width, height)
                    image.readPixels(bitmap, 0, 0)
                    sink.write(bitmap.readPixels()!!)
                    image.close()
                    frames++
                }
            }
            "type" -> {
                // Committed text input, the way an IME delivers finished CJK words.
                arg.forEach { ch ->
                    scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(
                        androidx.compose.ui.input.key.Key.Unknown,
                        androidx.compose.ui.input.key.KeyEventType.Unknown,
                        codePoint = ch.code))
                    now += frameNanos * 4
                    sync(bridge)
                    scene.render(now).close()
                }
            }
            "hide-uncovered" -> bridge.hostExecutor.execute {
                // Film only playlists with real artwork; the default heart art stays off camera.
                val shown = controller.sourceMyPlaylists.peek().orEmpty().filter { p ->
                    (p.coverUrl.orEmpty().ifEmpty { p.artworkUrl.orEmpty() }).isNotEmpty() &&
                        p.name.orEmpty().trim() != "我喜欢"
                }
                controller.sourceMyPlaylists.set(shown)
            }
            "settings" -> controller.debugCommand("settings", "")
            "back" -> bridge.hostExecutor.execute {
                controller.debugRouteType.set("pop")
                controller.debugRouteId.set("")
                controller.debugRouteRevision.set((controller.debugRouteRevision.peek() ?: 0L) + 1L)
            }
            "playlist" -> controller.debugCommand("playlist", arg)
            "wait" -> settle(arg.toDouble())
            "render" -> {
                val count = Math.round(arg.toDouble() * fps).toInt()
                repeat(count) {
                    now += frameNanos
                    backend.advance(1000.0 / fps)
                    sync(bridge)
                    val image = scene.render(now)
                    bitmap.allocN32Pixels(width, height)
                    image.readPixels(bitmap, 0, 0)
                    sink.write(bitmap.readPixels()!!)
                    image.close()
                    frames++
                }
                println("  frames so far: $frames")
            }
            else -> error("unknown script command: $line")
        }
        if (command != "render" && command != "wait") sync(bridge)
    }
    sink.close()
    bitmap.close()
    check(encoder.waitFor() == 0) { "ffmpeg failed" }
    scene.close()
    println("done $frames frames, ${out.length()} bytes")
    Runtime.getRuntime().halt(0)
}

/** Runs one controller pump and waits until its snapshots are published. */
private fun sync(bridge: ControllerBridge) {
    val done = CountDownLatch(1)
    bridge.hostExecutor.execute {}
    bridge.hostExecutor.execute { done.countDown() }
    check(done.await(10, TimeUnit.SECONDS)) { "controller owner stalled" }
}

/** Audio clock with no output: position moves only when a frame is rendered. */
private class VirtualBackend : AudioBackend {
    @Volatile private var position = 0.0
    @Volatile private var playing = false
    @Volatile private var held = false
    private var onStarted: Runnable? = null
    fun startAt(ms: Long) { position = ms.toDouble(); playing = true; onStarted?.run() }
    fun advance(ms: Double) { if (playing && !held) position += ms }
    /** Off-camera pause the controller sees as the audio clock stopping. */
    fun hold(on: Boolean) { held = on }
    override fun play(source: String, startMs: Long) { position = startMs.toDouble(); playing = true; onStarted?.run() }
    override fun pause() { playing = false }
    override fun resume() { playing = true }
    override fun isPlaying() = playing && !held
    override fun seek(ms: Long) { position = ms.toDouble() }
    override fun position() = position.toLong()
    override fun duration() = 232_000L
    override fun setVolume(volume: Float) {}
    override fun setOnComplete(callback: Runnable) {}
    override fun setOnStarted(callback: Runnable) { onStarted = callback }
    override fun release() { playing = false }
}

private object NoHost : HostServices {
    override fun openUrl(url: String) {}
    override fun exit() {}
    override val directoryPicker: HostDirectoryPicker? = null
    override fun pickFontFile(onPicked: (bytes: ByteArray, fileName: String) -> Unit) {}
    override fun pickSettingsImport(): CompletableFuture<(() -> InputStream)?> = CompletableFuture.completedFuture(null)
    override fun pickSettingsExport(name: String): CompletableFuture<((ByteArray) -> Unit)?> = CompletableFuture.completedFuture(null)
}
