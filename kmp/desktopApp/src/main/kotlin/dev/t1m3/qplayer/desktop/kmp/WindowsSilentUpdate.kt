package dev.t1m3.qplayer.desktop.kmp

import com.sun.jna.Native
import com.sun.jna.WString
import com.sun.jna.platform.win32.Advapi32
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinError
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.nio.file.ExtendedOpenOption
import dev.t1m3.qplayer.util.Logger
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Handoff to this app's existing machine-wide Inno installation, without invoking a shell. */
internal object WindowsSilentUpdate {
    private const val uninstallKey =
        "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\{8F3A1C2E-5B6D-4E7F-9A0B-1C2D3E4F5A6B}_is1"
    private const val eventPrefix = "Local\\QPlayer.Update."
    private const val fileFlagOpenReparsePoint = 0x00200000
    private const val fileFlagBackupSemantics = 0x02000000
    private val hex = HexFormat.of()

    /** A portable archive or another installation never matches the registered executable path. */
    fun installedExecutable(packaged: Boolean, os: String, arch: String): Path? {
        if (!packaged || !os.startsWith("windows") || (arch != "amd64" && arch != "x86_64" && arch != "x64")) return null
        return try {
            if (!isUnelevated()) return null
            val executable = CharArray(32768)
            val length = IntByReference(executable.size)
            val kernel = Kernel32.INSTANCE
            if (!kernel.QueryFullProcessImageName(kernel.GetCurrentProcess(), 0, executable, length)) return null
            val running = Path.of(String(executable, 0, length.value))
            val installDir = Path.of(Advapi32Util.registryGetStringValue(
                WinReg.HKEY_LOCAL_MACHINE, uninstallKey, "InstallLocation", WinNT.KEY_WOW64_64KEY,
            ))
            registeredExecutable(running, installDir)
        } catch (error: Exception) {
            Logger.info("Windows silent setup is unavailable: {}", error.toString())
            null
        } catch (error: LinkageError) {
            Logger.warn("Windows silent setup is unavailable: {}", error.toString())
            null
        }
    }

    internal fun registeredExecutable(running: Path, installDir: Path): Path? {
        if (!running.isAbsolute || !installDir.isAbsolute) return null
        val expected = installDir.normalize().resolve("qplayer.exe")
        if (running.normalize() != expected || !Files.isRegularFile(expected, LinkOption.NOFOLLOW_LINKS)) return null
        return expected.takeIf { it == it.toRealPath() }
    }

    private fun isUnelevated(): Boolean {
        val kernel = Kernel32.INSTANCE
        val token = WinNT.HANDLEByReference()
        if (!Advapi32.INSTANCE.OpenProcessToken(kernel.GetCurrentProcess(), WinNT.TOKEN_QUERY, token)) return false
        try {
            val elevation = WinNT.TOKEN_ELEVATION()
            return Advapi32.INSTANCE.GetTokenInformation(token.value,
                WinNT.TOKEN_INFORMATION_CLASS.TokenElevation, elevation, elevation.size(), IntByReference()) &&
                elevation.TokenIsElevated == 0
        } finally {
            kernel.CloseHandle(token.value)
        }
    }

    /** @param restart reopen QPlayer after Setup; false when the user quit it (install on exit). */
    internal fun command(setup: Path, parentPid: Long, ticket: UUID, restart: Boolean = true): List<String> = listOf(
        setup.toAbsolutePath().toString(),
        "/VERYSILENT", "/SUPPRESSMSGBOXES", "/SP-", "/NORESTART",
        "/NOCLOSEAPPLICATIONS", "/NORESTARTAPPLICATIONS", "/LOG",
        "/QPLAYERUPDATEPID=$parentPid", "/QPLAYERUPDATETICKET=${ticket.toString().replace("-", "")}",
    ) + if (restart) emptyList() else listOf("/QPLAYERNORESTART=1")

    internal fun matchesDigest(input: InputStream, sha256: String): Boolean {
        if (sha256.length != 64) return false
        val expected = try {
            hex.parseHex(sha256)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        return MessageDigest.isEqual(expected, digest.digest())
    }

    enum class Handoff { READY, BAD_DIGEST, FAILED }

    fun handOff(setup: Path, sha256: String, app: Path, restart: Boolean = true): Handoff {
        val kernel = Kernel32.INSTANCE
        val staged = setup.toAbsolutePath().normalize()
        val lockedDirs = lockedDirectories(staged.parent)
        try {
            Files.newInputStream(staged, LinkOption.NOFOLLOW_LINKS,
                ExtendedOpenOption.NOSHARE_WRITE, ExtendedOpenOption.NOSHARE_DELETE).use { checked ->
                if (!matchesDigest(checked, sha256)) return Handoff.BAD_DIGEST
                val ticket = UUID.randomUUID()
                val eventName = eventPrefix + ticket.toString().replace("-", "")
                val ready = updateEvent(eventName)
                var accepted: WinNT.HANDLE? = null
                try {
                    accepted = updateEvent("$eventName.Accepted")
                    // Start Inno's non-elevated bootstrap. It owns the standard UAC prompt and
                    // retains the original user's token for an unelevated restart after Setup.
                    val parentPid = Integer.toUnsignedLong(kernel.GetCurrentProcessId())
                    val process = ProcessBuilder(command(staged, parentPid, ticket, restart))
                        .directory(app.parent.toFile())
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start()
                    val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(5)
                    do {
                        when (kernel.WaitForSingleObject(ready, 200)) {
                            WinBase.WAIT_OBJECT_0 -> {
                                check(kernel.SetEvent(accepted)) { "Could not accept the Windows setup handoff" }
                                return Handoff.READY
                            }
                            WinError.WAIT_TIMEOUT -> if (!process.isAlive) {
                                Logger.warn("Windows setup exited before handoff: {}", process.exitValue())
                                return Handoff.FAILED
                            }
                            else -> error("Could not wait for Windows setup readiness")
                        }
                    } while (System.nanoTime() - deadline < 0)
                    Logger.warn("Windows setup readiness timed out")
                    return Handoff.FAILED
                } finally {
                    if (accepted != null) kernel.CloseHandle(accepted)
                    kernel.CloseHandle(ready)
                }
            }
        } finally {
            for (handle in lockedDirs.asReversed()) kernel.CloseHandle(handle)
        }
    }

    /** Reject a redirected staging path and keep its names stable through hash and handoff. */
    private fun lockedDirectories(directory: Path): List<WinNT.HANDLE> {
        val kernel = Kernel32.INSTANCE
        val root = requireNotNull(directory.root)
        val drive = root.toString()
        require(drive.length == 3 && drive[1] == ':' && kernel.GetDriveType(drive) == WinBase.DRIVE_FIXED) {
            "Setup staging requires a local fixed drive"
        }
        val handles = ArrayList<WinNT.HANDLE>(directory.nameCount)
        try {
            var path = root
            for (part in directory) {
                path = path.resolve(part)
                val name = path.toString()
                val handle = kernel.CreateFile(name, WinNT.FILE_READ_ATTRIBUTES, WinNT.FILE_SHARE_READ,
                    null, WinNT.OPEN_EXISTING, fileFlagBackupSemantics or fileFlagOpenReparsePoint, null)
                check(handle != WinBase.INVALID_HANDLE_VALUE) { "Could not lock the installer staging path" }
                handles.add(handle)
                val attributes = kernel.GetFileAttributes(name)
                check(attributes != WinBase.INVALID_FILE_ATTRIBUTES &&
                    attributes and WinNT.FILE_ATTRIBUTE_REPARSE_POINT == 0) { "Redirected installer staging path" }
            }
            return handles
        } catch (error: Throwable) {
            for (handle in handles.asReversed()) kernel.CloseHandle(handle)
            throw error
        }
    }

    internal interface EventSecurity : StdCallLibrary {
        fun ConvertStringSecurityDescriptorToSecurityDescriptorW(
            descriptor: WString, revision: Int, result: PointerByReference, size: IntByReference?,
        ): Boolean
    }

    private fun updateEvent(name: String): WinNT.HANDLE {
        val kernel = Kernel32.INSTANCE
        val security = Native.load("Advapi32", EventSecurity::class.java)
        val descriptor = PointerByReference()
        // Credential-based UAC may run Setup as a different administrator.
        check(security.ConvertStringSecurityDescriptorToSecurityDescriptorW(
            WString("D:P(A;;GA;;;OW)(A;;0x100002;;;BA)(A;;GA;;;SY)"), 1, descriptor, null,
        )) { "Could not protect the Windows setup readiness event" }
        try {
            val attributes = WinBase.SECURITY_ATTRIBUTES().apply { lpSecurityDescriptor = descriptor.value }
            kernel.SetLastError(0)
            val event = checkNotNull(kernel.CreateEvent(attributes, true, false, name))
            if (kernel.GetLastError() == WinError.ERROR_ALREADY_EXISTS) {
                kernel.CloseHandle(event)
                error("Windows setup readiness event already exists")
            }
            return event
        } finally {
            kernel.LocalFree(descriptor.value)
        }
    }
}
