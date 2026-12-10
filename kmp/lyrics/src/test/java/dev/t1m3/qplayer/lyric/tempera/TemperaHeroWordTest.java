package dev.t1m3.qplayer.lyric.tempera;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class TemperaHeroWordTest {
    private static TemperaTypes.Segment wordSeg(String text, double start, double end, boolean wordLike) {
        TemperaTypes.Segment seg = new TemperaTypes.Segment();
        seg.text = text;
        seg.startTime = start;
        seg.endTime = end;
        seg.isWordLike = wordLike;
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
    public void chineseStopwordsAndStickyPunctuationDoNotBeatContentWords() {
        List<TemperaTypes.Segment> loveLine = Arrays.asList(
                wordSeg("我", 0.0, 0.5, true),
                wordSeg("爱", 0.5, 1.0, true),
                wordSeg("你", 1.0, 1.5, true)
        );
        for (int seed = 0; seed < 20; seed++) {
            assertEquals(1, TemperaHeroWord.selectHeroIndex(loveLine, seed, 0));
            assertEquals(1, maxScaleIndex(TemperaLayout.resolveWordScales(loveLine, seed, 0)));
        }

        List<TemperaTypes.Segment> heartLine = Arrays.asList(
                wordSeg("我的", 0.0, 0.5, true),
                wordSeg("心里", 0.5, 1.0, true),
                wordSeg("只有", 1.0, 1.5, true),
                wordSeg("你，", 1.5, 2.0, true)
        );
        for (int seed = 0; seed < 20; seed++) {
            assertEquals(1, TemperaHeroWord.selectHeroIndex(heartLine, seed, 2));
        }

        List<TemperaTypes.Segment> starlightLine = Arrays.asList(
                wordSeg("啊...", 0.0, 0.5, true),
                wordSeg("星光", 0.5, 1.0, true),
                wordSeg("落", 1.0, 1.4, true),
                wordSeg("了", 1.4, 1.8, true)
        );
        for (int seed = 0; seed < 20; seed++) {
            assertEquals(1, TemperaHeroWord.selectHeroIndex(starlightLine, seed, 1));
        }
    }

    @Test
    public void japaneseContentWordsBeatHiraganaParticles() {
        List<TemperaTypes.Segment> jpLine = Arrays.asList(
                wordSeg("君", 0.0, 0.4, true),
                wordSeg("の", 0.4, 0.6, true),
                wordSeg("夜空", 0.6, 1.2, true),
                wordSeg("を", 1.2, 1.4, true),
                wordSeg("照らす", 1.4, 2.0, true)
        );
        for (int seed = 0; seed < 20; seed++) {
            int picked = TemperaHeroWord.selectHeroIndex(jpLine, seed, 0);
            assertTrue("expected 夜空(2) or 照らす(4), got " + picked, picked == 2 || picked == 4);
        }
    }

    @Test
    public void englishContentWordsBeatStopwordsAndFillers() {
        List<TemperaTypes.Segment> enLine = Arrays.asList(
                wordSeg("in", 0.0, 0.3, true),
                wordSeg(" ", 0.3, 0.3, false),
                wordSeg("the", 0.3, 0.6, true),
                wordSeg(" ", 0.6, 0.6, false),
                wordSeg("moonlight", 0.6, 1.3, true),
                wordSeg(" ", 1.3, 1.3, false),
                wordSeg("we", 1.3, 1.6, true),
                wordSeg(" ", 1.6, 1.6, false),
                wordSeg("dance", 1.6, 2.2, true)
        );
        for (int seed = 0; seed < 20; seed++) {
            int picked = TemperaHeroWord.selectHeroIndex(enLine, seed, 3);
            assertTrue("expected moonlight(4) or dance(8), got " + picked, picked == 4 || picked == 8);
        }
    }

    @Test
    public void sustainedSungDurationEmphasizesHeldWord() {
        List<TemperaTypes.Segment> line = Arrays.asList(
                wordSeg("风声", 0.0, 0.3, true),
                wordSeg("海浪", 0.3, 2.1, true)
        );
        for (int seed = 0; seed < 20; seed++) {
            assertEquals(1, TemperaHeroWord.selectHeroIndex(line, seed, 0));
        }
    }

    @Test
    public void allStopwordLineStillSelectsValidHeroWord() {
        List<TemperaTypes.Segment> line = Arrays.asList(
                wordSeg("你", 0.0, 0.5, true),
                wordSeg("和", 0.5, 1.0, true),
                wordSeg("我们", 1.0, 1.5, true)
        );
        int picked = TemperaHeroWord.selectHeroIndex(line, 42, 0);
        assertEquals(2, picked);
    }

    @Test
    public void decorWatermarksAndFragmentsStripPunctuationAndPreferContentWords() {
        TemperaTypes.SourceLine line1 = new TemperaTypes.SourceLine("我 你 的！", 0.0, 2.0);
        TemperaTypes.SourceLine line2 = new TemperaTypes.SourceLine("星光， 落 下来！", 4.0, 8.0);
        TemperaTypes.Program program = TemperaProgram.compile(
                Arrays.asList(line1, line2),
                "test-hero-watermark-seed",
                new TemperaTuning());

        assertFalse(program.paragraphs.isEmpty());
        for (TemperaTypes.Paragraph paragraph : program.paragraphs) {
            for (TemperaTypes.Shot shot : paragraph.shots) {
                if (shot.isBridge || shot.decor == null) continue;
                if (shot.decor.watermark != null && shot.decor.watermark.text != null) {
                    String wm = shot.decor.watermark.text;
                    assertFalse("watermark kept trailing punctuation: " + wm,
                            wm.contains("，") || wm.contains("！"));
                }
                for (TemperaTypes.DecorFragment frag : shot.decor.fragments) {
                    String ft = frag.charText;
                    assertFalse("fragment kept trailing punctuation: " + ft,
                            ft.contains("，") || ft.contains("！"));
                    assertNotEquals("stopword leaked when content word existed", "的", ft);
                }
            }
        }
        // Also verify direct cleanWord & filler helpers.
        assertEquals("星光", TemperaHeroWord.cleanWord("「星光，」"));
        assertEquals("don't", TemperaHeroWord.cleanWord("\"don't!\""));
        assertTrue(TemperaHeroWord.isRepeatedFiller("啦啦啦"));
        assertTrue(TemperaHeroWord.isRepeatedFiller("Lalala"));
        assertFalse(TemperaHeroWord.isContentWord("我们"));
        assertTrue(TemperaHeroWord.isContentWord("星光"));
    }
}
