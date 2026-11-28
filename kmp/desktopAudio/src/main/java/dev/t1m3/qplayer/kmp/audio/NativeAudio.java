package dev.t1m3.qplayer.kmp.audio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Loads the bundled miniaudio/stb_vorbis JNI library once per process. */
final class NativeAudio {
    private static final boolean LOADED = load();

    static void ensureLoaded() {
        if (!LOADED) throw new IllegalStateException("native audio unavailable");
    }

    private static boolean load() {
        String name = System.mapLibraryName("qplayeraudio");
        try (InputStream stream = NativeAudio.class.getResourceAsStream("/native-audio/" + name)) {
            if (stream == null) throw new IOException("missing native audio resource: " + name);
            Path directory = Files.createTempDirectory("qplayer-audio-native-");
            Path library = directory.resolve(name);
            Files.copy(stream, library);
            directory.toFile().deleteOnExit();
            library.toFile().deleteOnExit();
            System.load(library.toAbsolutePath().toString());
            return true;
        } catch (IOException error) {
            throw new IllegalStateException("cannot load native audio backend", error);
        }
    }

    private NativeAudio() {}
}
