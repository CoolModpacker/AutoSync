package dev.coolmodpacker.autosync.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Finds and deletes old mod files ending in .old. No archives and no trash:
 * the player confirms the list and the files are removed permanently.
 */
public final class ModCleanupService {

    private ModCleanupService() {
    }

    public static Scan scan(Path gameDir, ProgressListener listener) throws IOException {
        if (gameDir == null) {
            throw new IOException("Папка игры не задана");
        }
        Path mods = gameDir.resolve("mods");
        if (!Files.isDirectory(mods)) {
            throw new IOException("Папка mods не найдена");
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.list(mods)) {
            stream.filter(Files::isRegularFile)
                .filter(path -> ModFileService.isOldName(path.getFileName().toString()))
                .sorted()
                .limit(2000)
                .forEach(files::add);
        }
        Scan scan = new Scan();
        int total = files.size();
        int done = 0;
        for (Path path : files) {
            done++;
            if (Thread.currentThread().isInterrupted()) {
                throw new IOException("Сканирование прервано");
            }
            Candidate candidate = new Candidate();
            candidate.file = path.getFileName().toString();
            candidate.size = Files.size(path);
            scan.candidates.add(candidate);
            scan.candidateBytes += candidate.size;
            if (listener != null) {
                listener.update("Проверка .old: " + candidate.file, done, total);
            }
        }
        Collections.sort(scan.candidates, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate first, Candidate second) {
                return first.file.compareToIgnoreCase(second.file);
            }
        });
        return scan;
    }

    public static ApplyResult delete(Path gameDir, State state, List<String> selected,
                                     ProgressListener listener) throws IOException {
        if (selected == null || selected.isEmpty()) {
            throw new IOException("Не выбрано ни одного файла");
        }
        Scan scan = scan(gameDir, listener);
        Map<String, Candidate> allowed = new LinkedHashMap<>();
        for (Candidate candidate : scan.candidates) {
            allowed.put(candidate.file, candidate);
        }
        Set<String> names = new LinkedHashSet<>();
        for (String value : selected) {
            String name = ModFileService.validateName(value);
            if (!allowed.containsKey(name)) {
                throw new IOException("Файл .old не найден: " + name);
            }
            names.add(name);
        }
        if (names.isEmpty()) {
            throw new IOException("Не выбрано ни одного файла");
        }

        int deleted = 0;
        List<String> warnings = new ArrayList<>();
        Set<String> deletedNames = new LinkedHashSet<>();
        int index = 0;
        for (String name : names) {
            index++;
            if (Thread.currentThread().isInterrupted()) {
                throw new IOException("Удаление прервано");
            }
            if (listener != null) {
                listener.update("Удаление: " + name, index, names.size());
            }
            Path file = ModFileService.modFile(gameDir, name);
            try {
                if (Files.deleteIfExists(file)) {
                    deleted++;
                    deletedNames.add(name);
                }
            } catch (IOException exception) {
                if (warnings.size() < 5) {
                    String message = exception.getMessage() == null
                        ? exception.getClass().getSimpleName() : exception.getMessage();
                    warnings.add("Не удалось удалить " + name + ": " + message);
                }
            }
        }
        if (deleted > 0) {
            if (state.installed != null) {
                for (String name : deletedNames) {
                    state.installed.remove("mods/" + name);
                }
            }
            try {
                StateStore.save(gameDir, state);
            } catch (IOException exception) {
                warnings.add("Файлы удалены, состояние не сохранено: "
                    + (exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage()));
            }
        }
        return new ApplyResult(false, deleted, "Удалено файлов .old: " + deleted,
            warnings, null, false, null);
    }

    public static final class Scan {
        public final List<Candidate> candidates = new ArrayList<>();
        public long candidateBytes;
    }

    public static final class Candidate {
        public String file;
        public long size;
    }
}
