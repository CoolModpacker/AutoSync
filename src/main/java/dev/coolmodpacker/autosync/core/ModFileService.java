package dev.coolmodpacker.autosync.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Safe local management of jar files in the mods folder: disable, enable,
 * rename and remove. Removed files are moved to autosync/removed instead of
 * being deleted permanently.
 */
public final class ModFileService {

    private static final String DISABLED_SUFFIX = ".disabled";

    private ModFileService() {
    }

    public static String disable(Path gameDir, String name) throws IOException {
        Path source = modFile(gameDir, name);
        if (!Files.isRegularFile(source)) {
            throw new IOException("Файл не найден: " + name);
        }
        if (isDisabled(name)) {
            throw new IOException("Файл уже отключён: " + name);
        }
        Path target = modFile(gameDir, name + DISABLED_SUFFIX);
        if (Files.exists(target)) {
            throw new IOException("Файл уже существует: " + target.getFileName());
        }
        Files.move(source, target);
        return target.getFileName().toString();
    }

    public static String enable(Path gameDir, String name) throws IOException {
        Path source = modFile(gameDir, name);
        if (!Files.isRegularFile(source)) {
            throw new IOException("Файл не найден: " + name);
        }
        if (!isDisabled(name)) {
            throw new IOException("Файл не отключён: " + name);
        }
        String enabled = name.substring(0, name.length() - DISABLED_SUFFIX.length());
        if (enabled.trim().isEmpty()) {
            throw new IOException("Пустое имя файла");
        }
        Path target = modFile(gameDir, enabled);
        if (Files.exists(target)) {
            throw new IOException("Файл уже существует: " + target.getFileName());
        }
        Files.move(source, target);
        return target.getFileName().toString();
    }

    public static String rename(Path gameDir, String name, String newName) throws IOException {
        Path source = modFile(gameDir, name);
        if (!Files.isRegularFile(source)) {
            throw new IOException("Файл не найден: " + name);
        }
        String cleaned = validateName(newName);
        if (cleaned.equals(name)) {
            return name;
        }
        if (!isJarName(cleaned)) {
            throw new IOException("Имя должно заканчиваться на .jar или .jar.disabled");
        }
        Path target = modFile(gameDir, cleaned);
        if (Files.exists(target)) {
            throw new IOException("Файл уже существует: " + cleaned);
        }
        Files.move(source, target);
        return cleaned;
    }

    public static Path remove(Path gameDir, State state, String name) throws IOException {
        Path source = modFile(gameDir, name);
        if (!Files.isRegularFile(source)) {
            throw new IOException("Файл не найден: " + name);
        }
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path directory = StateStore.directory(gameDir).toAbsolutePath().normalize()
            .resolve("removed").resolve(stamp);
        Path target = directory.resolve("mods").resolve(name).normalize();
        if (!target.startsWith(directory)) {
            throw new IOException("Недопустимое имя файла: " + name);
        }
        Files.createDirectories(target.getParent());
        Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
        Files.delete(source);
        if (state != null && state.installed != null) {
            String relative = "mods/" + name;
            if (state.installed.remove(relative) != null) {
                try {
                    StateStore.save(gameDir, state);
                } catch (IOException ignored) {
                    // The file is already removed; a stale state entry is harmless.
                }
            }
        }
        return target;
    }

    public static Path modFile(Path gameDir, String name) throws IOException {
        String cleaned = validateName(name);
        Path mods = gameDir.toAbsolutePath().normalize().resolve("mods");
        Path target = mods.resolve(cleaned).normalize();
        if (!target.getParent().equals(mods)) {
            throw new IOException("Недопустимое имя файла: " + name);
        }
        return target;
    }

    public static String validateName(String name) throws IOException {
        if (name == null) {
            throw new IOException("Пустое имя файла");
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            throw new IOException("Пустое имя файла");
        }
        if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains("..")
            || trimmed.matches("^[A-Za-z]:.*")) {
            throw new IOException("Недопустимое имя файла: " + name);
        }
        return trimmed;
    }

    public static boolean isDisabled(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(DISABLED_SUFFIX);
    }

    public static boolean isJarName(String name) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jar") || lower.endsWith(".jar.disabled");
    }
}
