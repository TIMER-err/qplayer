package dev.t1m3.qplayer.android.kmp.files

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.i18n.I18n
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.util.Logger
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.lang.ref.WeakReference
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import java.util.function.BiConsumer
import java.util.function.Consumer

/**
 * Storage Access Framework pickers, the plugin audio save and the system-WebView login for
 * the Android host. [register] binds them to the current activity; the hooks may be called
 * from any thread and launch on the main thread. Picked documents are read off the main
 * thread and delivered from that worker.
 */
object AndroidFilePickers {
    private val main = Handler(Looper.getMainLooper())

    // Main-thread state, bound to the registered activity.
    private var activity: WeakReference<ComponentActivity>? = null
    private var coverLauncher: ActivityResultLauncher<Intent>? = null
    private var fontLauncher: ActivityResultLauncher<Intent>? = null
    private var pluginLauncher: ActivityResultLauncher<Intent>? = null
    private var audioSaveLauncher: ActivityResultLauncher<Intent>? = null
    private var albumFolderLauncher: ActivityResultLauncher<Intent>? = null
    private var webLoginLauncher: ActivityResultLauncher<Intent>? = null
    private var onCoverPicked: ((ByteArray, String) -> Unit)? = null
    private var onFontPicked: ((ByteArray, String) -> Unit)? = null
    private var onPluginPicked: ((String) -> Unit)? = null
    private var pendingAudioSave: AudioSaveRequest? = null
    private var pendingAlbumFolder: CompletableFuture<PlayerController.FileSavePicker?>? = null
    private var webLoginController: PlayerController? = null

    @Volatile
    private var resolver: ContentResolver? = null

    @Volatile
    private var webAuthScript: AndroidWebAuthScript? = null

    /** Every unfinished audio save, cancelled when the activity goes away for good. */
    private val audioSaves: MutableSet<AudioSaveRequest> = ConcurrentHashMap.newKeySet()

    /** Registers the activity-result launchers; call from `onCreate`, before the activity starts. */
    fun register(activity: ComponentActivity) {
        val contract = ActivityResultContracts.StartActivityForResult()
        coverLauncher = activity.registerForActivityResult(contract, ::onCoverResult)
        fontLauncher = activity.registerForActivityResult(contract, ::onFontResult)
        pluginLauncher = activity.registerForActivityResult(contract, ::onPluginResult)
        audioSaveLauncher = activity.registerForActivityResult(contract, ::onAudioSaveResult)
        albumFolderLauncher = activity.registerForActivityResult(contract, ::onAlbumFolderResult)
        webLoginLauncher = activity.registerForActivityResult(contract, ::onWebLoginResult)
        resolver = activity.applicationContext.contentResolver
        webAuthScript?.shutdown()
        webAuthScript = AndroidWebAuthScript(activity)
        this.activity = WeakReference(activity)
        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY) unregister(activity)
            },
        )
    }

    private fun unregister(destroyed: ComponentActivity) {
        if (activity?.get() !== destroyed) return
        if (!destroyed.isChangingConfigurations) {
            for (request in audioSaves) request.cancel()
            pendingAudioSave = null
            pendingAlbumFolder?.complete(null)
            pendingAlbumFolder = null
        }
        webAuthScript?.shutdown()
        webAuthScript = null
        coverLauncher = null
        fontLauncher = null
        pluginLauncher = null
        audioSaveLauncher = null
        albumFolderLauncher = null
        webLoginLauncher = null
        activity = null
    }

    /** The system image picker for a playlist cover; delivers the image bytes and display name. */
    fun pickPlaylistCover(onPicked: (bytes: ByteArray, fileName: String) -> Unit) {
        val intent = Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        main.post {
            onCoverPicked = onPicked
            launch(coverLauncher, intent, "no gallery app to pick a cover")
        }
    }

    /**
     * The document picker for a font file. Most providers report no MIME type for a font,
     * so the filter stays wide or the file cannot be selected at all.
     */
    fun pickFontFile(onPicked: (bytes: ByteArray, fileName: String) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf(
                    "font/ttf", "font/otf", "font/collection", "application/x-font-ttf",
                    "application/x-font-opentype", "application/octet-stream", "*/*",
                ),
            )
        main.post {
            onFontPicked = onPicked
            launch(fontLauncher, intent, "no document provider to pick a font")
        }
    }

    /** The document picker for a `.qplug`; delivers a private copy under `plugin-imports`. */
    fun pickPluginPackage(onPicked: (path: String) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/zip"))
        main.post {
            onPluginPicked = onPicked
            launch(pluginLauncher, intent, "no document provider to pick a plugin")
        }
    }

    /**
     * The plugin audio save ([PlayerController.FileSavePicker]): `ACTION_CREATE_DOCUMENT`,
     * then [writer] fills a private stage file that is copied into the chosen document.
     */
    fun saveAudioFile(
        suggestedFileName: String?,
        mimeType: String?,
        writer: BiConsumer<String, Consumer<Boolean>>,
    ): CompletableFuture<Boolean> {
        val request = createAudioSave(writer)
        val mime = if (mimeType.isNullOrEmpty() || mimeType == "audio/*") "audio/mpeg" else mimeType
        val name = if (suggestedFileName.isNullOrEmpty()) "audio.mp3" else suggestedFileName
        main.post {
            val launcher = audioSaveLauncher
            if (launcher == null || pendingAudioSave != null) {
                request.cancel()
                return@post
            }
            pendingAudioSave = request
            try {
                launcher.launch(
                    Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(mime)
                        .putExtra(Intent.EXTRA_TITLE, name),
                )
            } catch (error: Throwable) {
                pendingAudioSave = null
                request.result.completeExceptionally(error)
            }
        }
        return request.result
    }

    fun pickAlbumDownloadFolder(): CompletableFuture<PlayerController.FileSavePicker?> {
        val result = CompletableFuture<PlayerController.FileSavePicker?>()
        main.post {
            val launcher = albumFolderLauncher
            if (launcher == null || pendingAlbumFolder != null) {
                result.complete(null)
                return@post
            }
            pendingAlbumFolder = result
            try {
                launcher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
            } catch (error: RuntimeException) {
                pendingAlbumFolder = null
                result.completeExceptionally(error)
            }
        }
        return result
    }

    private fun createAudioSave(writer: BiConsumer<String, Consumer<Boolean>>): AudioSaveRequest {
        val request = AudioSaveRequest(AppDirs.cacheDir().resolve("plugin-exports"), writer)
        audioSaves.add(request)
        request.result.whenComplete { _, _ -> audioSaves.remove(request) }
        return request
    }

    /** The provider's website login in [SourceWebLoginActivity]; reports back to [controller]. */
    fun launchWebLogin(
        controller: PlayerController,
        loginUrl: String?,
        cookieUrl: String?,
        credentialCookieName: String?,
        providerName: String?,
    ) {
        main.post {
            val host = activity?.get()
            val launcher = webLoginLauncher
            try {
                checkNotNull(host) { "no activity to host the web login" }
                checkNotNull(launcher) { "web login launcher is not registered" }
                webLoginController = controller
                launcher.launch(
                    Intent(host, SourceWebLoginActivity::class.java)
                        .putExtra(SourceWebLoginActivity.EXTRA_LOGIN_URL, loginUrl)
                        .putExtra(SourceWebLoginActivity.EXTRA_COOKIE_URL, cookieUrl)
                        .putExtra(SourceWebLoginActivity.EXTRA_CREDENTIAL_COOKIE, credentialCookieName)
                        .putExtra(SourceWebLoginActivity.EXTRA_PROVIDER_NAME, providerName),
                )
            } catch (error: Throwable) {
                Logger.warn("web login launch failed: {}", error.toString())
                controller.failWebLogin(I18n.tr("login.error.noSystemWebView"))
            }
        }
    }

    /** Bounded plugin JavaScript in a hidden system WebView attached to the activity. */
    fun runWebAuthScript(originUrl: String?, script: String?): CompletableFuture<String> {
        val runner = webAuthScript
            ?: return CompletableFuture<String>().apply {
                completeExceptionally(IllegalStateException("activity is unavailable"))
            }
        return runner.run(originUrl, script)
    }

    private fun launch(launcher: ActivityResultLauncher<Intent>?, intent: Intent, failure: String) {
        try {
            checkNotNull(launcher) { "no registered activity" }.launch(intent)
        } catch (error: Throwable) {
            Logger.error("$failure: {}", error.toString())
        }
    }

    private fun pickedUri(result: ActivityResult): Uri? =
        if (result.resultCode == Activity.RESULT_OK) result.data?.data else null

    private fun onCoverResult(result: ActivityResult) {
        val onPicked = onCoverPicked
        onCoverPicked = null
        val uri = pickedUri(result) ?: return
        if (onPicked == null) return
        readInBackground("qplayer-cover-pick", "read picked cover failed") { resolver ->
            val bytes = resolver.openInputStream(uri)?.use(::readAll) ?: return@readInBackground
            onPicked(bytes, displayName(resolver, uri, "cover.jpg"))
        }
    }

    private fun onFontResult(result: ActivityResult) {
        val onPicked = onFontPicked
        onFontPicked = null
        val uri = pickedUri(result) ?: return
        if (onPicked == null) return
        readInBackground("qplayer-font-pick", "read picked font failed") { resolver ->
            val bytes = resolver.openInputStream(uri)?.use(::readAll) ?: return@readInBackground
            onPicked(bytes, displayName(resolver, uri, "font.ttf"))
        }
    }

    private fun onPluginResult(result: ActivityResult) {
        val onPicked = onPluginPicked
        onPluginPicked = null
        val uri = pickedUri(result) ?: return
        if (onPicked == null) return
        readInBackground("qplayer-plugin-pick", "read picked plugin failed") { resolver ->
            resolver.openInputStream(uri)?.use { input ->
                val imports = AppDirs.cacheDir().resolve("plugin-imports")
                Files.createDirectories(imports)
                val target = imports.resolve("${UUID.randomUUID()}.qplug")
                Files.copy(input, target)
                onPicked(target.toString())
            }
        }
    }

    private fun onAudioSaveResult(result: ActivityResult) {
        val request = pendingAudioSave ?: return
        pendingAudioSave = null
        val uri = pickedUri(result)
        val resolver = resolver
        if (uri == null || resolver == null) {
            request.cancel()
        } else {
            request.write { resolver.openOutputStream(uri, "wt") }
        }
    }

    private fun onAlbumFolderResult(result: ActivityResult) {
        val pending = pendingAlbumFolder ?: return
        pendingAlbumFolder = null
        val tree = pickedUri(result)
        val resolver = resolver
        if (tree == null || resolver == null) {
            pending.complete(null)
            return
        }
        try {
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            pending.complete(PlayerController.FileSavePicker { name, mime, writer ->
                val request = createAudioSave(writer)
                val document = AtomicReference<Uri>()
                request.result.whenComplete { success, _ ->
                    if (success != true) document.get()?.let { uri ->
                        runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                    }
                }
                request.write {
                    val contentType = mime.takeUnless { it.isNullOrEmpty() || it == "audio/*" }
                        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.'))
                        ?: "application/octet-stream"
                    val uri = checkNotNull(DocumentsContract.createDocument(resolver, folder, contentType, name))
                    document.set(uri)
                    resolver.openOutputStream(uri, "wt")
                }
                request.result
            })
        } catch (error: RuntimeException) {
            pending.completeExceptionally(error)
        }
    }

    private fun onWebLoginResult(result: ActivityResult) {
        val controller = webLoginController ?: return
        webLoginController = null
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            controller.completeWebLogin(data.getStringExtra(SourceWebLoginActivity.EXTRA_COOKIE_HEADER))
        } else {
            controller.cancelWebLogin()
        }
    }

    private fun readInBackground(name: String, failure: String, block: (ContentResolver) -> Unit) {
        val resolver = resolver ?: return
        Thread({
            try {
                block(resolver)
            } catch (error: Throwable) {
                Logger.warn("$failure: {}", error.toString())
            }
        }, name).start()
    }

    private fun readAll(input: InputStream): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(chunk)
            if (count <= 0) break
            buffer.write(chunk, 0, count)
        }
        return buffer.toByteArray()
    }

    /** Best-effort display name of a picked document; [fallback] when the provider has none. */
    private fun displayName(resolver: ContentResolver, uri: Uri, fallback: String): String {
        try {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        val name = cursor.getString(index)
                        if (!name.isNullOrEmpty()) return name
                    }
                }
            }
        } catch (ignored: Throwable) {
        }
        return fallback
    }
}
