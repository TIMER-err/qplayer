package dev.t1m3.qplayer.lyric.tempera;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文本度量，1:1 移植自 folia-major {@code tempera/temperaMeasure.ts}。
 *
 * <p>词来自编译期的切分；先量整词、再把逐字素的步进按比例归一化到那个宽度，这样整形/字距
 * 得以保留，同时又允许逐字摆放。
 */
public final class TemperaMeasure {
    private static final int MEASURE_CACHE_LIMIT = 20000;
    record TextKey(int weight, float size, String text) { }

    private final TemperaGraphics graphics;
    private final Map<TextKey, Float> cache = new LinkedHashMap<>();

    TemperaMeasure(TemperaGraphics graphics) {
        this.graphics = graphics;
    }

    private float measureText(int weight, float size, String text) {
        TextKey key = new TextKey(weight, size, text);
        Float cached = cache.get(key);
        if (cached != null) return cached;
        float width = Math.max(size * 0.08f, graphics.measure(weight, size, text));
        if (cache.size() >= MEASURE_CACHE_LIMIT) {
            var oldest = cache.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
        cache.put(key, width);
        return width;
    }

    /** 一个词的某字素：从词左缘到该字左缘的步进，以及它自身的宽度。 */
    public static final class WordGlyph {
        public String charText;
        public double startTime;
        public double endTime;
        public float offset;
        public float width;
    }

    /** 一个词单元：字号倍率在这里体现层级重音，字形按整形宽度铺开。 */
    public static final class WordUnit {
        public int lineIndex;
        public int segmentIndex;
        public String text;
        /** 源偏移，用于区分真正的空格与单纯的分词边界。 */
        public int startOffset;
        public int endOffset;
        /** 当前字素切片之后的共享 Unicode 断行机会，仅在布局构建时读取。 */
        public boolean lineBreakAfter;
        public boolean emergencyBreakAfter;
        public boolean mandatoryBreakAfter;
        /** 在原词里的字素下标，拆行后仍使用同一套入场随机数。 */
        public int glyphStart;
        /** 该词之前要插入的水平空隙，单位像素。 */
        public float leadingGap;
        public float scale;
        public float width;
        public List<WordGlyph> glyphs = new ArrayList<>();
        public double startTime;
        public double endTime;
    }

    /**
     * 量一个词，并把它的字素铺在整形后的宽度里，于是逐字步进之和永远等于整词的测量宽度。
     */
    WordUnit buildWordUnit(int weight, float fontSize, float scale,
                                         int lineIndex, int segmentIndex,
                                         TemperaTypes.Segment segment) {
        List<TemperaTypes.GraphemeTiming> glyphs = new ArrayList<>();
        for (TemperaTypes.GraphemeTiming timing : segment.graphemes) {
            if (timing.charText != null && timing.charText.length() > 0) glyphs.add(timing);
        }
        if (glyphs.isEmpty()) return null;
        float scaledSize = fontSize * scale;
        float[] raw = new float[glyphs.size()];
        float rawTotal = 0f;
        for (int index = 0; index < glyphs.size(); index++) {
            String text = glyphs.get(index).charText;
            raw[index] = text.trim().isEmpty()
                    ? scaledSize * 0.3f : measureText(weight, scaledSize, text);
            rawTotal += raw[index];
        }
        String wordText = segment.text == null ? "" : segment.text.replaceAll("\\s+$", "");
        float shaped = measureText(weight, scaledSize, wordText);
        // 按比例分摊整形差异，而不是把校正全推给某一个字素。
        float correction = rawTotal > 0f ? shaped / rawTotal : 1f;
        WordUnit unit = new WordUnit();
        unit.lineIndex = lineIndex;
        unit.segmentIndex = segmentIndex;
        unit.text = segment.text;
        unit.startOffset = segment.startOffset;
        unit.endOffset = segment.endOffset;
        unit.leadingGap = 0f;
        unit.scale = scale;
        float offset = 0f;
        for (int index = 0; index < glyphs.size(); index++) {
            WordGlyph glyph = new WordGlyph();
            glyph.charText = glyphs.get(index).charText;
            glyph.startTime = glyphs.get(index).startTime;
            glyph.endTime = glyphs.get(index).endTime;
            glyph.offset = offset;
            glyph.width = raw[index] * correction;
            offset += glyph.width;
            unit.glyphs.add(glyph);
        }
        unit.width = offset;
        unit.startTime = unit.glyphs.get(0).startTime;
        unit.endTime = unit.glyphs.get(unit.glyphs.size() - 1).endTime;
        return unit;
    }
}
