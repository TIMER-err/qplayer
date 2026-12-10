package dev.t1m3.qplayer.library;

import com.google.gson.Gson;

import dev.t1m3.qplayer.bridge.QPlayerNative;
import dev.t1m3.qplayer.model.Track;
import dev.t1m3.qplayer.store.AppDirs;
import dev.t1m3.qplayer.store.StorageFiles;
import dev.t1m3.qplayer.util.Logger;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent cache of scanned LOCAL tracks so a relaunch doesn't re-open every
 * file. The slow part of a scan is the per-file tag/duration/embedded-cover/
 * lyric extraction; enumerating files (MediaStore on Android) is cheap. So we
 * key each entry on {@code filePath + size + mtime} and, on the next scan, reuse
 * the cached metadata for any file that hasn't changed — skipping the expensive
 * read entirely.
 *
 * <p>Embedded covers and embedded lyrics are extracted once and written to files
 * under the cache dir (a cover/lyric path on the {@link Track}, not bytes held in
 * memory for the whole library), so list rows can lazy-load them and large
 * libraries don't OOM.
 */
public final class LibraryCache {

    /** Bump when the extraction logic changes so stale caches (e.g. built before a
     *  cover/lyric fix) are discarded and every file is re-read once. */
    private static final int CACHE_VERSION = 3;
    private static final int BIN_MAGIC = 0x51504C42; // "QPLB"

    /** List-row thumbnail edge; comfortably covers the 48px row box at high DPI. */
    private static final int THUMB_EDGE = 256;
    /** Now-playing / lyric-view cover edge; matches the netease player art size (512). */
    private static final int PLAY_EDGE = 512;

    private final Path indexFile;
    private final Path indexBinFile;
    private final Path baseDir;
    private final Path legacyBaseDir;
    private final Path coversDir;
    private final Path lyricsDir;
    private final Gson gson = new Gson();
    private final Map<String, Resources> resources = new HashMap<>();

    /** Resource provenance is separate from audio-tag freshness. Older indexes
     *  without this state are upgraded by one full metadata/extraction pass. */
    static final class Resources {
        boolean embeddedCover;
        String coverSource;
        String embeddedLyric;
    }

    Resources resources(String filePath) { return resources.get(filePath); }
    void resources(String filePath, Resources value) { resources.put(filePath, value); }

    public LibraryCache() {
        this.legacyBaseDir = Paths.get(AppDirs.cacheBase(), "local-cache");
        this.baseDir = AppDirs.localCacheDir();
        this.indexFile = baseDir.resolve("library.json");
        this.indexBinFile = baseDir.resolve("library.qbin");
        this.coversDir = baseDir.resolve("covers");
        this.lyricsDir = baseDir.resolve("lyrics");
    }

    /** On-disk wrapper: a schema version plus the cached entries. */
    private static final class Index {
        int version;
        List<Entry> entries;
    }

    /** Serializable shape of one cached track (no in-memory cover bytes). */
    private static final class Entry {
        String filePath;
        String contentUri;
        String title;
        String artist;
        String album;
        long durationMs;
        String coverThumbPath;
        String coverLocalPath;
        String lyricFilePath;
        String translationFilePath;
        String romajiFilePath;
        long fileSize;
        long fileMtime;
        Resources resources;
    }

    /** Load the cache keyed by file path. Empty map if absent/corrupt. */
    public Map<String, Track> load() {
        Map<String, Track> out = new HashMap<>();
        resources.clear();
        if (Files.exists(indexBinFile) && loadBinaryInto(indexBinFile, out)) {
            Logger.info("LibraryCache: loaded {} cached tracks (qbin)", out.size());
            return out;
        }
        out.clear();
        resources.clear();
        if (!Files.exists(indexFile)) return out;
        try {
            String json = StorageFiles.readUtf8(indexFile);
            Index index = gson.fromJson(json, Index.class);
            if (index == null || index.version != CACHE_VERSION || index.entries == null) {
                Logger.info("LibraryCache: schema {} != {}, discarding cache",
                        index == null ? -1 : index.version, CACHE_VERSION);
                return out;
            }
            for (Entry e : index.entries) {
                if (e == null || e.filePath == null) continue;
                out.put(e.filePath, toTrack(e));
                if (e.resources != null) {
                    e.resources.embeddedLyric = remapLegacyPath(e.resources.embeddedLyric);
                    resources.put(e.filePath, e.resources);
                }
            }
            Logger.info("LibraryCache: loaded {} cached tracks (json)", out.size());
        } catch (Throwable t) {
            Logger.warn("LibraryCache: load failed: {}", t.getMessage());
        }
        return out;
    }

    /** Persist the given tracks as the new binary cache, pruning orphaned cover/lyric files. */
    public void save(List<Track> tracks) {
        try {
            saveBinary(tracks, indexBinFile);
            Files.deleteIfExists(indexFile);
            pruneOrphans(tracks);
        } catch (Throwable t) {
            Logger.warn("LibraryCache: save failed: {}", t.getMessage());
        }
    }

    /** Fast binary serialization avoiding reflection-heavy Gson overhead. */
    private void saveBinary(List<Track> tracks, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        List<Track> local = new ArrayList<>(tracks.size());
        for (Track t : tracks) {
            if (t.source == Track.Source.LOCAL && t.filePath != null) local.add(t);
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(64, local.size() * 192));
        try (DataOutputStream out = new DataOutputStream(baos)) {
            out.writeInt(BIN_MAGIC);
            out.writeInt(CACHE_VERSION);
            out.writeInt(local.size());
            for (Track t : local) {
                writeNullableStr(out, t.filePath);
                writeNullableStr(out, t.contentUri);
                writeNullableStr(out, t.title);
                writeNullableStr(out, t.artist);
                writeNullableStr(out, t.album);
                out.writeLong(t.durationMs);
                writeNullableStr(out, t.coverThumbPath);
                writeNullableStr(out, t.coverLocalPath);
                writeNullableStr(out, t.lyricFilePath);
                writeNullableStr(out, t.translationFilePath);
                writeNullableStr(out, t.romajiFilePath);
                out.writeLong(t.fileSize);
                out.writeLong(t.fileMtime);
                Resources res = resources.get(t.filePath);
                out.writeBoolean(res != null);
                if (res != null) {
                    out.writeBoolean(res.embeddedCover);
                    writeNullableStr(out, res.coverSource);
                    writeNullableStr(out, res.embeddedLyric);
                }
            }
        }
        StorageFiles.writeBytesAtomic(target, baos.toByteArray());
    }

    /** Loads binary cache written by {@link #saveBinary} into {@code out}. */
    private boolean loadBinaryInto(Path source, Map<String, Track> out) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(source), 32 * 1024))) {
            int magic = in.readInt();
            int version = in.readInt();
            if (magic != BIN_MAGIC || version != CACHE_VERSION) return false;
            int count = in.readInt();
            if (count < 0 || count > 2_000_000) return false;
            for (int i = 0; i < count; i++) {
                Track t = new Track();
                t.source = Track.Source.LOCAL;
                t.filePath = readNullableStr(in);
                t.contentUri = readNullableStr(in);
                t.title = readNullableStr(in);
                t.artist = readNullableStr(in);
                t.album = readNullableStr(in);
                t.durationMs = in.readLong();
                t.coverThumbPath = remapLegacyPath(readNullableStr(in));
                t.coverLocalPath = remapLegacyPath(readNullableStr(in));
                t.lyricFilePath = remapLegacyPath(readNullableStr(in));
                t.translationFilePath = remapLegacyPath(readNullableStr(in));
                t.romajiFilePath = remapLegacyPath(readNullableStr(in));
                t.fileSize = in.readLong();
                t.fileMtime = in.readLong();
                if (in.readBoolean()) {
                    Resources r = new Resources();
                    r.embeddedCover = in.readBoolean();
                    r.coverSource = readNullableStr(in);
                    r.embeddedLyric = remapLegacyPath(readNullableStr(in));
                    if (t.filePath != null) resources.put(t.filePath, r);
                }
                if (t.filePath != null) out.put(t.filePath, t);
            }
            return true;
        } catch (Throwable t) {
            Logger.warn("LibraryCache: binary load failed: {}", t.getMessage());
            return false;
        }
    }

    /** Packs track searchable fields for {@link QPlayerNative#filterPackedTracks}. */
    public static byte[] packSearchHaystack(List<Track> tracks) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(tracks.size() * 64 + 4);
        try (DataOutputStream out = new DataOutputStream(baos)) {
            out.writeInt(tracks.size());
            for (Track t : tracks) {
                String title = t.title != null ? t.title : "";
                String artist = t.artist != null ? t.artist : "";
                String album = t.album != null ? t.album : "";
                byte[] bytes = (title + "\0" + artist + "\0" + album).getBytes(StandardCharsets.UTF_8);
                out.writeInt(bytes.length);
                out.write(bytes);
            }
        } catch (IOException ignored) {
        }
        return baos.toByteArray();
    }

    /** Filters tracks by query, using native UTF-8 search when available. */
    public static int[] filterTrackIndices(List<Track> tracks, byte[] packedHaystack, String query) {
        if (QPlayerNative.isAvailable() && packedHaystack != null) {
            int[] idx = QPlayerNative.filterPackedTracks(packedHaystack, query);
            if (idx != null) return idx;
        }
        String q = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        if (q.isEmpty()) {
            int[] all = new int[tracks.size()];
            for (int i = 0; i < all.length; i++) all[i] = i;
            return all;
        }
        int[] tmp = new int[tracks.size()];
        int hit = 0;
        for (int i = 0; i < tracks.size(); i++) {
            Track t = tracks.get(i);
            if (containsIgnoreCase(t.title, q) || containsIgnoreCase(t.artist, q) || containsIgnoreCase(t.album, q)) {
                tmp[hit++] = i;
            }
        }
        return java.util.Arrays.copyOf(tmp, hit);
    }

    private static boolean containsIgnoreCase(String s, String lowerQuery) {
        return s != null && s.toLowerCase(java.util.Locale.ROOT).contains(lowerQuery);
    }

    private static void writeNullableStr(DataOutputStream out, String s) throws IOException {
        if (s == null) {
            out.writeInt(-1);
        } else {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            out.writeInt(b.length);
            out.write(b);
        }
    }

    private static String readNullableStr(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len < 0) return null;
        byte[] b = new byte[len];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }

    /** True when {@code cached} still matches the live file's size + mtime. */
    public static boolean isFresh(Track cached, long size, long mtime) {
        return cached != null && cached.fileSize == size && cached.fileMtime == mtime;
    }

    /** Downscale the raw cover once and cache a row thumbnail + a now-playing copy,
     *  setting both paths on the track. Undecodable bytes fall back to storing the
     *  original for both. */
    public void writeCovers(Track t, String filePath, byte[] bytes) {
        if (bytes == null || bytes.length == 0) return;
        byte[][] sized = CoverThumbnailer.downscale(bytes, THUMB_EDGE, PLAY_EDGE);
        byte[] thumb = sized != null ? sized[0] : bytes;
        byte[] play = sized != null ? sized[1] : bytes;
        t.coverThumbPath = writeCoverFile(filePath, thumb, ".thumb.img");
        t.coverLocalPath = writeCoverFile(filePath, play, ".img");
    }

    private String writeCoverFile(String filePath, byte[] bytes, String suffix) {
        if (bytes == null || bytes.length == 0) return null;
        try {
            Files.createDirectories(coversDir);
            Path p = coversDir.resolve(hash(filePath) + suffix);
            StorageFiles.writeBytesAtomic(p, bytes);
            return p.toString();
        } catch (Throwable t) {
            Logger.warn("LibraryCache: cover write failed for {}: {}", filePath, t.getMessage());
            return null;
        }
    }

    /** Write extracted embedded lyric text to the cache and return the file path (or null). */
    public String writeLyric(String filePath, String text) {
        if (text == null || text.isEmpty()) return null;
        try {
            Files.createDirectories(lyricsDir);
            Path p = lyricsDir.resolve(hash(filePath) + ".lrc");
            StorageFiles.writeUtf8Atomic(p, text);
            return p.toString();
        } catch (Throwable t) {
            Logger.warn("LibraryCache: lyric write failed for {}: {}", filePath, t.getMessage());
            return null;
        }
    }

    /** Cache a lyric stored behind a content URI without losing its format suffix. */
    public String writeLyricSidecar(String filePath, String suffix, InputStream stream) throws IOException {
        Files.createDirectories(lyricsDir);
        Path path = lyricsDir.resolve(hash(filePath) + suffix);
        Path pending = StorageFiles.pendingPath(path);
        try {
            Files.copy(stream, pending, StandardCopyOption.REPLACE_EXISTING);
            StorageFiles.replace(pending, path);
            return path.toString();
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    // ---- internals ----

    private Track toTrack(Entry e) {
        Track t = new Track();
        t.source = Track.Source.LOCAL;
        t.filePath = e.filePath;
        t.contentUri = e.contentUri;
        t.title = e.title;
        t.artist = e.artist;
        t.album = e.album;
        t.durationMs = e.durationMs;
        t.coverThumbPath = remapLegacyPath(e.coverThumbPath);
        t.coverLocalPath = remapLegacyPath(e.coverLocalPath);
        t.lyricFilePath = remapLegacyPath(e.lyricFilePath);
        t.translationFilePath = remapLegacyPath(e.translationFilePath);
        t.romajiFilePath = remapLegacyPath(e.romajiFilePath);
        t.fileSize = e.fileSize;
        t.fileMtime = e.fileMtime;
        return t;
    }

    private String remapLegacyPath(String value) {
        if (value == null || value.isEmpty()) return value;
        try {
            Path path = Paths.get(value).toAbsolutePath().normalize();
            Path legacy = legacyBaseDir.toAbsolutePath().normalize();
            if (!path.startsWith(legacy)) return value;
            return baseDir.resolve(legacy.relativize(path)).toString();
        } catch (RuntimeException ignored) {
            // A malformed optional artwork/lyric path must not discard the whole
            // otherwise-valid local library index.
            return value;
        }
    }

    private static Entry toEntry(Track t) {
        Entry e = new Entry();
        e.filePath = t.filePath;
        e.contentUri = t.contentUri;
        e.title = t.title;
        e.artist = t.artist;
        e.album = t.album;
        e.durationMs = t.durationMs;
        e.coverThumbPath = t.coverThumbPath;
        e.coverLocalPath = t.coverLocalPath;
        e.lyricFilePath = t.lyricFilePath;
        e.translationFilePath = t.translationFilePath;
        e.romajiFilePath = t.romajiFilePath;
        e.fileSize = t.fileSize;
        e.fileMtime = t.fileMtime;
        return e;
    }

    /** Delete cover/lyric files this cache produced that no live track references. */
    private void pruneOrphans(List<Track> tracks) {
        java.util.Set<String> live = new java.util.HashSet<>();
        for (Track t : tracks) {
            if (t.coverThumbPath != null && t.coverThumbPath.startsWith(coversDir.toString()))
                live.add(t.coverThumbPath);
            if (t.coverLocalPath != null && t.coverLocalPath.startsWith(coversDir.toString()))
                live.add(t.coverLocalPath);
            if (t.lyricFilePath != null && t.lyricFilePath.startsWith(lyricsDir.toString()))
                live.add(t.lyricFilePath);
            if (t.translationFilePath != null && t.translationFilePath.startsWith(lyricsDir.toString()))
                live.add(t.translationFilePath);
            if (t.romajiFilePath != null && t.romajiFilePath.startsWith(lyricsDir.toString()))
                live.add(t.romajiFilePath);
            Resources state = resources.get(t.filePath);
            if (state != null && state.embeddedLyric != null) live.add(state.embeddedLyric);
        }
        pruneDir(coversDir, live);
        pruneDir(lyricsDir, live);
    }

    private static void pruneDir(Path dir, java.util.Set<String> live) {
        File d = dir.toFile();
        File[] files = d.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!live.contains(f.toString())) {
                try { f.delete(); } catch (Throwable ignored) { }
            }
        }
    }

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
