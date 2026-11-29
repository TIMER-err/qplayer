package dev.t1m3.qplayer.lyric;

import dev.t1m3.qplayer.library.LibraryScanner;
import dev.t1m3.qplayer.media.LyricsPayload;
import dev.t1m3.qplayer.model.Track;
import dev.t1m3.qplayer.store.SongDownload;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class LyricExportTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void downloadedLyricsCanBeReadFromTheRenamedLocalAudio() throws Exception {
        Path audio = temporary.newFile("renamed.song.mp3").toPath();
        String original = "[1000,1000](1000,400,0)你(1400,600,0)好";
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("translation", "yrc", "[1000,1000](1000,1000,0)Hello"));
        payload.assets.add(asset("original", "yrc", original));
        payload.assets.add(asset("romanization", "lrc", "[00:01.000]Ni hao"));

        LyricExport.write(audio, payload);

        assertEquals(original, Files.readString(audio.resolveSibling("renamed.song.yrc")));
        Track track = new Track();
        track.filePath = audio.toString();
        LibraryScanner.discoverSidecars(track);
        List<LyricLine> lines = LyricParser.parse(
                track.lyricFilePath, track.translationFilePath, track.romajiFilePath);
        assertEquals(1, lines.size());
        assertEquals("你好", lines.get(0).text());
        assertEquals(2, lines.get(0).syllables.size());
        assertEquals("Hello", lines.get(0).translation);
        assertEquals("Ni hao", lines.get(0).romaji);
    }

    @Test
    public void missingLyricsDoNotCreateAnEmptyFile() throws Exception {
        Path audio = temporary.newFile("instrumental.flac").toPath();
        LyricExport.write(audio, new LyricsPayload());
        assertFalse(Files.exists(audio.resolveSibling("instrumental.lrc")));
    }

    @Test
    public void lrcExportDropsNeteaseCreditsAndPreservesOriginalLrcText() throws Exception {
        Path audio = temporary.newFile("song.mp3").toPath();
        String credits = "{\"t\":0,\"c\":[{\"tx\":\"作词：\"},{\"tx\":\"作者\"}]}";
        String title = "[ti:歌曲]\r\n";
        String lyrics = "[00:10.650][01:00.975]你好  \r\n[00:12.240]{原样保留}";
        String translation = "[00:10.650]Hello";
        String romanization = "[00:10.650]Ni hao";
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("original", "lrc", "\uFEFF" + credits + "\r\n"
                + title + credits + "\r\n" + lyrics));
        payload.assets.add(asset("translation", "lrc", credits + "\n" + translation));
        payload.assets.add(asset("romanization", "lrc", romanization + "\n" + credits));

        LyricExport.write(audio, payload);

        assertEquals(title + lyrics, Files.readString(audio.resolveSibling("song.lrc")));
        assertEquals(translation, Files.readString(audio.resolveSibling("song.translation.lrc")));
        assertEquals(romanization + "\n", Files.readString(audio.resolveSibling("song.romaji.lrc")));
    }

    @Test
    public void lrcContainingOnlyNeteaseCreditsDoesNotCreateAnEmptyFile() throws Exception {
        Path audio = temporary.newFile("song.mp3").toPath();
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("original", "lrc", "{\"t\":0,\"c\":[{\"tx\":\"作词\"}]}\n"));
        LyricExport.write(audio, payload);
        assertFalse(Files.exists(audio.resolveSibling("song.lrc")));
    }

    @Test
    public void existingTracksAndTheirLyricsAreNotOverwritten() throws Exception {
        Path folder = temporary.newFolder("QPlayer").toPath();
        Files.writeString(folder.resolve("Song.mp3"), "existing audio");
        Files.writeString(folder.resolve("Song.lrc"), "[00:01]Existing lyrics");
        Path audio = Files.writeString(temporary.newFolder("stage").toPath().resolve("Song.mp3"), "new audio");
        Path lyric = audio.resolveSibling("Song.wordtime.lrc");
        LyricsPayload payload = new LyricsPayload();
        payload.assets.add(asset("original", "lrc", "[00:01.00]你[00:01.40]好[00:02.00]"));
        LyricExport.write(audio, payload);

        SongDownload.saveToFolder(folder, audio, List.of(lyric));

        assertEquals("existing audio", Files.readString(folder.resolve("Song.mp3")));
        assertEquals("[00:01]Existing lyrics", Files.readString(folder.resolve("Song.lrc")));
        assertEquals("new audio", Files.readString(folder.resolve("Song (2).mp3")));
        List<LyricLine> lines = LyricParser.parseFile(folder.resolve("Song (2).wordtime.lrc").toString());
        assertEquals("你好", lines.get(0).text());
        assertEquals(2, lines.get(0).syllables.size());
    }

    private static LyricsPayload.Asset asset(String role, String format, String text) {
        LyricsPayload.Asset asset = new LyricsPayload.Asset();
        asset.role = role;
        asset.format = format;
        asset.text = text;
        return asset;
    }
}
