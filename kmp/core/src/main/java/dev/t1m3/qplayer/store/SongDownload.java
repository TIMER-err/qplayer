package dev.t1m3.qplayer.store;

import dev.t1m3.qplayer.lyric.LyricExport;
import dev.t1m3.qplayer.util.Logger;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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

    public enum Result { SAVED, SKIPPED, FAILED }

    @FunctionalInterface
    public interface ExistingFile {
        boolean contains(String name) throws IOException;
    }

    @FunctionalInterface
    public interface Destination {
        Result save(Path audio, List<Path> lyrics) throws IOException;
    }

    public static CompletableFuture<Result> save(String name,
            BiConsumer<String, Consumer<Boolean>> writer, ExistingFile existing, Destination destination) {
        CompletableFuture<Path> staged = new CompletableFuture<>();
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (existing.contains(name)) return null;
                Path root = Files.createDirectories(AppDirs.cacheDir().resolve("song-downloads"));
                return Files.createTempDirectory(root, "song-");
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }, IO).thenCompose(directory -> {
            if (directory == null) return CompletableFuture.completedFuture(Result.SKIPPED);
            Path audio = directory.resolve(name);
            try {
                writer.accept(audio.toString(), ok -> staged.complete(Boolean.TRUE.equals(ok) ? audio : null));
            } catch (RuntimeException error) {
                staged.completeExceptionally(error);
            }
            return staged.handleAsync((file, error) -> {
                try {
                    if (error != null) throw new CompletionException(error);
                    if (file == null) return Result.FAILED;
                    List<Path> lyrics;
                    try (Stream<Path> siblings = Files.list(directory)) {
                        lyrics = siblings.filter(path -> !path.equals(file) && Files.isRegularFile(path)
                                        && LyricExport.isSidecar(path))
                                .collect(Collectors.toList());
                    }
                    return destination.save(file, lyrics);
                } catch (IOException failure) {
                    throw new CompletionException(failure);
                } finally {
                    clean(directory);
                }
            }, IO);
        });
    }

    public static CompletableFuture<Result> saveToFolder(Path folder, String name,
            BiConsumer<String, Consumer<Boolean>> writer) {
        return save(name, writer, filename -> containsFile(folder, filename),
                (audio, lyrics) -> saveToFolder(folder, audio, lyrics));
    }

    /** Publish the audio last so the library can discover its lyrics on first scan. */
    public static synchronized Result saveToFolder(Path folder, Path audio, List<Path> lyrics)
            throws IOException {
        String filename = audio.getFileName().toString();
        if (containsFile(folder, filename)) return Result.SKIPPED;
        Files.createDirectories(folder);
        List<Path> savedLyrics = new ArrayList<>();
        try {
            for (Path lyric : lyrics) {
                String name = lyric.getFileName().toString();
                Path target = folder.resolve(name);
                if (!containsFile(folder, name) && moveNewFile(lyric, target)) savedLyrics.add(target);
            }
            if (moveNewFile(audio, folder.resolve(filename))) return Result.SAVED;
            for (Path lyric : savedLyrics) Files.deleteIfExists(lyric);
            return Result.SKIPPED;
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

    private static boolean containsFile(Path folder, String name) throws IOException {
        if (!Files.isDirectory(folder)) return false;
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.anyMatch(path -> path.getFileName().toString().equalsIgnoreCase(name));
        }
    }

    private static boolean moveNewFile(Path source, Path target) throws IOException {
        try {
            Files.move(source, target);
            return true;
        } catch (FileAlreadyExistsException duplicate) {
            return false;
        }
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
