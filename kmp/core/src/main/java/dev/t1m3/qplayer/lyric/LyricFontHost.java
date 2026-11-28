package dev.t1m3.qplayer.lyric;

/**
 * Font backend of the lyric renderer, which lives outside the core. Settings push
 * the user's font choice through it; until a renderer installs one, the choice is
 * only stored.
 */
public interface LyricFontHost {

    /** Selection value: the platform's default face. */
    String SYSTEM = "system";
    /** Selection value: the bundled lyric faces. */
    String BUNDLED = "bundled";

    /** Apply a family name, {@link #SYSTEM}, {@link #BUNDLED}, or null/empty for the default. */
    void setSelection(String selection);

    /** Preload the faces {@link LyricConfig} currently asks for, off the caller's thread. */
    void warmupFromConfig();

    /** Rescan user-imported font files after one was added. */
    void reloadFileIndex();

    /** Import a font file. @return its family name, or null when the bytes are not a font. */
    String importFont(byte[] bytes, String filename);

    /** Every family the platform font manager and the import index know. */
    String[] listFamilies();

    /** Replace the process-wide host. Call before settings load. */
    static void install(LyricFontHost host) {
        LyricFontHosts.install(host);
    }

    /** The installed host, or one that ignores font changes. */
    static LyricFontHost current() {
        return LyricFontHosts.current();
    }
}
