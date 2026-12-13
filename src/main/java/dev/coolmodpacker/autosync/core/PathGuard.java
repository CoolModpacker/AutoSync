package dev.coolmodpacker.autosync.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class PathGuard {

    public static final List<String> DEFAULT_ROOTS =
        Collections.unmodifiableList(Arrays.asList("mods", "config"));

    private PathGuard() {
    }

    public static Path resolve(Path gameDir, String relative, List<String> allowedRoots) throws IOException {
        if (relative == null || relative.trim().isEmpty()) {
            throw new IOException("Пустой путь в сборке");
        }
        String normalized = relative.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")) {
            throw new IOException("Абсолютные пути запрещены: " + relative);
        }
        for (String part : normalized.split("/")) {
            if ("..".equals(part)) {
                throw new IOException("Выход за пределы игры запрещён: " + relative);
            }
        }
        Path root = gameDir.toAbsolutePath().normalize();
        Path target = root.resolve(normalized).normalize();
        ensureInside(root, target, relative);
        ensureAllowed(root, target, allowedRoots, relative);
        ensureNoSymlinkEscape(root, target, relative);
        return target;
    }

    public static Path resolveDelete(Path gameDir, String targetRelative, String deleteEntry, List<String> allowedRoots)
        throws IOException {
        if (deleteEntry == null || deleteEntry.trim().isEmpty()) {
            throw new IOException("Пустое имя файла в списке удаления");
        }
        String normalized = deleteEntry.replace('\\', '/');
        Path target = resolve(gameDir, targetRelative, allowedRoots);
        Path candidate;
        if (normalized.contains("/")) {
            candidate = resolve(gameDir, normalized, allowedRoots);
        } else {
            Path parent = target.getParent();
            if (parent == null) {
                throw new IOException("Не удалось определить папку для удаления: " + targetRelative);
            }
            candidate = parent.resolve(normalized).normalize();
            Path root = gameDir.toAbsolutePath().normalize();
            ensureInside(root, candidate, deleteEntry);
            ensureAllowed(root, candidate, allowedRoots, deleteEntry);
            ensureNoSymlinkEscape(root, candidate, deleteEntry);
        }
        if (candidate.equals(target)) {
            throw new IOException("Сборка пытается удалить файл, который сама же устанавливает: " + targetRelative);
        }
        return candidate;
    }

    public static String relative(Path gameDir, Path path) {
        Path root = gameDir.toAbsolutePath().normalize();
        Path absolute = path.toAbsolutePath().normalize();
        return root.relativize(absolute).toString().replace('\\', '/');
    }

    public static boolean isJar(String relative) {
        return relative.toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    public static List<String> rootsOr(List<String> roots) {
        if (roots == null || roots.isEmpty()) {
            return DEFAULT_ROOTS;
        }
        List<String> result = new ArrayList<>();
        for (String root : roots) {
            if (root == null || root.trim().isEmpty()) {
                continue;
            }
            String cleaned = root.replace('\\', '/').replaceAll("^/+", "").replaceAll("/+$", "");
            if (!cleaned.isEmpty() && !cleaned.contains("..")) {
                result.add(cleaned);
            }
        }
        return result.isEmpty() ? DEFAULT_ROOTS : Collections.unmodifiableList(new ArrayList<>(result));
    }

    private static void ensureInside(Path root, Path target, String original) throws IOException {
        if (!target.startsWith(root)) {
            throw new IOException("Путь выходит за пределы игры: " + original);
        }
    }

    private static void ensureAllowed(Path root, Path target, List<String> allowedRoots, String original)
        throws IOException {
        List<String> roots = rootsOr(allowedRoots);
        Path relative = root.relativize(target);
        if (relative.getNameCount() == 0) {
            throw new IOException("Нельзя изменять корень игры: " + original);
        }
        String first = relative.getName(0).toString();
        for (String allowed : roots) {
            Path allowedPath = root.resolve(allowed).normalize();
            if (target.startsWith(allowedPath)) {
                return;
            }
        }
        throw new IOException("Папка не разрешена для обновления: " + first + " (" + original + ")");
    }

    private static void ensureNoSymlinkEscape(Path root, Path target, String original) throws IOException {
        Path existing = target;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null) {
            return;
        }
        Path realRoot = root.toRealPath();
        Path realExisting = existing.toRealPath();
        if (!realExisting.startsWith(realRoot)) {
            throw new IOException("Символическая ссылка выводит за пределы игры: " + original);
        }
    }
}
