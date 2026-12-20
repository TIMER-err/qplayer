package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.LyricRenderTimeline
import dev.t1m3.qplayer.app.bridge.LyricRow
import dev.t1m3.qplayer.app.bridge.LyricSyllable
import dev.t1m3.qplayer.app.bridge.SettingValue
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.player.LyricMotion
import dev.t1m3.qplayer.lyric.LyricLine
import dev.t1m3.qplayer.lyric.LyricTimeline
import dev.t1m3.qplayer.lyric.Syllable
import org.jetbrains.skia.Bitmap
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Renders the real lyric column offscreen mid-word and measures what glow and shadow add.
 * A saved setting for the removed rhyme feature must not affect the rendered lyrics.
 */
@OptIn(ExperimentalComposeUiApi::class)
class LyricColumnEffectsRenderTest {
    private val words = listOf("His ", "palms ", "are ", "sweaty, ", "knees ", "weak, ", "arms ", "are ", "heavy")
    private val second = listOf("There's ", "vomit ", "on ", "his ", "sweater ", "already, ", "mom's ", "spaghetti")

    private fun line(start: Long, parts: List<String>): LyricLine = LyricLine().apply {
        var t = start
        for (p in parts) { syllables.add(Syllable(p, t, 380L)); t += 400L }
    }

    private fun timeline(): LyricRenderTimeline {
        val raw = listOf(line(1_000L, words), line(13_000L, second), line(24_000L, words))
        val prepared = LyricTimeline.prepare(raw, false)
        val rows = prepared.lines.map { l ->
            LyricRow(l.startMs(), l.text(), "", l.endMs(), "",
                l.syllables.map { LyricSyllable(it.text, it.startMs, it.durationMs) }, timed = prepared.perSyllableSource)
        }
        return LyricRenderTimeline(prepared, rows, dev.t1m3.qplayer.lyric.LyricMotion.releaseTimes(prepared.groups))
    }

    private fun settings(rhyme: Boolean, effects: Boolean) = SettingsState(values = mapOf(
        "lyricRhymeHighlight" to SettingValue.Bool(rhyme),
        "lyricGlow" to SettingValue.Bool(effects),
        "lyricShadow" to SettingValue.Bool(effects),
        "lyricSpring" to SettingValue.Bool(effects),
        "lyricScale" to SettingValue.Bool(true),
    ))

    /** Sum of luminance outside fully-white glyph cores: halo and shadow live here. */
    private fun render(rhyme: Boolean, effects: Boolean, name: String): Pair<Long, Long> {
        val tl = timeline()
        val frame = LyricVisualFrame()
        val motion = LyricMotion().apply { slide = 1f }
        val positionMs = 3_300L
        val scene = ImageComposeScene(900, 420, Density(1f)) {
            Box(Modifier.fillMaxSize().background(Color(0xFF404040))) {
                LyricColumn(
                    timeline = tl, trackKey = "t", settings = settings(rhyme, effects),
                    width = 900.dp, height = 420.dp, left = 0.dp, top = 0.dp, centered = false,
                    frame = frame, motion = motion, visible = true, interactive = false,
                    lyricOffsetMs = 0, landscapeHalf = 0.dp, seek = {},
                )
            }
        }
        var now = 1_000_000_000L
        // Let layout, rhyme detection, re-layout and raster prewarm settle in real time.
        val until = System.nanoTime() + 4_000_000_000L
        while (System.nanoTime() < until) {
            now += 16_666_667L
            frame.now = now
            frame.positionMs = positionMs
            frame.warmPositionMs = positionMs
            scene.render(now).close()
            Thread.sleep(16)
        }
        now += 16_666_667L
        frame.now = now
        val image = scene.render(now)
        val bmp = Bitmap().apply { allocN32Pixels(900, 420) }
        image.readPixels(bmp, 0, 0)
        File("build/lyric-render").mkdirs()
        File("build/lyric-render/$name.png").writeBytes(
            org.jetbrains.skia.Image.makeFromBitmap(bmp).encodeToData()!!.bytes)
        val px = bmp.readPixels()!!
        var lit = 0L
        var mid = 0L
        var i = 0
        while (i < px.size) {
            val b = px[i].toInt() and 255; val g = px[i + 1].toInt() and 255; val r = px[i + 2].toInt() and 255
            val y = (r * 299 + g * 587 + b * 114) / 1000
            if (y > 0x40 + 8) lit += y - 0x40
            if (y in (0x40 + 8)..200) mid++
            i += 4
        }
        scene.close()
        return lit to mid
    }

    @Test
    fun legacyRhymeSettingDoesNotChangeTheFrame() {
        val effectsOn = render(rhyme = false, effects = true, name = "plain-effects")
        val effectsOff = render(rhyme = false, effects = false, name = "plain-noeffects")
        val legacyRhymeOn = render(rhyme = true, effects = true, name = "legacy-rhyme-effects")
        assertTrue("effects should change the frame: $effectsOn vs $effectsOff", effectsOn != effectsOff)
        org.junit.Assert.assertEquals(effectsOn, legacyRhymeOn)
    }
}
