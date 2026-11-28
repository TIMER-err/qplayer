package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.bridge.ControllerLock
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.i18n.I18n
import dev.t1m3.qplayer.lyric.LyricLine
import dev.t1m3.qplayer.model.Track
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Drives the JVM [PlayerController] and its [SettingsCore] from one owner thread and
 * publishes their state as a [StateFlow].
 *
 * The controller was written for a render loop that calls [PlayerController.pump]
 * every frame: pump drains posted UI work, steps the volume fade and samples the
 * playback position. Here the owner thread pumps every [ACTIVE_TICK_MS] while
 * playing or loading and every [IDLE_TICK_MS] otherwise; a controller wake pumps at
 * once. Host callbacks and every action run on the same thread, under the
 * [ControllerLock], so no state is read while it is being changed.
 *
 * @param platform [SettingsCatalog.DESKTOP] or [SettingsCatalog.ANDROID]; selects the settings rows
 */
class ControllerBridge(
    val controller: PlayerController,
    val settings: SettingsCore,
    store: SettingsStore,
    platform: String,
) : PlayerBridge, AutoCloseable {

    private val owner: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "qplayer-controller").apply { isDaemon = true }
    }
    private val mutableState = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = mutableState.asStateFlow()

    // Owner-thread only: lists are remapped only when the core replaces them.
    private var mappedQueueSource: List<Track>? = null
    private var mappedQueue: List<QueueEntry> = emptyList()
    private var mappedLyricsSource: List<LyricLine>? = null
    private var mappedLyrics: List<LyricRow> = emptyList()
    private var scheduledTick: ScheduledFuture<*>? = null
    @Volatile private var closed = false

    init {
        controller.setMainExecutor { task -> if (!closed) owner.execute(task) }
        controller.setRenderWake { if (!closed) owner.execute(::pumpAndPublish) }
        owner.execute {
            synchronized(ControllerLock.MONITOR) {
                settings.attach(controller)
                settings.load(store, platform)
            }
            pumpAndPublish()
        }
    }

    override fun toggle() = act { controller.toggle() }
    override fun next() = act { controller.next() }
    override fun previous() = act { controller.prev() }
    override fun seek(positionMs: Long) = act { controller.seek(positionMs) }
    override fun playQueueIndex(index: Int) = act { controller.playQueueIndex(index) }
    override fun setLyricsOpen(open: Boolean) = act { controller.setLyricsOpen(open) }
    override fun setSystemDark(dark: Boolean) = act { settings.setSystemDark(dark) }
    override fun text(key: String): String = I18n.tr(key)

    private inline fun act(crossinline action: () -> Unit) {
        if (closed) return
        owner.execute {
            synchronized(ControllerLock.MONITOR) { action() }
            pumpAndPublish()
        }
    }

    private fun pumpAndPublish() {
        if (closed) return
        controller.pump()
        val snapshot = synchronized(ControllerLock.MONITOR) { snapshot() }
        mutableState.value = snapshot
        scheduledTick?.cancel(false)
        val delay = if (snapshot.playing || snapshot.loading) ACTIVE_TICK_MS else IDLE_TICK_MS
        scheduledTick = owner.schedule(::pumpAndPublish, delay, TimeUnit.MILLISECONDS)
    }

    private fun snapshot(): PlaybackState {
        val tracks = controller.queueTracks.peek() ?: emptyList()
        if (tracks !== mappedQueueSource) {
            mappedQueueSource = tracks
            mappedQueue = tracks.mapIndexed { index, track ->
                QueueEntry(
                    key = track.canonicalId().ifEmpty { "index:$index" },
                    title = track.title.orEmpty(),
                    artist = track.artist.orEmpty(),
                    durationMs = track.durationMs,
                )
            }
        }
        val lines = controller.lyrics.peek() ?: emptyList()
        if (lines !== mappedLyricsSource) {
            mappedLyricsSource = lines
            mappedLyrics = lines.map { line ->
                LyricRow(startMs = line.startMs(), text = line.text(), translation = line.translation.orEmpty())
            }
        }
        return PlaybackState(
            title = controller.title.peek().orEmpty(),
            artist = controller.artist.peek().orEmpty(),
            album = controller.album.peek().orEmpty(),
            playing = controller.playing.peek() == true,
            loading = controller.loading.peek() == true,
            positionMs = controller.positionMs.peek() ?: 0L,
            durationMs = controller.durationMs.peek() ?: 0L,
            currentIndex = controller.index.peek() ?: -1,
            queue = mappedQueue,
            cover = controller.coverBytes.peek(),
            appearance = Appearance(
                darkMode = when (settings.intOf("darkMode")) {
                    SettingsCatalog.MODE_LIGHT -> DarkMode.Light
                    SettingsCatalog.MODE_DARK -> DarkMode.Dark
                    else -> DarkMode.System
                },
                monet = settings.bool("monet"),
                seedArgb = parseSeed(controller.coverSeed.peek()),
            ),
            lyricsOpen = controller.lyricsOpen.peek() == true,
            lyrics = mappedLyrics,
            lyricIndex = controller.lyricIndex.peek() ?: -1,
        )
    }

    /**
     * Shuts the controller down, then stops the owner thread; blocks until done.
     * The owner keeps running meanwhile because the controller may still route
     * its final work through the main executor.
     */
    override fun close() {
        if (closed) return
        controller.shutdownAsync().join()
        closed = true
        owner.shutdownNow()
    }

    private companion object {
        const val ACTIVE_TICK_MS = 50L
        const val IDLE_TICK_MS = 500L

        /** The core's cover seed is `#rrggbb`, empty while no cover is analysed. */
        fun parseSeed(hex: String?): Int? {
            if (hex == null || hex.length != 7 || hex[0] != '#') return null
            return hex.substring(1).toIntOrNull(16)?.let { 0xFF000000.toInt() or it }
        }
    }
}
