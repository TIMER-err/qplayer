package dev.t1m3.qplayer.lyric.tempera;

import dev.t1m3.qplayer.lyric.UnicodeBreaks;
import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TemperaShotSegmentationTest {
    @Test public void wordBoundariesDoNotFollowPerCharacterTimestamps() {
        var line = new TemperaTypes.SourceLine("青春 We’re 3.14", 1, 6)
                .addWord(new TemperaTypes.Word("青", 1, 1.4))
                .addWord(new TemperaTypes.Word("春", 1.6, 2.3))
                .addWord(new TemperaTypes.Word("We’re", 3, 4))
                .addWord(new TemperaTypes.Word("3.14", 5, 6));
        var segments = TemperaProgram.buildTemperaSegments(line);
        assertEquals(List.of("青春", " ", "We’re", " ", "3.14"),
                segments.stream().map(segment -> segment.text).toList());
        var youth = segments.get(0);
        assertTrue(youth.isWordLike);
        assertEquals(1.4, youth.graphemes.get(0).endTime, 0);
        assertEquals(1.6, youth.graphemes.get(1).startTime, 0);
        assertEquals(2.3, youth.endTime, 0);
    }

    @Test public void shotBoundariesKeepTheChinesePhraseTogetherAcrossSeeds() {
        var lyric = new TemperaTypes.SourceLine("埋藏着青春的伏笔", 1, 6);
        var paperPlane = new TemperaTypes.SourceLine("三年时光折成纸飞机", 1, 6);
        for (int i = 0; i < 12; i++) {
            String seed = "cover-" + i;
            assertTrue(shots(lyric, seed, false).stream().anyMatch(text -> text.contains("青春的伏笔")));
            var planeShots = shots(paperPlane, seed, false);
            assertTrue(planeShots.stream().anyMatch(text -> text.contains("纸飞机")));
            assertEquals(paperPlane.fullText, String.join("", planeShots));
        }
    }

    @Test public void clauseBreakCanStillStartANewShot() {
        var line = new TemperaTypes.SourceLine("春天，秋天", 1, 6);
        assertEquals(List.of("春天，", "秋天"), shots(line, "cover", false));
        assertEquals(List.of(line.fullText), shots(line, "cover", true));
    }

    @Test public void narrowCompositionPrefersWrappingBeforeThePhrase() {
        var line = new TemperaTypes.SourceLine("埋藏着青春的伏笔", 1, 6);
        var segments = TemperaProgram.buildTemperaSegments(line);
        int seed = 12;
        try (var graphics = new SkiaTemperaGraphics()) {
            var units = TemperaLayout.buildWordUnits(new TemperaMeasure(graphics), 700, List.of(segments),
                    List.of(UnicodeBreaks.analyze(line.fullText)), 48, seed);
            assertTrue(units.get(2).lineBreakAfter);
            for (int i = 3; i <= 5; i++) {
                assertFalse(units.get(i).lineBreakAfter);
                assertTrue(units.get(i).emergencyBreakAfter);
            }
            float firstFiveWidth = 0;
            for (int i = 0; i < 5; i++) firstFiveWidth += units.get(i).width + units.get(i).leadingGap;
            float firstRowFactor = (float) (0.72 + TemperaRandom.hash01(seed, 0, 109) * 0.28);
            var rows = TemperaLayout.packRows(units, (firstFiveWidth + 1) / firstRowFactor, seed);
            assertEquals("埋藏着", rows.get(0).words.stream().map(word -> word.text).collect(Collectors.joining()));
        }
    }

    private static List<String> shots(TemperaTypes.SourceLine line, String seed, boolean wholeLine) {
        var tuning = new TemperaTuning();
        tuning.wholeLineLyrics = wholeLine;
        var paragraph = TemperaProgram.compile(List.of(line), seed, tuning).paragraphs.get(0);
        return paragraph.shots.stream().flatMap(shot -> shot.slices.stream()).map(slice ->
                paragraph.lines.get(slice.lineIndex).segments.subList(slice.segmentStart, slice.segmentEnd)
                        .stream().map(segment -> segment.text).collect(Collectors.joining())).toList();
    }
}
