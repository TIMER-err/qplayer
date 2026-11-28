package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.bridge.ControllerLock
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.i18n.I18n
import dev.t1m3.qplayer.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Drives the JVM [PlayerController] from one owner thread and publishes its state
 * as a [StateFlow].
 *
 * The controller was written for a render loop that calls [PlayerController.pump]
 * every frame: pump drains posted UI work, steps the volume fade and samples the
 * playback position. Here the owner thread pumps every [ACTIVE_TICK_MS] while
 * playing or loading and every [IDLE_TICK_MS] otherwise; a controller wake pumps at
 * once. Host callbacks and every action run on the same thread, under the
 * [ControllerLock], so no state is read while it is being changed.
 */
class ControllerBridge(private val controller: PlayerController) : PlayerBridge, AutoCloseable {

    private val owner: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "qplayer-controller").apply { isDaemon = true }
    }
    private val mutableState = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = mutableState.asStateFlow()

    // Owner-thread only: the queue is remapped only when the core replaces its list.
    private var mappedQueueSource: List<Track>? = null
    private var mappedQueue: List<QueueEntry> = emptyList()
    private var scheduledTick: ScheduledFuture<*>? = null
    @Volatile private var closed = false

    init {
        controller.setMainExecutor { task -> if (!closed) owner.execute(task) }
        controller.setRenderWake { if (!closed) owner.execute(::pumpAndPublish) }
        owner.execute(::pumpAndPublish)
    }

    override fun toggle() = act { controller.toggle() }
    override fun next() = act { controller.next() }
    override fun previous() = act { controller.prev() }
    override fun seek(positionMs: Long) = act { controller.seek(positionMs) }
    override fun playQueueIndex(index: Int) = act { controller.playQueueIndex(index) }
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
    }
}
