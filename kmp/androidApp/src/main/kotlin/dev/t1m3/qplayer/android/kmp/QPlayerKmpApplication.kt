package dev.t1m3.qplayer.android.kmp

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import dev.t1m3.qplayer.android.kmp.fonts.AndroidLyricFontHost
import dev.t1m3.qplayer.android.kmp.graphics.AndroidColorExtractor
import dev.t1m3.qplayer.android.kmp.library.AndroidLibraryScanner
import dev.t1m3.qplayer.android.kmp.playback.OverlayLyricWindow
import dev.t1m3.qplayer.android.kmp.playback.PlaybackService
import dev.t1m3.qplayer.android.kmp.settings.PrefsSettingsStore
import dev.t1m3.qplayer.android.kmp.update.UpdateInstaller
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.bridge.UpdateTarget
import dev.t1m3.qplayer.library.CoverScaler
import dev.t1m3.qplayer.lyric.LyricFontHost
import dev.t1m3.qplayer.plugin.PluginCompatibility
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.store.CredentialKeyProtection
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

/** Owns the player for the process, so Activity recreation keeps playback state. */
class QPlayerKmpApplication : Application() {

    /** Platform services; the shown activity attaches itself for window-bound work. */
    val hostServices: AndroidHostServices by lazy { AndroidHostServices(this, ::scanLocalMusic) }

    /** The settings the bridge loads; host hooks register on it before the bridge starts. */
    val settingsCore = SettingsCore()

    /** Host work for the bridge owner thread. */
    val ownerTasks = OwnerTasks()

    @Suppress("DEPRECATION")
    val audioPermission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE

    private val scanGeneration = AtomicInteger()
    private val libraryWorker = Executors.newSingleThreadExecutor { task -> Thread(task, "qplayer-scan") }

    fun scanLocalMusic() {
        if (ContextCompat.checkSelfPermission(this, audioPermission) != PackageManager.PERMISSION_GRANTED) return
        val generation = scanGeneration.incrementAndGet()
        libraryWorker.execute {
            if (generation != scanGeneration.get()) return@execute
            val scanner = AndroidLibraryScanner(contentResolver, AndroidMetadataReader(this))
            val tracks = scanner.scan()
            ownerTasks.execute {
                if (generation == scanGeneration.get()) bridge.controller.scanTracks(tracks)
            }
        }
    }

    val bridge: ControllerBridge by lazy {
        // Before the controller reads any stored state, as the old engine start did.
        AppDirs.migrateLegacyLayout()
        val audio = Media3AudioBackend(this)
        val controller = PlayerController(audio, AndroidMetadataReader(this))
        controller.setHostPlatform("android")
        controller.setCurrentVersion(BuildConfig.VERSION_NAME)
        controller.setUpdateTarget(UpdateTarget.android(Build.SUPPORTED_ABIS))
        // Cover seed for the Monet theme.
        controller.setColorExtractor(AndroidColorExtractor())
        hostServices.installControllerHooks(controller, UpdateInstaller(this, controller))
        // Hooks that must see the settings load (it fires them with the stored values).
        settingsCore.onChange(SettingsCatalog.ALLOW_MIX_AUDIO_KEY) { audio.setHandleAudioFocus(it != true) }
        settingsCore.onChange(SettingsCatalog.LANGUAGE_KEY) { PlaybackService.refreshIfRunning() }
        OverlayLyricWindow.bindSettings(this, settingsCore, ownerTasks)
        hostServices.bindSettings(settingsCore, ownerTasks)
        val bridge = ControllerBridge(
            controller,
            settingsCore,
            PrefsSettingsStore(this),
            SettingsCatalog.ANDROID,
            host = hostServices,
        )
        ownerTasks.attach(bridge)
        attachPlaybackService(controller)
        // A favorite change updates the notification and widgets without starting playback.
        CoroutineScope(Dispatchers.Main).launch {
            bridge.playback.state
                .map { Triple(it.currentMediaId, it.currentLikeable, it.currentLiked) }
                .distinctUntilChanged()
                .collect {
                    if (PlaybackService.isRunning()) PlaybackService.refreshIfRunning()
                    else PlaybackService.refreshWidgets(this@QPlayerKmpApplication, false)
                }
        }
        bridge
    }

    /**
     * Connects the controller to the foreground playback service. Until the service runs,
     * the controller's playback listener boot-starts it on the first play; a running
     * service keeps its own listener. Called again by each new activity, because removing
     * the task clears the listener.
     */
    fun attachPlaybackService(controller: PlayerController) {
        PlaybackService.attachController(controller) { requestPlaybackRefresh() }
    }

    /** Pokes the playback service to refresh the media session and notification. */
    fun requestPlaybackRefresh() {
        try {
            val refresh = Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_REFRESH)
            ContextCompat.startForegroundService(this, refresh)
        } catch (e: Throwable) {
            Logger.error("startForegroundService failed: {}", e.toString())
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Credential protection must exist before anything reads stored credentials,
        // including a playback service the system restarts without an activity.
        AppDirs.setBase(filesDir.absolutePath)
        CredentialKeyProtection.install(AndroidKeystoreKeyProtector())
        // Plugins are version-checked while the controller starts them.
        PluginCompatibility.setHostVersion(BuildConfig.VERSION_NAME)
        CoverScaler.install(BitmapCoverScaler)
        // Before settings load applies the font selection.
        LyricFontHost.install(AndroidLyricFontHost)
        // Reading a font file's family name means parsing it, so the ~200 files on a
        // device are indexed off the main thread and the picker's list is republished
        // when that finishes.
        AndroidLyricFontHost.startIndex { ownerTasks.execute { settingsCore.refreshFontFamilies() } }
        installCrashCleanup()
        sweepTemporaryFiles()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        OverlayLyricWindow.onConfigurationChanged()
    }

    /**
     * Cancels the playback notification before a crash takes the process down.
     * [PlaybackService.onDestroy] does the same cleanup, but does not run when the crash
     * originates outside its own lifecycle, and the foreground notification would stay in
     * the status bar until the user force-clears the app.
     */
    private fun installCrashCleanup() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                Logger.error("uncaught exception on {}: {}", thread.name, error.toString())
            } catch (_: Throwable) {
            }
            try {
                getSystemService(NotificationManager::class.java)?.cancel(PlaybackService.NOTIF_ID)
            } catch (_: Throwable) {
                // Best-effort: cleanup must never mask or interfere with the real crash.
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                // No previous handler (unusual): kill the process so the crash doesn't hang.
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    /** Downloaded update APKs and abandoned plugin-import copies from earlier runs. */
    private fun sweepTemporaryFiles() {
        val updates = UpdateInstaller.updatesDir(this)
        Thread({
            Logger.info("updates cache: {} bytes before sweep", updates.walkBottomUp().filter { it.isFile }.sumOf { it.length() })
            // Keep a finished APK that is still newer than this install, so a dismissed
            // installer can be re-run without re-downloading; drop it once installed.
            val apk = File(updates, "qplayer-update.apk")
            if (UpdateInstaller.isNewerApk(this, apk)) {
                updates.listFiles()?.forEach {
                    if (it.name != apk.name && it.name != "qplayer-update.src") it.deleteRecursively()
                }
            } else {
                updates.deleteRecursively()
            }
            File(AppDirs.cacheDir().resolve("plugin-imports").toString()).deleteRecursively()
        }, "qplayer-sweep").start()
    }
}
