package dev.t1m3.qplayer.store;

import dev.t1m3.qplayer.lyric.LyricExport;
import dev.t1m3.qplayer.util.Logger;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Stage audio and sidecars together before publishing them to a pinned destination. */
public final class SongDownload {
    private static final Executor IO = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "qplayer-song-save");
        thread.setDaemon(true);
        return thread;
    });
    private static final String[] COMPOUND_SUFFIXES = {
            ".wordtime.lrc", ".translation.lrc", ".romaji.lrc", ".romaji.lys"};

    private SongDownload() {}

    public enum Result { SAVED, SKIPPED, FAILED }

    @FunctionalInterface
    public interface Session extends AutoCloseable {
        CompletableFuture<Result> save(String name, String mime, BiConsumer<String, Consumer<Boolean>> writer);
        @Override default void close() {}
    }

    public interface Destination {
        Collection<String> names() throws IOException;
        void publish(Path audio, List<Path> sidecars, String stem, String mime) throws IOException;
    }

    public static Session at(Destination destination) {
        return (name, mime, writer) -> save(destination, name, mime, writer);
    }

    public static Session folder(Path folder, Consumer<Path> onSaved) {
        return at(new Destination() {
            @Override public Collection<String> names() throws IOException {
                try (Stream<Path> entries = Files.list(folder)) {
                    return entries.map(path -> path.getFileName().toString()).collect(Collectors.toList());
                } catch (NoSuchFileException absent) {
                    return Collections.emptyList();
                }
            }

            @Override public void publish(Path audio, List<Path> sidecars, String stem, String mime) throws IOException {
                Files.createDirectories(folder);
                List<Path> created = new ArrayList<>(sidecars.size() + 1);
                String sourceStem = LyricExport.stem(audio.getFileName().toString());
                Path target = folder.resolve(rebase(audio, sourceStem, stem));
                try {
                    for (Path sidecar : sidecars) {
                        publishFile(sidecar, folder.resolve(rebase(sidecar, sourceStem, stem)), created);
                    }
                    publishFile(audio, target, created);
                } catch (IOException | RuntimeException error) {
                    for (Path file : created) {
                        try {
                            Files.deleteIfExists(file);
                        } catch (IOException cleanupError) {
                            error.addSuppressed(cleanupError);
                        }
                    }
                    throw error;
                }
                onSaved.accept(target);
            }
        });
    }

    private static void publishFile(Path source, Path target, List<Path> created) throws IOException {
        try (var out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            created.add(target);
            Files.copy(source, out);
        }
    }

    public static String rebase(Path file, String sourceStem, String targetStem) {
        return targetStem + file.getFileName().toString().substring(sourceStem.length());
    }

    /** Choose a stem for the whole set. An existing audio name means the download is a duplicate. */
    static String availableStem(String filename, Collection<String> names) {
        String base = LyricExport.stem(filename);
        String extension = filename.substring(base.length()).toLowerCase(Locale.ROOT);
        var filenames = new java.util.HashSet<String>();
        var stems = new java.util.HashSet<String>();
        for (String name : names) {
            String lower = name.toLowerCase(Locale.ROOT);
            filenames.add(lower);
            stems.add(LyricExport.stem(lower));
            for (String suffix : COMPOUND_SUFFIXES) {
                if (lower.endsWith(suffix)) stems.add(lower.substring(0, lower.length() - suffix.length()));
            }
        }
        for (int suffix = 1; ; suffix++) {
            String stem = suffix == 1 ? base : base + " (" + suffix + ")";
            String lower = stem.toLowerCase(Locale.ROOT);
            if (filenames.contains(lower + extension)) return null;
            if (!stems.contains(lower)) return stem;
        }
    }

    private static CompletableFuture<Result> save(Destination destination, String name, String mime,
            BiConsumer<String, Consumer<Boolean>> writer) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (availableStem(name, destination.names()) == null) return null;
                Path root = Files.createDirectories(AppDirs.cacheDir().resolve("song-downloads"));
                return Files.createTempDirectory(root, "song-");
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }, IO).thenCompose(directory -> {
            if (directory == null) return CompletableFuture.completedFuture(Result.SKIPPED);
            Path audio = directory.resolve(name);
            CompletableFuture<Boolean> staged = new CompletableFuture<>();
            try {
                writer.accept(audio.toString(), staged::complete);
            } catch (RuntimeException error) {
                staged.completeExceptionally(error);
            }
            return staged.handleAsync((written, error) -> {
                try {
                    if (error != null) throw new CompletionException(error);
                    if (!Boolean.TRUE.equals(written)) return Result.FAILED;
                    List<Path> sidecars;
                    try (Stream<Path> entries = Files.list(directory)) {
                        sidecars = entries.filter(path -> !path.equals(audio) && Files.isRegularFile(path)
                                && LyricExport.isSidecar(path)).collect(Collectors.toList());
                    }
                    synchronized (SongDownload.class) {
                        String stem = availableStem(name, destination.names());
                        if (stem == null) return Result.SKIPPED;
                        destination.publish(audio, sidecars, stem, mime);
                    }
                    return Result.SAVED;
                } catch (FileAlreadyExistsException collision) {
                    if (collision.getSuppressed().length > 0) throw new CompletionException(collision);
                    // Another process created a reserved name between the listing and publication.
                    return Result.SKIPPED;
                } catch (IOException failure) {
                    throw new CompletionException(failure);
                } finally {
                    clean(directory);
                }
            }, IO);
        });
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
