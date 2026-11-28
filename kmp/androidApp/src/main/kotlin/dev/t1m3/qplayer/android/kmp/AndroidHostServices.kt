package dev.t1m3.qplayer.android.kmp

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import dev.t1m3.qplayer.android.kmp.files.AndroidFilePickers
import dev.t1m3.qplayer.app.HostDirectoryPicker
import dev.t1m3.qplayer.app.HostServices
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.util.Logger
import java.lang.ref.WeakReference

/**
 * Android platform services for the bridge. It lives with the process-wide bridge, so
 * everything that needs a window goes to the activity currently shown ([attach]).
 */
class AndroidHostServices(private val context: Context) : HostServices {
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var activity: WeakReference<Activity>? = null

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

    /**
     * Installs the controller's own host hooks: clipboard, playlist cover, plugin import,
     * audio save and the web login launchers.
     */
    fun installControllerHooks(controller: PlayerController) {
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
        controller.setWebLoginLauncher { loginUrl, cookieUrl, credentialCookieName, providerName ->
            AndroidFilePickers.launchWebLogin(controller, loginUrl, cookieUrl, credentialCookieName, providerName)
        }
        controller.setWebAuthScriptLauncher { originUrl, script ->
            AndroidFilePickers.runWebAuthScript(originUrl, script)
        }
    }
}
