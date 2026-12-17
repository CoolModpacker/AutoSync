package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.Io;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.StateStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public final class SafePublicationStore {

    public static final String DIRECTORY = "publications";

    private SafePublicationStore() {
    }

    public static Path directory(Path gameDir) {
        return StateStore.directory(gameDir).resolve(DIRECTORY);
    }

    public static Path file(Path gameDir, String id) throws IOException {
        if (id == null || !id.matches("[a-z0-9][a-z0-9-]{1,63}")) {
            throw new IOException("Некорректный ID публикации");
        }
        return directory(gameDir).resolve(id + ".json");
    }

    public static List<SafePublication> loadAll(Path gameDir) {
        Path directory = directory(gameDir);
        List<SafePublication> result = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            return result;
        }
        try (Stream<Path> stream = Files.list(directory)) {
            List<Path> files = new ArrayList<>();
            stream.filter(path -> path.getFileName().toString().endsWith(".json"))
                .sorted().forEach(files::add);
            for (Path file : files) {
                try {
                    SafePublication publication = Json.read(Json.object(Io.read(file)), SafePublication.class);
                    if (publication != null) {
                        publication.normalize();
                        result.add(publication);
                    }
                } catch (Exception ignored) {
                    // A broken publication must not hide the others.
                }
            }
        } catch (IOException ignored) {
            return result;
        }
        result.sort(Comparator.comparing((SafePublication item) -> item.updatedAt == null ? "" : item.updatedAt)
            .reversed());
        return result;
    }

    public static SafePublication load(Path gameDir, String id) {
        try {
            Path file = file(gameDir, id);
            if (!Files.isRegularFile(file)) {
                return null;
            }
            SafePublication publication = Json.read(Json.object(Io.read(file)), SafePublication.class);
            if (publication != null) {
                publication.normalize();
            }
            return publication;
        } catch (Exception exception) {
            return null;
        }
    }

    public static void save(Path gameDir, SafePublication publication) throws IOException {
        if (publication == null) {
            throw new IOException("Нет публикации для сохранения");
        }
        publication.normalize();
        List<String> errors = publication.validate();
        if (!errors.isEmpty()) {
            throw new IOException(String.join("\n", errors));
        }
        Path directory = directory(gameDir);
        Files.createDirectories(directory);
        Path target = file(gameDir, publication.id);
        Path temp = directory.resolve(publication.id + ".json.tmp-" + System.nanoTime());
        try {
            Io.write(temp, Json.write(publication) + "\n");
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException unsupported) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
        PublicationStore.syncSafe(gameDir, publication);
    }
}
