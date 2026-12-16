package dev.coolmodpacker.autosync.core;

import dev.coolmodpacker.autosync.Constants;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class StateStore {

    public static final String DIRECTORY = "autosync";
    public static final String STATE_FILE = "state.json";

    private StateStore() {
    }

    public static Path directory(Path gameDir) {
        return gameDir.resolve(DIRECTORY);
    }

    public static Path statePath(Path gameDir) {
        return directory(gameDir).resolve(STATE_FILE);
    }

    public static State load(Path gameDir) {
        Path path = statePath(gameDir);
        if (!Files.isRegularFile(path)) {
            return new State();
        }
        try {
            String text = Io.read(path);
            State state = Json.read(Json.object(text), State.class);
            if (state.ignored == null) {
                state.ignored = new java.util.LinkedHashMap<>();
            }
            if (state.installed == null) {
                state.installed = new java.util.LinkedHashMap<>();
            }
            if (state.removed == null) {
                state.removed = new java.util.LinkedHashMap<>();
            }
            return state;
        } catch (Exception exception) {
            Constants.LOGGER.warn("Не удалось прочитать состояние AutoSync, создаю новое", exception);
            try {
                String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
                Files.move(path, path.resolveSibling(STATE_FILE + ".bad-" + stamp),
                    StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // The old file can stay in place; the new state is still usable.
            }
            return new State();
        }
    }

    public static void save(Path gameDir, State state) throws IOException {
        Path directory = directory(gameDir);
        Files.createDirectories(directory);
        Path path = directory.resolve(STATE_FILE);
        Path temporary = directory.resolve(STATE_FILE + ".tmp");
        Io.write(temporary, Json.write(state), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        try {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
