package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import dev.t1m3.qplayer.app.LyricRenderTimeline
import dev.t1m3.qplayer.app.bridge.LyricVocalChannel
import dev.t1m3.qplayer.lyric.LyricColumnMotion
import dev.t1m3.qplayer.lyric.LyricMotion
import dev.t1m3.qplayer.lyric.LyricScrollController
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private const val AlignPosition = .35f
private const val InterludeSlot = 40f
private const val DrawRadius = 16

/** One viewport for both hosts. Physics are in logical pixels; shaped text is in device pixels. */
internal class LyricColumnPlayback(
    private val timeline: LyricRenderTimeline,
    private val lines: List<LyricInk.Line>,
    private val density: Float,
    private val centered: Boolean,
) {
    val scroll = LyricScrollController()
    private val motion = LyricColumnMotion()
    private val prepared = timeline.prepared
    private val heights = FloatArray(lines.size) { lines[it].height / density }
    private val effective = FloatArray(lines.size)
    private val tops = FloatArray(lines.size)
    private val focusStarts = LongArray(prepared.groups.size) { LyricMotion.fadeInStart(prepared.groups[it]) }
    private val layoutEvents = LongArray(focusStarts.size * 2 + 1).apply {
        focusStarts.copyInto(this)
        timeline.releaseTimes.copyInto(this, focusStarts.size)
        sort()
    }
    private var viewFrom = 0
    private var viewTo = 0
    private var interludeLine = -1
    private var interludeStart = 0L
    private var interludeEnd = 0L
    private var seekRevision = Long.MIN_VALUE
    private var bandTop = Float.NaN
    private var bandBottom = Float.NaN
    private var lastFrame = 0L
    private var layoutEvent = Int.MIN_VALUE
    private var defaultAnchor = -1
    private var focusFirst = -1
    private var focusLast = -1
    private var wheelNotches = 0f
    private var wheelAt = 0L
    var pressing = false
    var selectedLine = -1
        private set
    private var renderedSelectedLine = -1
    private var selectProgress = 0f
    private var selectLastNanos = 0L
    var framePosition = 0L
        private set
    var sharpTop = .26f
        private set
    var sharpBottom = .44f
        private set

    fun resetViewport() {
        scroll.reset()
        motion.reset()
        clearSelection(immediate = true)
        selectLastNanos = 0L
        seekRevision = Long.MIN_VALUE
        lastFrame = 0L
        bandTop = Float.NaN
        bandBottom = Float.NaN
        stopWheel()
    }

    fun timeAt(screenY: Float): Long = scroll.timeAtScreenY(screenY, prepared.lines, tops, heights)

    fun selectLine(index: Int) {
        selectedLine = if (index in lines.indices) index else -1
        if (selectedLine >= 0 && selectedLine != renderedSelectedLine) {
            renderedSelectedLine = selectedLine
            selectProgress = 0f
        }
    }

    fun clearSelection(immediate: Boolean = false) {
        selectedLine = -1
        if (immediate) {
            renderedSelectedLine = -1
            selectProgress = 0f
        }
    }

    fun lineIndexForTime(timeMs: Long, screenY: Float): Int {
        for (i in viewFrom until viewTo) {
            val y = motion.top(i)
            if (timeline.rows[i].startMs == timeMs && screenY >= y && screenY <= y + heights[i]) {
                return i
            }
        }
        return timeline.rows.indexOfFirst { it.startMs == timeMs }
    }

    fun upcomingInk(positionMs: Long): List<LyricInk.GlyphRow> {
        val groups = prepared.groups
        val nearest = focusStarts.binarySearch(positionMs).let { if (it < 0) -it - 2 else it }
        val first = (nearest - 1).coerceAtLeast(0)
        val last = (nearest + 3).coerceAtMost(groups.lastIndex)
        val upcoming = ArrayList<LyricInk.GlyphRow>(6)
        for (g in first..last) {
            if (positionMs - 600L > timeline.releaseTimes[g]) continue
            for (i in groups[g].from until groups[g].to) {
                for (row in lines[i].rows) {
                    if (row.pieces.isEmpty()) continue
                    upcoming.add(row)
                    if (upcoming.size == 6) return upcoming
                }
            }
        }
        return upcoming
    }

    fun seekFromTap() {
        clearSelection(immediate = true)
        scroll.cancel()
        motion.jumpOnNextStep()
        stopWheel()
    }

    fun stopWheel() {
        wheelNotches = 0f
        wheelAt = 0L
    }

    fun queueWheel(delta: Float) {
        if (!pressing) wheelNotches -= delta * 1.8f
    }

    private fun tickWheel(now: Long) {
        if (pressing || abs(wheelNotches) < .001f) {
            stopWheel()
            return
        }
        val oldTime = wheelAt
        wheelAt = now
        if (oldTime == 0L) return
        val dt = ((now - oldTime) / 1_000_000_000f).coerceIn(0f, .05f)
        var step = wheelNotches * (1f - exp(-7f * dt))
        if (abs(wheelNotches - step) < .002f) step = wheelNotches
        wheelNotches -= step
        scroll.wheel(step)
    }

    private fun updateLayout(position: Long) {
        val index = layoutEvents.binarySearch(position)
        val event = if (index < 0) -index - 2 else {
            var end = index
            while (end + 1 < layoutEvents.size && layoutEvents[end + 1] == position) end++
            end
        }
        if (event == layoutEvent) return
        layoutEvent = event
        interludeLine = -1
        defaultAnchor = -1
        focusFirst = -1
        focusLast = -1
        val groups = prepared.groups
        for (i in groups.indices) {
            val start = if (i == 0) 0L else timeline.releaseTimes[i - 1]
            val end = focusStarts[i]
            if (end > position) {
                if (end - start >= 1700L && position >= start) {
                    interludeLine = groups[i].from
                    interludeStart = start
                    interludeEnd = end
                }
                break
            }
            defaultAnchor = i
            if (position < timeline.releaseTimes[i]) {
                if (focusFirst < 0) focusFirst = i
                focusLast = i
            }
        }
        var top = 0f
        for (i in lines.indices) {
            val group = prepared.lineToGroup[i]
            if (i == interludeLine) top += InterludeSlot
            tops[i] = top
            effective[i] = if (timeline.rows[i].channel.background &&
                (position < focusStarts[group] || position >= timeline.releaseTimes[group])) 0f else heights[i]
            top += effective[i]
        }
    }

    fun step(now: Long, position: Long, seek: Long, columnHeight: Float, spring: Boolean, edgeBlur: Boolean) {
        if (now == 0L || lines.isEmpty()) return
        framePosition = position
        updateLayout(position)
        tickWheel(now)
        val center = columnHeight * AlignPosition
        val groups = prepared.groups
        val firstGroup = if (focusFirst >= 0) focusFirst else defaultAnchor
        val first = if (firstGroup >= 0) groups[firstGroup].from else 0
        val target = when {
            interludeLine >= 0 -> tops[interludeLine] - InterludeSlot * .5f
            firstGroup < 0 -> 0f
            else -> {
                val last = groups[if (focusLast >= 0) focusLast else defaultAnchor].to - 1
                min(max(tops[first] + effective[first] * .5f,
                    tops[last] + effective[last] - (columnHeight - center - 24f)), tops[first] + center - 12f)
            }
        }
        val end = tops.last() + effective.last()
        val pad = columnHeight * .7f
        scroll.setViewport(center, if (end > columnHeight) center - pad else target,
            if (end > columnHeight) end - (columnHeight - center) + pad else target)
        val anchor = if (interludeLine >= 0) interludeLine else first
        if (seekRevision != Long.MIN_VALUE && seek != seekRevision ||
            scroll.isActive && scroll.previousAnchor() != Int.MIN_VALUE &&
            abs(anchor - scroll.previousAnchor()) > LyricColumnMotion.JUMP_LINES) {
            scroll.cancel()
            motion.jumpOnNextStep()
        }
        seekRevision = seek
        scroll.setPreviousAnchor(anchor)
        val user = scroll.isActive
        val view = if (user) scroll.step(target, now, anchor) else scroll.clamp(target)
        val pivot = if (user) LyricScrollController.lineIndexAt(tops, lines.size, view) else anchor
        viewFrom = max(0, pivot - DrawRadius)
        viewTo = min(lines.size, pivot + DrawRadius + 1)
        motion.step(now, center, tops, lines.size, viewFrom, viewTo, view, user, anchor, spring)
        scroll.setLastRenderedOffset(motion.renderedOffset())

        val selectDt = if (selectLastNanos == 0L) 0f else ((now - selectLastNanos) / 1_000_000_000f).coerceIn(0f, .05f)
        selectLastNanos = now
        val selectTarget = if (selectedLine >= 0 && selectedLine == renderedSelectedLine) 1f else 0f
        if (renderedSelectedLine >= 0) {
            val tau = if (selectTarget > selectProgress) 0.065f else 0.095f
            val next = selectProgress + (selectTarget - selectProgress) * (1f - exp(-selectDt / tau))
            selectProgress = if (abs(next - selectTarget) < 0.004f) selectTarget else next
            if (selectProgress <= 0f && selectedLine < 0) renderedSelectedLine = -1
        }

        if (!edgeBlur) return
        var top = Float.POSITIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        for (i in viewFrom until viewTo) {
            if (effective[i] == 0f || LyricMotion.active(position, groups[prepared.lineToGroup[i]]) < .5f) continue
            val y = motion.top(i)
            if (y + heights[i] < -32f || y > columnHeight + 32f) continue
            top = min(top, y)
            bottom = max(bottom, y + heights[i])
        }
        if (top <= bottom) {
            val dt = ((now - lastFrame) / 1_000_000_000f).coerceIn(0f, .05f)
            val k = 1f - exp(-dt / .09f)
            bandTop = if (bandTop.isFinite()) bandTop + (top - bandTop) * k else top
            bandBottom = if (bandBottom.isFinite()) bandBottom + (bottom - bandBottom) * k else bottom
            sharpTop = (bandTop / columnHeight).coerceIn(0f, 1f)
            sharpBottom = (bandBottom / columnHeight).coerceIn(sharpTop, 1f)
        } else {
            bandTop = Float.NaN
            bandBottom = Float.NaN
            sharpTop = .26f
            sharpBottom = .44f
        }
        lastFrame = now
    }

    fun draw(
        scope: DrawScope,
        ink: LyricInk,
        spring: Boolean,
        emphasis: Boolean,
        glow: Boolean,
        shadow: Boolean,
        textWidth: Int,
        inset: Float,
        fallbackBlur: Float,
    ) = with(scope) {
        val h = size.height / density
        val groups = prepared.groups
        for (i in viewFrom until viewTo) {
            val y = motion.top(i)
            if (y + heights[i] < -32f || y > h + 32f) continue
            val groupIndex = prepared.lineToGroup[i]
            val group = groups[groupIndex]
            val line = lines[i]
            val channel = timeline.rows[i].channel
            val active = LyricMotion.active(framePosition, group)
            val background = channel.background
            val zoom = if (background) LyricMotion.backgroundPresence(framePosition, group, timeline.releaseTimes[groupIndex])
                else if (emphasis) .97f + .17f * active else 1f
            if (zoom < .001f) continue
            val alpha = if (background) .18f + .52f * active else .22f + .78f * active
            val dy = y * density
            val baseline = if (background) dy else dy + line.mainHeight * .5f
            val bandPosition = (y + heights[i] * .5f) / h
            val blur = fallbackBlur * (max(sharpTop - bandPosition, bandPosition - sharpBottom) / .24f).coerceIn(0f, 1f)
            scale(zoom, zoom, Offset(inset + textWidth * align(channel), baseline)) {
                translate(inset, dy) {
                    ink.draw(this, line, framePosition, active, alpha, spring, glow, shadow, blur)
                }
            }
        }
        if (interludeLine in viewFrom until viewTo) {
            val width = 67.6f * density
            val y = (motion.top(interludeLine) - InterludeSlot * .5f + 4f) * density
            drawInterlude(inset + (textWidth - width) * align(timeline.rows[interludeLine].channel), y)
        }
    }

    /** Draws the currently selected lyric line and its tight highlight pill smoothly above EdgeBands blur. */
    fun drawSelected(
        scope: DrawScope,
        ink: LyricInk,
        spring: Boolean,
        emphasis: Boolean,
        glow: Boolean,
        shadow: Boolean,
        textWidth: Int,
        inset: Float,
    ) = with(scope) {
        val i = renderedSelectedLine
        val k = selectProgress
        if (i !in viewFrom until viewTo || k <= 0.004f) return@with
        val h = size.height / density
        val y = motion.top(i)
        if (y + heights[i] < -32f || y > h + 32f) return@with
        val groups = prepared.groups
        val groupIndex = prepared.lineToGroup[i]
        val group = groups[groupIndex]
        val line = lines[i]
        val channel = timeline.rows[i].channel
        val active = LyricMotion.active(framePosition, group)
        val background = channel.background
        val zoom = if (background) LyricMotion.backgroundPresence(framePosition, group, timeline.releaseTimes[groupIndex])
            else if (emphasis) .97f + .17f * active else 1f
        if (zoom < .001f) return@with

        val dy = y * density
        val baseline = if (background) dy else dy + line.mainHeight * .5f
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (row in line.rows) {
            if (row.width <= 0f || row.height <= 0f) continue
            minX = min(minX, row.origin.x)
            maxX = max(maxX, row.origin.x + row.width)
            minY = min(minY, row.origin.y)
            maxY = max(maxY, row.origin.y + row.height)
        }

        val selectScale = zoom * (0.97f + 0.03f * k)
        scale(selectScale, selectScale, Offset(inset + textWidth * align(channel), baseline)) {
            translate(inset, dy) {
                if (minX < maxX && minY < maxY) {
                    val padX = 12f * density
                    val padY = 6f * density
                    val radius = 12f * density
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.14f * k),
                        topLeft = Offset(minX - padX, minY - padY),
                        size = Size((maxX - minX) + padX * 2f, (maxY - minY) + padY * 2f),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
                ink.draw(this, line, framePosition, active, 0.96f * k, spring, glow, shadow, 0f)
            }
        }
    }

    private fun align(channel: LyricVocalChannel): Float = when (channel) {
        LyricVocalChannel.DUET_RIGHT, LyricVocalChannel.BACKGROUND_RIGHT -> 1f
        LyricVocalChannel.DUET_LEFT, LyricVocalChannel.BACKGROUND_LEFT -> 0f
        else -> if (centered) .5f else 0f
    }

    private fun DrawScope.drawInterlude(x: Float, y: Float) {
        val duration = interludeEnd - interludeStart
        val elapsed = framePosition - interludeStart
        val entry = min(600.0, duration * .20)
        val ramp = min(1500.0, duration * .35)
        val exitScale = min(750.0, duration * .20)
        val exitOpacity = min(375.0, duration * .10)
        val left = duration - elapsed
        val breath = duration / ceil(duration / 1500.0)
        var scale = 1.0 + sin(1.5 * PI - elapsed / breath * 2.0) / 20.0
        if (elapsed < ramp) scale *= 1.0 - 2.0.pow(-10.0 * elapsed / ramp)
        if (left < exitScale) {
            val t = (exitScale - left) / exitScale
            val back = 1.70158 * 1.525
            scale *= 1.0 - t * t * ((back + 1.0) * t - back) / 2.0
        }
        scale *= .7
        if (scale < .01) return
        val opacity = min(1.0, elapsed / entry) * min(1.0, left / exitOpacity)
        val spacing = 27f * density
        val radius = 6.8f * density
        val middle = x + radius + spacing
        for (i in 0..2) {
            val phase = (elapsed * 3.0 / (duration - exitScale) - i) * .75
            val alpha = (opacity * phase.coerceIn(.25, 1.0)).toFloat()
            drawCircle(Color.White, (radius * scale).toFloat(),
                Offset(middle + (spacing * (i - 1) * scale).toFloat(), y), alpha)
        }
    }
}
