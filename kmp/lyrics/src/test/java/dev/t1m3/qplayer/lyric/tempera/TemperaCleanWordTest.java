package dev.t1m3.qplayer.lyric.tempera;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class TemperaCleanWordTest {
    private static TemperaTypes.Segment wordSeg(String text, double start, double end) {
        TemperaTypes.Segment seg = new TemperaTypes.Segment();
        seg.text = text;
        seg.startTime = start;
        seg.endTime = end;
        seg.isWordLike = true;
        seg.graphemes = TemperaText.buildLineGraphemeTimeline(new TemperaTypes.SourceLine(text, start, end));
        return seg;
    }

    private static int maxScaleIndex(float[] scales) {
        int best = -1;
        float bestVal = -1f;
        for (int i = 0; i < scales.length; i++) {
            if (scales[i] > bestVal) {
                bestVal = scales[i];
                best = i;
            }
        }
        return best;
    }

    @Test
    public void cleanWordTrimsStickyPunctuationAndPreservesInternalMarks() {
        assertEquals("星光", TemperaLayout.cleanWord("「星光，」"));
        assertEquals("don't", TemperaLayout.cleanWord("\"don't!\""));
        assertEquals("well-known", TemperaLayout.cleanWord("(well-known)"));
        assertEquals("", TemperaLayout.cleanWord("..."));
        assertEquals("", TemperaLayout.cleanWord(""));
        assertEquals("", TemperaLayout.cleanWord(null));
    }

    @Test
    public void coreGraphemeCountIgnoresStickyPunctuation() {
        assertEquals(1, TemperaLayout.coreGraphemeCount(wordSeg("啊...", 0.0, 0.5)));
        assertEquals(1, TemperaLayout.coreGraphemeCount(wordSeg("你，", 0.5, 1.0)));
        assertEquals(2, TemperaLayout.coreGraphemeCount(wordSeg("星光", 1.0, 1.5)));

        List<TemperaTypes.Segment> line = Arrays.asList(
                wordSeg("啊...", 0.0, 0.5),
                wordSeg("落下来", 0.5, 1.5)
        );
        // Without trimming punctuation, "啊..." has 4 graphemes vs "落下来" (3);
        // after trimming, "落下来" (3) strictly beats "啊..." (1).
        for (int seed = 0; seed < 20; seed++) {
            assertEquals(1, maxScaleIndex(TemperaLayout.resolveWordScales(line, seed, 0)));
        }
    }

    @Test
    public void decorWatermarksAndFragmentsStripPunctuation() {
        TemperaTypes.SourceLine line1 = new TemperaTypes.SourceLine("风！", 0.0, 2.0);
        TemperaTypes.SourceLine line2 = new TemperaTypes.SourceLine("星光， 落下来！", 4.0, 8.0);
        TemperaTypes.Program program = TemperaProgram.compile(
                Arrays.asList(line1, line2),
                "test-clean-watermark-seed",
                new TemperaTuning());

        assertFalse(program.paragraphs.isEmpty());
        for (TemperaTypes.Paragraph paragraph : program.paragraphs) {
            for (TemperaTypes.Shot shot : paragraph.shots) {
                if (shot.isBridge || shot.decor == null) continue;
                if (shot.decor.watermark != null && shot.decor.watermark.text != null) {
                    String wm = shot.decor.watermark.text;
                    assertFalse("watermark kept punctuation: " + wm,
                            wm.contains("，") || wm.contains("！"));
                }
                for (TemperaTypes.DecorFragment frag : shot.decor.fragments) {
                    String ft = frag.charText;
                    assertFalse("fragment kept punctuation: " + ft,
                            ft.contains("，") || ft.contains("！"));
                }
            }
        }
    }
}
