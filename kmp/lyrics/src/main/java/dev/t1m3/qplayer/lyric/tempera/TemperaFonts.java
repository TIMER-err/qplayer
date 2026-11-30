package dev.t1m3.qplayer.lyric.tempera;

import dev.t1m3.qplayer.lyric.skia.Fonts;
import org.jetbrains.skia.Data;
import org.jetbrains.skia.Font;
import org.jetbrains.skia.FontEdging;
import org.jetbrains.skia.FontHinting;
import org.jetbrains.skia.FontMgr;
import org.jetbrains.skia.Typeface;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/** Tempera's display faces, isolated from the ordinary lyric font selection. */
final class TemperaFonts {
    private static final int LIMIT = 256;
    private static final Map<Key, Font> CACHE = new LinkedHashMap<>(32, 0.75f, true);
    private static final class Key {
        final int sizeBits;
        final Font template;

        Key(int sizeBits, Font template) {
            this.sizeBits = sizeBits;
            this.template = template;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key key = (Key) other;
            return sizeBits == key.sizeBits && template == key.template;
        }

        @Override public int hashCode() {
            return 31 * sizeBits + System.identityHashCode(template);
        }
    }
    private static Typeface bold;
    private static Typeface heavy;
    private static Font boldTemplate;
    private static Font heavyTemplate;

    private TemperaFonts() { }

    /** Shared faces are borrowed at one fixed template size only. Every exact
     *  floating-point size belongs to this bounded, render-thread-owned pool. */
    static Font template(int weight) {
        if (weight <= 550) {
            Fonts.Weight w = weight <= 150 ? Fonts.Weight.THIN : weight <= 350 ? Fonts.Weight.LIGHT
                    : weight <= 450 ? Fonts.Weight.REGULAR : Fonts.Weight.MEDIUM;
            return Fonts.get(w, 64f);
        }
        boolean useHeavy = weight > 800;
        if (useHeavy && heavy == null) heavy = load("SFPro-Heavy.otf");
        if (!useHeavy && bold == null) bold = load("SFPro-Bold.ttf");
        Typeface face = useHeavy ? heavy : bold;
        if (face == null) return Fonts.get(Fonts.Weight.MEDIUM, 64f);
        Font template = useHeavy ? heavyTemplate : boldTemplate;
        if (template == null) {
            template = new Font(face, 64f);
            template.setBaselineSnapped(false);
            template.setSubpixel(true);
            template.setHinting(FontHinting.NONE);
            template.setEdging(FontEdging.SUBPIXEL_ANTI_ALIAS);
            if (useHeavy) heavyTemplate = template;
            else boldTemplate = template;
        }
        return template;
    }

    static Font forText(int weight, float size, String text) {
        Font base = template(weight);
        if (base == null) return null;
        if (needsKorean(text)) {
            Font face = Fonts.korean(base);
            if (face != null) return scaled(face, size);
        }
        if (needsThai(text)) {
            Font face = Fonts.thai(base);
            if (face != null) return scaled(face, size);
        }
        if (needsJapanese(text)) {
            Font face = Fonts.japanese(base);
            if (face != null) return scaled(face, size);
        }
        if (needsHan(text)) {
            try (Typeface face = base.getTypeface()) {
                if (face == null || face.getUTF32Glyph('汉') == 0) {
                    return scaled(Fonts.get(Fonts.Weight.MEDIUM, 64f), size);
                }
            }
        }
        return scaled(base, size);
    }

    static Font scaled(Font template, float size) {
        Key key = new Key(Float.floatToIntBits(size), template);
        Font cached = CACHE.get(key);
        if (cached != null) return cached;
        Font font;
        // getTypeface() hands out an owning reference, and makeWithSize() would leak
        // one without closing it. Keep this temporary reference scoped to font construction.
        try (Typeface face = template.getTypeface()) {
            font = new Font(face, size, template.getScaleX(), template.getSkewX());
        }
        if (CACHE.size() >= LIMIT) {
            java.util.Iterator<Font> oldest = CACHE.values().iterator();
            Font evicted = oldest.next();
            oldest.remove();
            release(evicted);
        }
        CACHE.put(key, font);
        return font;
    }

    private static void release(Font font) {
        font.close();
    }

    private static Typeface load(String name) {
        try (InputStream stream = TemperaFonts.class.getResourceAsStream("/tempera/fonts/" + name)) {
            if (stream == null) return null;
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) bytes.write(buffer, 0, count);
            byte[] raw = bytes.toByteArray();
            try (Data data = Data.Companion.makeFromBytes(raw, 0, raw.length)) {
                return FontMgr.Companion.getDefault().makeFromData(data, 0);
            }
        } catch (IOException e) {
            return null;
        }
    }

    static void dispose() {
        for (Font font : CACHE.values()) release(font);
        CACHE.clear();
        if (boldTemplate != null) boldTemplate.close();
        if (heavyTemplate != null) heavyTemplate.close();
        boldTemplate = null;
        heavyTemplate = null;
        if (bold != null) bold.close();
        if (heavy != null) heavy.close();
        bold = null;
        heavy = null;
    }

    private static boolean needsHan(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if ((value >= 0x4E00 && value <= 0x9FFF)
                    || (value >= 0x3400 && value <= 0x4DBF)
                    || (value >= 0x3000 && value <= 0x303F)
                    || (value >= 0xFF00 && value <= 0xFFEF)) {
                return true;
            }
        }
        return false;
    }

    private static boolean needsKorean(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if ((value >= 0xAC00 && value <= 0xD7FF) || (value >= 0x1100 && value <= 0x11FF)
                    || (value >= 0x3130 && value <= 0x318F)
                    || (value >= 0xA960 && value <= 0xA97F)) {
                return true;
            }
        }
        return false;
    }

    private static boolean needsThai(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (value >= 0x0E00 && value <= 0x0E7F) return true;
        }
        return false;
    }

    private static boolean needsJapanese(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if ((value >= 0x3040 && value <= 0x30FF) || (value >= 0x31F0 && value <= 0x31FF)
                    || (value >= 0xFF65 && value <= 0xFF9F)) {
                return true;
            }
        }
        return false;
    }
}
