package dev.t1m3.qplayer.lyric;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Per-word/character timestamped lyric text some custom-API backends return for
 * QQ-sourced lyrics (observed from {@code go-music-api}'s {@code /music/lyric}
 * endpoint): every syllable is immediately followed by its own {@code [mm:ss.xx]}
 * timestamp, e.g. {@code "朝[00:42.31]花[00:42.51]岁[00:42.79]"}. Distinct from
 * real QQ QRC ({@link QrcParser}, a leading {@code [ms,ms]} line header plus
 * {@code text(ms,ms)} syllables) and from plain line-level LRC (one
 * {@code [mm:ss.xx]} at the very start of the line only) — treating this as
 * plain LRC left every bracket tag sitting in the displayed text as literal
 * garbage instead of being consumed as timing.
 */
public final class WordTimeLrcParser {

    private static final Pattern TS = Pattern.compile("\\[(\\d+):(\\d+(?:\\.\\d+)?)]");

    private WordTimeLrcParser() {}

    /** Word-time LRC contains multiple inline timestamps separating lyric tokens. */
    public static boolean looksLikeWordTimeLrc(String content) {
        if (content == null || content.indexOf('[') < 0) return false;
        int multiTokenLines = 0;
        for (String raw : content.split("\\r\\n|\\r|\\n")) {
            String line = LrcParser.trimLine(raw);
            if (line.isEmpty() || line.indexOf('[') < 0) continue;
            Matcher m = TS.matcher(line);
            int prevEnd = -1;
            int segmentsBetween = 0;
            while (m.find()) {
                if (prevEnd >= 0 && m.start() > prevEnd
                        && !LrcParser.trimLine(line.substring(prevEnd, m.start())).isEmpty()) {
                    segmentsBetween++;
                }
                prevEnd = m.end();
            }
            if (segmentsBetween >= 2) return true;
            if (segmentsBetween == 1) {
                boolean hasTailText = prevEnd >= 0 && prevEnd < line.length()
                        && !LrcParser.trimLine(line.substring(prevEnd)).isEmpty();
                if (hasTailText) return true;
                multiTokenLines++;
                if (multiTokenLines >= 2) return true;
            }
        }
        return false;
    }

    public static List<LyricLine> parse(String content) {
        List<LyricLine> out = new ArrayList<>();
        if (content == null) return out;
        for (String raw : content.split("\\r\\n|\\r|\\n")) {
            String line = LrcParser.trimLine(raw);
            if (line.isEmpty() || line.indexOf('[') < 0) continue;
            // Each syllable runs from the preceding bracket to its trailing bracket:
            // for "[T0]A[T1]B[T2]", A is sung from T0 to T1 and B from T1 to T2.
            LyricLine ll = new LyricLine();
            Matcher m = TS.matcher(line);
            boolean hasPrev = false;
            long prevTime = 0L;
            int prevEnd = 0;
            while (m.find()) {
                long time;
                try {
                    long mins = Long.parseLong(m.group(1));
                    double secs = Double.parseDouble(m.group(2));
                    if (!Double.isFinite(secs)) {
                        hasPrev = false;
                        prevEnd = m.end();
                        continue;
                    }
                    time = mins * 60_000L + Math.round(secs * 1000.0);
                } catch (NumberFormatException ignored) {
                    hasPrev = false;
                    prevEnd = m.end();
                    continue;
                }
                if (hasPrev && m.start() > prevEnd) {
                    String text = line.substring(prevEnd, m.start());
                    if (!text.isEmpty()) {
                        long dur = Math.max(0L, time - prevTime);
                        ll.syllables.add(new Syllable(text, prevTime, dur));
                    }
                }
                hasPrev = true;
                prevTime = time;
                prevEnd = m.end();
            }
            if (hasPrev && prevEnd < line.length()) {
                String tail = line.substring(prevEnd);
                if (!tail.isEmpty()) {
                    ll.syllables.add(new Syllable(tail, prevTime, 0L));
                }
            }
            if (!ll.syllables.isEmpty()) out.add(ll);
        }
        out.sort((a, b) -> Long.compare(a.startMs(), b.startMs()));
        for (int i = 0; i < out.size(); i++) {
            LyricLine ll = out.get(i);
            long start = ll.startMs();
            long next = i + 1 < out.size() ? out.get(i + 1).startMs() : start + 5000L;
            boolean multiSyllable = ll.syllables.size() > 1;
            for (int j = 0; j < ll.syllables.size(); j++) {
                Syllable s = ll.syllables.get(j);
                if (s.durationMs == 0L) {
                    long endBoundary = (j + 1 < ll.syllables.size())
                            ? ll.syllables.get(j + 1).startMs
                            : next;
                    long span = endBoundary - s.startMs;
                    long dur = multiSyllable
                            ? Math.min(8000L, Math.max(1L, span))
                            : Math.min(8000L, Math.max(500L, next - start));
                    ll.syllables.set(j, new Syllable(s.text, s.startMs, dur));
                }
            }
        }
        return out;
    }
}
