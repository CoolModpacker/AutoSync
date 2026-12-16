package dev.coolmodpacker.autosync.core;

import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.Analyzer;
import dev.coolmodpacker.autosync.core.analyze.DependencyTree;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Stream;

/**
 * Moves mod jars to the trash under autosync/removed, restores them and
 * deletes trash entries. Every operation is recorded in autosync/state.json.
 */
public final class ModTrashService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private ModTrashService() {
    }

    public static RemovalInfo inspect(Path gameDir, String name) throws IOException {
        RemovalInfo info = new RemovalInfo();
        if (gameDir == null || name == null) {
            return info;
        }
        AnalysisResult analysis = Analyzer.scan(gameDir, null);
        for (AnalysisResult.ModInfo mod : analysis.mods) {
            if (mod.file != null && mod.file.equalsIgnoreCase(name)) {
                info.mod = mod;
                break;
            }
        }
        if (info.mod == null || info.mod.modId == null) {
            return info;
        }
        DependencyTree tree = DependencyTree.build(analysis);
        for (DependencyTree.Dependent dependent : tree.dependentsOf(info.mod.modId)) {
            if (dependent.optional) {
                info.optional.add(dependent.mod);
            } else {
                info.required.add(dependent.mod);
            }
        }
        return info;
    }

    public static Path remove(Path gameDir, State state, String name) throws IOException {
        Path source = ModFileService.modFile(gameDir, name);
        if (!Files.isRegularFile(source)) {
            throw new IOException("Файл не найден: " + name);
        }
        String fileName = source.getFileName().toString();
        String hash = Hashes.sha512(source);
        long size = Files.size(source);
        Path removedRoot = removedRoot(gameDir);
        Path directory = uniqueDirectory(removedRoot, LocalDateTime.now().format(STAMP));
        Path target = directory.resolve("mods").resolve(fileName).normalize();
        if (!target.startsWith(removedRoot)) {
            throw new IOException("Недопустимое имя файла: " + name);
        }
        Files.createDirectories(target.getParent());
        move(source, target);

        if (state.removed == null) {
            state.removed = new LinkedHashMap<>();
        }
        String relative = removedRoot.relativize(target).toString().replace('\\', '/');
        State.RemovedFile record = new State.RemovedFile();
        record.file = fileName;
        record.path = relative;
        record.removedAt = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        record.sha512 = hash;
        record.size = size;
        state.removed.put(relative, record);
        String installedKey = "mods/" + fileName;
        InstalledFile previous = state.installed == null ? null : state.installed.remove(installedKey);
        try {
            StateStore.save(gameDir, state);
        } catch (IOException exception) {
            try {
                move(target, source);
                if (previous != null && state.installed != null) {
                    state.installed.put(installedKey, previous);
                }
            } catch (IOException rollbackError) {
                exception.addSuppressed(rollbackError);
            }
            state.removed.remove(relative);
            throw exception;
        }
        return target;
    }

    public static List<Entry> list(Path gameDir) throws IOException {
        Path removedRoot = removedRoot(gameDir);
        List<Entry> entries = new ArrayList<>();
        if (!Files.isDirectory(removedRoot)) {
            return entries;
        }
        try (Stream<Path> stream = Files.walk(removedRoot, 3)) {
            stream.filter(Files::isRegularFile)
                .filter(path -> ModFileService.isManagedName(path.getFileName().toString()))
                .filter(path -> path.getParent() != null
                    && "mods".equals(path.getParent().getFileName().toString()))
                .forEach(path -> {
                    try {
                        Entry entry = new Entry();
                        entry.path = path;
                        entry.name = path.getFileName().toString();
                        entry.relative = removedRoot.relativize(path).toString().replace('\\', '/');
                        entry.stamp = entry.relative.contains("/")
                            ? entry.relative.substring(0, entry.relative.indexOf('/')) : "";
                        entry.size = Files.size(path);
                        entries.add(entry);
                    } catch (IOException ignored) {
                        // A file can disappear while the list is built.
                    }
                });
        }
        Collections.sort(entries, new Comparator<Entry>() {
            @Override
            public int compare(Entry first, Entry second) {
                return second.relative.compareTo(first.relative);
            }
        });
        return entries;
    }

    public static Path restore(Path gameDir, State state, Entry entry) throws IOException {
        Path removedRoot = removedRoot(gameDir);
        Path source = safeEntry(removedRoot, entry);
        String fileName = source.getFileName().toString();
        Path target = ModFileService.modFile(gameDir, fileName);
        if (!Files.isRegularFile(source)) {
            throw new IOException("Файл корзины не найден: " + fileName);
        }
        if (Files.exists(target)) {
            throw new IOException("В папке mods уже есть файл: " + fileName);
        }
        move(source, target);
        String relative = removedRoot.relativize(source).toString().replace('\\', '/');
        State.RemovedFile record = state.removed == null ? null : state.removed.remove(relative);
        try {
            StateStore.save(gameDir, state);
        } catch (IOException exception) {
            try {
                move(target, source);
                if (record != null && state.removed != null) {
                    state.removed.put(relative, record);
                }
            } catch (IOException rollbackError) {
                exception.addSuppressed(rollbackError);
            }
            throw exception;
        }
        cleanEmpty(removedRoot, source.getParent());
        return target;
    }

    public static void delete(Path gameDir, State state, Entry entry) throws IOException {
        deleteEntry(gameDir, state, entry);
        StateStore.save(gameDir, state);
    }

    public static int purge(Path gameDir, State state) throws IOException {
        List<Entry> entries = list(gameDir);
        int deleted = 0;
        for (Entry entry : entries) {
            try {
                deleteEntry(gameDir, state, entry);
                deleted++;
            } catch (IOException ignored) {
                // Keep going: the remaining entries can still be removed.
            }
        }
        if (deleted > 0) {
            StateStore.save(gameDir, state);
        }
        return deleted;
    }

    private static void deleteEntry(Path gameDir, State state, Entry entry) throws IOException {
        Path removedRoot = removedRoot(gameDir);
        Path source = safeEntry(removedRoot, entry);
        if (Files.isRegularFile(source)) {
            Files.delete(source);
        }
        String relative = removedRoot.relativize(source).toString().replace('\\', '/');
        if (state.removed != null) {
            state.removed.remove(relative);
        }
        cleanEmpty(removedRoot, source.getParent());
    }

    private static Path safeEntry(Path removedRoot, Entry entry) throws IOException {
        if (entry == null || entry.path == null) {
            throw new IOException("Пустая запись корзины");
        }
        Path source = entry.path.toAbsolutePath().normalize();
        Path root = removedRoot.toAbsolutePath().normalize();
        if (!source.startsWith(root) || source.equals(root)) {
            throw new IOException("Файл вне корзины: " + entry.name);
        }
        ModFileService.validateName(source.getFileName().toString());
        Path parent = source.getParent();
        if (parent == null || !"mods".equals(parent.getFileName().toString())) {
            throw new IOException("Некорректная запись корзины: " + entry.name);
        }
        return source;
    }

    private static Path removedRoot(Path gameDir) {
        return StateStore.directory(gameDir).toAbsolutePath().normalize().resolve("removed");
    }

    private static Path uniqueDirectory(Path root, String stamp) throws IOException {
        Files.createDirectories(root);
        Path directory = root.resolve(stamp);
        int suffix = 2;
        while (Files.exists(directory)) {
            directory = root.resolve(stamp + "-" + suffix);
            suffix++;
        }
        return directory;
    }

    private static void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target);
        }
    }

    private static void cleanEmpty(Path removedRoot, Path directory) {
        Path root = removedRoot.toAbsolutePath().normalize();
        Path current = directory == null ? null : directory.toAbsolutePath().normalize();
        while (current != null && !current.equals(root) && current.startsWith(root)) {
            try (Stream<Path> stream = Files.list(current)) {
                if (stream.findAny().isPresent()) {
                    return;
                }
            } catch (IOException exception) {
                return;
            }
            try {
                Files.deleteIfExists(current);
            } catch (IOException exception) {
                return;
            }
            current = current.getParent();
        }
    }

    public static final class RemovalInfo {
        public AnalysisResult.ModInfo mod;
        public final List<AnalysisResult.ModInfo> required = new ArrayList<>();
        public final List<AnalysisResult.ModInfo> optional = new ArrayList<>();
    }

    public static final class Entry {
        public Path path;
        public String name;
        public String relative;
        public String stamp;
        public long size;
    }
}
