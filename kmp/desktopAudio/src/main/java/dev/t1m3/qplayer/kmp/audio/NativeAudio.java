package dev.t1m3.qplayer.kmp.audio;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Loads the desktop audio JNI libraries. FFmpeg is loaded on first local decode. */
final class NativeAudio {
    private static final boolean LOADED = load();

    static void ensureLoaded() {
        if (!LOADED) throw new IllegalStateException("native audio unavailable");
    }

    static void ensureFfmpegLoaded() {
        Ffmpeg.load();
    }

    private static final class Ffmpeg {
        static {
            try (InputStream manifest = resource("ffmpeg-libraries.txt");
                 BufferedReader names = new BufferedReader(new InputStreamReader(manifest, StandardCharsets.UTF_8))) {
                Path directory = Files.createTempDirectory("qplayer-ffmpeg-native-");
                directory.toFile().deleteOnExit();
                String override = System.getenv("QPLAYER_FFMPEG_LIBRARY_DIR");
                Path dependencies = override == null || override.isEmpty() ? null : Path.of(override).toAbsolutePath();
                for (String name; (name = names.readLine()) != null;) {
                    Path library;
                    if (dependencies == null) {
                        library = extract(directory, name);
                    } else {
                        // Keep the replacement libraries beside the JNI bridge for its loader-relative RPATH.
                        library = directory.resolve(name);
                        library.toFile().deleteOnExit();
                        Files.copy(dependencies.resolve(name), library);
                    }
                    System.load(library.toString());
                }
                System.load(extract(directory, System.mapLibraryName("qplayerffmpeg")).toString());
            } catch (IOException error) {
                throw new IllegalStateException("cannot load FFmpeg audio backend", error);
            }
        }

        static void load() {
            // Calling this method initializes Ffmpeg once, on first local decode.
        }
    }

    private static InputStream resource(String name) throws IOException {
        InputStream stream = NativeAudio.class.getResourceAsStream("/native-audio/" + name);
        if (stream == null) throw new IOException("missing native audio resource: " + name);
        return stream;
    }

    private static Path extract(Path directory, String name) throws IOException {
        Path library = directory.resolve(name);
        library.toFile().deleteOnExit();
        try (InputStream stream = resource(name)) {
            Files.copy(stream, library);
        }
        return library;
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
