package dev.t1m3.qplayer.lyric;

import dev.t1m3.qplayer.library.LibraryScanner;
import dev.t1m3.qplayer.media.LyricsPayload;
import dev.t1m3.qplayer.model.Track;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

public class LyricExportTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void downloadedLyricsRetainWordTimingAndBothCompanions() throws Exception {
        Path audio = temporary.newFile("renamed.song.mp3").toPath();
        String original = "[1000,1000](1000,400,0)你(1400,600,0)好";
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("translation", "yrc", "[1000,1000](1000,1000,0)Hello"));
        payload.assets.add(asset("original", "yrc", original));
        payload.assets.add(asset("romanization", "lrc", "[00:01.000]Ni hao"));

        LyricExport.write(audio, payload);

        assertEquals(original, Files.readString(audio.resolveSibling("renamed.song.yrc")));
        List<LyricLine> lines = readLocal(audio);
        assertEquals(1, lines.size());
        assertEquals("你好", lines.get(0).text());
        assertEquals(2, lines.get(0).syllables.size());
        assertEquals(1400L, lines.get(0).syllables.get(1).startMs);
        assertEquals("Hello", lines.get(0).translation);
        assertEquals("Ni hao", lines.get(0).romaji);
    }

    @Test
    public void plainLrcWithBomAndLeadingSpacesSurvivesRoundTrip() throws Exception {
        Path audio = temporary.newFile("song.mp3").toPath();
        String original = "\uFEFF  [00:01.025][00:12.300]你好 \r\n\t[00:05.250]再见";
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("original", "lrc", original));
        payload.assets.add(asset("translation", "lrc", "\uFEFF  [00:01.025]Hello"));

        LyricExport.write(audio, payload);

        assertFalse(Files.exists(audio.resolveSibling("song.wordtime.lrc")));
        assertEquals(original, Files.readString(audio.resolveSibling("song.lrc")));
        List<LyricLine> lines = readLocal(audio);
        assertEquals(List.of("你好", "再见", "你好"), lines.stream().map(LyricLine::text).toList());
        assertEquals(List.of(1025L, 5250L, 12300L), lines.stream().map(LyricLine::startMs).toList());
        assertEquals("Hello", lines.get(0).translation);
    }

    @Test
    public void bracketWordTimingWithBomIsRecognizedAndReadLocally() throws Exception {
        Path audio = temporary.newFile("timed.flac").toPath();
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("original", "lrc", " \uFEFF [00:01.00]你[00:01.40]好[00:02.00]"));

        LyricExport.write(audio, payload);

        Track track = localTrack(audio);
        assertEquals(audio.resolveSibling("timed.wordtime.lrc").toString(), track.lyricFilePath);
        LyricLine line = LyricParser.parseFile(track.lyricFilePath).get(0);
        assertEquals("你好", line.text());
        assertEquals(List.of(400L, 600L), line.syllables.stream().map(syllable -> syllable.durationMs).toList());
    }

    @Test
    public void lrcExportDropsNeteaseCreditsAndPreservesOtherContent() throws Exception {
        Path audio = temporary.newFile("song.mp3").toPath();
        String credits = "{\"t\":0,\"c\":[{\"tx\":\"作词：\"},{\"tx\":\"作者\"}]}";
        String title = "[ti:歌曲]\r\n";
        String lyrics = "[00:10.650][01:00.975]你好  \r\n[00:12.240]{原样保留}";
        String translation = "[00:10.650]Hello";
        String romanization = "[00:10.650]Ni hao";
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("original", "lrc", " \uFEFF" + credits + "\r\n"
                + title + credits + "\r\n" + lyrics));
        payload.assets.add(asset("translation", "lrc", credits + "\n" + translation));
        payload.assets.add(asset("romanization", "lrc", romanization + "\n" + credits));

        LyricExport.write(audio, payload);

        assertEquals(title + lyrics, Files.readString(audio.resolveSibling("song.lrc")));
        assertEquals(translation, Files.readString(audio.resolveSibling("song.translation.lrc")));
        assertEquals(romanization + "\n", Files.readString(audio.resolveSibling("song.romaji.lrc")));
    }

    @Test
    public void availableTranslationDoesNotRequireOriginalLyrics() throws Exception {
        Path audio = temporary.newFile("song.mp3").toPath();
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("original", "lrc", "{\"t\":0,\"c\":[{\"tx\":\"作词\"}]}\n"));
        payload.assets.add(asset("translation", "lrc", "[00:01]Hello"));
        LyricExport.write(audio, payload);
        assertNull(localTrack(audio).lyricFilePath);
        assertEquals("[00:01]Hello", Files.readString(audio.resolveSibling("song.translation.lrc")));
    }

    @Test
    public void isSidecarHandlesNoDotHiddenFilesAndCase() {
        assertFalse(LyricExport.isSidecar(null));
        assertFalse(LyricExport.isSidecar(Path.of("lrc")));
        assertFalse(LyricExport.isSidecar(Path.of(".lrc")));
        assertFalse(LyricExport.isSidecar(Path.of("song.")));
        org.junit.Assert.assertTrue(LyricExport.isSidecar(Path.of("SONG.LRC")));
        org.junit.Assert.assertTrue(LyricExport.isSidecar(Path.of("Track.TTML")));
    }

    private static Track localTrack(Path audio) {
        Track track = new Track();
        track.filePath = audio.toString();
        LibraryScanner.discoverSidecars(track);
        return track;
    }

    private static List<LyricLine> readLocal(Path audio) {
        Track track = localTrack(audio);
        return LyricParser.parse(track.lyricFilePath, track.translationFilePath, track.romajiFilePath);
    }

    private static LyricsPayload.Asset asset(String role, String format, String text) {
        LyricsPayload.Asset asset = new LyricsPayload.Asset();
        asset.role = role;
        asset.format = format;
        asset.text = text;
        return asset;
    }
}
