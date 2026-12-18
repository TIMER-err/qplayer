package dev.t1m3.qplayer.android.kmp.files

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
    private var webLoginLauncher: ActivityResultLauncher<Intent>? = null
    private var downloadFolderLauncher: ActivityResultLauncher<Intent>? = null
    private var storagePermissionLauncher: ActivityResultLauncher<String>? = null
    private var onDownloadFolderPicked: ((Uri) -> Unit)? = null
    private var pendingStoragePermission: CompletableFuture<Boolean>? = null
    private var storagePermissionRationale: AlertDialog? = null
    private var settingsImportLauncher: ActivityResultLauncher<Intent>? = null
    private var settingsExportLauncher: ActivityResultLauncher<Intent>? = null
    private var pendingSettingsImport: CompletableFuture<(() -> InputStream)?>? = null
    private var pendingSettingsExport: CompletableFuture<((ByteArray) -> Unit)?>? = null
    private var onCoverPicked: ((ByteArray, String) -> Unit)? = null
    private var onFontPicked: ((ByteArray, String) -> Unit)? = null
    private var onPluginPicked: ((String) -> Unit)? = null
    private var pendingAudioSave: AudioSaveRequest? = null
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
        webLoginLauncher = activity.registerForActivityResult(contract, ::onWebLoginResult)
        settingsImportLauncher = activity.registerForActivityResult(contract, ::onSettingsImportResult)
        settingsExportLauncher = activity.registerForActivityResult(contract, ::onSettingsExportResult)
        downloadFolderLauncher = activity.registerForActivityResult(contract) { result ->
            val callback = onDownloadFolderPicked
            onDownloadFolderPicked = null
            try {
                pickedUri(result)?.let { uri ->
                    if (uri.scheme != ContentResolver.SCHEME_CONTENT || !DocumentsContract.isTreeUri(uri)) {
                        throw SecurityException("Invalid download folder URI")
                    }
                    callback?.invoke(uri)
                }
            } catch (error: SecurityException) {
                Logger.warn("cannot retain download folder access: {}", error.toString())
                Toast.makeText(activity, I18n.tr("settings.downloadFolder.accessFailed"), Toast.LENGTH_LONG).show()
            }
        }
        storagePermissionLauncher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pending = pendingStoragePermission
            pendingStoragePermission = null
            if (pending != null && !granted &&
                !activity.shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            ) {
                AlertDialog.Builder(activity)
                    .setMessage(I18n.tr("toast.download.storagePermission"))
                    .setPositiveButton(I18n.tr("settings.downloadFolder.openAppSettings")) { _, _ ->
                        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", activity.packageName, null)))
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            pending?.complete(granted)
        }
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
        if (storagePermissionRationale != null) {
            storagePermissionRationale?.dismiss()
            storagePermissionRationale = null
            pendingStoragePermission?.complete(false)
            pendingStoragePermission = null
        }
        if (!destroyed.isChangingConfigurations) {
            for (request in audioSaves) request.cancel()
            pendingAudioSave = null
            onDownloadFolderPicked = null
            pendingStoragePermission?.complete(false)
            pendingStoragePermission = null
        }
        if (!destroyed.isChangingConfigurations) {
            pendingSettingsImport?.complete(null)
            pendingSettingsExport?.complete(null)
            pendingSettingsImport = null
            pendingSettingsExport = null
        }
        webAuthScript?.shutdown()
        webAuthScript = null
        coverLauncher = null
        fontLauncher = null
        pluginLauncher = null
        audioSaveLauncher = null
        webLoginLauncher = null
        downloadFolderLauncher = null
        storagePermissionLauncher = null
        settingsImportLauncher = null
        settingsExportLauncher = null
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

    fun pickDownloadFolder(onPicked: (Uri) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        )
        main.post {
            if (onDownloadFolderPicked != null) return@post
            val launcher = downloadFolderLauncher ?: return@post
            onDownloadFolderPicked = onPicked
            try {
                launcher.launch(intent)
            } catch (error: RuntimeException) {
                onDownloadFolderPicked = null
                Logger.warn("no document provider to pick a download folder: {}", error.toString())
                activity?.get()?.let {
                    Toast.makeText(it, I18n.tr("settings.downloadFolder.accessFailed"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun requestLegacyDownloadPermission(context: Context): CompletableFuture<Boolean> {
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
            return CompletableFuture.completedFuture(true)
        }
        val result = CompletableFuture<Boolean>()
        main.post {
            val shown = activity?.get()
            val launcher = storagePermissionLauncher
            val pending = pendingStoragePermission
            when {
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED ->
                    result.complete(true)
                pending != null -> pending.thenAccept { result.complete(it) }
                shown == null || launcher == null -> result.complete(false)
                else -> {
                    pendingStoragePermission = result
                    val request = {
                        storagePermissionRationale = null
                        try {
                            launcher.launch(permission)
                        } catch (error: RuntimeException) {
                            pendingStoragePermission = null
                            result.completeExceptionally(error)
                        }
                    }
                    if (shown.shouldShowRequestPermissionRationale(permission)) {
                        val decline = {
                            storagePermissionRationale = null
                            pendingStoragePermission = null
                            result.complete(false)
                        }
                        storagePermissionRationale = AlertDialog.Builder(shown)
                            .setMessage(I18n.tr("toast.download.storagePermission"))
                            .setPositiveButton(android.R.string.ok) { _, _ -> request() }
                            .setNegativeButton(android.R.string.cancel) { _, _ -> decline() }
                            .setOnCancelListener { decline() }
                            .show()
                    } else request()
                }
            }
        }
        return result
    }

    fun pickSettingsImport(): CompletableFuture<(() -> InputStream)?> {
        val result = CompletableFuture<(() -> InputStream)?>()
        main.post {
            try {
                check(pendingSettingsImport == null)
                val launcher = checkNotNull(settingsImportLauncher)
                pendingSettingsImport = result
                launcher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"))
            } catch (error: RuntimeException) {
                if (pendingSettingsImport === result) pendingSettingsImport = null
                result.completeExceptionally(error)
            }
        }
        return result
    }

    fun pickSettingsExport(name: String): CompletableFuture<((ByteArray) -> Unit)?> {
        val result = CompletableFuture<((ByteArray) -> Unit)?>()
        main.post {
            try {
                check(pendingSettingsExport == null)
                val launcher = checkNotNull(settingsExportLauncher)
                pendingSettingsExport = result
                launcher.launch(
                    Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE, name),
                )
            } catch (error: RuntimeException) {
                if (pendingSettingsExport === result) pendingSettingsExport = null
                result.completeExceptionally(error)
            }
        }
        return result
    }

    private fun onSettingsImportResult(result: ActivityResult) {
        val pending = pendingSettingsImport ?: return
        pendingSettingsImport = null
        completeSettingsSelection(pending, result) { content, uri ->
            { content.openInputStream(uri) ?: throw java.io.IOException("Cannot open settings backup") }
        }
    }

    private fun onSettingsExportResult(result: ActivityResult) {
        val pending = pendingSettingsExport ?: return
        pendingSettingsExport = null
        completeSettingsSelection(pending, result) { content, uri ->
            { bytes ->
                val out = content.openOutputStream(uri, "wt") ?: throw java.io.IOException("Cannot write settings backup")
                out.use { it.write(bytes) }
            }
        }
    }

    private fun <T> completeSettingsSelection(
        pending: CompletableFuture<T?>,
        result: ActivityResult,
        selected: (ContentResolver, Uri) -> T,
    ) {
        if (result.resultCode != Activity.RESULT_OK) {
            pending.complete(null)
            return
        }
        val uri = result.data?.data
        if (uri == null || uri.scheme != ContentResolver.SCHEME_CONTENT) {
            pending.completeExceptionally(java.io.IOException("No document selected"))
            return
        }
        pending.complete(selected(checkNotNull(resolver), uri))
    }

    /**
     * The document picker for a `.qplug`; delivers a private copy under `plugin-imports`.
     * Providers rarely know the `.qplug` type, so the filter stays wide like the font picker.
     */
    fun pickPluginPackage(onPicked: (path: String) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/zip", "*/*"))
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
        val request = AudioSaveRequest(AppDirs.cacheDir().resolve("plugin-exports"), writer)
        audioSaves.add(request)
        request.result.whenComplete { _, _ -> audioSaves.remove(request) }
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

    /**
     * Stripped ROMs (car head units, TV boxes) may ship no DocumentsUI, and some file managers
     * answer only `GET_CONTENT`, so a missing `OPEN_DOCUMENT` handler retries with that action.
     */
    private fun launch(launcher: ActivityResultLauncher<Intent>?, intent: Intent, failure: String) {
        try {
            checkNotNull(launcher) { "no registered activity" }
            try {
                launcher.launch(intent)
            } catch (missing: ActivityNotFoundException) {
                if (intent.action != Intent.ACTION_OPEN_DOCUMENT) throw missing
                launcher.launch(Intent(intent).setAction(Intent.ACTION_GET_CONTENT))
            }
        } catch (error: Throwable) {
            Logger.error("$failure: {}", error.toString())
            if (error is ActivityNotFoundException) {
                activity?.get()?.let { Toast.makeText(it, I18n.tr("picker.unavailable"), Toast.LENGTH_LONG).show() }
            }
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
