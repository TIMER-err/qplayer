package dev.t1m3.qplayer.desktop.kmp

import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.WinUser
import dev.nucleusframework.core.runtime.ExecutableRuntime
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.bridge.ReleaseUpdateChecker.VerifiedWindowsInstaller
import dev.t1m3.qplayer.bridge.UpdateTarget
import dev.t1m3.qplayer.i18n.I18n
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.util.Logger
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.concurrent.thread

/**
 * In-app updates for desktop releases (Windows Setup, DMG, Debian package), in two steps:
 * [PlayerController.Installer.download] stages the matched asset in the updates folder and
 * reports it ready; [PlayerController.Installer.install] hands it to the OS later — from the
 * "update now" button, or from [installOnExit] while the app quits.
 */
object DesktopUpdates {
    /** Running from an installed distribution rather than a development run; only then is the startup check due. */
    val packaged: Boolean = !ExecutableRuntime.isDev()

    private val os = System.getProperty("os.name", "").lowercase(Locale.ROOT)
    private val stagingLock = Any()
    private var activeStage: File? = null

    /** The verified Windows setup digest of the staged file, when there is one. */
    @Volatile private var stagedDigest: VerifiedWindowsInstaller? = null
    @Volatile private var silentApp: Path? = null

    /**
     * Installs the controller's update target and installer.
     *
     * @param requestQuit quits through the normal shutdown path once an installer that
     * replaces the running app has started from the "update now" button
     */
    fun install(controller: PlayerController, requestQuit: () -> Unit) {
        val arch = System.getProperty("os.arch", "").lowercase(Locale.ROOT)
        controller.setUpdateTarget(UpdateTarget.desktop(os, arch, ExecutableRuntime.isAppImage()))
        silentApp = WindowsSilentUpdate.installedExecutable(packaged && ExecutableRuntime.isGraalVmNativeImage, os, arch)
        controller.setWindowsSilentCapable(silentApp != null)
        if (os.contains("win")) {
            controller.setUpdateReadyNotifier { version ->
                WindowsUpdateToast.show(
                    I18n.tr("update.ready.title"),
                    I18n.tr("update.ready.body", version),
                    installed = silentApp != null,
                )
            }
        }
        controller.setInstaller(object : PlayerController.Installer {
            override fun download(urls: Array<String>, verified: VerifiedWindowsInstaller?) =
                downloadToStage(controller, urls, verified)

            override fun install(stagedPath: String, onExit: Boolean) =
                installStaged(controller, File(stagedPath), onExit, requestQuit)
        })
    }

    /** Deletes the updates folder (installers of earlier updates) on a daemon thread. */
    fun cleanupStale() {
        thread(name = "qplayer-update-cleanup", isDaemon = true) {
            synchronized(stagingLock) {
                val dir = AppDirs.updatesDir().toFile()
                val staged = activeStage
                if (staged == null) deleteRecursive(dir)
                else dir.listFiles()?.forEach { if (it != staged) deleteRecursive(it) }
            }
        }
    }

    /**
     * Called from the quit path when the user enabled install-on-exit and a package is staged.
     * Starts the installer without reopening QPlayer afterwards; the caller then finishes its
     * normal shutdown. Returns whether an installer was started.
     */
    fun installOnExit(controller: PlayerController): Boolean {
        if (!controller.shouldInstallUpdateOnExit()) return false
        val staged = File(controller.stagedUpdatePath())
        if (!staged.isFile) return false
        return try {
            launchInstaller(staged, onExit = true).started
        } catch (error: Throwable) {
            Logger.warn("install on exit failed: {}", error.toString())
            false
        }
    }

    /** Downloads the asset into its own staging folder, trying each mirror, then reports it ready. */
    private fun downloadToStage(controller: PlayerController, urls: Array<String>, verified: VerifiedWindowsInstaller?) {
        thread(name = "qplayer-update-dl") {
            val staged = try {
                synchronized(stagingLock) {
                    Files.createTempDirectory(Files.createDirectories(AppDirs.updatesDir()), "stage-")
                        .toFile().also { activeStage = it }
                }
            } catch (error: Exception) {
                Logger.warn("update staging failed: {}", error.toString())
                controller.setUpdateProgress(-2)
                return@thread
            }
            val name = (verified?.url() ?: urls.firstOrNull())?.let(::fileNameOf) ?: "qplayer-update"
            val out = File(staged, name)
            for (url in urls) {
                if (!downloadOne(url, out, controller)) {
                    Logger.warn("update source failed, trying next: {}", url)
                    continue
                }
                if (verified != null && !digestMatches(out, verified.sha256())) {
                    Logger.warn("Windows installer SHA-256 mismatch: {}", url)
                    out.delete()
                    continue
                }
                out.setExecutable(true, false)
                stagedDigest = verified
                controller.updateDownloaded(out.absolutePath)
                return@thread
            }
            synchronized(stagingLock) {
                deleteRecursive(staged)
                if (activeStage == staged) activeStage = null
            }
            controller.setUpdateProgress(-2)
        }
    }

    private fun digestMatches(file: File, sha256: String): Boolean = try {
        file.inputStream().use { WindowsSilentUpdate.matchesDigest(it, sha256) }
    } catch (error: Exception) {
        false
    }

    /** "Update now": run the staged package, quitting first when the installer replaces the app. */
    private fun installStaged(controller: PlayerController, staged: File, onExit: Boolean, requestQuit: () -> Unit) {
        thread(name = "qplayer-update-install") {
            val launch = if (staged.isFile) launchInstaller(staged, onExit) else InstallerLaunch(false, false)
            when {
                !launch.started -> controller.updateInstallFinished()
                launch.requiresAppExit && !onExit -> {
                    Logger.info("update installer started; shutting down QPlayer")
                    requestQuit()
                }
                else -> controller.updateInstallFinished()
            }
        }
    }

    /**
     * Windows with a verified digest and a registered install hands Setup the running process
     * silently (it waits for QPlayer to exit, then reopens it unless [onExit]); otherwise Setup
     * opens through the shell so it can request elevation. macOS opens the DMG (the user still
     * drags it to Applications). Linux opens a Debian package in the desktop's package installer;
     * an AppImage has no installer, so its folder is revealed for the user to swap the file.
     */
    private fun launchInstaller(out: File, onExit: Boolean): InstallerLaunch = try {
        val digest = stagedDigest
        val app = silentApp
        when {
            os.contains("win") && digest != null && app != null -> {
                when (WindowsSilentUpdate.handOff(out.toPath(), digest.sha256(), app, restart = !onExit)) {
                    WindowsSilentUpdate.Handoff.READY -> InstallerLaunch(started = true, requiresAppExit = true)
                    else -> {
                        Logger.warn("Windows silent handoff failed; opening Setup normally")
                        shellOpen(out)
                    }
                }
            }
            os.contains("win") -> shellOpen(out)
            os.contains("mac") -> {
                ProcessBuilder("open", out.absolutePath).start()
                InstallerLaunch(started = true, requiresAppExit = false)
            }
            out.name.lowercase(Locale.ROOT).endsWith(".deb") -> {
                ProcessBuilder("xdg-open", out.absolutePath).start()
                InstallerLaunch(started = true, requiresAppExit = false)
            }
            else -> {
                ProcessBuilder("xdg-open", out.parentFile.absolutePath).start()
                InstallerLaunch(started = true, requiresAppExit = false)
            }
        }
    } catch (e: Throwable) {
        Logger.warn("launch installer failed: {}", e.toString())
        InstallerLaunch(started = false, requiresAppExit = false)
    }

    private fun shellOpen(out: File): InstallerLaunch {
        val result = Shell32.INSTANCE.ShellExecute(null, "open", out.absolutePath, null, null, WinUser.SW_SHOWNORMAL)
        val code = result.toLong()
        check(code > 32) { "ShellExecute failed: $code" }
        return InstallerLaunch(started = true, requiresAppExit = true)
    }

    /** One mirror into [out], reporting progress; false on any failure so the next mirror is tried. */
    private fun downloadOne(url: String, out: File, controller: PlayerController): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "qplayer-updater")
            }
            if (connection.responseCode >= 400) return false
            val total = connection.contentLength
            connection.inputStream.use { input ->
                FileOutputStream(out).use { file ->
                    val buffer = ByteArray(16384)
                    var read = 0L
                    var lastPercent = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        file.write(buffer, 0, n)
                        read += n
                        if (total > 0) {
                            val percent = (read * 100 / total).toInt().coerceAtMost(99)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                controller.setUpdateProgress(percent)
                            }
                        }
                    }
                }
            }
            out.length() > 0
        } catch (e: Throwable) {
            Logger.warn("update download failed {}: {}", url, e.toString())
            false
        } finally {
            connection?.disconnect()
        }
    }

    private data class InstallerLaunch(val started: Boolean, val requiresAppExit: Boolean)

    private fun fileNameOf(url: String): String = url.substring(url.lastIndexOf('/') + 1)

    private fun deleteRecursive(file: File) {
        if (!file.exists()) return
        file.listFiles()?.forEach(::deleteRecursive)
        file.delete()
    }
}
