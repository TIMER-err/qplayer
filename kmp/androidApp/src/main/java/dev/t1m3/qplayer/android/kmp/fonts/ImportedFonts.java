package dev.t1m3.qplayer.android.kmp.fonts;

import dev.t1m3.qplayer.store.AppDirs;
import dev.t1m3.qplayer.util.Logger;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Fonts the user handed to the app as a file, rather than ones the platform reports as
 * installed: the Android counterpart of the lyric renderer's {@code ImportedFonts}.
 *
 * <p>A phone's system-wide font change swaps the default typeface inside every app's
 * process, and the file behind it lives wherever that vendor's theme engine put it,
 * usually somewhere an ordinary app cannot read. Importing the file needs no permission
 * and works the same on every vendor. Imported files are copied into
 * {@link AppDirs#fontsDir()} (the directory the desktop uses too) and indexed by the
 * family name inside the file, so they appear in the picker next to the installed ones.
 */
final class ImportedFonts {

    /** TTC/OTC collections are accepted but only their first face is read. */
    private static final String[] EXTENSIONS = {"ttf", "otf", "ttc", "otc"};

    /** A sane cap for a single font file. CJK faces are genuinely large, so this is
     *  deliberately generous; it only exists to stop an obviously wrong file. */
    private static final long MAX_BYTES = 64L * 1024L * 1024L;

    private FontTable table = new FontTable();
    private boolean loaded;

    /** Read whatever is already in the font directory. Cheap — a user imports a
     *  handful of files, not a system font set — so it runs inline. */
    synchronized void reload() {
        FontTable fresh = new FontTable();
        Path dir = AppDirs.fontsDir();
        if (Files.isDirectory(dir)) {
            try (java.util.stream.Stream<Path> entries = Files.list(dir)) {
                for (Path path : (Iterable<Path>) entries::iterator) {
                    File file = path.toFile();
                    if (!file.isFile()) continue;
                    OpenTypeFace face = OpenTypeFace.read(file);
                    if (face != null) fresh.add(file, face);
                }
            } catch (Throwable t) {
                Logger.warn("reading imported fonts failed: {}", t.toString());
            }
        }
        table = fresh;
        loaded = true;
    }

    private void ensureLoaded() {
        if (!loaded) reload();
    }

    /**
     * Copy a picked font into the app's font directory and index it.
     *
     * @return the family name now available, or null when the bytes aren't a font this
     *         build can read (the caller reports that to the user)
     */
    synchronized String importFont(byte[] bytes, String suggestedName) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) return null;
        // Parse before storing: an unreadable file must not end up in the
        // directory, where it would be re-parsed on every launch forever.
        OpenTypeFace face = OpenTypeFace.read(bytes);
        if (face == null) {
            Logger.warn("imported font could not be parsed: {}", suggestedName);
            return null;
        }
        try {
            Path dir = AppDirs.fontsDir();
            Files.createDirectories(dir);
            Path target = dir.resolve(fileName(face.family, suggestedName));
            Files.write(target, bytes);
            ensureLoaded();
            table.add(target.toFile(), face);
            Logger.info("imported font {} ({} KiB) as {}", face.family, bytes.length / 1024,
                    target.getFileName());
            return face.family;
        } catch (Throwable t) {
            Logger.warn("storing imported font failed: {}", t.toString());
            return null;
        }
    }

    /** A stable, filesystem-safe name: the family plus the original extension,
     *  so re-importing the same font overwrites rather than accumulates. */
    private static String fileName(String family, String suggestedName) {
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < family.length() && safe.length() < 48; i++) {
            char c = family.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_';
            safe.append(ok ? c : '_');
        }
        if (safe.length() == 0) safe.append("font");
        return safe + "." + extensionOf(suggestedName);
    }

    private static String extensionOf(String suggestedName) {
        String lower = suggestedName == null ? "" : suggestedName.toLowerCase(Locale.ROOT);
        for (String extension : EXTENSIONS) {
            if (lower.endsWith('.' + extension)) return extension;
        }
        return "ttf";
    }

    synchronized String[] families() {
        ensureLoaded();
        return table.families();
    }

    /** Returns already-loaded imported families without parsing disk files on startup. */
    synchronized String[] familiesIfLoaded() {
        return loaded ? table.families() : new String[0];
    }

    synchronized File file(String family, int weight) {
        ensureLoaded();
        return table.nearest(family, weight);
    }
}
