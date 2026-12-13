package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.InstalledFile;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.State;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import dev.coolmodpacker.autosync.core.Io;
import java.util.stream.Collectors;

/**
 * Public version history. Files are stored under history/ and can be read
 * without the owner key, so players and moderators see what changed.
 */
public final class HistoryService {

    public static final String DIRECTORY = "history";
    public static final String INDEX = "index.json";

    private HistoryService() {
    }

    public static HistoryEntry build(String version, List<ModEntry> previous, List<ModEntry> current,
                                     Map<String, String> previousConfigs, Map<String, String> currentConfigs) {
        HistoryEntry entry = new HistoryEntry();
        entry.schema = 1;
        entry.version = version;
        entry.publishedAt = Instant.now().toString();
        entry.mods = new ArrayList<>(current);

        Map<String, ModEntry> before = index(previous);
        Map<String, ModEntry> after = index(current);
        for (ModEntry mod : current) {
            ModEntry old = before.get(mod.id);
            if (old == null) {
                entry.added.add(change(mod));
            } else if (!equalVersion(old.version, mod.version)) {
                ModUpdate update = new ModUpdate();
                update.id = mod.id;
                update.from = old.version;
                update.to = mod.version;
                entry.updated.add(update);
            }
        }
        for (ModEntry old : previous) {
            if (!after.containsKey(old.id)) {
                entry.removed.add(change(old));
            }
        }
        if (previousConfigs != null && currentConfigs != null) {
            Set<String> paths = new LinkedHashSet<>();
            paths.addAll(previousConfigs.keySet());
            paths.addAll(currentConfigs.keySet());
            for (String path : paths) {
                String beforeHash = previousConfigs.get(path);
                String afterHash = currentConfigs.get(path);
                if (beforeHash == null || !beforeHash.equals(afterHash)) {
                    entry.configChanges.add(path);
                }
            }
        }
        return entry;
    }

    public static List<ModEntry> modsFromInstalled(State state) {
        List<ModEntry> result = new ArrayList<>();
        if (state == null || state.installed == null) {
            return result;
        }
        for (Map.Entry<String, InstalledFile> installed : state.installed.entrySet()) {
            String path = installed.getKey();
            InstalledFile file = installed.getValue();
            if (file == null || file.modId == null || file.modId.trim().isEmpty() || !path.startsWith("mods/")) {
                continue;
            }
            ModEntry mod = new ModEntry();
            mod.id = file.modId;
            mod.version = file.version;
            mod.file = path.substring("mods/".length());
            mod.sha512 = file.sha512;
            result.add(mod);
        }
        result.sort(Comparator.comparing(entry -> entry.id == null ? "" : entry.id));
        return result;
    }

    public static void write(Path packDir, HistoryEntry entry) throws IOException {
        Path directory = packDir.resolve(DIRECTORY);
        Files.createDirectories(directory);
        Path target = directory.resolve(safeVersion(entry.version) + ".json");
        Io.write(target, Json.write(entry) + "\n");
        updateIndex(packDir);
    }

    public static List<HistoryEntry> list(Path packDir) throws IOException {
        Path directory = packDir.resolve(DIRECTORY);
        List<HistoryEntry> result = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            return result;
        }
        try (Stream<Path> stream = Files.list(directory)) {
            List<Path> files = stream
                .filter(path -> path.getFileName().toString().endsWith(".json"))
                .filter(path -> !path.getFileName().toString().equals(INDEX))
                .sorted()
                .collect(Collectors.toList());
            for (Path file : files) {
                try {
                    result.add(Json.read(Json.object(Io.read(file)),
                        HistoryEntry.class));
                } catch (Exception ignored) {
                    // A broken history file must not hide the rest.
                }
            }
        }
        result.sort(Comparator.comparing((HistoryEntry entry) -> entry.publishedAt == null
            ? "" : entry.publishedAt).reversed());
        return result;
    }

    public static void updateIndex(Path packDir) throws IOException {
        Path directory = packDir.resolve(DIRECTORY);
        if (!Files.isDirectory(directory)) {
            return;
        }
        List<HistoryEntry> entries = list(packDir);
        HistoryIndex index = new HistoryIndex();
        index.schema = 1;
        for (HistoryEntry entry : entries) {
            HistorySummary summary = new HistorySummary();
            summary.version = entry.version;
            summary.publishedAt = entry.publishedAt;
            summary.file = DIRECTORY + "/" + safeVersion(entry.version) + ".json";
            summary.added = entry.added == null ? 0 : entry.added.size();
            summary.removed = entry.removed == null ? 0 : entry.removed.size();
            summary.updated = entry.updated == null ? 0 : entry.updated.size();
            index.versions.add(summary);
        }
        Io.write(directory.resolve(INDEX), Json.write(index) + "\n");
    }

    public static Map<String, String> configHashes(Path packDir) throws IOException {
        Map<String, String> result = new LinkedHashMap<>();
        Path config = packDir.resolve("config");
        if (!Files.isDirectory(config)) {
            return result;
        }
        try (Stream<Path> stream = Files.walk(config)) {
            List<Path> files = stream.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
            for (Path file : files) {
                String relative = packDir.relativize(file).toString().replace('\\', '/');
                result.put(relative, dev.coolmodpacker.autosync.core.Hashes.sha512(file));
            }
        }
        return result;
    }

    private static Map<String, ModEntry> index(List<ModEntry> mods) {
        Map<String, ModEntry> result = new LinkedHashMap<>();
        if (mods != null) {
            for (ModEntry mod : mods) {
                if (mod != null && mod.id != null) {
                    result.put(mod.id, mod);
                }
            }
        }
        return result;
    }

    private static boolean equalVersion(String first, String second) {
        return first == null ? second == null : first.equals(second);
    }

    private static ModChange change(ModEntry mod) {
        ModChange change = new ModChange();
        change.id = mod.id;
        change.version = mod.version;
        return change;
    }

    public static String safeVersion(String version) {
        return version == null ? "unknown" : version.replaceAll("[^A-Za-z0-9_.+-]+", "_");
    }

    public static final class HistoryEntry {
        public int schema;
        public String version;
        public String publishedAt;
        public List<ModEntry> mods = new ArrayList<>();
        public List<ModChange> added = new ArrayList<>();
        public List<ModChange> removed = new ArrayList<>();
        public List<ModUpdate> updated = new ArrayList<>();
        public List<String> configChanges = new ArrayList<>();
    }

    public static final class HistoryIndex {
        public int schema;
        public List<HistorySummary> versions = new ArrayList<>();
    }

    public static final class HistorySummary {
        public String version;
        public String publishedAt;
        public String file;
        public int added;
        public int removed;
        public int updated;
    }

    public static final class ModEntry {
        public String id;
        public String version;
        public String file;
        public String sha512;
    }

    public static final class ModChange {
        public String id;
        public String version;
    }

    public static final class ModUpdate {
        public String id;
        public String from;
        public String to;
    }
}
