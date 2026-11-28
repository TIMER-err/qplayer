package dev.t1m3.qplayer.desktop.kmp.lyric

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import dev.t1m3.qplayer.util.Logger
import java.util.Locale

/** The host OS, as far as the floating window's native workarounds care. */
internal enum class LyricOs {
    Linux, Windows, Mac;

    companion object {
        val current: LyricOs = System.getProperty("os.name", "").lowercase(Locale.ROOT).let {
            when {
                it.contains("win") -> Windows
                it.contains("mac") || it.contains("darwin") -> Mac
                else -> Linux
            }
        }
    }
}

/**
 * The X Shape extension's input region on the lyric window (the old
 * `AuxiliaryWindowStyle.setX11InputRegion`). Nucleus' click-through
 * (`TaoWindow.setIgnoreCursorEvents`) covers the whole window; while locked only the unlock
 * button may keep receiving clicks, which X11 allows by shaping the input region.
 *
 * Uses a private Xlib connection: input shapes are server-side window state, so any client
 * may set them on the window by id. UI thread only.
 */
internal object X11InputRegion {
    private const val SHAPE_SET = 0
    private const val SHAPE_INPUT = 2
    private const val UNSORTED = 0

    private val display: Pointer? by lazy {
        try {
            val handle = X11Api.I.XOpenDisplay(null)
            if (handle == null || XextApi.I.XShapeQueryExtension(handle, IntByReference(), IntByReference()) == 0) {
                Logger.warn("desktop lyric: no X Shape extension; the locked window ignores the pointer entirely")
                null
            } else handle
        } catch (error: Throwable) {
            Logger.warn("desktop lyric: X11 input region unavailable: {}", error.toString())
            null
        }
    }

    val available: Boolean get() = display != null

    /**
     * Locked: only the rect (window px) receives input. Unlocked: the default, unshaped
     * input region (the whole window at any size).
     */
    fun apply(windowId: Long, locked: Boolean, x: Int, y: Int, width: Int, height: Int): Boolean {
        val d = display ?: return false
        return try {
            val window = NativeLong(windowId)
            if (locked) {
                val rect = XRectangle(x, y, width, height).apply { write() }
                XextApi.I.XShapeCombineRectangles(d, window, SHAPE_INPUT, 0, 0, rect, 1, SHAPE_SET, UNSORTED)
            } else {
                XextApi.I.XShapeCombineMask(d, window, SHAPE_INPUT, 0, 0, NativeLong(0), SHAPE_SET)
            }
            X11Api.I.XFlush(d)
            true
        } catch (error: Throwable) {
            Logger.warn("desktop lyric X11 input region failed: {}", error.toString())
            false
        }
    }

    interface X11Api : Library {
        fun XOpenDisplay(name: String?): Pointer?
        fun XFlush(display: Pointer): Int

        companion object {
            val I: X11Api by lazy { Native.load("X11", X11Api::class.java) }
        }
    }

    interface XextApi : Library {
        fun XShapeQueryExtension(display: Pointer, eventBase: IntByReference, errorBase: IntByReference): Int
        fun XShapeCombineRectangles(
            display: Pointer, window: NativeLong, destinationKind: Int, xOffset: Int, yOffset: Int,
            rectangles: XRectangle, count: Int, operation: Int, ordering: Int,
        )
        fun XShapeCombineMask(
            display: Pointer, window: NativeLong, destinationKind: Int, xOffset: Int, yOffset: Int,
            pixmap: NativeLong, operation: Int,
        )

        companion object {
            val I: XextApi by lazy { Native.load("Xext", XextApi::class.java) }
        }
    }

    @Structure.FieldOrder("x", "y", "width", "height")
    class XRectangle() : Structure() {
        @JvmField var x: Short = 0
        @JvmField var y: Short = 0
        @JvmField var width: Short = 0
        @JvmField var height: Short = 0

        constructor(x: Int, y: Int, width: Int, height: Int) : this() {
            this.x = x.toShort()
            this.y = y.toShort()
            this.width = width.toShort()
            this.height = height.toShort()
        }
    }
}

/**
 * The global pointer position in physical screen px, where the window cannot see it: a
 * click-through window gets no pointer events, yet must stop being click-through while the
 * pointer is over its unlock button (the old GLFW fallback polled `glfwGetCursorPos`).
 * Windows and macOS; Linux uses [X11InputRegion] instead.
 */
internal object GlobalCursor {
    /** [scale] converts macOS points to px; Windows already reports px (Tao is per-monitor DPI aware). */
    fun positionPx(scale: Float): Pair<Int, Int>? = try {
        when (LyricOs.current) {
            LyricOs.Windows -> {
                val point = Win32.Point()
                if (Win32.User32Api.I.GetCursorPos(point)) point.x to point.y else null
            }
            LyricOs.Mac -> {
                val event = MacCursor.CoreGraphics.I.CGEventCreate(null)
                if (event == null) null else try {
                    val location = MacCursor.CoreGraphics.I.CGEventGetLocation(event)
                    Math.round(location.x * scale).toInt() to Math.round(location.y * scale).toInt()
                } finally {
                    MacCursor.CoreFoundation.I.CFRelease(event)
                }
            }
            LyricOs.Linux -> null
        }
    } catch (error: Throwable) {
        Logger.warn("desktop lyric cursor query failed: {}", error.toString())
        null
    }
}

internal object MacCursor {
    interface CoreGraphics : Library {
        fun CGEventCreate(source: Pointer?): Pointer?
        fun CGEventGetLocation(event: Pointer): CGPoint.ByValue

        companion object {
            val I: CoreGraphics by lazy { Native.load("CoreGraphics", CoreGraphics::class.java) }
        }
    }

    interface CoreFoundation : Library {
        fun CFRelease(ref: Pointer)

        companion object {
            val I: CoreFoundation by lazy { Native.load("CoreFoundation", CoreFoundation::class.java) }
        }
    }

    @Structure.FieldOrder("x", "y")
    open class CGPoint : Structure() {
        @JvmField var x: Double = 0.0
        @JvmField var y: Double = 0.0

        class ByValue : CGPoint(), Structure.ByValue
    }
}

/**
 * Win32 pieces of the old window: square corners (DWMWCP_DONOTROUND; Windows 11 rounding a
 * transparent window paints a black rim), capture exclusion and the screen sampling behind
 * the contrast colour scheme ([ScreenContrastSampler]).
 */
internal object Win32 {
    private const val DWMWA_WINDOW_CORNER_PREFERENCE = 33
    private const val DWMWCP_DONOTROUND = 1
    private const val WDA_NONE = 0x00000000
    private const val WDA_EXCLUDEFROMCAPTURE = 0x00000011
    private const val SRCCOPY = 0x00CC0020
    private const val DIB_RGB_COLORS = 0

    /** A coarse stride is enough for an average that only feeds a light/dark decision. */
    private const val SAMPLE_STRIDE = 6

    fun disableRoundedCorners(hwnd: Long) {
        try {
            DwmApi.I.DwmSetWindowAttribute(
                Pointer(hwnd), DWMWA_WINDOW_CORNER_PREFERENCE, IntByReference(DWMWCP_DONOTROUND), 4,
            )
        } catch (error: Throwable) {
            Logger.warn("desktop lyric corner preference failed: {}", error.toString())
        }
    }

    /** Keeps the window out of its own screen samples; also hides it from screenshots meanwhile. */
    fun excludeFromCapture(hwnd: Long, exclude: Boolean): Boolean = try {
        User32Api.I.SetWindowDisplayAffinity(Pointer(hwnd), if (exclude) WDA_EXCLUDEFROMCAPTURE else WDA_NONE)
    } catch (error: Throwable) {
        Logger.warn("desktop lyric capture exclusion failed: {}", error.toString())
        false
    }

    /** Average Rec. 601 luma (0 black … 1 white) of the screen rect in physical px, or null. */
    fun sampleLuminance(screenX: Int, screenY: Int, width: Int, height: Int): Float? {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val screenDc = User32Api.I.GetDC(null) ?: return null
        var memDc: Pointer? = null
        var bitmap: Pointer? = null
        try {
            memDc = Gdi32Api.I.CreateCompatibleDC(screenDc) ?: return null
            bitmap = Gdi32Api.I.CreateCompatibleBitmap(screenDc, w, h) ?: return null
            val old = Gdi32Api.I.SelectObject(memDc, bitmap)
            val copied = Gdi32Api.I.BitBlt(memDc, 0, 0, w, h, screenDc, screenX, screenY, SRCCOPY)
            Gdi32Api.I.SelectObject(memDc, old)
            if (!copied) return null

            // BITMAPINFOHEADER: 32-bit top-down BI_RGB rows (no colour table is read).
            val info = Memory(64).apply { clear() }
            info.setInt(0, 40)
            info.setInt(4, w)
            info.setInt(8, -h)
            info.setShort(12, 1)
            info.setShort(14, 32)
            info.setInt(16, 0)
            val stride = w * 4
            val pixels = Memory(stride.toLong() * h)
            if (Gdi32Api.I.GetDIBits(memDc, bitmap, 0, h, pixels, info, DIB_RGB_COLORS) == 0) return null

            var sum = 0L
            var count = 0
            var y = 0
            while (y < h) {
                val row = y.toLong() * stride
                var x = 0
                while (x < w) {
                    val offset = row + x * 4L
                    val b = pixels.getByte(offset).toInt() and 0xFF
                    val g = pixels.getByte(offset + 1).toInt() and 0xFF
                    val r = pixels.getByte(offset + 2).toInt() and 0xFF
                    sum += Math.round(0.299 * r + 0.587 * g + 0.114 * b)
                    count++
                    x += SAMPLE_STRIDE
                }
                y += SAMPLE_STRIDE
            }
            return if (count > 0) (sum / count.toDouble() / 255.0).toFloat() else null
        } finally {
            if (bitmap != null) Gdi32Api.I.DeleteObject(bitmap)
            if (memDc != null) Gdi32Api.I.DeleteDC(memDc)
            User32Api.I.ReleaseDC(null, screenDc)
        }
    }

    @Structure.FieldOrder("x", "y")
    class Point : Structure() {
        @JvmField var x: Int = 0
        @JvmField var y: Int = 0
    }

    interface User32Api : Library {
        fun GetCursorPos(point: Point): Boolean
        fun SetWindowDisplayAffinity(hwnd: Pointer, affinity: Int): Boolean
        fun GetDC(hwnd: Pointer?): Pointer?
        fun ReleaseDC(hwnd: Pointer?, dc: Pointer): Int

        companion object {
            val I: User32Api by lazy { Native.load("user32", User32Api::class.java) }
        }
    }

    interface Gdi32Api : Library {
        fun CreateCompatibleDC(dc: Pointer): Pointer?
        fun CreateCompatibleBitmap(dc: Pointer, width: Int, height: Int): Pointer?
        fun SelectObject(dc: Pointer, obj: Pointer?): Pointer?
        fun BitBlt(
            dest: Pointer, x: Int, y: Int, width: Int, height: Int,
            src: Pointer, srcX: Int, srcY: Int, rop: Int,
        ): Boolean
        fun GetDIBits(dc: Pointer, bitmap: Pointer, start: Int, lines: Int, bits: Pointer, info: Pointer, usage: Int): Int
        fun DeleteObject(obj: Pointer): Boolean
        fun DeleteDC(dc: Pointer): Boolean

        companion object {
            val I: Gdi32Api by lazy { Native.load("gdi32", Gdi32Api::class.java) }
        }
    }

    interface DwmApi : Library {
        fun DwmSetWindowAttribute(hwnd: Pointer, attribute: Int, value: IntByReference, size: Int): Int

        companion object {
            val I: DwmApi by lazy { Native.load("dwmapi", DwmApi::class.java) }
        }
    }
}
