package dev.t1m3.qplayer.android.kmp

import android.app.Application
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.JsonSettingsStore
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.library.CoverScaler
import dev.t1m3.qplayer.plugin.PluginCompatibility
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.store.CredentialKeyProtection

/** Owns the player for the process, so Activity recreation keeps playback state. */
class QPlayerKmpApplication : Application() {

    /** Platform services; the shown activity attaches itself for window-bound work. */
    val hostServices: AndroidHostServices by lazy { AndroidHostServices(this) }

    val bridge: ControllerBridge by lazy {
        val controller = PlayerController(Media3AudioBackend(this), AndroidMetadataReader(this))
        controller.setHostPlatform("android")
        controller.setCurrentVersion(BuildConfig.VERSION_NAME)
        hostServices.installControllerHooks(controller)
        ControllerBridge(controller, SettingsCore(), JsonSettingsStore(), SettingsCatalog.ANDROID, host = hostServices)
    }

    override fun onCreate() {
        super.onCreate()
        // Credential protection must exist before anything reads stored credentials.
        AppDirs.setBase(filesDir.absolutePath)
        CredentialKeyProtection.install(AndroidKeystoreKeyProtector())
        // Plugins are version-checked while the controller starts them.
        PluginCompatibility.setHostVersion(BuildConfig.VERSION_NAME)
        CoverScaler.install(BitmapCoverScaler)
    }
}
