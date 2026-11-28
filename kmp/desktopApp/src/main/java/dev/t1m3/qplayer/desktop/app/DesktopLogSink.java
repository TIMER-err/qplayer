package dev.t1m3.qplayer.desktop.app;

import dev.t1m3.qplayer.util.Logger;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.zip.GZIPOutputStream;

/**
 * Desktop {@link Logger.Sink}: a coloured console line and a daily rolling file,
 * in the formats the old host's log4j2 configuration produced.
 *
 * <p>Console: {@code [HH:mm:ss] [thread/LEVEL] (qplayer) message}, with ANSI colours
 * except on Windows. File: {@code <dir>/latest.log} as
 * {@code [HH:mm:ss] [thread/LEVEL] message}; when the day changes (also across
 * restarts) the previous day's file is compressed to {@code yyyy-MM-dd-N.log.gz}.
 * Exceptions add their stack trace to both.
 */
public final class DesktopLogSink implements Logger.Sink {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final String RESET = "\u001B[0m";
    private static final String BLUE = "\u001B[34m";
    private static final String CYAN = "\u001B[36m";
    private static final String GREEN = "\u001B[32m";
    private static final String YELLOW = "\u001B[33m";
    private static final String RED = "\u001B[31m";

    private final Path directory;
    private final Path latest;
    private final boolean ansi;
    private Writer file;
    private LocalDate fileDay;

    /** @param directory where {@code latest.log} and the rolled archives live */
    public DesktopLogSink(Path directory) {
        this.directory = directory;
        this.latest = directory.resolve("latest.log");
        this.ansi = !System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    @Override
    public void log(String level, String message) {
        write(levelName(level), message, null);
    }

    @Override
    public void exception(String message, Throwable t) {
        write("ERROR", message, t);
    }

    private synchronized void write(String level, String message, Throwable error) {
        String time = LocalTime.now().format(TIME);
        String thread = Thread.currentThread().getName();
        String trace = error == null ? "" : stackTrace(error);
        PrintStream out = System.out;
        if (ansi) {
            String highlight = "ERROR".equals(level) ? RED : "WARN".equals(level) ? YELLOW : GREEN;
            String body = "ERROR".equals(level) ? RED + message + trace + RESET : message + trace;
            out.println(BLUE + "[" + time + "]" + RESET + " " + highlight + "[" + thread + "/" + level + "]"
                    + RESET + " " + CYAN + "(qplayer)" + RESET + " " + body);
        } else {
            out.println("[" + time + "] [" + thread + "/" + level + "] (qplayer) " + message + trace);
        }
        try {
            Writer writer = fileFor(LocalDate.now());
            writer.write("[" + time + "] [" + thread + "/" + level + "] " + message + trace + "\n");
            writer.flush();
        } catch (IOException | RuntimeException failure) {
            // Keep logging to the console; the file is retried on the next line.
            closeFile();
        }
    }

    private Writer fileFor(LocalDate today) throws IOException {
        if (file != null && today.equals(fileDay)) return file;
        closeFile();
        Files.createDirectories(directory);
        if (Files.exists(latest)) {
            LocalDate written = LocalDate.ofInstant(
                    Instant.ofEpochMilli(Files.getLastModifiedTime(latest).toMillis()), ZoneId.systemDefault());
            if (!written.equals(today)) roll(written);
        }
        file = new BufferedWriter(new java.io.OutputStreamWriter(Files.newOutputStream(latest,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND), StandardCharsets.UTF_8));
        fileDay = today;
        return file;
    }

    /** Compresses {@code latest.log} to the first free {@code <day>-N.log.gz}. */
    private void roll(LocalDate day) throws IOException {
        Path target;
        int index = 1;
        do {
            target = directory.resolve(day + "-" + index++ + ".log.gz");
        } while (Files.exists(target));
        try (InputStream in = Files.newInputStream(latest);
             OutputStream gz = new GZIPOutputStream(Files.newOutputStream(target))) {
            in.transferTo(gz);
        }
        Files.delete(latest);
    }

    private void closeFile() {
        if (file == null) return;
        try {
            file.close();
        } catch (IOException ignored) {
            // Replaced by a fresh writer on the next line.
        }
        file = null;
        fileDay = null;
    }

    private static String levelName(String level) {
        return "E".equals(level) ? "ERROR" : "W".equals(level) ? "WARN" : "INFO";
    }

    private static String stackTrace(Throwable error) {
        StringWriter text = new StringWriter();
        error.printStackTrace(new PrintWriter(text));
        return System.lineSeparator() + text.toString().stripTrailing();
    }
}
