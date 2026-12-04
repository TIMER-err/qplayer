package dev.t1m3.qplayer.lyric.tempera;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 凝彩页（Tempera）主要字与背景装饰词的确定性提取器。
 *
 * <p>在保持零随机性（所有平局裁决走 {@link TemperaRandom#hash01}）的前提下，剔除黏连标点、
 * 中/日/英常见虚词与连续拟声衬字，优先突出实词与拉长唱音的重音词，让镜头视觉重心更准确。
 */
final class TemperaHeroWord {
    private static final double CANDIDATE_SCORE_MARGIN = 12.0;

    private static final Set<String> ZH_STOPWORDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "的", "地", "得", "了", "着", "过", "吗", "呢", "吧", "啊", "呀", "哦", "喔", "嗯", "唉",
            "啦", "嘛", "哈", "嘿", "喂", "哟", "噢", "呜", "咦",
            "我", "你", "他", "她", "它", "咱", "们", "这", "那", "哪", "谁", "什", "么", "怎",
            "是", "在", "有", "和", "与", "及", "或", "而", "但", "却", "就", "都", "也", "还", "又", "再",
            "把", "被", "给", "让", "向", "往", "从", "到", "对", "为", "于", "以", "比", "跟", "同",
            "不", "没", "无", "非", "别", "莫", "很", "太", "更", "最", "挺", "蛮", "真", "好",
            "多", "少", "些", "个", "只", "才", "已", "会", "能", "要", "想", "去", "来",
            "上", "下", "里", "外", "中", "内",
            "我们", "你们", "他们", "她们", "它们", "我的", "你的", "他的", "她的", "它的", "自己", "大家", "别人",
            "什么", "怎么", "怎样", "为什么", "哪里", "那里", "这里", "这个", "那个", "这样", "那样", "如此",
            "如果", "因为", "所以", "但是", "可是", "虽然", "即使", "只要", "只有", "无论", "不管",
            "还是", "或者", "而且", "然后", "于是", "已经", "曾经", "正在", "将要",
            "不会", "不能", "不要", "不想", "没有", "不是", "只是", "就是", "也是", "都是",
            "可以", "可能", "应该", "必须", "一定", "一直", "一起", "一样", "其实", "也许", "大概",
            "真的", "好像", "仿佛", "似乎", "终于", "突然", "慢慢", "轻轻", "悄悄"
    )));

    private static final Set<String> JA_STOPWORDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "の", "は", "が", "を", "に", "へ", "で", "と", "も", "や", "か", "ね", "よ", "わ", "さ", "な", "ぞ", "ぜ",
            "て", "た", "だ", "ぬ", "ん",
            "ない", "なく", "なっ", "いる", "いた", "いて", "ある", "あっ", "する", "した", "して", "なる",
            "こと", "もの", "よう", "そう", "ため", "から", "まで", "だけ", "しか", "でも", "けど", "けれど",
            "なら", "ば", "つつ", "ながら", "もう", "まだ", "ただ", "ずっと", "もっと", "とても",
            "いつも", "いつか", "どこか", "だれか", "なにか", "こんな", "そんな", "あんな", "どんな",
            "これ", "それ", "あれ", "どれ", "ここ", "そこ", "あそこ", "わたし", "あなた", "きみ", "ぼく", "おれ", "みんな"
    )));

    private static final Set<String> EN_STOPWORDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "a", "an", "the", "and", "or", "but", "nor", "for", "yet", "so",
            "in", "on", "at", "to", "of", "by", "up", "off", "out", "as", "if",
            "is", "am", "are", "was", "were", "be", "been", "being",
            "have", "has", "had", "do", "does", "did", "will", "would", "shall", "should",
            "can", "could", "may", "might", "must",
            "i", "me", "my", "mine", "you", "your", "yours", "he", "him", "his", "she", "her", "hers",
            "it", "its", "we", "us", "our", "ours", "they", "them", "their", "theirs",
            "this", "that", "these", "those", "who", "whom", "whose", "what", "which", "where", "when", "why", "how",
            "not", "no", "yes", "all", "any", "both", "each", "few", "more", "most", "other", "some", "such",
            "than", "too", "very", "just", "also", "only", "even", "still", "back", "here", "there", "now", "then",
            "into", "onto", "from", "with", "without", "about", "over", "under", "again", "further", "once",
            "oh", "ah", "uh", "ooh", "aah", "yeah", "yea", "hey", "ha", "la", "na", "da", "woo", "whoa", "mmm", "hmm"
    )));

    private TemperaHeroWord() {
    }

    /** Trims leading/trailing punctuation and symbols while preserving internal apostrophes/hyphens and combining marks. */
    static String cleanWord(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        int start = 0;
        int len = raw.length();
        while (start < len) {
            int cp = raw.codePointAt(start);
            if (isCoreCodePoint(cp)) break;
            start += Character.charCount(cp);
        }
        int end = len;
        while (end > start) {
            int cp = raw.codePointBefore(end);
            if (isCoreOrMarkCodePoint(cp)) break;
            end -= Character.charCount(cp);
        }
        if (start >= end) return "";
        // Guard against a stray leading/trailing non-core mark if nothing preceded it, or internal-only trim.
        String trimmed = raw.substring(start, end);
        return hasCoreCodePoint(trimmed) ? trimmed : "";
    }

    static int coreGraphemeCount(TemperaTypes.Segment segment) {
        if (segment == null) return 0;
        if (segment.graphemes != null && !segment.graphemes.isEmpty()) {
            int count = 0;
            for (TemperaTypes.GraphemeTiming grapheme : segment.graphemes) {
                if (grapheme != null && hasCoreCodePoint(grapheme.charText)) {
                    count++;
                }
            }
            return count;
        }
        String cleaned = cleanWord(segment.text);
        return cleaned.isEmpty() ? 0 : cleaned.codePointCount(0, cleaned.length());
    }

    static boolean isStopWord(String cleaned) {
        if (cleaned == null || cleaned.isEmpty()) return true;
        if (ZH_STOPWORDS.contains(cleaned) || JA_STOPWORDS.contains(cleaned)) return true;
        return EN_STOPWORDS.contains(cleaned.toLowerCase(Locale.ROOT));
    }

    static boolean isRepeatedFiller(String cleaned) {
        if (cleaned == null || cleaned.isEmpty()) return false;
        String lower = cleaned.toLowerCase(Locale.ROOT);
        int cpCount = lower.codePointCount(0, lower.length());
        if (cpCount < 2) return false;
        int first = lower.codePointAt(0);
        boolean allSame = true;
        int i = Character.charCount(first);
        while (i < lower.length()) {
            int cp = lower.codePointAt(i);
            if (cp != first) {
                allSame = false;
                break;
            }
            i += Character.charCount(cp);
        }
        if (allSame) return true;
        // Repeated 2-char Latin vocal filler such as "lalala" / "nanana" / "dadada" / "hahaha"
        if (lower.length() >= 4 && lower.length() % 2 == 0 && isAsciiLettersOnly(lower)) {
            String unit = lower.substring(0, 2);
            if (EN_STOPWORDS.contains(unit)) {
                boolean repeated = true;
                for (int idx = 2; idx < lower.length(); idx += 2) {
                    if (!lower.regionMatches(idx, unit, 0, 2)) {
                        repeated = false;
                        break;
                    }
                }
                if (repeated) return true;
            }
        }
        return false;
    }

    static boolean isContentWord(String cleaned) {
        return cleaned != null && !cleaned.isEmpty() && !isStopWord(cleaned) && !isRepeatedFiller(cleaned);
    }

    static int selectHeroIndex(List<TemperaTypes.Segment> segments, int seed, int lineIndex) {
        if (segments == null || segments.isEmpty()) return -1;
        int count = segments.size();
        String[] cleanedWords = new String[count];
        int[] coreLens = new int[count];
        double[] durations = new double[count];

        double minDur = Double.POSITIVE_INFINITY;
        double maxDur = 0.0;
        double durSum = 0.0;
        int wordSegments = 0;

        for (int index = 0; index < count; index++) {
            TemperaTypes.Segment segment = segments.get(index);
            if (segment == null || !segment.isWordLike) continue;
            int coreLen = coreGraphemeCount(segment);
            if (coreLen <= 0) continue;
            cleanedWords[index] = cleanWord(segment.text);
            coreLens[index] = coreLen;
            double dur = Math.max(0.0, segment.endTime - segment.startTime);
            durations[index] = dur;
            minDur = Math.min(minDur, dur);
            maxDur = Math.max(maxDur, dur);
            durSum += dur;
            wordSegments++;
        }

        if (wordSegments == 0) return -1;

        boolean hasDifferentiatedTiming = maxDur > 0.05 && maxDur > minDur * 1.15;
        double avgDur = durSum / wordSegments;

        double[] scores = new double[count];
        double bestScore = Double.NEGATIVE_INFINITY;

        for (int index = 0; index < count; index++) {
            int coreLen = coreLens[index];
            if (coreLen <= 0) continue;
            String cleaned = cleanedWords[index];
            boolean content = isContentWord(cleaned);
            double score = content ? 100.0 : 0.0;

            if (content) {
                score += scriptLengthScore(cleaned, coreLen);
                if (hasDifferentiatedTiming && avgDur > 1e-6) {
                    double ratio = clamp(durations[index] / avgDur, 0.5, 2.5);
                    score += (ratio - 1.0) * 18.0;
                }
                if (count >= 3 && index >= count / 2) {
                    score += 6.0;
                }
            } else {
                score += Math.min(coreLen, 4) * 2.0;
            }

            scores[index] = score;
            if (score > bestScore) {
                bestScore = score;
            }
        }

        double margin = bestScore >= 100.0 ? CANDIDATE_SCORE_MARGIN : 1.0;
        List<Integer> heroCandidates = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            if (coreLens[index] > 0 && scores[index] >= bestScore - margin) {
                heroCandidates.add(index);
            }
        }
        if (heroCandidates.isEmpty()) return -1;
        int pick = (int) Math.floor(TemperaRandom.hash01(seed, lineIndex, 101) * heroCandidates.size());
        return heroCandidates.get(Math.floorMod(pick, heroCandidates.size()));
    }

    private static double scriptLengthScore(String cleaned, int coreLen) {
        boolean hasHan = false;
        boolean hasKatakana = false;
        boolean hasHiragana = false;
        for (int i = 0; i < cleaned.length(); ) {
            int cp = cleaned.codePointAt(i);
            Character.UnicodeScript script = Character.UnicodeScript.of(cp);
            if (script == Character.UnicodeScript.HAN) hasHan = true;
            else if (script == Character.UnicodeScript.KATAKANA) hasKatakana = true;
            else if (script == Character.UnicodeScript.HIRAGANA) hasHiragana = true;
            i += Character.charCount(cp);
        }
        if (hasHan) {
            if (coreLen >= 2 && coreLen <= 4) return 30.0;
            if (coreLen >= 5) return 18.0;
            return 12.0;
        }
        if (hasKatakana) {
            return coreLen >= 2 ? 25.0 : 10.0;
        }
        if (hasHiragana) {
            return coreLen >= 2 ? 14.0 : 4.0;
        }
        if (coreLen >= 5) return 22.0;
        if (coreLen == 4) return 18.0;
        if (coreLen == 3) return 10.0;
        return 4.0;
    }

    private static boolean isCoreCodePoint(int cp) {
        return Character.isLetterOrDigit(cp);
    }

    private static boolean isCoreOrMarkCodePoint(int cp) {
        if (Character.isLetterOrDigit(cp)) return true;
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }

    private static boolean hasCoreCodePoint(String text) {
        if (text == null || text.isEmpty()) return false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (isCoreCodePoint(cp)) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    private static boolean isAsciiLettersOnly(String text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch < 'a' || ch > 'z') return false;
        }
        return !text.isEmpty();
    }

    private static double clamp(double value, double min, double max) {
        return Math.min(max, Math.max(min, value));
    }
}
