package dev.t1m3.qplayer.store;

import dev.t1m3.qplayer.lyric.LyricExport;
import dev.t1m3.qplayer.util.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Stage the audio and lyric files together, then hand them to the host's destination. */
public final class SongDownload {
    private static final Executor IO = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "qplayer-song-save");
        thread.setDaemon(true);
        return thread;
    });

    private SongDownload() {}

    @FunctionalInterface
    public interface Destination {
        void save(Path audio, List<Path> lyrics) throws IOException;
    }

    public static CompletableFuture<Boolean> save(String name,
            BiConsumer<String, Consumer<Boolean>> writer, Destination destination) {
        CompletableFuture<Path> staged = new CompletableFuture<>();
        return CompletableFuture.supplyAsync(() -> {
            try {
                Path root = Files.createDirectories(AppDirs.cacheDir().resolve("song-downloads"));
                return Files.createTempDirectory(root, "song-");
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }, IO).thenCompose(directory -> {
            Path audio = directory.resolve(name);
            try {
                writer.accept(audio.toString(), ok -> staged.complete(Boolean.TRUE.equals(ok) ? audio : null));
            } catch (RuntimeException error) {
                staged.completeExceptionally(error);
            }
            return staged.handleAsync((file, error) -> {
                try {
                    if (error != null) throw new CompletionException(error);
                    if (file == null) return false;
                    List<Path> lyrics;
                    try (Stream<Path> siblings = Files.list(directory)) {
                        lyrics = siblings.filter(path -> !path.equals(file) && Files.isRegularFile(path)
                                        && LyricExport.isSidecar(path))
                                .collect(Collectors.toList());
                    }
                    destination.save(file, lyrics);
                    return true;
                } catch (IOException failure) {
                    throw new CompletionException(failure);
                } finally {
                    clean(directory);
                }
            }, IO);
        });
    }

    /** Publish the audio last so the library can discover its lyrics on first scan. */
    public static synchronized void saveToFolder(Path folder, Path audio, List<Path> lyrics)
            throws IOException {
        Files.createDirectories(folder);
        Set<String> names = new HashSet<>();
        try (Stream<Path> entries = Files.list(folder)) {
            entries.forEach(path -> names.add(path.getFileName().toString().toLowerCase(Locale.ROOT)));
        }
        String filename = audio.getFileName().toString();
        String base = LyricExport.stem(filename);
        String stem = base;
        for (int number = 2; hasMatchingName(names, stem); number++) {
            stem = base + " (" + number + ")";
        }
        List<Path> savedLyrics = new ArrayList<>();
        try {
            for (Path lyric : lyrics) {
                String suffix = lyric.getFileName().toString().substring(base.length());
                savedLyrics.add(Files.move(lyric, folder.resolve(stem + suffix)));
            }
            Files.move(audio, folder.resolve(stem + filename.substring(base.length())));
        } catch (IOException error) {
            for (Path lyric : savedLyrics) {
                try {
                    Files.deleteIfExists(lyric);
                } catch (IOException cleanupError) {
                    error.addSuppressed(cleanupError);
                }
            }
            throw error;
        }
    }

    private static boolean hasMatchingName(Set<String> names, String stem) {
        String prefix = stem.toLowerCase(Locale.ROOT) + ".";
        return names.stream().anyMatch(name -> name.startsWith(prefix));
    }

    private static void clean(Path directory) {
        try {
            try (Stream<Path> files = Files.list(directory)) {
                for (Path file : (Iterable<Path>) files::iterator) Files.deleteIfExists(file);
            }
            Files.deleteIfExists(directory);
        } catch (IOException error) {
            Logger.warn("delete song download stage failed: {}", error.getMessage());
        }
    }
}
