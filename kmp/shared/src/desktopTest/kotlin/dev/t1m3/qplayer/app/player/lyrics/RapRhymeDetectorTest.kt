package dev.t1m3.qplayer.app.player.lyrics

import dev.t1m3.qplayer.app.bridge.LyricRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RapRhymeDetectorTest {

    @Test
    fun detectsEnglishMultisyllabicRapRhymes() {
        val rows = listOf(
            LyricRow(startMs = 0L, endMs = 2500L, text = "His palms are sweaty, knees weak, arms are heavy", translation = ""),
            LyricRow(startMs = 2500L, endMs = 5000L, text = "There's vomit on his sweater already, mom's spaghetti", translation = ""),
        )
        val map = RapRhymeDetector.detect(rows)
        val row0 = map.spansFor(0)
        val row1 = map.spansFor(1)
        assertTrue("Expected rhymes on row 0: $row0", row0.isNotEmpty())
        assertTrue("Expected rhymes on row 1: $row1", row1.isNotEmpty())
        val groups0 = row0.map { it.groupId }.toSet()
        val groups1 = row1.map { it.groupId }.toSet()
        assertTrue("Rows should share a multisyllabic rhyme group: $groups0 vs $groups1", (groups0 intersect groups1).isNotEmpty())
    }

    @Test
    fun detectsChineseRapDoubleRhymesAndRoutesToRhymeCadence() {
        val rows = listOf(
            LyricRow(startMs = 0L, endMs = 2500L, text = "我穿过整片黑夜", translation = ""),
            LyricRow(startMs = 2500L, endMs = 5000L, text = "把话筒握紧去改写世界", translation = ""),
        )
        val map = RapRhymeDetector.detect(rows)
        assertTrue("Expected Chinese rhyme on row 0", map.spansFor(0).isNotEmpty())
        assertTrue("Expected Chinese rhyme on row 1", map.spansFor(1).isNotEmpty())
        val shared = map.spansFor(0).map { it.groupId }.toSet() intersect map.spansFor(1).map { it.groupId }.toSet()
        assertTrue("黑夜 / 世界 should share the same rhyme group", shared.isNotEmpty())
    }

    @Test
    fun prioritizesEndOfLineSlantAndAdlibStrippedRapRhymes() {
        val rows = listOf(
            LyricRow(startMs = 0L, endMs = 2000L, text = "I ain't got no hoes with me, my girl on me like a rosary (Yeah)", translation = ""),
            LyricRow(startMs = 2000L, endMs = 4000L, text = "Diamonds dancing on my neck, they looking cold to me", translation = ""),
            LyricRow(startMs = 4000L, endMs = 6000L, text = "Running through the city every single night", translation = ""),
            LyricRow(startMs = 6000L, endMs = 8000L, text = "Put it on the line, I'm living out my life", translation = ""),
        )
        val map = RapRhymeDetector.detect(rows)
        val r0 = map.spansFor(0).map { rows[0].text.substring(it.startChar, it.endChar) }
        val r1 = map.spansFor(1).map { rows[1].text.substring(it.startChar, it.endChar) }
        val r2 = map.spansFor(2).map { rows[2].text.substring(it.startChar, it.endChar) }
        val r3 = map.spansFor(3).map { rows[3].text.substring(it.startChar, it.endChar) }

        assertTrue("Row 0 should highlight end rhyme 'rosary', got $r0", r0.any { it.contains("rosary") })
        assertTrue("Row 1 should highlight end rhyme 'cold to me', got $r1", r1.any { it.contains("me") })
        assertTrue("Row 2 should highlight end rhyme 'night', got $r2", r2.any { it.contains("night") })
        assertTrue("Row 3 should highlight end rhyme 'life', got $r3", r3.any { it.contains("life") })
    }

    @Test
    fun detectsInflectedEnglishEndRhymesWithoutNoisyLineStartMatches() {
        val rows = listOf(
            LyricRow(startMs = 0L, endMs = 2000L, text = "We been catching all these vibes", translation = ""),
            LyricRow(startMs = 2000L, endMs = 4000L, text = "We been taking midnight rides", translation = ""),
            LyricRow(startMs = 4000L, endMs = 6000L, text = "Remember every game we played", translation = ""),
            LyricRow(startMs = 6000L, endMs = 8000L, text = "Every single move we made", translation = ""),
        )
        val map = RapRhymeDetector.detect(rows)
        val r0 = map.spansFor(0).map { rows[0].text.substring(it.startChar, it.endChar) }
        val r1 = map.spansFor(1).map { rows[1].text.substring(it.startChar, it.endChar) }
        val r2 = map.spansFor(2).map { rows[2].text.substring(it.startChar, it.endChar) }
        val r3 = map.spansFor(3).map { rows[3].text.substring(it.startChar, it.endChar) }

        assertTrue("Row 0 should highlight 'vibes', got $r0", r0.any { it.contains("vibes") })
        assertTrue("Row 1 should highlight 'rides', got $r1", r1.any { it.contains("rides") })
        assertTrue("Row 0 should NOT highlight line-start 'We been', got $r0", r0.none { it.startsWith("We") })
        assertTrue("Row 2 should highlight 'played', got $r2", r2.any { it.contains("played") })
        assertTrue("Row 3 should highlight 'made', got $r3", r3.any { it.contains("made") })
    }
}
