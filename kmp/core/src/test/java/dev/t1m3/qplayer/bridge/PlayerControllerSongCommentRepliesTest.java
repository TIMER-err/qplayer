package dev.t1m3.qplayer.bridge;

import com.google.gson.Gson;
import dev.t1m3.qplayer.audio.AudioBackend;
import dev.t1m3.qplayer.netease.NeteaseClient;
import dev.t1m3.qplayer.plugin.PluginManifest;
import dev.t1m3.qplayer.plugin.PluginPackageVerifier;
import dev.t1m3.qplayer.store.AppDirs;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class PlayerControllerSongCommentRepliesTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void loadsPaginatesDeduplicatesAndResetsCommentReplies() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        PlayerController controller = null;
        try {
            Path base = temporaryFolder.newFolder("comment-replies").toPath();
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            PlayerController active = new PlayerController(new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            controller = active;

            Path archive = buildPluginArchive();
            active.inspectPluginPackage(archive.toString());
            awaitUi(active, () -> "1.0.0".equals(active.pendingPluginVersion.peek()));
            active.confirmPendingPluginInstall();
            awaitUi(active, () -> Boolean.FALSE.equals(active.pluginInstallBusy.peek()));

            active.openMediaAlbum("replies:album:1");
            awaitUi(active, () -> active.sourceAlbumTracks.peek().size() == 1);
            active.playAlbumTrack(0);
            awaitUi(active, () -> Boolean.TRUE.equals(active.songCommentsSupported.peek())
                    && Boolean.TRUE.equals(active.songCommentRepliesSupported.peek()));

            active.setSongCommentsPanelOpen(true);
            awaitUi(active, () -> active.songComments.peek().size() == 1);
            assertEquals("c1", active.songComments.peek().get(0).id);
            assertEquals(3L, active.songComments.peek().get(0).replyCount);
            assertEquals(1, active.songComments.peek().get(0).replies.size());

            // Page 1
            active.loadSongCommentReplies("c1", false);
            awaitUi(active, () -> {
                PlayerController.SongCommentRepliesBucket b = active.songCommentReplies.peek().get("c1");
                return b != null && !b.loading && b.items.size() == 2;
            });
            PlayerController.SongCommentRepliesBucket page1 = active.songCommentReplies.peek().get("c1");
            assertNotNull(page1);
            assertTrue(page1.hasMore);
            assertEquals(3L, page1.totalCount);

            // Page 2 (includes duplicate r2 + new r3, empty nextCursor)
            active.loadSongCommentReplies("c1", true);
            awaitUi(active, () -> {
                PlayerController.SongCommentRepliesBucket b = active.songCommentReplies.peek().get("c1");
                return b != null && !b.loading && !b.hasMore;
            });
            PlayerController.SongCommentRepliesBucket page2 = active.songCommentReplies.peek().get("c1");
            assertNotNull(page2);
            assertEquals(3, page2.items.size());
            assertEquals("r1", page2.items.get(0).id);
            assertEquals("r2", page2.items.get(1).id);
            assertEquals("r3", page2.items.get(2).id);
            assertFalse(page2.hasMore);

            // Reloading comments clears cached reply buckets.
            active.reloadSongComments();
            assertTrue(active.songCommentReplies.peek().isEmpty());
        } finally {
            if (controller != null) controller.shutdownAsync().join();
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    private Path buildPluginArchive() throws Exception {
        PluginManifest manifest = new PluginManifest();
        manifest.schemaVersion = 1;
        manifest.id = "replies";
        manifest.name = "RepliesFixture";
        manifest.version = "1.0.0";
        manifest.apiVersion = "1.0";
        manifest.capabilities.addAll(List.of("home", "albumDetails", "resolveStream", "songComments", "songCommentReplies"));
        manifest.permissions = List.of("network", "clearTextNetwork", "localNetwork");
        manifest.networkDomains = List.of("127.0.0.1");
        byte[] manifestBytes = new Gson().toJson(manifest).getBytes(StandardCharsets.UTF_8);
        byte[] scriptBytes = """
            module.exports = {
              handlers: {
                home: function() { return { songs: [], sections: [], playlists: [] }; },
                albumDetails: function() {
                  return { id: '1', name: 'A', songs: [{ id: '1', title: 'Track', artist: 'Art', durationMs: 120000 }] };
                },
                resolveStream: function() {
                  return { url: 'http://127.0.0.1/t.mp3', mimeType: 'audio/mpeg' };
                },
                songComments: function() {
                  return {
                    items: [{
                      id: 'c1',
                      author: 'Alice',
                      content: 'Main comment',
                      replyCount: 3,
                      replies: [{ id: 'r1', author: 'Bob', content: 'Inline preview' }]
                    }],
                    nextCursor: '',
                    totalCount: 1,
                    supportsLatest: true
                  };
                },
                songCommentReplies: function(args) {
                  if (args.limit !== 5) {
                    throw new Error('expected reply page limit 5, got ' + args.limit);
                  }
                  if (args.cursor === 'p2') {
                    return {
                      items: [
                        { id: 'r2', author: 'Carol', content: 'Second reply' },
                        { id: 'r3', author: 'Dave', content: 'Third reply' }
                      ],
                      nextCursor: '',
                      totalCount: 3
                    };
                  }
                  return {
                    items: [
                      { id: 'r1', author: 'Bob', content: 'First reply' },
                      { id: 'r2', author: 'Carol', content: 'Second reply' }
                    ],
                    nextCursor: 'p2',
                    totalCount: 3
                  };
                }
              }
            };
            """.getBytes(StandardCharsets.UTF_8);

        Map<String, String> hashes = new LinkedHashMap<>();
        hashes.put("plugin.json", hex(MessageDigest.getInstance("SHA-256").digest(manifestBytes)));
        hashes.put("main.js", hex(MessageDigest.getInstance("SHA-256").digest(scriptBytes)));
        byte[] hashesBytes = new Gson().toJson(hashes).getBytes(StandardCharsets.UTF_8);

        Path archive = temporaryFolder.getRoot().toPath().resolve("replies.qplug");
        try (OutputStream output = Files.newOutputStream(archive);
             ZipOutputStream zip = new ZipOutputStream(output)) {
            put(zip, "plugin.json", manifestBytes);
            put(zip, "main.js", scriptBytes);
            put(zip, PluginPackageVerifier.HASHES_PATH, hashesBytes);
        }
        return archive;
    }

    private interface Condition { boolean ready(); }

    private static void awaitUi(PlayerController controller, Condition condition) throws Exception {
        long deadline = System.currentTimeMillis() + 15000L;
        while (System.currentTimeMillis() < deadline) {
            controller.pump();
            if (condition.ready()) return;
            Thread.sleep(20L);
        }
        fail("timed out waiting for condition");
    }

    private static void put(ZipOutputStream zip, String name, byte[] body) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(body);
        zip.closeEntry();
    }

    private static String hex(byte[] value) {
        StringBuilder out = new StringBuilder(value.length * 2);
        for (byte item : value) out.append(String.format(Locale.ROOT, "%02x", item & 0xff));
        return out.toString();
    }

    private static final class SilentAudioBackend implements AudioBackend {
        @Override public void play(String source, long startMs) { }
        @Override public void pause() { }
        @Override public void resume() { }
        @Override public boolean isPlaying() { return false; }
        @Override public void seek(long ms) { }
        @Override public long position() { return 0L; }
        @Override public long duration() { return 120_000L; }
        @Override public void setVolume(float volume) { }
        @Override public void setOnComplete(Runnable callback) { }
        @Override public void setOnStarted(Runnable callback) { }
        @Override public void release() { }
    }
}
