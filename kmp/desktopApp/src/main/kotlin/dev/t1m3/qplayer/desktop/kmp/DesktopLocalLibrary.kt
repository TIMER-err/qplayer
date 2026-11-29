package dev.t1m3.qplayer.desktop.kmp

import dev.t1m3.qplayer.audio.MetadataReader
import dev.t1m3.qplayer.bridge.ControllerLock
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.desktop.library.LibraryWatcher
import dev.t1m3.qplayer.library.LibraryScanner
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.settings.SettingsStore
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.util.Logger
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

// Audio suffixes for the bundled local FFmpeg demuxers. Container contents still
// need a supported audio codec; video-oriented aliases are not scanned.
private val desktopAudioExtensions = arrayOf(
    ".aac", ".ac3", ".adts", ".aif", ".aifc", ".aiff", ".ape", ".caf", ".dts",
    ".eac3", ".ec3", ".flac", ".m4a", ".m4b", ".mka", ".mp3", ".mp4", ".oga",
    ".ogg", ".opus", ".tak", ".tta", ".wav", ".weba", ".wma", ".wv",
)

/**
 * The local library behind the `musicFolder` and `cacheFolder` settings, as the old host's
 * `startLibraryScan`/`startLibraryWatcher` ran it: [LibraryScanner] scans the folder on a
 * worker, [LibraryWatcher] rescans when files under it change, and a cache-folder change
 * repoints [AppDirs] and the controller's disk cache, then rescans. Scans and watcher
 * registrations carry generations, so only the newest one lands.
 *
 * Scanning starts with [start], after the window's first frame; until then only the
 * cache folder is applied. Results are written under [ControllerLock.MONITOR], where the
 * bridge's next pump publishes them.
 */
class DesktopLocalLibrary(
    private val controller: PlayerController,
    private val reader: MetadataReader,
    private val settings: SettingsCore,
) {
    private val scanGeneration = AtomicLong()
    private val watchGeneration = AtomicLong()
    private val watcher = LibraryWatcher { scan(settings.str(MUSIC_FOLDER)) }

    // Guarded by ControllerLock.MONITOR: settings hooks run under it on the owner thread.
    private var started = false

    /**
     * Applies the persisted cache folder (before anything reads or writes through the disk
     * cache) and registers the settings hooks. Call before the bridge loads the settings:
     * the load fires each hook once with the value already in effect, which they ignore.
     */
    fun install(store: SettingsStore) {
        val cacheFolder = store.getString(CACHE_FOLDER, "").orEmpty()
        if (cacheFolder.isNotEmpty()) applyCacheFolder(cacheFolder)
        settings.onChange(MUSIC_FOLDER) { value ->
            if (!started) return@onChange
            val folder = value.toString()
            scan(folder)
            watch(folder)
        }
        settings.onChange(CACHE_FOLDER) { value ->
            val folder = value.toString()
            if (folder == AppDirs.cacheBase()) return@onChange
            applyCacheFolder(folder)
            if (started) scan(settings.str(MUSIC_FOLDER))
        }
    }

    /** The first scan and the folder watch; later `musicFolder` changes rescan on their own. */
    fun start() {
        synchronized(ControllerLock.MONITOR) {
            if (started) return
            started = true
            val folder = settings.str(MUSIC_FOLDER)
            scan(folder)
            watch(folder)
        }
    }

    /** Drops in-flight scans and stops the watcher; at quit. */
    fun stop() {
        scanGeneration.incrementAndGet()
        synchronized(watcher) {
            watchGeneration.incrementAndGet()
            watcher.stop()
        }
    }

    private fun applyCacheFolder(folder: String) {
        AppDirs.setCacheBase(folder)
        controller.diskCache.setBaseDir(folder)
    }

    private fun scan(folder: String?) {
        val generation = scanGeneration.incrementAndGet()
        val music = folder?.takeIf { it.isNotBlank() }?.let(::File)
        if (music == null || !music.isDirectory) {
            synchronized(ControllerLock.MONITOR) {
                if (scanGeneration.get() == generation) controller.scanTracks(emptyList())
            }
            return
        }
        thread(name = "qplayer-scan", isDaemon = true) {
            try {
                val tracks = LibraryScanner(reader, desktopAudioExtensions).scan(music.absolutePath)
                synchronized(ControllerLock.MONITOR) {
                    if (scanGeneration.get() == generation) controller.scanTracks(tracks)
                }
            } catch (e: Throwable) {
                Logger.warn("library scan failed: {}", e)
            }
        }
    }

    /** Recursive watch registration can be expensive for a deeply nested library. */
    private fun watch(folder: String) {
        val generation = watchGeneration.incrementAndGet()
        thread(name = "qplayer-library-watch-init", isDaemon = true) {
            synchronized(watcher) {
                if (watchGeneration.get() == generation) watcher.start(folder)
            }
        }
    }

    private companion object {
        const val MUSIC_FOLDER = "musicFolder"
        const val CACHE_FOLDER = "cacheFolder"
    }
}
