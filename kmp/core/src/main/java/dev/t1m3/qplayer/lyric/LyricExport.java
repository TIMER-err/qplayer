package dev.t1m3.qplayer.lyric;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import dev.t1m3.qplayer.media.LyricsPayload;
import dev.t1m3.qplayer.store.StorageFiles;
import dev.t1m3.qplayer.util.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lyric files named relative to the audio destination selected by the host. */
public final class LyricExport {
    private static final Pattern JSON_LINE =
            Pattern.compile("(?m)^[\\h\\uFEFF]*\\{[^\\r\\n]*\\}\\h*(?:\\r\\n|\\n|\\r|$)");

    private LyricExport() {}

    public static void write(Path audio, LyricsPayload payload) {
        if (payload == null || payload.assets == null) return;
        LyricsPayload.Asset original = null;
        LyricsPayload.Asset translation = null;
        LyricsPayload.Asset romanization = null;
        boolean wordTimedOriginal = false;
        for (LyricsPayload.Asset asset : payload.assets) {
            if (asset == null || asset.text == null || LrcParser.trimLine(asset.text).isEmpty()) continue;
            if ("translation".equals(asset.role)) {
                if (translation == null) translation = asset;
            } else if ("romanization".equals(asset.role)) {
                if (romanization == null) romanization = asset;
            } else if (!wordTimedOriginal) {
                String extension = lyricExtension(asset);
                boolean wordTimed = !".lrc".equals(extension)
                        || WordTimeLrcParser.looksLikeWordTimeLrc(asset.text);
                if (original == null || wordTimed) {
                    original = asset;
                    wordTimedOriginal = wordTimed;
                }
            }
        }
        if (original != null) {
            String extension = lyricExtension(original);
            String text = original.text;
            if (".lrc".equals(extension) || ".wordtime.lrc".equals(extension)) {
                text = stripNeteaseCredits(text);
                if (WordTimeLrcParser.looksLikeWordTimeLrc(text)) extension = ".wordtime.lrc";
            }
            writeText(audio, extension, text);
        }
        writeCompanion(audio, ".translation.lrc", translation);
        writeCompanion(audio, ".romaji.lrc", romanization);
    }

    private static void writeCompanion(Path audio, String suffix, LyricsPayload.Asset asset) {
        if (asset == null) return;
        String text = asset.text;
        String extension = lyricExtension(asset);
        if (".lrc".equals(extension) || ".wordtime.lrc".equals(extension)) {
            text = stripNeteaseCredits(text);
            if (".lrc".equals(extension) && !WordTimeLrcParser.looksLikeWordTimeLrc(text)) {
                writeText(audio, suffix, text);
                return;
            }
        }
        StringBuilder lrc = new StringBuilder();
        try {
            for (LyricLine line : LyricParser.parseContent(asset.format, text)) {
                long ms = Math.max(0L, line.startMs());
                lrc.append(String.format(Locale.ROOT, "[%02d:%02d.%03d]", ms / 60_000,
                        ms / 1_000 % 60, ms % 1_000));
                lrc.append(line.text().replace('\r', ' ').replace('\n', ' ')).append('\n');
            }
            if (lrc.length() > 0) writeText(audio, suffix, lrc.toString());
        } catch (RuntimeException error) {
            Logger.warn("convert lyric failed for {}: {}", audio, error.getMessage());
        }
    }

    private static void writeText(Path audio, String suffix, String content) {
        if (LrcParser.trimLine(content).isEmpty()) return;
        Path target = sidecar(audio, suffix);
        try {
            if (Files.exists(target) && Files.isSameFile(audio, target)) return;
            StorageFiles.writeUtf8Atomic(target, content);
        } catch (IOException | RuntimeException error) {
            Logger.warn("save lyric failed for {}: {}", target, error.getMessage());
        }
    }

    private static String stripNeteaseCredits(String text) {
        Matcher lines = JSON_LINE.matcher(text);
        if (!lines.find()) return text;
        StringBuilder cleaned = new StringBuilder(text.length());
        int end = 0;
        do {
            if (!isNeteaseCredit(lines.group())) continue;
            cleaned.append(text, end, lines.start());
            end = lines.end();
        } while (lines.find());
        return cleaned.append(text, end, text.length()).toString();
    }

    private static boolean isNeteaseCredit(String line) {
        try {
            JsonElement value = JsonParser.parseString(LrcParser.trimLine(line));
            if (!value.isJsonObject()) return false;
            JsonObject object = value.getAsJsonObject();
            JsonElement time = object.get("t");
            JsonElement content = object.get("c");
            return time != null && time.isJsonPrimitive() && time.getAsJsonPrimitive().isNumber()
                    && content != null && content.isJsonArray();
        } catch (JsonSyntaxException ignored) {
            return false;
        }
    }

    public static String stem(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    public static boolean isSidecar(Path path) {
        if (path == null || path.getFileName() == null) return false;
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return false;
        String suffix = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return switch (suffix) {
            case "lrc", "ttml", "lys", "qrc", "yrc", "eslrc" -> true;
            default -> false;
        };
    }

    private static Path sidecar(Path audio, String suffix) {
        return audio.resolveSibling(stem(audio.getFileName().toString()) + suffix);
    }

    private static String lyricExtension(LyricsPayload.Asset asset) {
        String normalized = asset.format != null ? asset.format.toLowerCase(Locale.ROOT) : "";
        return switch (normalized) {
            case "ttml", "lys", "qrc", "yrc", "eslrc" -> "." + normalized;
            case "word-time-lrc", "wordtimelrc" -> ".wordtime.lrc";
            default -> ".lrc";
        };
    }
}
