package dev.t1m3.qplayer.bridge;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import dev.t1m3.qplayer.audio.AudioBackend;
import dev.t1m3.qplayer.media.Playlist;
import dev.t1m3.qplayer.netease.NeteaseClient;
import dev.t1m3.qplayer.plugin.PluginManifest;
import dev.t1m3.qplayer.plugin.PluginPackageVerifier;
import dev.t1m3.qplayer.store.AppDirs;
import dev.t1m3.qplayer.store.SongDownload;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Installing a newer build of the already-primary source must republish home
 *  content without an app restart (issue #34). */
public class PluginUpdateHomeRefreshTest {

    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    @Rule public final ControllerTestLifecycle lifecycle = new ControllerTestLifecycle();

    @Test
    public void updatingThePrimarySourceRepublishesHome() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        PlayerController controller = null;
        try {
            Path base = temporaryFolder.newFolder("plugin-update-home").toPath();
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            controller = new PlayerController(
                    new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);

            install(controller, packageFile("fixture-1.qplug", "1.0.0", "V1"), "1.0.0");
            assertEquals("first install publishes home", "V1", awaitPlaylistName(controller, "V1"));

            install(controller, packageFile("fixture-2.qplug", "1.0.1", "V2"), "1.0.1");
            assertEquals("update republishes home without restart",
                    "V2", awaitPlaylistName(controller, "V2"));
        } finally {
            if (controller != null) lifecycle.close(controller);
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    @Test
    public void singleAndAlbumDownloadsShareNamesAndSkipDuplicatesBeforeTransfer() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] audio = "test audio".getBytes(StandardCharsets.UTF_8);
        AtomicInteger httpRequests = new AtomicInteger();
        http.createContext("/song.mp3", exchange -> {
            httpRequests.incrementAndGet();
            try {
                exchange.sendResponseHeaders(200, audio.length);
                exchange.getResponseBody().write(audio);
            } finally {
                exchange.close();
            }
        });
        http.start();
        PlayerController controller = null;
        try {
            Path base = temporaryFolder.newFolder("download-profile").toPath();
            AppDirs.setBase(base.toString());
            controller = new PlayerController(new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            Path destination = base.resolve("Music").resolve("QPlayer");
            controller.setSongSave((name, mime, writer) -> SongDownload.saveToFolder(destination, name, writer));
            String url = "http://127.0.0.1:" + http.getAddress().getPort() + "/song.mp3";
            install(controller, packageFile("download.qplug", "1.0.0", "Songs", url), "1.0.0");
            PlayerController active = controller;
            active.openMediaAlbum("fixture:album:1");
            awaitUi(active, () -> active.sourceAlbumTracks.peek().size() == 2);

            assertTrue(controller.downloadMediaSongAtQuality("fixture:song:1", "standard")
                    .get(10, TimeUnit.SECONDS));
            assertEquals("test audio", Files.readString(destination.resolve("First.mp3")));
            assertEquals("[00:01.00]Test lyrics", Files.readString(destination.resolve("First.lrc")));
            active.downloadOpenAlbum();
            awaitUi(active, () -> !active.albumDownloadBusy.peek());
            assertEquals("test audio", Files.readString(destination.resolve("Second.mp3")));
            assertEquals("[00:01.00]Test lyrics", Files.readString(destination.resolve("Second.lrc")));
            assertTrue(controller.downloadMediaSongAtQuality("fixture:song:1", "standard")
                    .get(10, TimeUnit.SECONDS));
            assertEquals("duplicates should be skipped before transferring audio", 2, httpRequests.get());
            try (var downloaded = Files.list(destination)) {
                assertEquals(4, downloaded.count());
            }
        } finally {
            http.stop(0);
            if (controller != null) lifecycle.close(controller);
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    @Test
    public void retirementCancelsQueuedEnableAndWaitsForRunningWorkerCleanup() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        PlayerController controller = null;
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService observer = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            Path base = temporaryFolder.newFolder("plugin-retirement").toPath();
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            controller = new PlayerController(new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            install(controller, packageFile("retirement.qplug", "1.0.0", "retiring"), "1.0.0");
            java.lang.reflect.Field managerField = PlayerController.class.getDeclaredField("pluginManager");
            managerField.setAccessible(true);
            dev.t1m3.qplayer.plugin.PluginManager manager =
                    (dev.t1m3.qplayer.plugin.PluginManager) managerField.get(controller);
            controller.setSourcePluginEnabled("fixture", false);
            awaitUi(controller, () -> !manager.isEnabled("fixture"));
            java.lang.reflect.Field workerField = PlayerController.class.getDeclaredField("worker");
            workerField.setAccessible(true);
            java.util.concurrent.ExecutorService worker =
                    (java.util.concurrent.ExecutorService) workerField.get(controller);
            java.util.concurrent.CountDownLatch blocked = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch interrupted = new java.util.concurrent.CountDownLatch(1);
            worker.submit(() -> {
                blocked.countDown();
                try { release.await(); }
                catch (InterruptedException error) {
                    interrupted.countDown();
                    try { release.await(); }
                    catch (InterruptedException second) { Thread.currentThread().interrupt(); }
                }
            });
            org.junit.Assert.assertTrue(blocked.await(3, java.util.concurrent.TimeUnit.SECONDS));
            controller.setSourcePluginEnabled("fixture", true);
            java.util.concurrent.CompletableFuture<Void> retired = controller.shutdownAsync();
            org.junit.Assert.assertTrue(interrupted.await(3, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.Assert.assertFalse(retired.isDone());
            org.junit.Assert.assertTrue(observer.submit(() -> {
                synchronized (ControllerLock.MONITOR) { return true; }
            }).get(3, java.util.concurrent.TimeUnit.SECONDS));
            release.countDown();
            retired.get(10, java.util.concurrent.TimeUnit.SECONDS);
            org.junit.Assert.assertTrue(worker.isTerminated());
            org.junit.Assert.assertFalse("the queued enable cannot revive a retired runtime", manager.isEnabled("fixture"));
            java.lang.reflect.Field ioField = PlayerController.class.getDeclaredField("ioWorker");
            ioField.setAccessible(true);
            org.junit.Assert.assertTrue(((java.util.concurrent.ExecutorService) ioField.get(controller)).isTerminated());
        } finally {
            release.countDown();
            if (controller != null) lifecycle.close(controller);
            observer.shutdownNow();
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    private static String awaitPlaylistName(PlayerController controller, String expected)
            throws Exception {
        long deadline = System.currentTimeMillis() + 10000L;
        String seen = "<none>";
        while (System.currentTimeMillis() < deadline) {
            controller.pump();
            List<Playlist> published = controller.sourceRecommendPlaylists.peek();
            if (published != null && !published.isEmpty()) {
                seen = published.get(0).name;
                if (expected.equals(seen)) return seen;
            }
            Thread.sleep(20L);
        }
        return seen;
    }

    /** Drive the real QML-facing install path: inspect, then confirm. */
    private static void install(PlayerController controller, Path archive, String version)
            throws Exception {
        controller.inspectPluginPackage(archive.toString());
        awaitUi(controller, () -> version.equals(controller.pendingPluginVersion.peek()));
        controller.confirmPendingPluginInstall();
        // confirm flips the busy flag off on the ui queue once the swap is done.
        awaitUi(controller, () -> Boolean.FALSE.equals(controller.pluginInstallBusy.peek()));
    }

    private interface Condition { boolean ready(); }

    private static void awaitUi(PlayerController controller, Condition condition) throws Exception {
        long deadline = System.currentTimeMillis() + 15000L;
        while (System.currentTimeMillis() < deadline) {
            controller.pump();
            if (condition.ready()) return;
            Thread.sleep(20L);
        }
        fail("timed out waiting for the install step");
    }

    private Path packageFile(String name, String version, String playlistName) throws Exception {
        return packageFile(name, version, playlistName, null);
    }

    private Path packageFile(String name, String version, String playlistName, String streamUrl) throws Exception {
        PluginManifest manifest = new PluginManifest();
        manifest.schemaVersion = 1;
        manifest.id = "fixture";
        manifest.name = "Fixture";
        manifest.version = version;
        manifest.apiVersion = "1.0";
        manifest.capabilities.add("home");
        String extraHandlers = "";
        if (streamUrl != null) {
            manifest.capabilities.addAll(List.of("resolveStream", "lyrics", "albumDetails"));
            manifest.permissions = List.of("network", "clearTextNetwork", "localNetwork");
            manifest.networkDomains = List.of("127.0.0.1");
            extraHandlers = ", resolveStream: function() { return { url: '" + streamUrl + "', mimeType: 'audio/mpeg' }; },"
                    + " lyrics: function() { return { assets: [ { format: 'lrc', text: '[00:01.00]Test lyrics' } ] }; },"
                    + " albumDetails: function() { return { id: '1', name: 'Fixture Album',"
                    + " songs: [{id: '1', title: 'First'}, {id: '2', title: 'Second'}] }; }";
        }
        byte[] manifestBytes = new Gson().toJson(manifest).getBytes(StandardCharsets.UTF_8);
        byte[] scriptBytes = ("module.exports = { handlers: {\n"
                + " home: function() { return { songs: [], sections: [],"
                + " playlists: [ { id: 'p1', name: '" + playlistName + "' } ] }; }\n"
                + extraHandlers
                + "} };\n").getBytes(StandardCharsets.UTF_8);
        Map<String, String> hashes = new LinkedHashMap<>();
        hashes.put("plugin.json", hex(MessageDigest.getInstance("SHA-256").digest(manifestBytes)));
        hashes.put("main.js", hex(MessageDigest.getInstance("SHA-256").digest(scriptBytes)));
        byte[] hashesBytes = new Gson().toJson(hashes).getBytes(StandardCharsets.UTF_8);

        Path archive = temporaryFolder.getRoot().toPath().resolve(name);
        try (OutputStream output = Files.newOutputStream(archive);
             ZipOutputStream zip = new ZipOutputStream(output)) {
            put(zip, "plugin.json", manifestBytes);
            put(zip, "main.js", scriptBytes);
            put(zip, PluginPackageVerifier.HASHES_PATH, hashesBytes);
        }
        return archive;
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
        @Override public long duration() { return 0L; }
        @Override public void setVolume(float volume) { }
        @Override public void setOnComplete(Runnable callback) { }
        @Override public void setOnStarted(Runnable callback) { }
        @Override public void release() { }
    }
}
