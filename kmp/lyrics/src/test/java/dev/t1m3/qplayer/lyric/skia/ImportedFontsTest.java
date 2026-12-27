package dev.t1m3.qplayer.lyric.skia;

import org.junit.Test;

import static org.junit.Assert.assertNotEquals;

public final class ImportedFontsTest {
    @Test
    public void importedFontsGenerateDistinctFileNamesForSameLengthCjkAndWeights() {
        String cjkA = ImportedFonts.fileName("思源黑体", 400, "a.ttf");
        String cjkB = ImportedFonts.fileName("霞鹜文楷", 400, "b.ttf");
        String w400 = ImportedFonts.fileName("MiSans", 400, "MiSans-Regular.ttf");
        String w700 = ImportedFonts.fileName("MiSans", 700, "MiSans-Bold.ttf");
        assertNotEquals("distinct CJK families must not collide", cjkA, cjkB);
        assertNotEquals("distinct weights must not overwrite", w400, w700);
    }
}
