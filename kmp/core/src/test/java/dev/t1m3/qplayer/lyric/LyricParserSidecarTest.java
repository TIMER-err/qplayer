package dev.t1m3.qplayer.lyric;

import dev.t1m3.qplayer.media.LyricsPayload;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class LyricParserSidecarTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void rawLrcAndPluginAssetsShareNearestTimeAndEarlierTieRule() {
        String main = "[00:01]first\n[00:03]second";
        String translated = "[00:02]tie\n[00:03.100]near second";
        List<LyricLine> raw = LyricParser.fromNeteaseStrings(null, main, translated, translated);
        assertEquals("tie", raw.get(0).translation);
        assertEquals("near second", raw.get(1).translation);
        assertEquals("tie", raw.get(0).romaji);
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("original", "lrc", main));
        payload.assets.add(asset("translation", "lrc", translated));
        List<LyricLine> plugin = LyricParser.fromPluginAssets(payload);
        assertEquals(raw.get(0).translation, plugin.get(0).translation);
        assertEquals(raw.get(1).translation, plugin.get(1).translation);
    }

    @Test public void fileSidecarStillUsesItsOwnFormatRatherThanRawLrcParser() throws Exception {
        Path main = temporary.newFile("main.lrc").toPath();
        Path translated = temporary.newFile("translation.yrc").toPath();
        Files.write(main, "[00:01]first\n[00:03]second".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.write(translated, "[1000,1000](1000,1000,0)translation".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        List<LyricLine> lines = LyricParser.parse(main.toString(), translated.toString(), null);
        assertEquals("translation", lines.get(0).translation);
    }

    @Test public void qrcYrcLysStripBomAndPreserveParens() {
        List<LyricLine> qrc = QrcParser.parse(
                "\uFEFF[1500,1000] (0,0)Hello(1500,500) (world)(2000,500)\n"
                        + "[3000,1000]solo(0,0)");
        assertEquals(2, qrc.size());
        assertEquals("Hello (world)", qrc.get(0).text());
        assertEquals(1500L, qrc.get(0).startMs());
        assertEquals("solo", qrc.get(1).text());
        assertEquals(3000L, qrc.get(1).startMs());

        List<LyricLine> yrc = YrcParser.parse("\uFEFF[1000,500](1000,500,0)Hi(1500,500,0)(all)");
        assertEquals(1, yrc.size());
        assertEquals("Hi(all)", yrc.get(0).text());

        List<LyricLine> lys = LysParser.parse("\uFEFF[1]Hi(1000,500)");
        assertEquals(1, lys.size());
        assertEquals("Hi", lys.get(0).text());
    }

    @Test public void ttmlParseClockAndHeadTranslationSupportMetricSuffixes() {
        assertEquals(500L, TtmlParser.parseClock(" 500ms "));
        assertEquals(1500L, TtmlParser.parseClock("1.5s"));
        assertEquals(120_000L, TtmlParser.parseClock(" 2m "));
        assertEquals(3_600_000L, TtmlParser.parseClock("1h"));
        assertEquals(62_345L, TtmlParser.parseClock(" 01:02.345 "));
        String ttml = "<tt xmlns:itunes=\"http://music.apple.com/lyric-ttml-extensions\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">"
                + "<head><iTunesMetadata>"
                + "<translations><translation><text for=\"L1\">Translated</text></translation></translations>"
                + "<transliterations><transliteration><text for=\"L1\">Romaji</text></transliteration></transliterations>"
                + "</iTunesMetadata></head>"
                + "<body><div><p begin=\"1s\" end=\"3s\" itunes:key=\"L1\">Hello <span ttm:role=\"x-bg\">(bg)</span></p></div></body></tt>";
        List<LyricLine> lines = TtmlParser.parse(ttml);
        assertEquals(2, lines.size());
        assertEquals("Translated", lines.get(0).translation);
        assertEquals("Romaji", lines.get(0).romaji);
        assertEquals("bg", lines.get(1).text());
    }

    private static LyricsPayload.Asset asset(String role, String format, String text) {
        LyricsPayload.Asset asset = new LyricsPayload.Asset();
        asset.role = role;
        asset.format = format;
        asset.text = text;
        return asset;
    }
}
