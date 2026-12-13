package dev.coolmodpacker.autosync.core;

import dev.coolmodpacker.autosync.Constants;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import java.util.stream.Collectors;

public final class BackupManager {

    private static final int DEFAULT_KEEP = 3;

    private BackupManager() {
    }

    public static Path create(Path gameDir, String label) throws IOException {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String safeLabel = label == null ? "backup" : label.replaceAll("[^A-Za-z0-9_.-]+", "-");
        Path directory = StateStore.directory(gameDir)
            .resolve("backups")
            .resolve(stamp + "-" + safeLabel);
        Files.createDirectories(directory);
        return directory;
    }

    public static void backup(Path gameDir, Path backupDirectory, Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        Path root = gameDir.toAbsolutePath().normalize();
        Path absolute = file.toAbsolutePath().normalize();
        if (!absolute.startsWith(root)) {
            throw new IOException("Нельзя сделать резервную копию файла вне игры: " + file);
        }
        String relative = PathGuard.relative(gameDir, file);
        Path destination = backupDirectory.resolve(relative).normalize();
        Path parent = destination.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.copy(file, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
    }

    public static void prune(Path gameDir) {
        prune(gameDir, DEFAULT_KEEP);
    }

    public static void prune(Path gameDir, int keep) {
        Path backups = StateStore.directory(gameDir).resolve("backups");
        if (!Files.isDirectory(backups)) {
            return;
        }
        try (Stream<Path> stream = Files.list(backups)) {
            List<Path> directories = stream
                .filter(Files::isDirectory)
                .sorted(Comparator.comparing(path -> path.getFileName().toString(), Comparator.reverseOrder()))
                .collect(Collectors.toList());
            int safeKeep = Math.max(1, keep);
            for (int i = safeKeep; i < directories.size(); i++) {
                deleteRecursively(directories.get(i));
            }
        } catch (IOException exception) {
            Constants.LOGGER.warn("Не удалось очистить старые резервные копии", exception);
        }
    }

    public static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(path)) {
            for (Path current : stream.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) {
                Files.deleteIfExists(current);
            }
        }
    }
}
