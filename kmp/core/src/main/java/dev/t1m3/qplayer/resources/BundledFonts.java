package dev.t1m3.qplayer.resources;

import dev.t1m3.qplayer.store.AppDirs;
import org.tukaani.xz.XZInputStream;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * The bundled PingFang SC faces, used by the UI text and the lyric renderer. They
 * ship XZ-compressed under {@code fonts/}; {@link #file} decompresses a weight once
 * into the cache directory (about 0.7 s each) and every later call, in this run or
 * the next, returns the extracted file directly.
 */
public final class BundledFonts {

    public enum Weight {
        THIN("Thin"), LIGHT("Light"), REGULAR("Regular"), MEDIUM("Medium");

        final String fileName;

        Weight(String suffix) {
            this.fileName = "PingFangSC-" + suffix + ".otf";
        }
    }

    // The streams use an 8 MiB dictionary; a ceiling keeps a corrupt or replaced
    // asset from making the decoder reserve unbounded memory.
    private static final int XZ_MEMORY_LIMIT_KIB = 32 * 1024;

    private BundledFonts() {
    }

    /**
     * Returns an already-extracted face on disk without opening the compressed JAR asset
     * or blocking on decompression, or {@code null} on first launch before extraction.
     */
    public static Path cachedFile(Weight weight) {
        File dir = Paths.get(AppDirs.cacheBase(), "fonts").toFile();
        if (!dir.isDirectory()) return null;
        String prefix = weight.fileName.replace(".otf", "-");
        File[] matches = dir.listFiles((d, name) -> name.startsWith(prefix) && name.endsWith(".otf"));
        if (matches == null || matches.length == 0) return null;
        File best = null;
        for (File candidate : matches) {
            if (!candidate.isFile()) continue;
            if (best == null || candidate.lastModified() > best.lastModified()) {
                best = candidate;
            }
        }
        return best != null ? best.toPath() : null;
    }

    /**
     * The decompressed face on disk, extracted on first use. The cache name carries
     * the compressed asset's size, so a changed asset is extracted again rather than
     * served stale. Blocking; call it off the UI thread the first time.
     */
    public static synchronized Path file(Weight weight) throws IOException {
        String resource = "/fonts/" + weight.fileName + ".xz";
        URL url = BundledFonts.class.getResource(resource);
        if (url == null) throw new IOException("missing bundled font " + resource);
        long assetSize = url.openConnection().getContentLengthLong();
        Path dir = Paths.get(AppDirs.cacheBase(), "fonts");
        Path target = dir.resolve(weight.fileName.replace(".otf", "-" + assetSize + ".otf"));
        if (Files.isRegularFile(target)) return target;
        Files.createDirectories(dir);
        Path partial = Files.createTempFile(dir, weight.fileName, ".part");
        try (InputStream in = new XZInputStream(url.openStream(), XZ_MEMORY_LIMIT_KIB)) {
            Files.copy(in, partial, StandardCopyOption.REPLACE_EXISTING);
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(partial);
        }
        return target;
    }
}
