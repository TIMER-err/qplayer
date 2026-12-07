package dev.t1m3.qplayer.android.kmp

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import dev.t1m3.qplayer.android.kmp.files.AndroidFilePickers
import dev.t1m3.qplayer.android.kmp.files.AndroidSongDownloads
import dev.t1m3.qplayer.android.kmp.update.UpdateInstaller
import dev.t1m3.qplayer.app.HostDirectoryPicker
import dev.t1m3.qplayer.app.HostServices
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.util.Logger
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

/**
 * Android platform services for the bridge. It lives with the process-wide bridge, so
 * everything that needs a window goes to the activity currently shown ([attach]).
 */
class AndroidHostServices(context: Context, onLibraryChanged: () -> Unit) : HostServices {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val songDownloads = AndroidSongDownloads(this.context, onLibraryChanged)

    @Volatile
    private var activity: WeakReference<Activity>? = null

    /** The in-app update installer; the activity resumes a parked install on return. */
    var updateInstaller: UpdateInstaller? = null
        private set

    /** The activity on screen; [detach] clears it again. */
    fun attach(activity: Activity) {
        this.activity = WeakReference(activity)
    }

    fun detach(activity: Activity) {
        if (this.activity?.get() === activity) this.activity = null
    }

    override fun openUrl(url: String) {
        if (url.isBlank()) return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        main.post {
            try {
                context.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                Logger.warn("open url failed ({}): {}", url, e.toString())
            }
        }
    }

    /** Nothing consumed Back: move the task to the background; playback keeps running. */
    override fun exit() {
        main.post { activity?.get()?.moveTaskToBack(true) }
    }

    /** Android settings have no path rows. */
    override val directoryPicker: HostDirectoryPicker? = null

    override fun pickFontFile(onPicked: (bytes: ByteArray, fileName: String) -> Unit) {
        AndroidFilePickers.pickFontFile(onPicked)
    }

    override fun pickSettingsImport() = AndroidFilePickers.pickSettingsImport()

    override fun pickSettingsExport(name: String) = AndroidFilePickers.pickSettingsExport(name)

    override fun saveImagePng(suggestedName: String, pngBytes: ByteArray): CompletableFuture<Boolean> {
        val safeName = suggestedName.replace(Regex("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]"), "_")
            .ifBlank { "qplayer_lyric" }
            .let { if (it.endsWith(".png", ignoreCase = true)) it else "$it.png" }
        return CompletableFuture.supplyAsync {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/QPlayer")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@supplyAsync false
                    try {
                        resolver.openOutputStream(uri)?.use { it.write(pngBytes) } ?: return@supplyAsync false
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                        true
                    } catch (e: Throwable) {
                        resolver.delete(uri, null, null)
                        Logger.warn("saveImagePng failed: {}", e.toString())
                        false
                    }
                } else {
                    val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "QPlayer")
                    if (!dir.exists()) dir.mkdirs()
                    File(dir, safeName).writeBytes(pngBytes)
                    true
                }
            } catch (e: Throwable) {
                Logger.warn("saveImagePng failed: {}", e.toString())
                false
            }
        }
    }

    /**
     * Installs the controller's own host hooks: clipboard, playlist cover, plugin import,
     * audio save, the web login launchers, the login-app launcher and the update installer.
     */
    fun installControllerHooks(controller: PlayerController, installer: UpdateInstaller) {
        updateInstaller = installer
        controller.setClipboard { text ->
            main.post {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("QPlayer", text))
            }
        }
        controller.setCoverPicker { playlistKey ->
            AndroidFilePickers.pickPlaylistCover { bytes, fileName ->
                controller.setPlaylistCoverBytes(playlistKey, bytes, fileName)
            }
        }
        controller.setPluginPicker {
            // The picker copies the SAF document into the cache; the core deletes that copy after inspecting it.
            AndroidFilePickers.pickPluginPackage { path -> controller.inspectTemporaryPluginPackage(path) }
        }
        controller.setFileSavePicker { suggestedFileName, mimeType, writer ->
            AndroidFilePickers.saveAudioFile(suggestedFileName, mimeType, writer)
        }
        controller.setSongSave(songDownloads::open)
        controller.setWebLoginLauncher { loginUrl, cookieUrl, credentialCookieName, providerName ->
            AndroidFilePickers.launchWebLogin(controller, loginUrl, cookieUrl, credentialCookieName, providerName)
        }
        controller.setWebAuthScriptLauncher { originUrl, script ->
            AndroidFilePickers.runWebAuthScript(originUrl, script)
        }
        // Plugin "confirm in the app" logins open the provider's own app by its URL scheme
        // (the manifest's <queries> make those apps visible). The core asks for an answer.
        controller.setAppLinkLauncher { url ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e: Throwable) {
                Logger.warn("open login app failed: {}", e.toString())
                false
            }
        }
        controller.setInstaller(installer)
    }

    /**
     * Settings hooks that need a window. Registered from the owner thread once the settings
     * have loaded, so loading a stored `true` does not ask for the permission again.
     */
    fun bindSettings(settings: SettingsCore, ownerTasks: Executor) {
        ownerTasks.execute {
            settings.registerInfo("downloadFolder", songDownloads::folderLabel)
            settings.registerAction("chooseDownloadFolder") {
                AndroidFilePickers.pickDownloadFolder(songDownloads::chooseFolder)
            }
            settings.registerAction("resetDownloadFolder", songDownloads::resetFolder)
            settings.onChange(SettingsCatalog.OVERLAY_LYRIC_KEY) { value ->
                if (value == true) main.post { requestOverlayPermission() }
            }
        }
    }

    /**
     * Overlay lyrics use SYSTEM_ALERT_WINDOW. This only opens the system grant page when
     * the user has just asked for the window and the OEM has not already allowed it.
     */
    private fun requestOverlayPermission() {
        val shown = activity?.get() ?: return
        if (Settings.canDrawOverlays(shown)) return
        try {
            shown.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + shown.packageName)),
            )
        } catch (e: Throwable) {
            Logger.warn("open overlay permission settings failed: {}", e.toString())
        }
    }
}
