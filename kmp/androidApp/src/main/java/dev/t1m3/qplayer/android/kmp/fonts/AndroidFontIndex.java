package dev.t1m3.qplayer.android.kmp.fonts;

import android.os.Build;

import dev.t1m3.qplayer.util.Logger;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The font files this app can actually open, indexed by family name.
 *
 * <p>The platform only exposes what {@code /system/etc/fonts.xml} declares, so anything
 * an OEM skin or a theme engine installed elsewhere is invisible to it. This index is
 * the font picker's list of installed families and the host's family-to-file lookup:
 * Compose loads a family from its file, so following the font setting for the UI text
 * needs the file behind the family.
 *
 * <p>Scanning parses every candidate file to read its real family name (a file name says
 * nothing about it), so it runs once, on a background thread, and reports when it
 * finishes so the picker's list can be republished.
 */
public final class AndroidFontIndex {

    /** Every directory a normal app might be able to read fonts from. Ones that
     *  don't exist or aren't readable are skipped silently — this list is a
     *  superset across OEMs and Android versions, not a set of requirements. */
    private static final String[] FONT_DIRS = {
        "/system/fonts",
        "/system/font",
        "/system_ext/fonts",
        "/product/fonts",
        "/vendor/fonts",
        "/odm/fonts",
        // Updatable system fonts (API 31+).
        "/data/fonts",
        // MIUI/HyperOS extract an applied theme's fonts here. System-owned, so
        // whether an app can read them depends on the ROM's own permissions and
        // SELinux policy — worth trying, since the framework loads the very same
        // files from inside each app's process.
        "/data/system/theme/fonts",
        "/data/system/theme",
        "/data/theme/fonts",
        // The stock theme that ships on the system partition, always readable.
        "/system/media/theme/default/fonts",
    };

    private static final String[] EXTENSIONS = {".ttf", ".otf", ".ttc", ".otc"};
    /** Guard against a pathological directory; a device ships ~200 font files. */
    private static final int MAX_FILES = 600;

    private static final AndroidFontIndex INSTANCE = new AndroidFontIndex();

    public static AndroidFontIndex instance() {
        return INSTANCE;
    }

    private FontTable table = new FontTable();
    private volatile String[] families = new String[0];
    private volatile boolean scanned;
    private boolean scanning;
    private List<Runnable> pendingCallbacks;

    private AndroidFontIndex() {
    }

    /**
     * Index the device's font files off the main thread, then run {@code onReady} so the
     * picker's list can be republished. Repeat calls after the first scan run
     * {@code onReady} immediately instead of rescanning — installed fonts don't change
     * while the process lives.
     */
    public void scanAsync(Runnable onReady) {
        synchronized (this) {
            if (!scanned) {
                if (onReady != null) {
                    if (pendingCallbacks == null) pendingCallbacks = new ArrayList<>();
                    pendingCallbacks.add(onReady);
                }
                if (!scanning) {
                    scanning = true;
                    startScan();
                }
                return;
            }
        }
        if (onReady != null) onReady.run();
    }

    private void startScan() {
        Thread worker = new Thread(() -> {
            try {
                scan();
            } catch (Throwable t) {
                Logger.warn("font index scan failed: {}", t);
            } finally {
                List<Runnable> callbacks;
                synchronized (this) {
                    callbacks = pendingCallbacks;
                    pendingCallbacks = null;
                    scanned = true;
                }
                if (callbacks != null) {
                    for (Runnable callback : callbacks) {
                        try {
                            callback.run();
                        } catch (Throwable ignored) {
                            // One callback must not prevent the others from running.
                        }
                    }
                }
            }
        }, "qplayer-font-index");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    private void scan() {
        long startedAtNanos = System.nanoTime();
        FontTable found = new FontTable();
        int parsed = 0;
        for (String path : candidateFiles()) {
            if (parsed >= MAX_FILES) break;
            File file = new File(path);
            // Unparseable, truncated, or permission-denied — just not a font we can offer.
            OpenTypeFace face = OpenTypeFace.read(file);
            if (face == null) continue;
            parsed++;
            found.add(file, face);
        }
        String[] names = found.families();
        synchronized (this) {
            table = found;
            families = names;
        }
        Logger.info("font index: {} families from {} files in {} ms",
                names.length, parsed, (System.nanoTime() - startedAtNanos) / 1_000_000L);
        // The picker shows family names, so a font that is present but listed
        // under an unexpected name is indistinguishable from a missing one
        // without this.
        Logger.info("font index: {}", String.join(", ", names));
    }

    /**
     * Font file paths to try, system-font-config entries first.
     *
     * <p>Logs one line per source. Which directories a given ROM actually lets an
     * app read is the whole question here — a theme engine's font directory is
     * system-owned, and whether that is reachable varies by OEM, Android version
     * and SELinux policy — so the log has to say what was found where rather than
     * just how many fonts turned up.
     */
    private static List<String> candidateFiles() {
        Set<String> paths = new LinkedHashSet<>();
        // The platform's own font config knows about updatable and OEM fonts that
        // are not necessarily in /system/fonts.
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                int before = paths.size();
                for (android.graphics.fonts.Font font
                        : android.graphics.fonts.SystemFonts.getAvailableFonts()) {
                    File file = font.getFile();
                    if (file != null && file.isFile()) paths.add(file.getAbsolutePath());
                }
                Logger.info("font index: SystemFonts gave {} files", paths.size() - before);
            } catch (Throwable t) {
                Logger.info("font index: SystemFonts unavailable ({})", t);
                // Not fatal: the directory walk below covers the same ground on
                // any device where this API misbehaves.
            }
        }
        for (String dir : FONT_DIRS) {
            File directory = new File(dir);
            File[] files;
            try {
                if (!directory.exists()) continue; // nothing to report
                files = directory.listFiles();
            } catch (Throwable t) {
                Logger.info("font index: {} not readable ({})", dir, t);
                continue;
            }
            if (files == null) {
                // Exists but listFiles() returned null: no read permission, which
                // is the expected answer for a theme engine's own directory.
                Logger.info("font index: {} exists but is not listable", dir);
                continue;
            }
            int added = 0;
            for (File f : files) {
                if (f == null || !f.isFile() || !hasFontExtension(f.getName())) continue;
                if (paths.add(f.getAbsolutePath())) added++;
            }
            Logger.info("font index: {} -> {} font files ({} entries)", dir, added, files.length);
        }
        return new ArrayList<>(paths);
    }

    private static boolean hasFontExtension(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String extension : EXTENSIONS) {
            if (lower.endsWith(extension)) return true;
        }
        return false;
    }

    /** The families found so far (empty until the scan finishes). */
    public String[] families() {
        return families.clone();
    }

    /** The file of {@code family}'s face nearest {@code weight}, or null when unknown. */
    public synchronized File file(String family, int weight) {
        return table.nearest(family, weight);
    }

    /** Whether the scan has finished. */
    public boolean isReady() {
        return scanned;
    }
}
