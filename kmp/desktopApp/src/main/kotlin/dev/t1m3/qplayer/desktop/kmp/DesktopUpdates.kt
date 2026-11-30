package dev.t1m3.qplayer.desktop.kmp

import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.WinUser
import dev.nucleusframework.core.runtime.ExecutableRuntime
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.bridge.ReleaseUpdateChecker.VerifiedWindowsInstaller
import dev.t1m3.qplayer.bridge.UpdateTarget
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
 * In-app updates for desktop releases (Windows Setup, DMG, Debian package):
 * which release asset belongs to this install, downloading it into the updates folder
 * and handing it to the OS, and clearing installers left from earlier updates.
 */
object DesktopUpdates {
    /** Running from an installed distribution rather than a development run; only then is the startup check due. */
    val packaged: Boolean = !ExecutableRuntime.isDev()

    private val os = System.getProperty("os.name", "").lowercase(Locale.ROOT)
    private val stagingLock = Any()
    private var activeStage: File? = null

    /**
     * Installs the controller's update target and installer.
     *
     * @param requestQuit quits through the normal shutdown path once an installer that
     * replaces the running app has started
     */
    fun install(controller: PlayerController, requestQuit: () -> Unit) {
        val arch = System.getProperty("os.arch", "").lowercase(Locale.ROOT)
        controller.setUpdateTarget(UpdateTarget.desktop(os, arch, ExecutableRuntime.isAppImage()))
        controller.setInstaller { urls -> downloadAndInstall(controller, urls, requestQuit) }
        WindowsSilentUpdate.installedExecutable(packaged && ExecutableRuntime.isGraalVmNativeImage, os, arch)?.let { app ->
            controller.setWindowsSilentInstaller { asset, urls ->
                downloadAndInstallSilently(controller, asset, urls, app, requestQuit)
            }
        }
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
     * Downloads the matched asset into the updates folder (counted by the cache-size and
     * clear-cache settings), trying each mirror in order, then hands it to the OS.
     */
    private fun downloadAndInstall(controller: PlayerController, urls: Array<String>, requestQuit: () -> Unit) {
        thread(name = "qplayer-update-dl") {
            val name = urls.firstOrNull()?.let(::fileNameOf) ?: "qplayer-update"
            val dir = AppDirs.updatesDir().toFile()
            dir.mkdirs()
            val out = File(dir, name)
            for (url in urls) {
                if (downloadOne(url, out, controller)) {
                    out.setExecutable(true, false)
                    controller.setUpdateProgress(100)
                    val launch = launchInstaller(out)
                    if (!launch.started) {
                        controller.setUpdateProgress(-2)
                    } else if (launch.requiresAppExit) {
                        // Only after the installer process exists: the normal shutdown releases
                        // playback, tray and settings before it replaces the installation.
                        Logger.info("update installer started; shutting down QPlayer")
                        requestQuit()
                    }
                    return@thread
                }
                Logger.warn("update source failed, trying next: {}", url)
            }
            controller.setUpdateProgress(-2)
        }
    }

    private fun downloadAndInstallSilently(
        controller: PlayerController,
        asset: VerifiedWindowsInstaller,
        urls: Array<String>,
        app: Path,
        requestQuit: () -> Unit,
    ) {
        thread(name = "qplayer-windows-update") {
            try {
                val staged = synchronized(stagingLock) {
                    Files.createTempDirectory(Files.createDirectories(AppDirs.updatesDir()), "silent-")
                        .toFile().also { activeStage = it }
                }
                val out = File(staged, fileNameOf(asset.url()))
                var handoff = WindowsSilentUpdate.Handoff.BAD_DIGEST
                try {
                    for (url in urls) {
                        if (!downloadOne(url, out, controller)) continue
                        controller.setUpdateProgress(100)
                        handoff = WindowsSilentUpdate.handOff(out.toPath(), asset.sha256(), app)
                        if (handoff != WindowsSilentUpdate.Handoff.BAD_DIGEST) break
                        Logger.warn("Windows installer SHA-256 mismatch: {}", url)
                        out.delete()
                    }
                } finally {
                    if (handoff != WindowsSilentUpdate.Handoff.READY) synchronized(stagingLock) {
                        deleteRecursive(staged)
                        activeStage = null
                    }
                }
                when (handoff) {
                    WindowsSilentUpdate.Handoff.READY -> requestQuit()
                    WindowsSilentUpdate.Handoff.BAD_DIGEST -> controller.setUpdateProgress(-2)
                    WindowsSilentUpdate.Handoff.FAILED -> controller.windowsSilentUpdateFailed()
                }
            } catch (error: Exception) {
                Logger.warn("Windows silent setup failed: {}", error.toString())
                controller.windowsSilentUpdateFailed()
            } catch (error: LinkageError) {
                Logger.warn("Windows silent setup failed: {}", error.toString())
                controller.windowsSilentUpdateFailed()
            }
        }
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
                            val percent = (read * 100 / total).toInt()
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

    /**
     * Windows starts Setup through the shell so it can request elevation. QPlayer quits
     * only after Setup starts. macOS opens the DMG (the user still drags it to Applications).
     * Linux opens a Debian package in the desktop's package installer; an AppImage has no installer, so its
     * folder is revealed for the user to swap the file.
     */
    private fun launchInstaller(out: File): InstallerLaunch = try {
        when {
            os.contains("win") -> {
                val result = Shell32.INSTANCE.ShellExecute(null, "open", out.absolutePath, null, null, WinUser.SW_SHOWNORMAL)
                val code = result.toLong()
                check(code > 32) { "ShellExecute failed: $code" }
                InstallerLaunch(started = true, requiresAppExit = true)
            }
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
    } catch (e: Exception) {
        Logger.warn("launch installer failed: {}", e.toString())
        InstallerLaunch(started = false, requiresAppExit = false)
    }

    private data class InstallerLaunch(val started: Boolean, val requiresAppExit: Boolean)

    private fun fileNameOf(url: String): String = url.substring(url.lastIndexOf('/') + 1)

    private fun deleteRecursive(file: File) {
        if (!file.exists()) return
        file.listFiles()?.forEach(::deleteRecursive)
        file.delete()
    }
}
