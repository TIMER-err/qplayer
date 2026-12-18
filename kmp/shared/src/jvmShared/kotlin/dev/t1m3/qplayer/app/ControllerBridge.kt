package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.AccountBridge
import dev.t1m3.qplayer.app.bridge.ArtistAlbumBridge
import dev.t1m3.qplayer.app.bridge.DesktopLyricBridge
import dev.t1m3.qplayer.app.bridge.HomeBridge
import dev.t1m3.qplayer.app.bridge.LibraryBridge
import dev.t1m3.qplayer.app.bridge.LocalLibraryBridge
import dev.t1m3.qplayer.app.bridge.LocalPlaylistBridge
import dev.t1m3.qplayer.app.bridge.LyricsBridge
import dev.t1m3.qplayer.app.bridge.NavigationBridge
import dev.t1m3.qplayer.app.bridge.PlaybackBridge
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.PlaylistDetailBridge
import dev.t1m3.qplayer.app.bridge.PluginsBridge
import dev.t1m3.qplayer.app.bridge.SearchBridge
import dev.t1m3.qplayer.app.bridge.SettingsBridge
import dev.t1m3.qplayer.app.bridge.SongActionsBridge
import dev.t1m3.qplayer.app.bridge.SystemBridge
import dev.t1m3.qplayer.bridge.ControllerLock
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.i18n.I18n
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Drives the JVM [PlayerController] and its [SettingsCore] from one owner thread and
 * publishes their state as one `StateFlow` per [PlayerBridge] domain.
 *
 * The controller was written for a render loop that calls [PlayerController.pump]
 * every frame: pump drains posted UI work, steps the volume fade and samples the
 * playback position. Here the owner thread pumps every [ACTIVE_TICK_MS] while
 * playing or loading and every [IDLE_TICK_MS] otherwise; a controller wake or a host
 * hook change pumps at once. Every pump snapshots all domains under [ControllerLock];
 * each domain remaps a core list only when the core replaced it, and equal snapshots
 * are not re-emitted. Actions run on the owner thread under the lock and are followed
 * by a pump, so their effect is published at once; `suspend` queries switch to the
 * owner thread and return the answer.
 *
 * Construction (see HostHooks.kt for the hooks):
 * - desktop: `ControllerBridge(controller, settings, JsonSettingsStore(), SettingsCatalog.DESKTOP,
 *   host, hostWindow, desktopLyricHost)`;
 * - Android: `ControllerBridge(controller, SettingsCore(), store, SettingsCatalog.ANDROID, host)`.
 *
 * Host-only defaults ([SettingsCore.setDefault]) must be set before construction; the
 * bridge attaches and loads the settings on its owner thread, after registering the
 * settings actions and infos the old hosts registered (`clearCache`, `checkUpdate`,
 * `openRepo`, `version`, `cacheUsage`) and the directory and font pickers.
 *
 * @param platform [SettingsCatalog.DESKTOP] or [SettingsCatalog.ANDROID]; selects the settings rows
 * @param host platform services (URL opening, exit, directory and font choosers)
 * @param hostWindow the desktop window chrome; null where the platform draws its own (Android)
 * @param desktopLyricHost the desktop floating-lyrics window; [desktopLyric] is null without it
 */
class ControllerBridge(
    val controller: PlayerController,
    val settingsCore: SettingsCore,
    store: SettingsStore,
    platform: String,
    private val host: HostServices,
    internal val hostWindow: HostWindow? = null,
    desktopLyricHost: HostDesktopLyric? = null,
) : PlayerBridge, AutoCloseable {

    private val owner: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "qplayer-controller").apply { isDaemon = true }
    }
    private val ownerDispatcher = owner.asCoroutineDispatcher()
    private val hostScope = CoroutineScope(SupervisorJob() + ownerDispatcher)

    private val playbackImpl = ControllerPlaybackBridge(this)
    private val lyricsImpl = ControllerLyricsBridge(this)
    private val navigationImpl = ControllerNavigationBridge(this)
    private val homeImpl = ControllerHomeBridge(this)
    private val searchImpl = ControllerSearchBridge(this)
    private val libraryImpl = ControllerLibraryBridge(this)
    private val playlistDetailImpl = ControllerPlaylistDetailBridge(this)
    private val localPlaylistImpl = ControllerLocalPlaylistBridge(this)
    private val artistAlbumImpl = ControllerArtistAlbumBridge(this)
    private val localLibraryImpl = ControllerLocalLibraryBridge(this)
    private val songActionsImpl = ControllerSongActionsBridge(this)
    private val accountImpl = ControllerAccountBridge(this)
    private val pluginsImpl = ControllerPluginsBridge(this)
    private val systemImpl = ControllerSystemBridge(this)
    private val settingsImpl = ControllerSettingsBridge(this, platform, host, hostScope)
    private val desktopLyricImpl = desktopLyricHost?.let { ControllerDesktopLyricBridge(this, it) }

    override val playback: PlaybackBridge get() = playbackImpl
    override val lyrics: LyricsBridge get() = lyricsImpl
    internal val lyricRenderTimeline get() = lyricsImpl.renderTimeline
    internal val lyricRenderClock get() = lyricsImpl.renderClock
    suspend fun djHistory() = query { controller.playbackHistoryTracks.peek().orEmpty().toList() }
    suspend fun djLikes() = query { controller.likedMediaIdsSnapshot() }
    suspend fun djCollections() = query { controller.djCollectionSamples() }
    suspend fun djLibrary() = query {
        controller.tracks.peek().orEmpty() + controller.queueTracks.peek().orEmpty() +
            controller.cachedSongs.peek().orEmpty() + controller.playbackHistoryTracks.peek().orEmpty()
    }
    suspend fun searchForDj(text: String) = query { controller.searchForDj(text) }
    suspend fun fetchPluginPlaylist(mediaId: String) = query { controller.fetchPluginPlaylist(mediaId) }
    suspend fun fetchPluginAlbum(mediaId: String) = query { controller.fetchPluginAlbum(mediaId) }
    suspend fun fetchPluginArtist(mediaId: String) = query { controller.fetchPluginArtist(mediaId) }
    fun playPluginPlaylistImmediate(mediaId: String) = act { controller.playPluginPlaylistImmediate(mediaId) }
    fun playPluginAlbumImmediate(mediaId: String) = act { controller.playPluginAlbumImmediate(mediaId) }
    fun playDj(songs: List<dev.t1m3.qplayer.model.Track>, index: Int) = act { controller.playDjSelection(songs, index) }
    suspend fun saveDj(name: String, songs: List<dev.t1m3.qplayer.model.Track>) =
        query { controller.saveDjSelection(name, songs) }
    /** Raw lyric timing and song metadata, published together on the controller owner. */
    val temperaFrame get() = lyricsImpl.temperaFrame
    override val navigation: NavigationBridge get() = navigationImpl
    override val home: HomeBridge get() = homeImpl
    override val search: SearchBridge get() = searchImpl
    override val library: LibraryBridge get() = libraryImpl
    override val playlistDetail: PlaylistDetailBridge get() = playlistDetailImpl
    override val localPlaylist: LocalPlaylistBridge get() = localPlaylistImpl
    override val artistAlbum: ArtistAlbumBridge get() = artistAlbumImpl
    override val localLibrary: LocalLibraryBridge get() = localLibraryImpl
    override val songActions: SongActionsBridge get() = songActionsImpl
    override val account: AccountBridge get() = accountImpl
    override val plugins: PluginsBridge get() = pluginsImpl
    override val system: SystemBridge get() = systemImpl
    override val settings: SettingsBridge get() = settingsImpl
    override val desktopLyric: DesktopLyricBridge? get() = desktopLyricImpl

    // Owner-thread only.
    private var scheduledTick: ScheduledFuture<*>? = null
    @Volatile private var closed = false

    init {
        // Queued before the controller can wake the owner, so every pump (and so every
        // snapshot) runs after the settings are loaded.
        owner.execute {
            synchronized(ControllerLock.MONITOR) {
                registerSettingsHost()
                settingsCore.attach(controller)
                settingsCore.load(store, platform)
            }
            pumpAndPublish()
        }
        controller.setUrlOpener { url -> host.openUrl(url) }
        controller.setExitListener { host.exit() }
        controller.setMainExecutor { task -> execute { task.run() } }
        controller.setRenderWake { execute { pumpAndPublish() } }
        hostWindow?.state?.onEach { pumpAndPublish() }?.launchIn(hostScope)
        desktopLyricHost?.state?.onEach { pumpAndPublish() }?.launchIn(hostScope)
    }

    /** Localized text with `{0}`, `{1}`, ... replaced by [args] in order (`I18n.tr`). */
    override fun text(key: String, vararg args: Any): String =
        if (args.isEmpty()) I18n.tr(key) else I18n.tr(key, *args)

    /** Runs [action] on the owner thread under the controller lock, then publishes. */
    internal fun act(action: () -> Unit) {
        execute {
            synchronized(ControllerLock.MONITOR) { action() }
            pumpAndPublish()
        }
    }

    /**
     * Runs host work (media session, library scans, overlays) on the owner thread under
     * the controller lock and publishes afterwards: controller and settings state may
     * only change there. Callable from any thread.
     */
    val hostExecutor: Executor = Executor { task -> act { task.run() } }

    /** Runs [action] on the owner thread without the lock: host callbacks that may block or open modal UI. */
    internal fun onOwner(action: () -> Unit) {
        execute(action)
    }

    /** Answers [query] on the owner thread under the controller lock, then publishes (queries may change state). */
    internal suspend fun <T> query(query: () -> T): T =
        withContext(ownerDispatcher) {
            val answer = synchronized(ControllerLock.MONITOR) { query() }
            pumpAndPublish()
            answer
        }

    private fun execute(task: () -> Unit) {
        if (closed) return
        try {
            owner.execute { task() }
        } catch (_: RejectedExecutionException) {
            // Closed between the check and the submit; nothing is left to drive.
        }
    }

    /** Settings rows whose handlers and live text the hosts used to register, plus the pickers. */
    private fun registerSettingsHost() {
        settingsCore.registerAction("clearCache", controller::clearDiskCache)
        settingsCore.registerAction("checkUpdate", controller::checkForUpdateManual)
        // Through the controller's URL opener ([HostServices.openUrl]), which it calls off the lock.
        settingsCore.registerAction("openRepo") { controller.openExternalUrl(REPO_URL) }
        settingsCore.registerInfo("version") { "v" + controller.appVersion.peek().orEmpty() }
        settingsCore.registerInfo("cacheUsage") { "${controller.cacheSizeMB.peek() ?: 0L} MB" }
        // SettingsCore calls the pickers under the lock; the host is reached from a fresh
        // owner task instead, and its answer comes back as an action.
        host.directoryPicker?.let { picker ->
            settingsCore.setDirectoryPicker { initialPath, onPicked ->
                onOwner { picker.pick(initialPath.orEmpty()) { path -> act { onPicked.accept(path) } } }
            }
        }
        settingsCore.setFontPicker {
            onOwner {
                host.pickFontFile { bytes, fileName -> act { settingsCore.importFontBytes(bytes, fileName) } }
            }
        }
    }

    private fun pumpAndPublish() {
        if (closed) return
        controller.pump()
        synchronized(ControllerLock.MONITOR) {
            playbackImpl.publish()
            lyricsImpl.publish()
            navigationImpl.publish()
            homeImpl.publish()
            searchImpl.publish()
            libraryImpl.publish()
            playlistDetailImpl.publish()
            localPlaylistImpl.publish()
            artistAlbumImpl.publish()
            localLibraryImpl.publish()
            songActionsImpl.publish()
            accountImpl.publish()
            pluginsImpl.publish()
            systemImpl.publish()
            settingsImpl.publish()
            desktopLyricImpl?.publish()
        }
        scheduledTick?.cancel(false)
        val active = controller.playing.peek() == true || controller.loading.peek() == true
        try {
            val delay = if (active) ACTIVE_TICK_MS else IDLE_TICK_MS
            scheduledTick = owner.schedule(Runnable { pumpAndPublish() }, delay, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            // Closing.
        }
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
        hostScope.cancel()
        owner.shutdownNow()
    }

    private companion object {
        const val ACTIVE_TICK_MS = 50L
        const val IDLE_TICK_MS = 500L
        const val REPO_URL = "https://github.com/TIMER-err/qplayer"
    }
}

/** The core's colours are `#rrggbb`; anything else (empty while no cover is analysed) is null. */
internal fun parseRgb(hex: String?): Int? {
    if (hex == null || hex.length != 7 || hex[0] != '#') return null
    return hex.substring(1).toIntOrNull(16)?.let { 0xFF000000.toInt() or it }
}
