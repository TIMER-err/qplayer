package dev.t1m3.qplayer.lyric;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NetEase Cloud Music YRC parser. Each line is:
 *
 * <pre>{@code
 * [lineStartMs,lineDurationMs](sylStart,sylDur,wordFlag)字(sylStart,sylDur,wordFlag)字...
 * }</pre>
 *
 * Unlike LYS/QRC where the timing tuple follows the syllable text, YRC puts
 * each {@code (start,dur,flag)} tuple <i>before</i> the syllable it applies
 * to. The trailing {@code wordFlag} is currently unused (0 in all observed
 * AMLL exports), but parsed so the regex matches.
 *
 * <p>YRC has no vocal-channel encoding, but background vocals are inlined into
 * the main line wrapped in full-width parentheses {@code （…）} (NetEase's
 * convention — the brackets are their own zero/short-duration syllables). We
 * split those out into a separate {@link LyricLine.VocalChannel#BACKGROUND}
 * line appended right after the main one, matching how the TTML path models
 * {@code x-bg}. Everything else maps to MAIN.
 */
public final class YrcParser {

    private static final Pattern LINE_HEADER = Pattern.compile("^\\[(\\d+),(\\d+)]");
    /** (start,dur,flag) followed by greedy text up to the next '(' or end. */
    private static final Pattern SYLLABLE = Pattern.compile("\\((\\d+),(\\d+),(\\d+)\\)");

    private YrcParser() {}

    public static List<LyricLine> parse(String content) {
        List<List<LyricLine>> groups = new ArrayList<>();
        if (content == null) return Collections.emptyList();
        for (String raw : content.split("\\r?\\n")) {
            String line = LrcParser.trimLine(raw);
            if (line.isEmpty()) continue;
            Matcher header = LINE_HEADER.matcher(line);
            if (!header.find()) continue;

            LyricLine main = new LyricLine();
            LyricLine bg = new LyricLine();
            bg.vocalChannel = LyricLine.VocalChannel.BACKGROUND;
            boolean[] inBg = {false};

            Matcher m = SYLLABLE.matcher(line);
            m.region(header.end(), line.length());
            boolean hasPrev = false;
            long prevStart = 0L;
            long prevDur = 0L;
            int prevEnd = 0;
            while (m.find()) {
                long start;
                long dur;
                try {
                    start = Long.parseLong(m.group(1));
                    dur = Long.parseLong(m.group(2));
                } catch (NumberFormatException ignored) {
                    if (hasPrev) {
                        appendYrcSyllable(main, bg, inBg, prevStart, prevDur,
                                line.substring(prevEnd, m.start()));
                        hasPrev = false;
                    }
                    continue;
                }
                if (hasPrev) {
                    appendYrcSyllable(main, bg, inBg, prevStart, prevDur,
                            line.substring(prevEnd, m.start()));
                }
                hasPrev = true;
                prevStart = start;
                prevDur = dur;
                prevEnd = m.end();
            }
            if (hasPrev) {
                appendYrcSyllable(main, bg, inBg, prevStart, prevDur, line.substring(prevEnd));
            }
            List<LyricLine> pair = new ArrayList<>(2);
            if (!main.syllables.isEmpty()) pair.add(main);
            if (!bg.syllables.isEmpty()) pair.add(bg);
            if (!pair.isEmpty()) groups.add(pair);
        }
        groups.sort((a, b) -> Long.compare(a.get(0).startMs(), b.get(0).startMs()));
        List<LyricLine> out = new ArrayList<>(groups.size());
        for (List<LyricLine> group : groups) out.addAll(group);
        return out;
    }

    private static void appendYrcSyllable(LyricLine main, LyricLine bg, boolean[] inBg,
                                          long start, long dur, String rawText) {
        String text = rawText == null ? "" : rawText;
        boolean hasOpen = text.indexOf('（') >= 0;
        boolean hasClose = text.indexOf('）') >= 0;
        String stripped = text.replace("（", "").replace("）", "");
        boolean toBg = inBg[0] || hasOpen;
        if (hasOpen) inBg[0] = true;
        if (!stripped.isEmpty()) {
            (toBg ? bg : main).syllables.add(new Syllable(stripped, start, dur));
        }
        if (hasClose) inBg[0] = false;
    }
}
