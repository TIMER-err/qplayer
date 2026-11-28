package dev.t1m3.qplayer.lyric.skia;

import dev.t1m3.qplayer.resources.BundledFonts;

import java.io.IOException;
import java.nio.file.Files;

/**
 * Hands the bundled PingFang SC faces to {@link Fonts} as its lazy bundled source.
 * A weight is read only when the renderer first needs it, from the decompressed
 * copy {@link BundledFonts} keeps in the cache directory.
 */
public final class BundledLyricFonts {

    private BundledLyricFonts() {
    }

    /** Register the bundled faces with {@link Fonts}. Call before settings load. */
    public static void install() {
        Fonts.init(BundledLyricFonts::load);
    }

    private static byte[] load(Fonts.Weight weight) throws IOException {
        BundledFonts.Weight bundled = switch (weight) {
            case THIN -> BundledFonts.Weight.THIN;
            case LIGHT -> BundledFonts.Weight.LIGHT;
            case REGULAR -> BundledFonts.Weight.REGULAR;
            case MEDIUM -> BundledFonts.Weight.MEDIUM;
        };
        return Files.readAllBytes(BundledFonts.file(bundled));
    }
}
