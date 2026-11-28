package dev.t1m3.qplayer.desktop.kmp.lyric

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import kotlin.math.max
import kotlin.math.min

/**
 * Where the floating window may sit, in physical screen px (the old `DesktopLyricWindow`
 * clamping and snapping): fully inside one monitor's work area, flush to an edge within
 * [SNAP_PX] of it after a drag.
 *
 * @param workAreas every monitor's work area
 * @param primary the primary monitor's work area, used when the window overlaps none
 */
internal class DesktopLyricPlacement(private val workAreas: List<IntRect>, private val primary: IntRect) {

    /** The work area under the screen point (cx, cy), or null over none (e.g. a taskbar). */
    fun workAreaAt(cx: Int, cy: Int): IntRect? =
        workAreas.firstOrNull { cx >= it.left && cx < it.right && cy >= it.top && cy < it.bottom }

    /** The work area the w×h rect at (x, y) overlaps most; the primary one when it overlaps none. */
    fun bestWorkArea(x: Int, y: Int, w: Int, h: Int): IntRect {
        var best: IntRect? = null
        var bestOverlap = 0L
        for (area in workAreas) {
            val overlapW = max(0, min(x + w, area.right) - max(x, area.left))
            val overlapH = max(0, min(y + h, area.bottom) - max(y, area.top))
            val overlap = overlapW.toLong() * overlapH
            if (overlap > bestOverlap) {
                bestOverlap = overlap
                best = area
            }
        }
        return best ?: primary
    }

    /** Clamps (x, y) fully inside the work area it mostly overlaps, snapping flush to edges within [SNAP_PX]. */
    fun clampAndSnap(x: Int, y: Int, w: Int, h: Int): IntOffset {
        val area = bestWorkArea(x, y, w, h)
        val maxX = area.left + max(w, area.width) - w
        val maxY = area.top + max(h, area.height) - h
        val snappedX = when {
            x <= area.left + SNAP_PX -> area.left
            x >= maxX - SNAP_PX -> maxX
            else -> x.coerceIn(area.left, maxX)
        }
        val snappedY = when {
            y <= area.top + SNAP_PX -> area.top
            y >= maxY - SNAP_PX -> maxY
            else -> y.coerceIn(area.top, maxY)
        }
        return IntOffset(snappedX, snappedY)
    }

    companion object {
        /** Distance (px) from a work-area edge within which a released drag snaps flush to it. */
        const val SNAP_PX = 24

        /** Clamps the w×h rect at (x, y) fully inside [area] (left/top win when it is larger). */
        fun clampToWorkArea(x: Int, y: Int, area: IntRect, w: Int, h: Int): IntOffset {
            val maxX = area.left + max(w, area.width) - w
            val maxY = area.top + max(h, area.height) - h
            return IntOffset(max(area.left, min(x, maxX)), max(area.top, min(y, maxY)))
        }
    }
}
