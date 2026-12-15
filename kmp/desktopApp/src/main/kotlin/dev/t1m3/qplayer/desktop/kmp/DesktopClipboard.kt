package dev.t1m3.qplayer.desktop.kmp

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import dev.t1m3.qplayer.app.design.NativeTextClipboard
import dev.t1m3.qplayer.util.Logger

/**
 * 基于 Win32 原生剪贴板 API（User32 + Kernel32）的 UTF-16 文本剪贴板，
 * 在 `java.awt.headless=true` 的 Nucleus 桌面进程中稳定支持复制与粘贴。
 */
internal object DesktopNativeClipboard : NativeTextClipboard {
    private const val CF_UNICODETEXT = 13
    private const val GMEM_MOVEABLE = 0x0002

    private val isWindows = System.getProperty("os.name", "").lowercase().contains("win")

    interface ClipboardUser32 : Library {
        fun OpenClipboard(hWndNewOwner: Pointer?): Boolean
        fun CloseClipboard(): Boolean
        fun EmptyClipboard(): Boolean
        fun GetClipboardData(uFormat: Int): Pointer?
        fun SetClipboardData(uFormat: Int, hMem: Pointer): Pointer?

        companion object {
            val I: ClipboardUser32 by lazy { Native.load("user32", ClipboardUser32::class.java) }
        }
    }

    interface ClipboardKernel32 : Library {
        fun GlobalAlloc(uFlags: Int, dwBytes: Long): Pointer?
        fun GlobalLock(hMem: Pointer): Pointer?
        fun GlobalUnlock(hMem: Pointer): Boolean
        fun GlobalFree(hMem: Pointer): Pointer?

        companion object {
            val I: ClipboardKernel32 by lazy { Native.load("kernel32", ClipboardKernel32::class.java) }
        }
    }

    override fun getText(): String? {
        if (!isWindows) return null
        return try {
            if (!ClipboardUser32.I.OpenClipboard(null)) return null
            try {
                val handle = ClipboardUser32.I.GetClipboardData(CF_UNICODETEXT) ?: return null
                val locked = ClipboardKernel32.I.GlobalLock(handle) ?: return null
                try {
                    locked.getWideString(0L)
                } finally {
                    ClipboardKernel32.I.GlobalUnlock(handle)
                }
            } finally {
                ClipboardUser32.I.CloseClipboard()
            }
        } catch (t: Throwable) {
            Logger.warn("Win32 clipboard read failed: {}", t.toString())
            null
        }
    }

    override fun setText(text: String) {
        if (!isWindows) return
        try {
            if (!ClipboardUser32.I.OpenClipboard(null)) return
            try {
                ClipboardUser32.I.EmptyClipboard()
                val chars = text.toCharArray()
                val byteLen = (chars.size + 1L) * 2L
                val hMem = ClipboardKernel32.I.GlobalAlloc(GMEM_MOVEABLE, byteLen) ?: return
                val locked = ClipboardKernel32.I.GlobalLock(hMem)
                if (locked == null) {
                    ClipboardKernel32.I.GlobalFree(hMem)
                    return
                }
                try {
                    locked.write(0L, chars, 0, chars.size)
                    locked.setShort(chars.size * 2L, 0.toShort())
                } finally {
                    ClipboardKernel32.I.GlobalUnlock(hMem)
                }
                if (ClipboardUser32.I.SetClipboardData(CF_UNICODETEXT, hMem) == null) {
                    ClipboardKernel32.I.GlobalFree(hMem)
                }
            } finally {
                ClipboardUser32.I.CloseClipboard()
            }
        } catch (t: Throwable) {
            Logger.warn("Win32 clipboard write failed: {}", t.toString())
        }
    }
}
