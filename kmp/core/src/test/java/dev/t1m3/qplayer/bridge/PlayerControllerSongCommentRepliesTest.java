package dev.t1m3.qplayer.bridge;

import com.google.gson.Gson;
import dev.t1m3.qplayer.audio.AudioBackend;
import dev.t1m3.qplayer.media.SongComment;
import dev.t1m3.qplayer.netease.NeteaseClient;
import dev.t1m3.qplayer.plugin.PluginManifest;
import dev.t1m3.qplayer.plugin.PluginPackageVerifier;
import dev.t1m3.qplayer.store.AppDirs;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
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
        withController("comment-replies", active -> {
            installPlugin(active, buildRepliesPluginArchive("replies", 0, List.of("127.0.0.1"), true));
            startTrack(active, "replies:album:1");

            active.setSongCommentsPanelOpen(true);
            awaitUi(active, () -> active.songComments.peek().size() == 1);

            SongComment parent = active.songComments.peek().get(0);
            assertEquals("c1", parent.id);
            assertEquals(3L, parent.replyCount);
            assertEquals(1, parent.replies.size());
            assertEquals("Inline preview", parent.replies.get(0).content);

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

            // Clearing queue resets reply state and capability.
            active.clearQueue();
            awaitUi(active, () -> active.currentMediaId.peek().isEmpty());
            assertTrue(active.songCommentReplies.peek().isEmpty());
            assertFalse(Boolean.TRUE.equals(active.songCommentRepliesSupported.peek()));
        });
    }

    @Test
    public void topLevelLoadMoreDoesNotInvalidateOrStuckInFlightReplyRequest() throws Exception {
        CountDownLatch replyEntered = new CountDownLatch(1);
        CountDownLatch releaseReply = new CountDownLatch(1);
        try (TestHttpServer server = new TestHttpServer((path, out) -> {
            if ("/reply-gate".equals(path)) {
                replyEntered.countDown();
                try {
                    releaseReply.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                writeHttp(out, 200, "application/json", "{\"ok\":true}");
                return;
            }
            writeHttp(out, 404, "text/plain", "not found");
        })) {
            withController("comment-replies-paging", active -> {
                try {
                    installPlugin(active, buildRepliesPluginArchive("replies", server.port(), List.of("127.0.0.1"), true));
                    startTrack(active, "replies:album:1");

                    active.setSongCommentsPanelOpen(true);
                    awaitUi(active, () -> active.songComments.peek().size() == 1
                            && Boolean.TRUE.equals(active.songCommentsHasMore.peek()));

                    // Start reply fetch and wait until it is genuinely in flight.
                    active.loadSongCommentReplies("c1", false);
                    assertTrue("reply request did not reach HTTP gate", replyEntered.await(10, TimeUnit.SECONDS));
                    PlayerController.SongCommentRepliesBucket loadingBucket = active.songCommentReplies.peek().get("c1");
                    assertNotNull(loadingBucket);
                    assertTrue(loadingBucket.loading);

                    // Paginate top-level comments while the reply request is still in flight.
                    active.loadMoreSongComments();
                    awaitUi(active, () -> active.songComments.peek().size() == 2
                            && !Boolean.TRUE.equals(active.songCommentsLoadingMore.peek()));

                    // Release the in-flight reply request: it must complete and clear loading.
                    releaseReply.countDown();
                    awaitUi(active, () -> {
                        PlayerController.SongCommentRepliesBucket b = active.songCommentReplies.peek().get("c1");
                        return b != null && !b.loading;
                    });

                    PlayerController.SongCommentRepliesBucket done = active.songCommentReplies.peek().get("c1");
                    assertNotNull(done);
                    assertFalse(done.loading);
                    assertEquals("", done.error);
                    assertEquals(2, done.items.size());
                    assertEquals("r1", done.items.get(0).id);
                    assertEquals("r2", done.items.get(1).id);
                } finally {
                    releaseReply.countDown();
                }
            });
        }
    }

    @Test
    public void topLevelReloadResetsRepliesAndDropsLateReplyWithoutStuckLoading() throws Exception {
        CountDownLatch replyEntered = new CountDownLatch(1);
        CountDownLatch releaseReply = new CountDownLatch(1);
        try (TestHttpServer server = new TestHttpServer((path, out) -> {
            if ("/reply-gate".equals(path)) {
                replyEntered.countDown();
                try {
                    releaseReply.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                writeHttp(out, 200, "application/json", "{\"ok\":true}");
                return;
            }
            writeHttp(out, 404, "text/plain", "not found");
        })) {
            withController("comment-replies-reload", active -> {
                try {
                    installPlugin(active, buildRepliesPluginArchive("replies", server.port(), List.of("127.0.0.1"), true));
                    startTrack(active, "replies:album:1");

                    active.setSongCommentsPanelOpen(true);
                    awaitUi(active, () -> active.songComments.peek().size() == 1);

                    active.loadSongCommentReplies("c1", false);
                    assertTrue(replyEntered.await(10, TimeUnit.SECONDS));

                    // Full top-level reload resets the reply session cleanly.
                    active.reloadSongComments();
                    awaitUi(active, () -> !Boolean.TRUE.equals(active.songCommentsLoading.peek())
                            && active.songComments.peek().size() == 1);
                    assertTrue(active.songCommentReplies.peek().isEmpty());

                    // Releasing the stale pre-reload reply request must not re-populate or stick any bucket.
                    releaseReply.countDown();
                    Thread.sleep(150L);
                    active.pump();
                    assertTrue(active.songCommentReplies.peek().isEmpty());
                } finally {
                    releaseReply.countDown();
                }
            });
        }
    }

    @Test
    public void fetchSongCommentAvatarEnforcesOwningProviderResourceBoundary() throws Exception {
        byte[] avatarPayload = "PNG-AVATAR-BYTES".getBytes(StandardCharsets.UTF_8);
        AtomicInteger avatarHits = new AtomicInteger();
        try (TestHttpServer server = new TestHttpServer((path, out) -> {
            if ("/avatar.png".equals(path)) {
                avatarHits.incrementAndGet();
                writeHttp(out, 200, "image/png", avatarPayload);
            } else if ("/redirect-evil.png".equals(path)) {
                String response = "HTTP/1.1 302 Found\r\n"
                        + "Location: https://evil.example.com/avatar.png\r\n"
                        + "Content-Length: 0\r\n"
                        + "Connection: close\r\n\r\n";
                out.write(response.getBytes(StandardCharsets.US_ASCII));
                out.flush();
            } else {
                writeHttp(out, 404, "text/plain", "not found");
            }
        })) {
            withController("comment-replies-avatar", active -> {
                installPlugin(active, buildRepliesPluginArchive("replies", 0, List.of("127.0.0.1"), true));
                installPlugin(active, buildRepliesPluginArchive("other", 0, List.of("other.example.com"), false));

                String allowedUrl = "http://127.0.0.1:" + server.port() + "/avatar.png";
                String redirectEvilUrl = "http://127.0.0.1:" + server.port() + "/redirect-evil.png";

                // 1. Owning provider's allowed URL resolves to a cached local file with exact bytes.
                String cachedPath = active.fetchSongCommentAvatar("replies:song:1", allowedUrl)
                        .get(10, TimeUnit.SECONDS);
                assertFalse("expected local cache path for allowed provider avatar", cachedPath.isEmpty());
                assertArrayEquals(avatarPayload, Files.readAllBytes(Path.of(cachedPath)));
                assertEquals(1, avatarHits.get());

                // Second call for the same provider hits disk cache without re-fetching over HTTP.
                String cachedAgain = active.fetchSongCommentAvatar("replies:song:1", allowedUrl)
                        .get(10, TimeUnit.SECONDS);
                assertEquals(cachedPath, cachedAgain);
                assertEquals(1, avatarHits.get());

                // 2. A different provider without 127.0.0.1 in its grant is rejected and cannot
                // reuse the first provider's cached file.
                String crossProvider = active.fetchSongCommentAvatar("other:song:1", allowedUrl)
                        .get(10, TimeUnit.SECONDS);
                assertEquals("", crossProvider);
                assertEquals(1, avatarHits.get());

                // 3. A redirect hop to an unauthorized host is blocked by CorePluginHostApi.
                String redirected = active.fetchSongCommentAvatar("replies:song:1", redirectEvilUrl)
                        .get(10, TimeUnit.SECONDS);
                assertEquals("", redirected);

                // 4. Avatar validation and cache lookup must never acquire ControllerLock.MONITOR
                // (preventing controller-wide UI stalls during slow/failing DNS lookups).
                synchronized (ControllerLock.MONITOR) {
                    String allowedUnderLock = active.fetchSongCommentAvatar("replies:song:1", allowedUrl)
                            .get(5, TimeUnit.SECONDS);
                    assertEquals(cachedPath, allowedUnderLock);
                    String deniedUnderLock = active.fetchSongCommentAvatar("other:song:1", allowedUrl)
                            .get(5, TimeUnit.SECONDS);
                    assertEquals("", deniedUnderLock);
                }
            });
        }
    }

    private interface ControllerBlock {
        void run(PlayerController controller) throws Exception;
    }

    private void withController(String folderName, ControllerBlock block) throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        PlayerController controller = null;
        try {
            Path base = temporaryFolder.newFolder(folderName).toPath();
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            controller = new PlayerController(new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            block.run(controller);
        } finally {
            if (controller != null) controller.shutdownAsync().join();
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    private static void installPlugin(PlayerController active, Path archive) throws Exception {
        active.inspectPluginPackage(archive.toString());
        awaitUi(active, () -> "1.0.0".equals(active.pendingPluginVersion.peek()));
        active.confirmPendingPluginInstall();
        awaitUi(active, () -> Boolean.FALSE.equals(active.pluginInstallBusy.peek()));
    }

    private static void startTrack(PlayerController active, String albumMediaId) throws Exception {
        active.openMediaAlbum(albumMediaId);
        awaitUi(active, () -> active.sourceAlbumTracks.peek().size() == 1);
        active.playAlbumTrack(0);
        awaitUi(active, () -> Boolean.TRUE.equals(active.songCommentsSupported.peek())
                && Boolean.TRUE.equals(active.songCommentRepliesSupported.peek()));
    }

    private Path buildRepliesPluginArchive(String pluginId, int gatePort,
                                           List<String> networkDomains, boolean localNetwork) throws Exception {
        PluginManifest manifest = new PluginManifest();
        manifest.schemaVersion = 1;
        manifest.id = pluginId;
        manifest.name = "RepliesFixture-" + pluginId;
        manifest.version = "1.0.0";
        manifest.apiVersion = "1.0";
        manifest.capabilities.addAll(List.of("home", "albumDetails", "resolveStream", "songComments", "songCommentReplies"));
        manifest.permissions = localNetwork
                ? List.of("network", "clearTextNetwork", "localNetwork")
                : List.of("network");
        manifest.networkDomains = networkDomains;
        byte[] manifestBytes = new Gson().toJson(manifest).getBytes(StandardCharsets.UTF_8);
        String gateWrap = gatePort > 0
                ? "return qplayer.call('http.request', { url: 'http://127.0.0.1:" + gatePort
                        + "/reply-gate', method: 'GET' }).then(buildResult);"
                : "return buildResult();";
        String script = """
            module.exports = {
              handlers: {
                home: function() { return { songs: [], sections: [], playlists: [] }; },
                albumDetails: function() {
                  return { id: '1', name: 'A', songs: [{ id: '1', title: 'Track', artist: 'Art', durationMs: 120000 }] };
                },
                resolveStream: function() {
                  return { url: 'http://127.0.0.1/t.mp3', mimeType: 'audio/mpeg' };
                },
                songComments: function(args) {
                  if (args.cursor === 'c_p2') {
                    return {
                      items: [{ id: 'c2', author: 'Eve', content: 'Page 2 comment' }],
                      nextCursor: '',
                      totalCount: 2,
                      supportsLatest: true
                    };
                  }
                  return {
                    items: [{
                      id: 'c1',
                      author: 'Alice',
                      content: 'Main comment',
                      replyCount: 3,
                      replies: [{ id: 'r1', author: 'Bob', content: 'Inline preview' }]
                    }],
                    nextCursor: 'c_p2',
                    totalCount: 2,
                    supportsLatest: true
                  };
                },
                songCommentReplies: function(args) {
                  if (args.limit !== 5) {
                    throw new Error('expected reply page limit 5, got ' + args.limit);
                  }
                  var buildResult = function() {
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
                  };
                  %s
                }
              }
            };
            """.formatted(gateWrap);
        byte[] scriptBytes = script.getBytes(StandardCharsets.UTF_8);

        Map<String, String> hashes = new LinkedHashMap<>();
        hashes.put("plugin.json", hex(MessageDigest.getInstance("SHA-256").digest(manifestBytes)));
        hashes.put("main.js", hex(MessageDigest.getInstance("SHA-256").digest(scriptBytes)));
        byte[] hashesBytes = new Gson().toJson(hashes).getBytes(StandardCharsets.UTF_8);

        Path archive = temporaryFolder.getRoot().toPath().resolve(pluginId + ".qplug");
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

    private static void writeHttp(OutputStream out, int code, String contentType, String body) throws Exception {
        writeHttp(out, code, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeHttp(OutputStream out, int code, String contentType, byte[] body) throws Exception {
        String header = "HTTP/1.1 " + code + " OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private interface HttpHandler {
        void handle(String path, OutputStream out) throws Exception;
    }

    private static final class TestHttpServer implements AutoCloseable {
        private final ServerSocket socket;
        private volatile boolean closed;

        TestHttpServer(HttpHandler handler) throws Exception {
            this.socket = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
            Thread accept = new Thread(() -> {
                while (!closed) {
                    try {
                        Socket client = socket.accept();
                        Thread worker = new Thread(() -> {
                            try (Socket s = client) {
                                BufferedReader reader = new BufferedReader(
                                        new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                                String line = reader.readLine();
                                if (line == null) return;
                                String[] parts = line.split(" ");
                                String path = parts.length >= 2 ? parts[1] : "/";
                                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                                    // drain request headers
                                }
                                handler.handle(path, s.getOutputStream());
                            } catch (Exception ignored) {
                            }
                        }, "test-http-worker");
                        worker.setDaemon(true);
                        worker.start();
                    } catch (Exception ignored) {
                        if (closed) break;
                    }
                }
            }, "test-http-accept");
            accept.setDaemon(true);
            accept.start();
        }

        int port() { return socket.getLocalPort(); }

        @Override
        public void close() {
            closed = true;
            try { socket.close(); } catch (Exception ignored) { }
        }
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
