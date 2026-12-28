package dev.t1m3.qplayer.bridge;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import dev.t1m3.qplayer.audio.AudioBackend;
import dev.t1m3.qplayer.media.Playlist;
import dev.t1m3.qplayer.netease.NeteaseClient;
import dev.t1m3.qplayer.plugin.PluginCatalogService;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
    public void offersAllInstalledUpdatesAndContinuesTheBatchAfterDownloadFailure() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        PlayerController controller = null;
        try {
            Path base = temporaryFolder.newFolder("plugin-update-batch").toPath();
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            Map<String, String> versions = new java.util.concurrent.ConcurrentHashMap<>(Map.of(
                    "fixture", "1.0.1", "second", "1.0.1", "uninstalled", "1.0.1"));
            List<PluginCatalogService.Source> sources = versions.keySet().stream().sorted()
                    .map(id -> new PluginCatalogService.Source(id, id, "Fixture", "fixture/" + id, "invalid"))
                    .toList();
            PluginCatalogService catalog = new PluginCatalogService(new PluginPackageVerifier(), sources,
                    (url, limit) -> {
                        String id = url.split("/fixture/")[1].split("/")[0];
                        return new Gson().toJson(Map.of(
                                "tag_name", "v" + versions.get(id),
                                "assets", List.of(Map.of("name", id + ".qplug",
                                        "browser_download_url", "https://example.invalid/" + id + ".qplug"))))
                                .getBytes(StandardCharsets.UTF_8);
                    });
            PlayerController active = new PlayerController(
                    new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE, catalog);
            controller = active;
            install(active, packageFile("first-batch.qplug", "1.0.0", "First"), "1.0.0");
            install(active, packageFile("second-batch.qplug", "1.0.0", "Second", manifest -> {
                manifest.id = "second";
                manifest.name = "Second";
            }, "", ""), "1.0.0");

            refreshCatalog(active);
            assertEquals(List.of("fixture", "second"), active.pluginUpdateOffers.peek().stream()
                    .map(PlayerController.PluginUpdateOffer::id).toList());
            active.respondToPluginUpdates(Map.of("fixture", "1.0.1", "second", "1.0.1"), false);
            refreshCatalog(active);
            assertTrue(active.pluginUpdateOffers.peek().isEmpty());

            versions.put("fixture", "1.0.2");
            versions.put("second", "1.0.2");
            refreshCatalog(active);
            active.respondToPluginUpdates(Map.of("fixture", "1.0.1", "second", "1.0.1"), true);
            assertEquals(2, active.pluginUpdateOffers.peek().size());

            synchronized (ControllerLock.MONITOR) { active.updatePromptPending.set(true); }
            active.respondToPluginUpdates(Map.of("fixture", "1.0.2", "second", "1.0.2"), true);
            assertFalse(active.pluginInstallBusy.peek());
            assertTrue(active.pendingPluginId.peek().isEmpty());
            active.appUpdatePromptClosed();
            assertTrue(active.pluginInstallBusy.peek());
            awaitUi(active, () -> !active.pluginInstallBusy.peek()
                    && active.toast.peek().contains("second:"));
            assertTrue(active.pendingPluginId.peek().isEmpty());
            assertTrue(active.pluginUpdateOffers.peek().isEmpty());
            assertEquals(2, active.pluginCatalogEntries.peek().stream().filter(entry -> entry.updateAvailable).count());
        } finally {
            if (controller != null) lifecycle.close(controller);
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    private static void refreshCatalog(PlayerController controller) throws Exception {
        controller.refreshPluginCatalog();
        awaitUi(controller, () -> !controller.pluginCatalogLoading.peek());
    }

    @Test
    public void cachedHomeStillShowsPlaylistsIfOtherListsAreNullAndProviderFails() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        PlayerController controller = null;
        try {
            Path base = temporaryFolder.newFolder("partial-home-cache").toPath();
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            Path cache = AppDirs.indexFile("home-cache.json");
            Files.createDirectories(cache.getParent());
            Files.writeString(cache, """
                    {"version":"v1","provider":"fixture","home":{"sections":null,"songs":null,
                      "playlists":[{"id":"fixture:playlist:p1","name":"Offline playlist"}]}}
                    """);
            controller = new PlayerController(
                    new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            install(controller, packageFile("offline.qplug", "1.0.0", null), "1.0.0");

            assertEquals("Offline playlist", awaitPlaylistName(controller, "Offline playlist"));
            assertEquals(List.of(), controller.sourceRecommendations.peek());
            assertEquals(List.of(), controller.sourceHomeSections.peek());
        } finally {
            if (controller != null) lifecycle.close(controller);
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    @Test
    public void singleSongDownloadSavesAudioAndLyrics() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        Path base = temporaryFolder.newFolder("download-profile").toPath();
        Path firstFolder = base.resolve("Music/QPlayer");
        AtomicInteger transfers = new AtomicInteger();
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        PlayerController controller = null;
        try {
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            PlayerController active = new PlayerController(new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            controller = active;
            byte[] audio = "test audio".getBytes(StandardCharsets.UTF_8);
            http.createContext("/song.mp3", exchange -> {
                transfers.incrementAndGet();
                try {
                    exchange.sendResponseHeaders(200, audio.length);
                    exchange.getResponseBody().write(audio);
                } finally {
                    exchange.close();
                }
            });
            http.start();
            active.setSongSave(() -> CompletableFuture.completedFuture(
                    SongDownload.folder(firstFolder, file -> {})));
            String url = "http://127.0.0.1:" + http.getAddress().getPort() + "/song.mp3";
            install(active, packageFile("download.qplug", "1.0.0", "Songs", manifest -> {
                manifest.capabilities.addAll(List.of("resolveStream", "lyrics", "albumDetails"));
                manifest.permissions = List.of("network", "clearTextNetwork", "localNetwork");
                manifest.networkDomains = List.of("127.0.0.1");
            }, "", """
                resolveStream: function(args) {
                  return { url: '%s', mimeType: 'audio/mpeg' };
                },
                lyrics: function() {
                  return { assets: [{ format: 'lrc', text: '[00:01.00]Test lyrics' }] };
                },
                albumDetails: function() {
                  return { id: '1', name: 'Fixture Album', songs: [{id:'1', title:'First'}] };
                }
                """.formatted(url)), "1.0.0");
            active.openMediaAlbum("fixture:album:1");
            awaitUi(active, () -> active.sourceAlbumTracks.peek().size() == 1);
            assertTrue(await(active, active.downloadMediaSongAtQuality("fixture:song:1", "standard")));
            assertEquals(1, transfers.get());
            assertEquals("test audio", Files.readString(firstFolder.resolve("First.mp3")));
            assertEquals("[00:01.00]Test lyrics", Files.readString(firstFolder.resolve("First.lrc")));
            awaitUi(active, () -> active.downloadQueueTotal.peek() == 0);
        } finally {
            http.stop(0);
            if (controller != null) lifecycle.close(controller);
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    /** One failing song must not stop the rest of a multi-select download. */
    @Test
    public void batchDownloadContinuesPastAFailedSongAndHonoursTheLyricsOption() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        Path base = temporaryFolder.newFolder("batch-profile").toPath();
        Path folder = base.resolve("Music/QPlayer");
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        PlayerController controller = null;
        try {
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            PlayerController active = new PlayerController(new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            controller = active;
            http.createContext("/", exchange -> {
                byte[] body = exchange.getRequestURI().getPath().getBytes(StandardCharsets.UTF_8);
                try {
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                } finally {
                    exchange.close();
                }
            });
            http.start();
            active.setSongSave(() -> CompletableFuture.completedFuture(
                    SongDownload.folder(folder, file -> {})));
            String root = "http://127.0.0.1:" + http.getAddress().getPort() + "/";
            install(active, packageFile("batch.qplug", "1.0.0", "Songs", manifest -> {
                manifest.capabilities.addAll(List.of("resolveStream", "lyrics", "albumDetails"));
                manifest.permissions = List.of("network", "clearTextNetwork", "localNetwork");
                manifest.networkDomains = List.of("127.0.0.1");
            }, "", """
                resolveStream: function(args) {
                  if (args.id === '2') throw new Error('no copyright');
                  return { url: '%s' + args.id + '.mp3', mimeType: 'audio/mpeg' };
                },
                lyrics: function() {
                  return { assets: [{ format: 'lrc', text: '[00:01.00]Lyrics' }] };
                },
                albumDetails: function() {
                  return { id: '1', name: 'Album', songs: [
                    {id:'1', title:'One'}, {id:'2', title:'Two'}, {id:'3', title:'Three'}] };
                }
                """.formatted(root)), "1.0.0");
            active.openMediaAlbum("fixture:album:1");
            awaitUi(active, () -> active.sourceAlbumTracks.peek().size() == 3);

            active.setDownloadLyricsEnabled(false);
            active.requestDownloadQualityMany("fixture:song:1\nfixture:song:2\nfixture:song:3\nlocal:/x.mp3");
            assertEquals(Integer.valueOf(3), active.downloadQualityCount.peek());
            assertTrue(active.downloadQualityOpen.peek());
            active.confirmDownloadQuality("exhigh");
            assertEquals(Integer.valueOf(3), active.downloadQueueTotal.peek());

            awaitUi(active, () -> active.downloadQueueTotal.peek() == 0);
            assertEquals("/1.mp3", Files.readString(folder.resolve("One.mp3")));
            assertFalse("the failed song leaves no file", Files.exists(folder.resolve("Two.mp3")));
            assertEquals("the song after the failure still downloads",
                    "/3.mp3", Files.readString(folder.resolve("Three.mp3")));
            assertFalse("lyrics are skipped when the option is off", Files.exists(folder.resolve("One.lrc")));
        } finally {
            http.stop(0);
            if (controller != null) lifecycle.close(controller);
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    /** Cancelling drops the waiting songs and leaves the queue idle. */
    @Test
    public void cancellingTheQueueDropsWaitingSongs() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        Path base = temporaryFolder.newFolder("cancel-profile").toPath();
        Path folder = base.resolve("Music/QPlayer");
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        PlayerController controller = null;
        try {
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            PlayerController active = new PlayerController(new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            controller = active;
            http.createContext("/", exchange -> {
                try {
                    release.await(10, TimeUnit.SECONDS);
                    byte[] body = "x".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    exchange.close();
                }
            });
            http.start();
            active.setSongSave(() -> CompletableFuture.completedFuture(
                    SongDownload.folder(folder, file -> {})));
            String root = "http://127.0.0.1:" + http.getAddress().getPort() + "/";
            install(active, packageFile("cancel.qplug", "1.0.0", "Songs", manifest -> {
                manifest.capabilities.addAll(List.of("resolveStream"));
                manifest.permissions = List.of("network", "clearTextNetwork", "localNetwork");
                manifest.networkDomains = List.of("127.0.0.1");
            }, "", """
                resolveStream: function(args) {
                  return { url: '%s' + args.id + '.mp3', mimeType: 'audio/mpeg' };
                }
                """.formatted(root)), "1.0.0");

            active.requestDownloadQualityMany("fixture:song:1\nfixture:song:2\nfixture:song:3");
            active.confirmDownloadQuality("standard");
            awaitUi(active, () -> active.downloadQueuePending.peek() == 2);
            active.cancelDownloads();
            assertEquals(Integer.valueOf(0), active.downloadQueueTotal.peek());
            assertEquals(Integer.valueOf(0), active.downloadQueuePending.peek());
            release.countDown();
            // The in-flight transfer may still land on disk, but nothing else starts.
            Thread.sleep(500L);
            awaitUi(active, () -> true);
            assertEquals(Integer.valueOf(0), active.downloadQueueTotal.peek());
            assertFalse(Files.exists(folder.resolve("2.mp3")));
            assertFalse(Files.exists(folder.resolve("3.mp3")));
        } finally {
            release.countDown();
            http.stop(0);
            if (controller != null) lifecycle.close(controller);
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    /** A helper without a home feed that became primary must not leave the home page blank. */
    @Test
    public void homeFallsBackToASourceWithAHomeFeedWhenThePrimaryHasNone() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        PlayerController controller = null;
        try {
            Path base = temporaryFolder.newFolder("home-fallback").toPath();
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            controller = new PlayerController(
                    new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            // Installed first, so it becomes primary; it has no home capability.
            install(controller, packageFile("helper.qplug", "1.0.0", null, manifest -> {
                manifest.id = "helper";
                manifest.capabilities.clear();
                manifest.capabilities.add("lyrics");
            }, "", "lyrics: function() { return { assets: [] }; }"), "1.0.0");
            // A distinct version: install() waits for the pending version to change.
            install(controller, packageFile("source.qplug", "2.0.0", "Fallback home"), "2.0.0");
            assertEquals("helper", controller.primarySourcePlugin.peek());
            controller.loadHome();
            assertEquals("Fallback home", awaitPlaylistName(controller, "Fallback home"));
        } finally {
            if (controller != null) lifecycle.close(controller);
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    /** Download completion is posted to the UI queue, so a test must pump while waiting. */
    private static boolean await(PlayerController controller, CompletableFuture<Boolean> future)
            throws Exception {
        long deadline = System.currentTimeMillis() + 10000L;
        while (System.currentTimeMillis() < deadline) {
            controller.pump();
            if (future.isDone()) return future.get();
            Thread.sleep(20L);
        }
        fail("timed out waiting for the download");
        return false;
    }

    @Test
    public void savedAlbumsRetryPaginationAndRefreshAfterCollectAndRemove() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        PlayerController controller = null;
        try {
            Path base = temporaryFolder.newFolder("saved-albums").toPath();
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());
            PlayerController active = new PlayerController(new SilentAudioBackend(), track -> { }, NeteaseClient.INSTANCE);
            controller = active;
            install(active, packageFile("albums.qplug", "1.0.0", "Albums", manifest ->
                    manifest.capabilities.addAll(List.of("account", "albumDetails", "savedAlbums",
                            "albumSubscription", "albumSubscribe")), """
                    var saved = true;
                    var failPage = true;
                    var failRemove = true;
                    var a = {id:'a', name:'First Album'};
                    var b = {id:'b', name:'Second Album'};
                    """, """
                    account: function() { return { id:'account', loggedIn:true }; },
                    albumDetails: function(args) { return args.id === 'a' ? a : b; },
                    savedAlbums: function(args) {
                      if (args.cursor === '') return saved ? {items:[a], nextCursor:'page-2'} : {items:[b], nextCursor:''};
                      if (args.cursor !== 'page-2') throw new Error('wrong cursor');
                      if (failPage) { failPage = false; throw new Error('temporary page failure'); }
                      return {items:[a,b], nextCursor:''};
                    },
                    albumSubscription: function(args) {
                      if (args.id !== 'a') throw new Error('not a native album id');
                      if (args.operation === 'status') return saved;
                      if (args.operation !== 'unsubscribe') throw new Error('wrong mutation');
                      if (failRemove) { failRemove = false; return false; }
                      saved = false;
                      return true;
                    },
                    albumSubscribe: function(args) {
                      if (args.id !== 'a') throw new Error('not a native album id');
                      saved = true;
                      return true;
                    }
                    """), "1.0.0");
            awaitUi(active, () -> active.providerLoggedIn("fixture") && "fixture".equals(active.savedAlbumsProviderId.peek()));
            active.loadSavedAlbums(false);
            awaitUi(active, () -> !active.savedAlbumsLoading.peek());
            assertEquals(List.of("fixture:album:a"), albumIds(active));
            assertTrue(active.savedAlbumsHasMore.peek());

            active.loadSavedAlbums(true);
            awaitUi(active, () -> active.savedAlbumsFailed.peek());
            assertEquals(List.of("fixture:album:a"), albumIds(active));
            assertTrue(active.savedAlbumsHasMore.peek());
            active.loadSavedAlbums(true);
            awaitUi(active, () -> !active.savedAlbumsLoading.peek());
            assertEquals(List.of("fixture:album:a", "fixture:album:b"), albumIds(active));
            assertFalse(active.savedAlbumsHasMore.peek());

            active.openMediaAlbum("fixture:album:a");
            awaitUi(active, active::canToggleOpenAlbumSubscription);
            assertTrue(active.albumSubscribed.peek());
            active.toggleOpenAlbumSubscription();
            awaitUi(active, active::canToggleOpenAlbumSubscription);
            assertTrue(active.albumSubscribed.peek()); // A rejected mutation leaves the saved state unchanged.
            assertEquals(List.of("fixture:album:a", "fixture:album:b"), albumIds(active));

            active.toggleOpenAlbumSubscription();
            awaitUi(active, () -> !active.albumSubscribed.peek() && albumIds(active).equals(List.of("fixture:album:b")));
            assertFalse(active.savedAlbumsHasMore.peek());
            active.toggleOpenAlbumSubscription();
            awaitUi(active, () -> active.albumSubscribed.peek() && albumIds(active).equals(List.of("fixture:album:a")));
            assertTrue(active.savedAlbumsHasMore.peek());
        } finally {
            if (controller != null) lifecycle.close(controller);
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    private static List<String> albumIds(PlayerController controller) {
        return controller.savedAlbums.peek().stream().map(album -> album.id).toList();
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
        return packageFile(name, version, playlistName, manifest -> {}, "", "");
    }

    private Path packageFile(String name, String version, String playlistName,
            Consumer<PluginManifest> configure, String scriptTop, String extraHandlers) throws Exception {
        PluginManifest manifest = new PluginManifest();
        manifest.schemaVersion = 1;
        manifest.id = "fixture";
        manifest.name = "Fixture";
        manifest.version = version;
        manifest.apiVersion = "1.0";
        manifest.capabilities.add("home");
        configure.accept(manifest);
        byte[] manifestBytes = new Gson().toJson(manifest).getBytes(StandardCharsets.UTF_8);
        String home = playlistName == null ? "throw new Error('offline');"
                : "return { songs: [], sections: [], playlists: [ { id: 'p1', name: '" + playlistName + "' } ] };";
        String extras = extraHandlers.isBlank() ? "" : "," + extraHandlers;
        byte[] scriptBytes = (scriptTop + "module.exports = { handlers: { home: function() { "
                + home + " }" + extras + " } };\n").getBytes(StandardCharsets.UTF_8);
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
