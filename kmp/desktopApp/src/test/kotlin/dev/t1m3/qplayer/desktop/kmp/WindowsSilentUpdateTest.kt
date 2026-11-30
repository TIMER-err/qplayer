package dev.t1m3.qplayer.desktop.kmp

import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WindowsSilentUpdateTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun stagedSetupPathWithSpacesAndMetacharactersIsOneExecutableArgument() {
        val setup = temp.newFolder("QPlayer update & restart").toPath().resolve("QPlayer x64-setup.exe")
        val ticket = UUID.fromString("12345678-1234-1234-1234-123456789012")
        val command = WindowsSilentUpdate.command(setup, 1122, ticket)
        assertEquals(setup.toString(), command.first())
        assertTrue(command.containsAll(listOf("/VERYSILENT", "/NOCLOSEAPPLICATIONS", "/NORESTART")))
        assertTrue(command.contains("/QPLAYERUPDATEPID=1122"))
        assertTrue(command.contains("/QPLAYERUPDATETICKET=12345678123412341234123456789012"))
        // Setup must use its original registered path and scope, not app-supplied overrides.
        assertFalse(command.any { it.startsWith("/DIR=") || it == "/CURRENTUSER" || it == "/ALLUSERS" })
    }

    @Test fun onlyDownloadedBytesWithTheExpectedSha256CanBeHandedOff() {
        val checksum = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        fun matches(bytes: String, expected: String) = bytes.byteInputStream().use {
            WindowsSilentUpdate.matchesDigest(it, expected)
        }
        assertTrue(matches("abc", checksum))
        assertFalse(matches("abcd", checksum))
        assertFalse(matches("abc", ""))
        assertFalse(matches("abc", "?".repeat(64)))
    }

    @Test fun portableAndUnregisteredCopiesAreNotSilentUpdateTargets() {
        val installed = temp.newFolder("Registered QPlayer").toPath().toRealPath()
        val portable = temp.newFolder("Portable QPlayer").toPath().toRealPath()
        val executable = Files.createFile(installed.resolve("qplayer.exe"))
        val copy = Files.createFile(portable.resolve("qplayer.exe"))
        assertEquals(executable, WindowsSilentUpdate.registeredExecutable(executable, installed))
        assertNull(WindowsSilentUpdate.registeredExecutable(copy, installed))
        assertNull(WindowsSilentUpdate.registeredExecutable(copy, portable.resolve("missing")))
        assertNull(WindowsSilentUpdate.installedExecutable(false, "windows 11", "amd64"))
        assertNull(WindowsSilentUpdate.installedExecutable(true, "linux", "amd64"))
        assertNull(WindowsSilentUpdate.installedExecutable(true, "windows 11", "arm64"))
    }
}
