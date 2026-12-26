package dev.t1m3.qplayer.lyric;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lyricify Syllable (.lys) parser. Each line is:
 *
 * <pre>{@code
 * [propertyN]text(startMs,durationMs)text(startMs,durationMs)...
 * }</pre>
 *
 * The leading [N] sets the vocal channel (see {@link LyricLine.VocalChannel}).
 * Each {@code (startMs,durationMs)} timing follows the syllable text it
 * describes (i.e. timing is suffix-style, the opposite of the more common
 * prefix-style LRC convention).
 */
public final class LysParser {

    private static final Pattern PROPERTY = Pattern.compile("^\\[(\\d+)]");
    /**
     * Captures one (text, start, duration) triple. The text run is greedy up
     * to the next opening paren; the timing block is the canonical
     * {@code (digits,digits)}.
     */
    private static final Pattern SYLLABLE = Pattern.compile("\\((\\d+),(\\d+)\\)");

    private LysParser() {}

    public static List<LyricLine> parse(String content) {
        if (content == null) return Collections.emptyList();
        List<List<LyricLine>> groups = new ArrayList<>();
        for (String raw : content.split("\\r?\\n")) {
            String line = LrcParser.trimLine(raw);
            if (line.isEmpty()) continue;

            LyricLine ll = new LyricLine();
            int from = 0;
            Matcher prop = PROPERTY.matcher(line);
            if (prop.find()) {
                try {
                    ll.vocalChannel = LyricLine.VocalChannel.fromProperty(
                            Integer.parseInt(prop.group(1)));
                } catch (NumberFormatException ignored) {
                    // Malformed channel property number; keep default MAIN.
                }
                from = prop.end();
            }

            Matcher m = SYLLABLE.matcher(line);
            int cursor = from;
            m.region(cursor, line.length());
            while (m.find()) {
                String text = line.substring(cursor, m.start());
                cursor = m.end();
                long start;
                long dur;
                try {
                    start = Long.parseLong(m.group(1));
                    dur = Long.parseLong(m.group(2));
                } catch (NumberFormatException ignored) {
                    continue;
                }
                if (text == null) text = "";
                ll.syllables.add(new Syllable(text, start, dur));
            }
            if (!ll.syllables.isEmpty()) {
                boolean isBg = ll.vocalChannel == LyricLine.VocalChannel.BACKGROUND
                        || ll.vocalChannel == LyricLine.VocalChannel.BACKGROUND_LEFT
                        || ll.vocalChannel == LyricLine.VocalChannel.BACKGROUND_RIGHT;
                if (isBg && !groups.isEmpty()) {
                    groups.get(groups.size() - 1).add(ll);
                } else {
                    List<LyricLine> group = new ArrayList<>(2);
                    group.add(ll);
                    groups.add(group);
                }
            }
        }
        groups.sort((a, b) -> Long.compare(a.get(0).startMs(), b.get(0).startMs()));
        List<LyricLine> out = new ArrayList<>(groups.size());
        for (List<LyricLine> group : groups) out.addAll(group);
        return out;
    }
}
