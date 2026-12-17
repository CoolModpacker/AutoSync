package dev.coolmodpacker.autosync.core.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Decides which files of the game folder belong to an exported pack. All
 * owner key material, tokens and launcher/runtime folders are excluded so
 * secrets never leave the computer and archives stay small.
 */
public final class ExportRules {

    private static final Set<String> EXCLUDED_DIRS = new HashSet<>();
    private static final Set<String> EXCLUDED_NAMES = new HashSet<>();
    private static final String[] EXCLUDED_EXTENSIONS = {
        ".key", ".pem", ".p12", ".pfx", ".jks", ".keystore"
    };

    static {
        String[] dirs = {
            "autosync", "logs", "crash-reports", ".cache", ".mixin.out", "debug",
            "downloads", "dynamic-resource-pack-cache", "versions", "libraries",
            "assets", "backups", "saves", ".git", ".gradle", ".idea", ".vscode",
            "tmp", "temp", "run", "local"
        };
        for (String dir : dirs) {
            EXCLUDED_DIRS.add(dir);
        }
        String[] names = {
            "autosync-owner.key", "escrow.bin", "github.token", "key.json",
            "proof.json", "usercache.json", "usernamecache.json"
        };
        for (String name : names) {
            EXCLUDED_NAMES.add(name);
        }
    }

    private ExportRules() {
    }

    public static List<Path> listFiles(Path packDir) throws IOException {
        return listFiles(packDir, true);
    }

    public static List<Path> listFiles(Path packDir, boolean includeConfig) throws IOException {
        Path root = packDir.toAbsolutePath().normalize();
        List<Path> result = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return result;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile)
                .filter(path -> !isExcluded(root, path))
                .filter(path -> includeConfig || !relative(root, path).startsWith("config/"))
                .filter(path -> includeConfig || !relative(root, path).equals("config"))
                .sorted(Comparator.comparing(path -> relative(root, path).toLowerCase(Locale.ROOT)))
                .forEach(result::add);
        }
        return result;
    }

    public static boolean isExcluded(Path packDir, Path file) {
        String relative = relative(packDir, file);
        if (relative.isEmpty()) {
            return true;
        }
        String lower = relative.toLowerCase(Locale.ROOT);
        if (lower.startsWith("autosync/")) {
            return true;
        }
        String[] parts = lower.split("/");
        if (parts.length > 0 && EXCLUDED_DIRS.contains(parts[0])) {
            return true;
        }
        String name = parts[parts.length - 1];
        if (EXCLUDED_NAMES.contains(name)) {
            return true;
        }
        if (name.endsWith(".token") || name.equals("github.token")) {
            return true;
        }
        for (String extension : EXCLUDED_EXTENSIONS) {
            if (name.endsWith(extension)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isModJar(String relative) {
        if (relative == null) {
            return false;
        }
        String lower = relative.replace('\\', '/').toLowerCase(Locale.ROOT);
        return lower.startsWith("mods/") && lower.endsWith(".jar");
    }

    public static String relative(Path root, Path file) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedFile = file.toAbsolutePath().normalize();
        try {
            String value = normalizedRoot.relativize(normalizedFile).toString().replace('\\', '/');
            return value.startsWith("/") ? value.substring(1) : value;
        } catch (Exception exception) {
            return file.getFileName() == null ? "" : file.getFileName().toString();
        }
    }
}
