package dev.t1m3.qplayer.lyric.skia;

import org.tukaani.xz.XZInputStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * The bundled PingFang SC faces, stored XZ-compressed under {@code fonts/} in this
 * module's resources. {@link #install()} hands them to {@link Fonts} as its lazy
 * bundled source, so a weight is decompressed only when the renderer first needs it.
 */
public final class BundledLyricFonts {

    // The streams use an 8 MiB dictionary; a ceiling keeps a corrupt or replaced
    // asset from making the decoder reserve unbounded memory.
    private static final int XZ_MEMORY_LIMIT_KIB = 32 * 1024;

    private BundledLyricFonts() {
    }

    /** Register the bundled faces with {@link Fonts}. Call before settings load. */
    public static void install() {
        Fonts.init(BundledLyricFonts::load);
    }

    private static byte[] load(Fonts.Weight weight) throws IOException {
        String name = switch (weight) {
            case THIN -> "Thin";
            case LIGHT -> "Light";
            case REGULAR -> "Regular";
            case MEDIUM -> "Medium";
        };
        String path = "/fonts/PingFangSC-" + name + ".otf.xz";
        InputStream resource = BundledLyricFonts.class.getResourceAsStream(path);
        if (resource == null) throw new IOException("missing bundled lyric font " + path);
        try (XZInputStream in = new XZInputStream(resource, XZ_MEMORY_LIMIT_KIB);
             ByteArrayOutputStream out = new ByteArrayOutputStream(16 * 1024 * 1024)) {
            in.transferTo(out);
            return out.toByteArray();
        }
    }
}
