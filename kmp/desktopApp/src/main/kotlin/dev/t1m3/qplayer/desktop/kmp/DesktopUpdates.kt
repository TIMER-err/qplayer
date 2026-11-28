package dev.t1m3.qplayer.desktop.kmp

import dev.nucleusframework.core.runtime.ExecutableRuntime
import dev.t1m3.qplayer.bridge.PlayerController
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.util.Logger
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale
import kotlin.concurrent.thread

/**
 * In-app updates for the Nucleus distributions (NSIS installer, DMG, Debian package):
 * which release asset belongs to this install, downloading it into the updates folder
 * and handing it to the OS, and clearing installers left from earlier updates.
 */
object DesktopUpdates {
    /** Running from an installed distribution rather than a development run; only then is the startup check due. */
    val packaged: Boolean = !ExecutableRuntime.isDev()

    private val os = System.getProperty("os.name", "").lowercase(Locale.ROOT)

    /**
     * Installs the controller's release-asset matcher and installer.
     *
     * @param requestQuit quits through the normal shutdown path once an installer that
     * replaces the running app has started
     */
    fun install(controller: PlayerController, requestQuit: () -> Unit) {
        controller.setAssetMatcher { name -> name.lowercase(Locale.ROOT).endsWith(assetSuffix()) }
        controller.setInstaller { urls -> downloadAndInstall(controller, urls, requestQuit) }
    }

    /** Deletes the updates folder (installers of earlier updates) on a daemon thread. */
    fun cleanupStale() {
        thread(name = "qplayer-update-cleanup", isDaemon = true) {
            deleteRecursive(AppDirs.updatesDir().toFile())
        }
    }

    /** The asset this install updates from: the NSIS installer, the DMG, or the package format it was installed from. */
    private fun assetSuffix(): String = when {
        os.contains("win") -> ".exe"
        os.contains("mac") -> ".dmg"
        ExecutableRuntime.isAppImage() -> ".appimage"
        else -> ".deb"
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
     * Windows runs the NSIS installer, which replaces the app, so QPlayer quits. macOS opens
     * the DMG (mount and Finder window; the drag to Applications comes later). Linux opens a
     * Debian package in the desktop's package installer; an AppImage has no installer, so its
     * folder is revealed for the user to swap the file.
     */
    private fun launchInstaller(out: File): InstallerLaunch = try {
        when {
            os.contains("win") -> {
                ProcessBuilder(out.absolutePath).start()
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
