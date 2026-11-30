package dev.t1m3.qplayer.store;

import dev.t1m3.qplayer.lyric.LyricParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

public class SongDownloadTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private String oldCache;
    private Path folder;

    @Before public void isolateDownloadStage() throws IOException {
        oldCache = AppDirs.cacheBase();
        folder = temporary.newFolder("destination").toPath();
        AppDirs.setCacheBase(temporary.newFolder("cache").toString());
    }

    @After public void restoreCache() {
        AppDirs.setCacheBase(oldCache);
    }

    @Test public void renamesTheWholeGroupWhenAnotherFormatOrAnOrphanSidecarAlreadyOwnsItsStem() throws Exception {
        Files.writeString(folder.resolve("SONG.mp3"), "existing audio");
        Files.writeString(folder.resolve("Song.lrc"), "[00:01]Existing original");
        Files.writeString(folder.resolve("Song (2).romaji.lrc"), "[00:01]Existing romanization");
        try (SongDownload.Session destination = SongDownload.folder(folder, file -> {})) {
            assertEquals(SongDownload.Result.SAVED, destination.save("Song.flac", "audio/flac", (path, done) -> {
                Path audio = Path.of(path);
                write(audio, "downloaded audio");
                write(audio.resolveSibling("Song.wordtime.lrc"), "[00:01.00]你[00:01.40]好[00:02.00]");
                write(audio.resolveSibling("Song.translation.lrc"), "[00:01.00]Hello");
                write(audio.resolveSibling("Song.romaji.lrc"), "[00:01.00]Ni hao");
                done.accept(true);
            }).get(5, TimeUnit.SECONDS));
        }
        assertEquals("existing audio", Files.readString(folder.resolve("SONG.mp3")));
        assertEquals("[00:01]Existing original", Files.readString(folder.resolve("Song.lrc")));
        assertEquals("[00:01]Existing romanization", Files.readString(folder.resolve("Song (2).romaji.lrc")));
        assertFalse(Files.exists(folder.resolve("Song.flac")));
        assertEquals("downloaded audio", Files.readString(folder.resolve("Song (3).flac")));
        var line = LyricParser.parse(folder.resolve("Song (3).wordtime.lrc").toString(),
                folder.resolve("Song (3).translation.lrc").toString(),
                folder.resolve("Song (3).romaji.lrc").toString()).get(0);
        assertEquals("你好", line.text());
        assertEquals("Hello", line.translation);
        assertEquals("Ni hao", line.romaji);
    }

    @Test public void failedPublicationRemovesOnlyFilesCreatedByThatDownload() throws Exception {
        Files.writeString(folder.resolve("Song.yrc"), "previous lyrics");
        try (SongDownload.Session destination = SongDownload.folder(folder, file -> {})) {
            var result = destination.save("Song.mp3", "audio/mpeg", (path, done) -> {
                write(Path.of(path).resolveSibling("Song.lrc"), "staged original");
                done.accept(true); // Stage lost the audio before it could be copied.
            });
            assertThrows(ExecutionException.class, () -> result.get(5, TimeUnit.SECONDS));
        }
        assertEquals("previous lyrics", Files.readString(folder.resolve("Song.yrc")));
        assertFalse(Files.exists(folder.resolve("Song (2).mp3")));
        assertFalse(Files.exists(folder.resolve("Song (2).lrc")));
    }

    private static void write(Path path, String text) {
        try {
            Files.writeString(path, text);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
