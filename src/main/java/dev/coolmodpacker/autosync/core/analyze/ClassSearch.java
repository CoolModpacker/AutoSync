package dev.coolmodpacker.autosync.core.analyze;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Read-only lookup of class and package names inside installed mod jars.
 * The query accepts dots or slashes, for example {@code com.example.Mod}
 * or {@code com/example}.
 */
public final class ClassSearch {

    private static final int LIMIT = 300;

    private ClassSearch() {
    }

    public static Result search(Path gameDir, String query) throws IOException {
        if (query == null || query.trim().isEmpty()) {
            throw new IOException("Введите класс или пакет");
        }
        String raw = query.trim();
        String dotted = raw.replace('/', '.').toLowerCase(Locale.ROOT);
        String slashed = raw.replace('.', '/').toLowerCase(Locale.ROOT);
        Result result = new Result();
        Path mods = gameDir.resolve("mods");
        if (!Files.isDirectory(mods)) {
            throw new IOException("Папка mods не найдена");
        }
        List<Path> jars = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(mods)) {
            stream.filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)
                    .endsWith(".jar"))
                .filter(path -> !path.toString().replace('\\', '/').contains("/update/"))
                .sorted()
                .limit(2000)
                .forEach(jars::add);
        }
        result.jars = jars.size();
        for (Path jar : jars) {
            if (Thread.currentThread().isInterrupted()) {
                return result;
            }
            String relative = mods.relativize(jar).toString().replace('\\', '/');
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || !name.endsWith(".class")) {
                        continue;
                    }
                    String className = name.substring(0, name.length() - ".class".length())
                        .replace('/', '.');
                    String nameLower = name.toLowerCase(Locale.ROOT);
                    String classLower = className.toLowerCase(Locale.ROOT);
                    if (!classLower.contains(dotted) && !nameLower.contains(slashed)) {
                        continue;
                    }
                    if (result.matches.size() >= LIMIT) {
                        result.truncated = true;
                        return result;
                    }
                    Match match = new Match();
                    match.file = relative;
                    match.entry = name;
                    match.className = className;
                    result.matches.add(match);
                }
            } catch (IOException exception) {
                result.errors++;
            }
        }
        Collections.sort(result.matches, new Comparator<Match>() {
            @Override
            public int compare(Match first, Match second) {
                int byFile = first.file.compareToIgnoreCase(second.file);
                return byFile != 0 ? byFile : first.className.compareToIgnoreCase(second.className);
            }
        });
        return result;
    }

    public static final class Result {
        public int jars;
        public int errors;
        public boolean truncated;
        public final List<Match> matches = new ArrayList<>();
    }

    public static final class Match {
        public String file;
        public String entry;
        public String className;
    }
}
