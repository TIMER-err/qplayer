package dev.t1m3.qplayer.lyric.skia;

import com.ibm.icu.text.BreakIterator;
import org.jetbrains.skia.Font;
import org.jetbrains.skia.FontMgr;
import org.jetbrains.skia.Point;
import org.jetbrains.skia.TextBlob;
import org.jetbrains.skia.TextBlobBuilder;
import org.jetbrains.skia.Typeface;
import org.jetbrains.skia.shaper.FontRun;
import org.jetbrains.skia.shaper.HbIcuScriptRunIterator;
import org.jetbrains.skia.shaper.IcuBidiRunIterator;
import org.jetbrains.skia.shaper.RunHandler;
import org.jetbrains.skia.shaper.RunInfo;
import org.jetbrains.skia.shaper.Shaper;
import org.jetbrains.skia.shaper.ShapingOptions;
import org.jetbrains.skia.shaper.TrivialLanguageRunIterator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One shaped, unwrapped line: the text blob, its advance width and the caret
 * coordinate at any UTF-16 offset, i.e. the parts of skiko's {@code TextLine} the
 * lyric renderers use.
 *
 * <p>{@code Shaper.shapeLine} builds a new fontconfig font manager on every call
 * (about 11 ms on Linux regardless of the text), which stalled the first lyric frame
 * of every track for most of a second. This shapes through {@code Shaper.shape} with
 * explicit run iterators instead: bidi and script runs are cheap native iterators,
 * and font runs resolve missing glyphs through the one shared {@link FontMgr}, with
 * the chosen fallback cached per code point.
 *
 * <p>Caret coordinates follow {@code TextLine}: an offset maps to the last grapheme
 * boundary at or before it, and boundaries inside one multi-grapheme glyph (a
 * ligature) are spread evenly across it.
 */
final class ShapedLine implements AutoCloseable {

    /** {@code UBIDI_DEFAULT_LTR}: paragraph direction from the text, LTR if none. */
    private static final int DEFAULT_LTR = 0xFE;
    private static final ShapingOptions OPTIONS = ShapingOptions.Companion.getDEFAULT();
    /** Fallback typeface per code point; {@link #NO_FALLBACK} when none covers it. */
    private static final ConcurrentHashMap<Integer, Object> FALLBACKS = new ConcurrentHashMap<>();
    private static final Object NO_FALLBACK = new Object();

    final float width;
    private TextBlob blob;
    // Caret stops sorted by UTF-16 offset, with their x coordinate.
    private final int[] offsets;
    private final float[] coords;

    private ShapedLine(TextBlob blob, float width, int[] offsets, float[] coords) {
        this.blob = blob;
        this.width = width;
        this.offsets = offsets;
        this.coords = coords;
    }

    /**
     * @param graphemes a character break iterator the caller owns; its text is
     *                  replaced and released again before this returns
     */
    static ShapedLine shape(Shaper shaper, String text, Font font, BreakIterator graphemes) {
        if (text.isEmpty()) return new ShapedLine(null, 0f, new int[0], new float[0]);
        ArrayList<Font> fallbackFonts = new ArrayList<>(0);
        graphemes.setText(text);
        try (IcuBidiRunIterator bidi = new IcuBidiRunIterator(text, DEFAULT_LTR);
             HbIcuScriptRunIterator script = new HbIcuScriptRunIterator(text)) {
            Handler handler = new Handler(graphemes);
            shaper.shape(text, fontRuns(text, font, fallbackFonts).iterator(), bidi, script,
                    new TrivialLanguageRunIterator(text, "und"), OPTIONS,
                    Float.POSITIVE_INFINITY, handler);
            return handler.finish();
        } finally {
            graphemes.setText("");
            for (Font fallback : fallbackFonts) fallback.close();
        }
    }

    TextBlob blob() {
        return blob;
    }

    /** Hands the blob to the caller, who then owns and closes it. */
    TextBlob takeBlob() {
        TextBlob taken = blob;
        blob = null;
        return taken;
    }

    float coordAtOffset(int offset) {
        if (offsets.length == 0 || offset > offsets[offsets.length - 1]) return width;
        int index = Arrays.binarySearch(offsets, offset);
        if (index < 0) index = Math.max(0, -index - 2);
        return coords[index];
    }

    @Override
    public void close() {
        if (blob != null) {
            blob.close();
            blob = null;
        }
    }

    // ---- font runs ----------------------------------------------------------

    private static List<FontRun> fontRuns(String text, Font primary, List<Font> created) {
        ArrayList<FontRun> runs = new ArrayList<>(1);
        Typeface primaryFace = primary.getTypeface();
        Font current = primary;
        Typeface currentFace = primaryFace;
        int previous = -1;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            Typeface face = attachesToPrevious(codePoint, previous) ? currentFace
                    : faceFor(codePoint, primaryFace, currentFace);
            if (face != currentFace) {
                if (i > 0) runs.add(new FontRun(i, current));
                current = face == primaryFace ? primary : derive(primary, face, created);
                currentFace = face;
            }
            previous = codePoint;
            i += Character.charCount(codePoint);
        }
        runs.add(new FontRun(text.length(), current));
        return runs;
    }

    private static Typeface faceFor(int codePoint, Typeface primary, Typeface current) {
        if (primary == null) return null;
        // Spaces and controls never switch fonts on their own: they stay in the run
        // they interrupt, as in Skia's font run iterator.
        if ((Character.isWhitespace(codePoint) || Character.isISOControl(codePoint))
                && covers(current, codePoint)) {
            return current;
        }
        if (covers(primary, codePoint)) return primary;
        if (current != primary && covers(current, codePoint)) return current;
        Object cached = FALLBACKS.computeIfAbsent(codePoint, cp -> {
            FontMgr manager = FontMgr.Companion.getDefault();
            Typeface match = manager.matchFamilyStyleCharacter(null, primary.getFontStyle(), null, cp);
            return match != null && covers(match, cp) ? match : NO_FALLBACK;
        });
        return cached instanceof Typeface fallback ? fallback : primary;
    }

    private static boolean covers(Typeface face, int codePoint) {
        return face.getUTF32Glyph(codePoint) != 0;
    }

    /** Marks, joiners, variation selectors and emoji modifiers stay with what they modify. */
    private static boolean attachesToPrevious(int codePoint, int previous) {
        if (previous < 0) return false;
        if (previous == 0x200D) return true; // the code point after a zero-width joiner
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK
                || type == Character.COMBINING_SPACING_MARK || type == Character.FORMAT
                || (codePoint >= 0xFE00 && codePoint <= 0xFE0F)
                || (codePoint >= 0xE0100 && codePoint <= 0xE01EF)
                || (codePoint >= 0x1F3FB && codePoint <= 0x1F3FF);
    }

    private static Font derive(Font primary, Typeface face, List<Font> created) {
        Font font = new Font(face, primary.getSize());
        font.setSubpixel(primary.isSubpixel());
        font.setEdging(primary.getEdging());
        font.setHinting(primary.getHinting());
        font.setBaselineSnapped(primary.isBaselineSnapped());
        font.setLinearMetrics(primary.isLinearMetrics());
        font.setEmboldened(primary.isEmboldened());
        font.setScaleX(primary.getScaleX());
        font.setSkewX(primary.getSkewX());
        created.add(font);
        return font;
    }

    // ---- run handler --------------------------------------------------------

    private static final class Handler implements RunHandler {
        private final BreakIterator graphemes;
        private final TextBlobBuilder builder = new TextBlobBuilder();
        private float width;
        private float cursor;
        private int stops;
        private int[] stopOffsets = new int[16];
        private float[] stopCoords = new float[16];

        Handler(BreakIterator graphemes) {
            this.graphemes = graphemes;
        }

        @Override
        public void beginLine() {
        }

        @Override
        public void runInfo(RunInfo info) {
            width += info.getAdvanceX();
        }

        @Override
        public void commitRunInfo() {
        }

        @Override
        public Point runOffset(RunInfo info) {
            return new Point(cursor, 0f);
        }

        @Override
        public void commitRun(RunInfo info, short[] glyphs, Point[] positions, int[] clusters) {
            float runStart = cursor;
            float runEnd = cursor + info.getAdvanceX();
            cursor = runEnd;
            if (glyphs.length == 0) return;
            try (Font font = info.getFont()) {
                builder.appendRunPos(font, glyphs, positions, null);
            }
            recordStops(info, positions, clusters, runStart, runEnd);
        }

        @Override
        public void commitLine() {
        }

        /**
         * Caret stops for one run: where each cluster starts in reading order (the
         * left edge of its first glyph in LTR, the right edge of its last in RTL),
         * the run's end, and grapheme boundaries inside a cluster spread evenly.
         */
        private void recordStops(RunInfo info, Point[] positions, int[] clusters,
                                 float runStart, float runEnd) {
            boolean rtl = (info.getBidiLevel() & 1) != 0;
            int count = clusters.length;
            int[] starts = new int[count + 1];
            float[] xs = new float[count + 1];
            int distinct = 0;
            for (int glyph = 0; glyph < count; glyph++) {
                float left = positions[glyph].getX();
                float right = glyph + 1 < count ? positions[glyph + 1].getX() : runEnd;
                float edge = rtl ? right : left;
                int cluster = clusters[glyph];
                int at = indexOf(starts, distinct, cluster);
                if (at < 0) {
                    starts[distinct] = cluster;
                    xs[distinct++] = edge;
                } else {
                    xs[at] = rtl ? Math.max(xs[at], edge) : Math.min(xs[at], edge);
                }
            }
            starts[distinct] = info.getRangeEnd();
            xs[distinct++] = rtl ? runStart : runEnd;
            sortByOffset(starts, xs, distinct);
            // A cluster starting inside a grapheme (a combining mark shaped on its
            // own) is no caret stop; it folds into the cluster before it.
            int kept = 1;
            for (int i = 1; i < distinct; i++) {
                if (i < distinct - 1 && !graphemes.isBoundary(starts[i])) continue;
                starts[kept] = starts[i];
                xs[kept++] = xs[i];
            }
            distinct = kept;
            for (int i = 0; i + 1 < distinct; i++) {
                int from = starts[i];
                int to = starts[i + 1];
                addStop(from, xs[i]);
                int inner = 0;
                for (int b = graphemes.following(from); b != BreakIterator.DONE && b < to; b = graphemes.following(b)) {
                    inner++;
                }
                if (inner == 0) continue;
                float step = (xs[i + 1] - xs[i]) / (inner + 1);
                int k = 1;
                for (int b = graphemes.following(from); b != BreakIterator.DONE && b < to; b = graphemes.following(b)) {
                    addStop(b, xs[i] + step * k++);
                }
            }
            addStop(starts[distinct - 1], xs[distinct - 1]);
        }

        private static int indexOf(int[] values, int size, int value) {
            for (int i = size - 1; i >= 0; i--) if (values[i] == value) return i;
            return -1;
        }

        private static void sortByOffset(int[] offsets, float[] xs, int size) {
            for (int i = 1; i < size; i++) {
                int offset = offsets[i];
                float x = xs[i];
                int j = i - 1;
                while (j >= 0 && offsets[j] > offset) {
                    offsets[j + 1] = offsets[j];
                    xs[j + 1] = xs[j];
                    j--;
                }
                offsets[j + 1] = offset;
                xs[j + 1] = x;
            }
        }

        private void addStop(int offset, float x) {
            if (stops == stopOffsets.length) {
                stopOffsets = Arrays.copyOf(stopOffsets, stops * 2);
                stopCoords = Arrays.copyOf(stopCoords, stops * 2);
            }
            stopOffsets[stops] = offset;
            stopCoords[stops++] = x;
        }

        ShapedLine finish() {
            // Runs arrive in visual order. Sort the stops by offset, keeping the
            // first run's stop where two runs share a boundary, as TextLine does.
            Integer[] order = new Integer[stops];
            for (int i = 0; i < stops; i++) order[i] = i;
            Arrays.sort(order, (a, b) -> Integer.compare(stopOffsets[a], stopOffsets[b]));
            int[] offsets = new int[stops];
            float[] coords = new float[stops];
            int size = 0;
            for (int index : order) {
                if (size > 0 && offsets[size - 1] == stopOffsets[index]) continue;
                offsets[size] = stopOffsets[index];
                coords[size++] = stopCoords[index];
            }
            TextBlob blob = builder.build();
            builder.close();
            return new ShapedLine(blob, width,
                    Arrays.copyOf(offsets, size), Arrays.copyOf(coords, size));
        }
    }
}
