package dev.t1m3.qplayer.desktop.kmp

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import dev.t1m3.qplayer.util.Logger
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Win32 原生窗口向左平滑拓宽控制器：
 * - 非最大化且屏幕左侧有空间时，锁定窗口右边界（`anchorRightPx`），随侧边栏动画进度 `0f..1f`
 *   平滑向左推开/收回窗口左缘，主页面在屏幕上的坐标与宽度保持稳定；
 * - 最大化、全屏或紧贴屏幕左边缘时自动跳过窗口位移，由 Compose 内部顺滑动画挤压右侧主页面。
 *
 * 使用纯 `IntArray` 与 `Pointer` 绑定 Win32 API，不引入自定义 JNA `Structure` 子类，
 * 确保 GraalVM Native Image 零反射配置风险。
 */
internal class DesktopSidebarWindowExpander(
    private val hwndProvider: () -> Long,
) {
    private val isWindows = System.getProperty("os.name", "").lowercase().contains("win")
    private var appliedLeftShiftPx: Int = 0
    private var anchorRightPx: Int = 0
    private var anchorTopPx: Int = 0
    private var anchorHeightPx: Int = 0
    private var collapsedWidthPx: Int = 0
    private var maxShiftPx: Int = 0
    private var animatingWindow: Boolean = false

    interface WindowUser32 : Library {
        fun GetWindowRect(hWnd: Pointer, lpRect: IntArray): Boolean
        fun MonitorFromWindow(hWnd: Pointer, dwFlags: Int): Pointer?
        fun GetMonitorInfoW(hMonitor: Pointer, lpmi: IntArray): Boolean
        fun IsZoomed(hWnd: Pointer): Boolean
        fun SetWindowPos(
            hWnd: Pointer,
            hWndInsertAfter: Pointer?,
            x: Int,
            y: Int,
            cx: Int,
            cy: Int,
            uFlags: Int,
        ): Boolean

        companion object {
            val I: WindowUser32 by lazy { Native.load("user32", WindowUser32::class.java) }
        }
    }

    /** 窗口切换为最大化/全屏时重置已记录的向左拓宽量，避免后续收起时误移窗口。 */
    fun resetTrackedShift() {
        appliedLeftShiftPx = 0
        animatingWindow = false
    }

    fun beginTransition(expand: Boolean, deltaPx: Int) {
        if (!isWindows || deltaPx <= 0) {
            animatingWindow = false
            return
        }
        val handle = hwndProvider()
        if (handle == 0L) {
            animatingWindow = false
            return
        }
        val hwnd = Pointer.createConstant(handle)
        try {
            val u32 = WindowUser32.I
            if (u32.IsZoomed(hwnd)) {
                appliedLeftShiftPx = 0
                animatingWindow = false
                return
            }
            val rect = IntArray(4)
            if (!u32.GetWindowRect(hwnd, rect)) {
                animatingWindow = false
                return
            }
            val left = rect[0]
            val top = rect[1]
            val right = rect[2]
            val bottom = rect[3]
            val width = right - left
            val height = bottom - top

            val baseCollapsedW = (width - appliedLeftShiftPx).coerceAtLeast(MIN_WINDOW_WIDTH_PX)
            val collapsedLeft = right - baseCollapsedW

            val hMon = u32.MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST)
            var availLeft = 0
            if (hMon != null) {
                val mi = IntArray(10)
                mi[0] = 40 // sizeof(MONITORINFO)
                if (u32.GetMonitorInfoW(hMon, mi)) {
                    val workLeft = mi[5] // rcWork.left
                    availLeft = (collapsedLeft - workLeft).coerceAtLeast(0)
                }
            }
            val targetShift = min(deltaPx, availLeft)
            if (expand && targetShift <= 0) {
                appliedLeftShiftPx = 0
                animatingWindow = false
                return
            }
            if (!expand && appliedLeftShiftPx <= 0) {
                animatingWindow = false
                return
            }
            anchorRightPx = right
            anchorTopPx = top
            anchorHeightPx = height
            collapsedWidthPx = baseCollapsedW
            maxShiftPx = if (expand) targetShift else appliedLeftShiftPx
            animatingWindow = maxShiftPx > 0
        } catch (t: Throwable) {
            Logger.warn("Win32 sidebar beginTransition failed: {}", t.toString())
            appliedLeftShiftPx = 0
            animatingWindow = false
        }
    }

    fun stepTransition(progress: Float) {
        if (!isWindows || !animatingWindow) return
        val handle = hwndProvider()
        if (handle == 0L) return
        val hwnd = Pointer.createConstant(handle)
        try {
            val u32 = WindowUser32.I
            if (u32.IsZoomed(hwnd)) {
                appliedLeftShiftPx = 0
                animatingWindow = false
                return
            }
            val clamped = progress.coerceIn(0f, 1f)
            val desiredShift = (maxShiftPx * clamped).roundToInt()
            if (desiredShift != appliedLeftShiftPx) {
                val targetWidth = (collapsedWidthPx + desiredShift).coerceAtLeast(MIN_WINDOW_WIDTH_PX)
                val targetLeft = anchorRightPx - targetWidth
                val ok = u32.SetWindowPos(
                    hwnd,
                    null,
                    targetLeft,
                    anchorTopPx,
                    targetWidth,
                    anchorHeightPx,
                    SWP_NOZORDER or SWP_NOACTIVATE or SWP_NOCOPYBITS,
                )
                if (ok) {
                    appliedLeftShiftPx = targetWidth - collapsedWidthPx
                }
            }
            if (clamped <= 0.001f) {
                appliedLeftShiftPx = 0
                animatingWindow = false
            }
        } catch (t: Throwable) {
            Logger.warn("Win32 sidebar stepTransition failed: {}", t.toString())
            animatingWindow = false
        }
    }

    companion object {
        private const val MONITOR_DEFAULTTONEAREST = 2
        private const val SWP_NOZORDER = 0x0004
        private const val SWP_NOACTIVATE = 0x0010
        private const val SWP_NOCOPYBITS = 0x0100
        private const val MIN_WINDOW_WIDTH_PX = 420
    }
}
