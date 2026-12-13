package dev.coolmodpacker.autosync.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;

/**
 * Small UTF-8 file helpers. They keep the shared sources compatible with
 * Java 8, where {@code Files.readString} and {@code Files.writeString} do not
 * exist yet.
 */
public final class Io {

    private Io() {
    }

    public static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    public static void write(Path path, String text, OpenOption... options) throws IOException {
        Files.write(path, text.getBytes(StandardCharsets.UTF_8), options);
    }
}
