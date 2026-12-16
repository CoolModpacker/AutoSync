package dev.coolmodpacker.autosync.core.analyze;

import dev.coolmodpacker.autosync.core.Io;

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
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads the newest crash report and maps classes from its stack trace to
 * installed mod jars. Purely read-only: files are opened but never changed.
 */
public final class CrashReport {

    private static final long MAX_BYTES = 16L * 1024L * 1024L;
    private static final int MAX_CLASSES = 8000;
    private static final int MAX_RAW_STACK_LINES = 4000;
    private static final int MAX_STACK_LINES = 400;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern SLASH_CLASS =
        Pattern.compile("(?:[a-zA-Z_$][\\w$]*/)+[A-Za-z_$][\\w$]*(?:\\$[\\w$]+)*");

    public String file;
    public String path;
    public String time;
    public String description;
    public String minecraftVersion;
    public final List<Suspect> suspects = new ArrayList<>();
    public final List<String> stack = new ArrayList<>();

    private CrashReport() {
    }

    public static CrashReport loadLatest(Path gameDir, AnalysisResult analysis) throws IOException {
        Path crashDir = gameDir.resolve("crash-reports");
        if (!Files.isDirectory(crashDir)) {
            throw new IOException("Папка crash-reports не найдена");
        }
        Path newest = null;
        try (Stream<Path> stream = Files.list(crashDir)) {
            for (Path candidate : (Iterable<Path>) stream::iterator) {
                if (!Files.isRegularFile(candidate)
                    || !candidate.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".txt")) {
                    continue;
                }
                if (newest == null
                    || Files.getLastModifiedTime(candidate).toMillis()
                    > Files.getLastModifiedTime(newest).toMillis()) {
                    newest = candidate;
                }
            }
        }
        if (newest == null) {
            throw new IOException("В crash-reports нет файлов .txt");
        }
        if (Files.size(newest) > MAX_BYTES) {
            throw new IOException("Краш-лог слишком большой: " + newest.getFileName());
        }

        CrashReport report = new CrashReport();
        report.file = newest.getFileName().toString();
        report.path = gameDir.relativize(newest).toString().replace('\\', '/');
        report.time = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(Files.getLastModifiedTime(newest).toMillis()),
            ZoneId.systemDefault()).format(TIME);
        String text = Io.read(newest);
        Set<String> classes = new LinkedHashSet<>();
        List<String> rawStack = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (report.description == null && trimmed.startsWith("Description:")) {
                report.description = trimmed.substring("Description:".length()).trim();
            } else if (report.minecraftVersion == null
                && trimmed.startsWith("Minecraft Version:")) {
                report.minecraftVersion =
                    trimmed.substring("Minecraft Version:".length()).trim();
            }
            if (trimmed.startsWith("at ")) {
                String className = stackClass(trimmed);
                if (className != null && classes.size() < MAX_CLASSES) {
                    classes.add(className);
                }
                if (rawStack.size() < MAX_RAW_STACK_LINES) {
                    rawStack.add(trimmed);
                }
            } else if (trimmed.startsWith("Caused by:")) {
                Matcher matcher = SLASH_CLASS.matcher(trimmed);
                while (matcher.find() && classes.size() < MAX_CLASSES) {
                    classes.add(matcher.group().replace('/', '.'));
                }
            }
        }

        mapClasses(gameDir, analysis, report, classes, rawStack);
        Collections.sort(report.suspects, new Comparator<Suspect>() {
            @Override
            public int compare(Suspect first, Suspect second) {
                int left = first.classes.size();
                int right = second.classes.size();
                if (left != right) {
                    return right - left;
                }
                return first.file.compareToIgnoreCase(second.file);
            }
        });
        return report;
    }

    private static void mapClasses(Path gameDir, AnalysisResult analysis, CrashReport report,
                                   Set<String> classes, List<String> rawStack) throws IOException {
        if (classes.isEmpty()) {
            return;
        }
        Path mods = gameDir.resolve("mods");
        if (!Files.isDirectory(mods)) {
            return;
        }
        Map<String, AnalysisResult.ModInfo> byFile = new LinkedHashMap<>();
        if (analysis != null) {
            for (AnalysisResult.ModInfo mod : analysis.mods) {
                if (mod.file != null) {
                    byFile.put(mod.file.toLowerCase(Locale.ROOT), mod);
                }
            }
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
        Map<String, String> classToFile = new LinkedHashMap<>();
        for (Path jar : jars) {
            String relative = mods.relativize(jar).toString().replace('\\', '/');
            List<String> matched = new ArrayList<>();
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
                    if (classes.contains(className)) {
                        matched.add(className);
                        classToFile.put(className, relative);
                    }
                }
            } catch (IOException ignored) {
                // A broken jar cannot own classes; keep scanning the rest.
            }
            if (!matched.isEmpty()) {
                Suspect suspect = new Suspect();
                suspect.file = relative;
                suspect.classes.addAll(matched);
                AnalysisResult.ModInfo mod = byFile.get(relative.toLowerCase(Locale.ROOT));
                if (mod == null) {
                    mod = byFile.get(jar.getFileName().toString().toLowerCase(Locale.ROOT));
                }
                if (mod != null) {
                    suspect.modId = mod.modId;
                    suspect.name = mod.name;
                    suspect.version = mod.version;
                }
                report.suspects.add(suspect);
            }
        }
        for (String line : rawStack) {
            String className = stackClass(line);
            if (className != null && classToFile.containsKey(className)
                && report.stack.size() < MAX_STACK_LINES) {
                report.stack.add(line);
            }
        }
    }

    private static String stackClass(String line) {
        if (line == null) {
            return null;
        }
        String trimmed = line.trim();
        if (!trimmed.startsWith("at ")) {
            return null;
        }
        String value = trimmed.substring(3).trim();
        int paren = value.indexOf('(');
        if (paren >= 0) {
            value = value.substring(0, paren);
        }
        int slash = value.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < value.length()) {
            value = value.substring(slash + 1);
        }
        int dot = value.lastIndexOf('.');
        if (dot <= 0) {
            return null;
        }
        return value.substring(0, dot);
    }

    public static final class Suspect {
        public String file;
        public String modId;
        public String name;
        public String version;
        public final List<String> classes = new ArrayList<>();
    }
}
