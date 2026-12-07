@file:Suppress("DEPRECATION") // Existing Compose text fields also use ClipboardManager.

package dev.t1m3.qplayer.desktop.kmp

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.BaseTSD.SIZE_T
import com.sun.jna.win32.StdCallLibrary
import java.awt.datatransfer.Clipboard as AwtClipboard
import java.awt.datatransfer.ClipboardOwner
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.IOException
import java.nio.ByteOrder

/** Win32 text clipboard for Tao windows running with AWT in headless mode. */
@OptIn(ExperimentalComposeUiApi::class)
internal class WindowsTextClipboard(private val ownerHandle: () -> Long) : Clipboard, ClipboardManager {
    // Compose's desktop context menu uses the synchronous AWT data-transfer API
    // to decide whether Paste is enabled. This adapter does not use an AWT Toolkit.
    override val nativeClipboard: AwtClipboard = object : AwtClipboard("Windows") {
        override fun isDataFlavorAvailable(flavor: DataFlavor): Boolean =
            flavor == DataFlavor.stringFlavor && hasText()

        override fun getAvailableDataFlavors(): Array<DataFlavor> =
            if (hasText()) arrayOf(DataFlavor.stringFlavor) else emptyArray()

        override fun getContents(requestor: Any?): Transferable? = readText()?.let(::StringSelection)

        override fun setContents(contents: Transferable?, owner: ClipboardOwner?) {
            writeContents(contents)
        }
    }

    override fun hasText(): Boolean = user32.IsClipboardFormatAvailable(UnicodeText)

    override fun getText(): AnnotatedString? = readText()?.let(::AnnotatedString)

    override fun setText(annotatedString: AnnotatedString) = writeText(annotatedString.text)

    override fun getClip(): ClipEntry? = readText()?.let { ClipEntry(StringSelection(it)) }

    override fun setClip(clipEntry: ClipEntry?) {
        val contents = if (clipEntry == null) null else clipEntry.nativeClipEntry as? Transferable ?: return
        writeContents(contents)
    }

    private fun writeContents(contents: Transferable?) {
        if (contents == null) {
            withClipboard(ownerHandle().takeIf { it != 0L } ?: return) { user32.EmptyClipboard() }
            return
        }
        if (!contents.isDataFlavorSupported(DataFlavor.stringFlavor)) return
        val text = try {
            contents.getTransferData(DataFlavor.stringFlavor) as? String
        } catch (_: IOException) {
            null
        } catch (_: UnsupportedFlavorException) {
            null
        }
        if (text != null) writeText(text)
    }

    override suspend fun getClipEntry(): ClipEntry? = getClip()

    override suspend fun setClipEntry(clipEntry: ClipEntry?) = setClip(clipEntry)

    private fun readText(): String? = withClipboard(0L) {
        val handle = user32.GetClipboardData(UnicodeText) ?: return@withClipboard null
        val bytes = kernel32.GlobalSize(handle).toLong()
        if (bytes !in 2L..Int.MAX_VALUE.toLong()) return@withClipboard null
        val data = kernel32.GlobalLock(handle) ?: return@withClipboard null
        try {
            val chars = data.getByteBuffer(0L, bytes).order(ByteOrder.LITTLE_ENDIAN).asCharBuffer()
            val end = (0 until chars.limit()).firstOrNull { chars[it] == '\u0000' } ?: return@withClipboard null
            chars.limit(end)
            chars.toString().replace("\r\n", "\n")
        } finally {
            kernel32.GlobalUnlock(handle)
        }
    }

    private fun writeText(text: String) {
        val owner = ownerHandle()
        if (owner == 0L) return
        val windowsText = text.replace("\r\n", "\n").replace("\n", "\r\n")
        val handle = kernel32.GlobalAlloc(Moveable, SIZE_T((windowsText.length + 1L) * 2)) ?: return
        var transferred = false
        try {
            val data = kernel32.GlobalLock(handle) ?: return
            try {
                data.setWideString(0, windowsText)
            } finally {
                kernel32.GlobalUnlock(handle)
            }
            withClipboard(owner) {
                if (user32.EmptyClipboard()) transferred = user32.SetClipboardData(UnicodeText, handle) != null
            }
        } finally {
            // Windows owns the movable global memory only after SetClipboardData succeeds.
            if (!transferred) kernel32.GlobalFree(handle)
        }
    }

    private inline fun <T> withClipboard(owner: Long, access: () -> T): T? {
        val window = if (owner == 0L) null else Pointer.createConstant(owner)
        if (!user32.OpenClipboard(window)) return null
        return try {
            access()
        } finally {
            user32.CloseClipboard()
        }
    }

    private interface User32 : StdCallLibrary {
        fun IsClipboardFormatAvailable(format: Int): Boolean
        fun OpenClipboard(owner: Pointer?): Boolean
        fun CloseClipboard(): Boolean
        fun EmptyClipboard(): Boolean
        fun GetClipboardData(format: Int): Pointer?
        fun SetClipboardData(format: Int, data: Pointer): Pointer?
    }

    private interface Kernel32 : StdCallLibrary {
        fun GlobalAlloc(flags: Int, size: SIZE_T): Pointer?
        fun GlobalSize(handle: Pointer): SIZE_T
        fun GlobalLock(handle: Pointer): Pointer?
        fun GlobalUnlock(handle: Pointer): Boolean
        fun GlobalFree(handle: Pointer): Pointer?
    }

    private companion object {
        const val UnicodeText = 13 // CF_UNICODETEXT
        const val Moveable = 2 // GMEM_MOVEABLE
        val user32: User32 by lazy { Native.load("user32", User32::class.java) }
        val kernel32: Kernel32 by lazy { Native.load("kernel32", Kernel32::class.java) }
    }
}
