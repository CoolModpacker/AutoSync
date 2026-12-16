package dev.coolmodpacker.autosync.core.analyze;

import dev.coolmodpacker.autosync.core.Io;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.StateStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Stores analysis snapshots under autosync/history and compares two of them.
 * Reading a snapshot never changes files, so the AM screen can use the same
 * history without writing anything.
 */
public final class AnalysisHistory {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter DISPLAY =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MAX_LIST = 200;

    private AnalysisHistory() {
    }

    public static Path directory(Path gameDir) {
        return StateStore.directory(gameDir).resolve("history");
    }

    public static Snapshot save(Path gameDir, AnalysisResult result) throws IOException {
        if (result == null) {
            throw new IOException("Нет результата анализа");
        }
        Path directory = directory(gameDir);
        Files.createDirectories(directory);
        String stamp = LocalDateTime.now().format(STAMP);
        Path file = uniqueFile(directory, "analysis-" + stamp + ".json");
        Io.write(file, Json.write(result) + "\n");
        return snapshot(file);
    }

    public static List<Snapshot> list(Path gameDir) throws IOException {
        Path directory = directory(gameDir);
        List<Snapshot> snapshots = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            return snapshots;
        }
        try (Stream<Path> stream = Files.list(directory)) {
            stream.filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString()
                    .toLowerCase(Locale.ROOT).endsWith(".json"))
                .sorted()
                .forEach(path -> snapshots.add(snapshot(path)));
        }
        Collections.sort(snapshots, new Comparator<Snapshot>() {
            @Override
            public int compare(Snapshot first, Snapshot second) {
                int time = Long.compare(second.sortTime, first.sortTime);
                if (time != 0) {
                    return time;
                }
                int modified = Long.compare(second.modified, first.modified);
                if (modified != 0) {
                    return modified;
                }
                return second.name.compareToIgnoreCase(first.name);
            }
        });
        if (snapshots.size() > MAX_LIST) {
            return new ArrayList<>(snapshots.subList(0, MAX_LIST));
        }
        return snapshots;
    }

    public static AnalysisResult load(Path path) throws IOException {
        if (path == null || !Files.isRegularFile(path)) {
            throw new IOException("Снимок не найден");
        }
        AnalysisResult result = Json.read(Json.object(Io.read(path)), AnalysisResult.class);
        if (result == null) {
            throw new IOException("Пустой снимок");
        }
        if (result.mods == null) {
            result.mods = new ArrayList<>();
        }
        if (result.issues == null) {
            result.issues = new ArrayList<>();
        }
        if (result.updates == null) {
            result.updates = new ArrayList<>();
        }
        if (result.missingDependencies == null) {
            result.missingDependencies = new ArrayList<>();
        }
        if (result.risks == null) {
            result.risks = new ArrayList<>();
        }
        if (result.projectIds == null) {
            result.projectIds = new LinkedHashMap<>();
        }
        if (result.stats == null) {
            result.stats = new AnalysisResult.Stats();
            fillStats(result);
        }
        return result;
    }

    public static Comparison compare(AnalysisResult older, AnalysisResult newer) {
        Comparison comparison = new Comparison();
        if (older == null || newer == null) {
            comparison.lines.add("Нет данных для сравнения.");
            return comparison;
        }
        AnalysisResult.Stats oldStats = stats(older);
        AnalysisResult.Stats newStats = stats(newer);
        Map<String, AnalysisResult.ModInfo> oldMods = index(older.mods);
        Map<String, AnalysisResult.ModInfo> newMods = index(newer.mods);
        Set<String> keys = new TreeSet<>();
        keys.addAll(oldMods.keySet());
        keys.addAll(newMods.keySet());

        List<String> removed = new ArrayList<>();
        List<String> added = new ArrayList<>();
        List<String> versions = new ArrayList<>();
        List<String> sides = new ArrayList<>();
        List<String> files = new ArrayList<>();
        for (String key : keys) {
            AnalysisResult.ModInfo before = oldMods.get(key);
            AnalysisResult.ModInfo after = newMods.get(key);
            if (before == null) {
                comparison.added++;
                added.add("Добавлен: " + label(after) + " " + text(after.version));
                continue;
            }
            if (after == null) {
                comparison.removed++;
                removed.add("Удалён: " + label(before) + " " + text(before.version));
                continue;
            }
            if (!same(before.version, after.version)) {
                comparison.versionChanges++;
                versions.add("Версия: " + label(after) + " " + text(before.version)
                    + " → " + text(after.version));
            } else if (!same(before.file, after.file)) {
                comparison.fileChanges++;
                files.add("Файл: " + label(after) + " " + text(before.file)
                    + " → " + text(after.file));
            }
            if (!same(before.side, after.side)) {
                comparison.sideChanges++;
                sides.add("Сторона: " + label(after) + " " + text(before.side)
                    + " → " + text(after.side));
            }
        }

        int oldIssues = size(older.issues);
        int newIssues = size(newer.issues);
        int oldErrors = count(older, "error");
        int newErrors = count(newer, "error");
        int oldWarnings = count(older, "warn");
        int newWarnings = count(newer, "warn");

        comparison.lines.add("Снимок A: " + text(older.generatedAt));
        comparison.lines.add("Снимок B: " + text(newer.generatedAt));
        comparison.lines.add("Модов: " + oldStats.total + " → " + newStats.total
            + " (добавлено: " + comparison.added + ", удалено: " + comparison.removed + ")");
        comparison.lines.add("Проблемы: " + oldIssues + " → " + newIssues
            + " (ошибки: " + oldErrors + " → " + newErrors
            + ", предупреждения: " + oldWarnings + " → " + newWarnings + ")");
        comparison.lines.add("Обновления: " + oldStats.updateable + " → " + newStats.updateable
            + " • битые jar: " + oldStats.broken + " → " + newStats.broken);
        comparison.lines.add("");
        int changes = 0;
        changes += append(comparison.lines, removed);
        changes += append(comparison.lines, added);
        changes += append(comparison.lines, versions);
        changes += append(comparison.lines, sides);
        changes += append(comparison.lines, files);
        if (changes == 0) {
            comparison.lines.add("Изменений в списке модов нет.");
        }
        return comparison;
    }

    private static int append(List<String> target, List<String> lines) {
        target.addAll(lines);
        return lines.size();
    }

    private static Map<String, AnalysisResult.ModInfo> index(List<AnalysisResult.ModInfo> mods) {
        Map<String, AnalysisResult.ModInfo> result = new LinkedHashMap<>();
        if (mods == null) {
            return result;
        }
        Map<String, Integer> ids = new HashMap<>();
        for (AnalysisResult.ModInfo mod : mods) {
            String id = lower(mod.modId);
            if (!id.isEmpty()) {
                Integer count = ids.get(id);
                ids.put(id, count == null ? 1 : count + 1);
            }
        }
        Set<String> used = new HashSet<>();
        for (AnalysisResult.ModInfo mod : mods) {
            if (mod == null) {
                continue;
            }
            String id = lower(mod.modId);
            String file = lower(mod.file);
            String key;
            if (!id.isEmpty() && ids.get(id) != null && ids.get(id) == 1) {
                key = "id:" + id;
            } else if (!file.isEmpty()) {
                key = "file:" + file;
            } else if (!id.isEmpty()) {
                key = "id:" + id;
            } else {
                key = "file:mod-" + used.size();
            }
            String unique = key;
            int suffix = 2;
            while (used.contains(unique)) {
                unique = key + "#" + suffix;
                suffix++;
            }
            used.add(unique);
            result.put(unique, mod);
        }
        return result;
    }

    private static AnalysisResult.Stats stats(AnalysisResult result) {
        if (result.stats == null) {
            result.stats = new AnalysisResult.Stats();
            fillStats(result);
        }
        return result.stats;
    }

    private static void fillStats(AnalysisResult result) {
        result.stats.total = result.mods == null ? 0 : result.mods.size();
        result.stats.client = 0;
        result.stats.server = 0;
        result.stats.both = 0;
        result.stats.unknown = 0;
        if (result.mods == null) {
            return;
        }
        for (AnalysisResult.ModInfo mod : result.mods) {
            String side = mod == null || mod.side == null ? "unknown" : mod.side;
            if ("client".equalsIgnoreCase(side)) {
                result.stats.client++;
            } else if ("server".equalsIgnoreCase(side)) {
                result.stats.server++;
            } else if ("both".equalsIgnoreCase(side)) {
                result.stats.both++;
            } else {
                result.stats.unknown++;
            }
        }
    }

    private static int count(AnalysisResult result, String severity) {
        int count = 0;
        if (result.issues != null) {
            for (AnalysisResult.Issue issue : result.issues) {
                if (issue != null && issue.severity != null
                    && issue.severity.equalsIgnoreCase(severity)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int size(List<?> list) {
        return list == null ? 0 : list.size();
    }

    private static Snapshot snapshot(Path path) {
        Snapshot snapshot = new Snapshot();
        snapshot.path = path;
        snapshot.name = path.getFileName().toString();
        try {
            snapshot.size = Files.size(path);
            snapshot.modified = Files.getLastModifiedTime(path).toMillis();
            snapshot.sortTime = snapshot.modified;
        } catch (IOException ignored) {
            snapshot.size = 0;
        }
        try {
            AnalysisResult result = load(path);
            snapshot.generatedAt = result.generatedAt;
            if (result.generatedAt != null) {
                try {
                    snapshot.sortTime = Instant.parse(result.generatedAt).toEpochMilli();
                } catch (Exception ignored) {
                    // Keep the file modification time as a fallback.
                }
            }
            AnalysisResult.Stats stats = stats(result);
            snapshot.mods = stats.total;
            snapshot.issues = size(result.issues);
            snapshot.errors = count(result, "error");
            snapshot.warnings = count(result, "warn");
            snapshot.valid = true;
        } catch (Exception exception) {
            snapshot.error = exception.getMessage() == null
                ? exception.getClass().getSimpleName() : exception.getMessage();
        }
        snapshot.time = formatTime(snapshot.generatedAt, snapshot.sortTime);
        return snapshot;
    }

    private static String formatTime(String generatedAt, long fallback) {
        if (generatedAt != null && !generatedAt.trim().isEmpty()) {
            try {
                Instant instant = Instant.parse(generatedAt);
                return LocalDateTime.ofInstant(instant, ZoneId.systemDefault()).format(DISPLAY);
            } catch (Exception ignored) {
                return generatedAt;
            }
        }
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(fallback), ZoneId.systemDefault())
            .format(DISPLAY);
    }

    private static Path uniqueFile(Path directory, String name) throws IOException {
        Path file = directory.resolve(name);
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        int suffix = 2;
        while (Files.exists(file)) {
            file = directory.resolve(base + "-" + suffix + extension);
            suffix++;
        }
        return file;
    }

    private static String label(AnalysisResult.ModInfo mod) {
        if (mod == null) {
            return "мод";
        }
        String display = !trim(mod.name).isEmpty() ? mod.name
            : !trim(mod.modId).isEmpty() ? mod.modId
            : !trim(mod.file).isEmpty() ? mod.file : "мод";
        String id = trim(mod.modId);
        if (!id.isEmpty() && !id.equalsIgnoreCase(display)) {
            display += " [" + id + "]";
        }
        return display;
    }

    private static boolean same(String first, String second) {
        return trim(first).equalsIgnoreCase(trim(second));
    }

    private static String lower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "нет" : value;
    }

    public static final class Snapshot {
        public Path path;
        public String name;
        public String time;
        public String generatedAt;
        public long size;
        public long modified;
        public long sortTime;
        public int mods;
        public int issues;
        public int errors;
        public int warnings;
        public boolean valid;
        public String error;

        public String displayName() {
            return (this.time == null ? this.name : this.time) + " • модов: " + this.mods
                + " • проблем: " + this.issues;
        }
    }

    public static final class Comparison {
        public int added;
        public int removed;
        public int versionChanges;
        public int sideChanges;
        public int fileChanges;
        public final List<String> lines = new ArrayList<>();
    }
}
