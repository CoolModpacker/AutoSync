package dev.coolmodpacker.autosync.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.coolmodpacker.autosync.core.analyze.ModrinthClient;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports the current instance as a Modrinth .mrpack file. Mods known to
 * Modrinth are written to modrinth.index.json, all other files are copied
 * into overrides so nothing is lost.
 */
public final class ModpackExporter {

    private static final long MAX_CONFIG_FILE = 8L * 1024 * 1024;
    private static final long MAX_CONFIG_TOTAL = 64L * 1024 * 1024;
    private static final long LOOKUP_PAUSE_MS = 260L;

    private ModpackExporter() {
    }

    public static Result export(Path gameDir, String name, String version, String loaderVersion,
                                boolean includeConfig, String loader, String gameVersion,
                                ProgressListener listener) throws Exception {
        Result result = new Result();
        Path mods = gameDir.resolve("mods");
        List<Path> jars = new ArrayList<>();
        if (Files.isDirectory(mods)) {
            try (Stream<Path> stream = Files.walk(mods, 1)) {
                stream.filter(Files::isRegularFile)
                    .filter(path -> isJar(path.getFileName().toString()))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()
                        .toLowerCase(Locale.ROOT)))
                    .forEach(jars::add);
            }
        }
        result.totalMods = jars.size();

        JsonObject index = new JsonObject();
        index.addProperty("formatVersion", 1);
        index.addProperty("game", "minecraft");
        index.addProperty("versionId", blank(version) ? "1.0.0" : version.trim());
        index.addProperty("name", blank(name) ? "AutoSync Pack" : name.trim());
        index.addProperty("summary", "Сборка AutoSync");
        JsonArray files = new JsonArray();
        index.add("files", files);
        JsonObject dependencies = new JsonObject();
        if (!blank(gameVersion)) {
            dependencies.addProperty("minecraft", gameVersion.trim());
        }
        String loaderKey = loaderKey(loader);
        if (!blank(loaderVersion)) {
            dependencies.addProperty(loaderKey, loaderVersion.trim());
        }
        index.add("dependencies", dependencies);

        List<OverrideEntry> overrides = new ArrayList<>();
        int indexNumber = 0;
        for (Path jar : jars) {
            indexNumber++;
            String fileName = jar.getFileName().toString();
            if (listener != null) {
                listener.update("Экспорт: " + fileName, indexNumber, jars.size());
            }
            long size = Files.size(jar);
            String sha1 = Hashes.sha1(jar);
            String sha512 = Hashes.sha512(jar);
            ModrinthClient.Latest latest = null;
            try {
                latest = ModrinthClient.versionByHash(sha512);
            } catch (Exception exception) {
                if (!notFound(exception)) {
                    result.warnings.add("Modrinth недоступен для " + fileName + ": "
                        + message(exception));
                }
            }
            if (latest != null && !blank(latest.url)) {
                JsonObject entry = new JsonObject();
                entry.addProperty("path", "mods/" + fileName);
                JsonObject hashes = new JsonObject();
                hashes.addProperty("sha1", sha1);
                hashes.addProperty("sha512", sha512);
                entry.add("hashes", hashes);
                JsonObject env = new JsonObject();
                env.addProperty("client", "required");
                env.addProperty("server", "required");
                entry.add("env", env);
                JsonArray downloads = new JsonArray();
                downloads.add(latest.url);
                entry.add("downloads", downloads);
                entry.addProperty("fileSize", size);
                files.add(entry);
                result.indexedMods++;
            } else {
                overrides.add(new OverrideEntry("mods/" + fileName, jar));
                result.overrideMods++;
                result.unresolved.add(fileName);
            }
            pause();
        }

        if (includeConfig) {
            Path config = gameDir.resolve("config");
            if (Files.isDirectory(config)) {
                long total = 0L;
                List<Path> configFiles = new ArrayList<>();
                try (Stream<Path> stream = Files.walk(config)) {
                    stream.filter(Files::isRegularFile).sorted().forEach(configFiles::add);
                }
                for (Path file : configFiles) {
                    long size = Files.size(file);
                    String relative = config.relativize(file).toString().replace('\\', '/');
                    if (size > MAX_CONFIG_FILE || total + size > MAX_CONFIG_TOTAL) {
                        result.warnings.add("Пропущен большой конфиг: config/" + relative);
                        continue;
                    }
                    overrides.add(new OverrideEntry("config/" + relative, file));
                    total += size;
                    result.configFiles++;
                }
            }
        }

        Path directory = StateStore.directory(gameDir).toAbsolutePath().normalize().resolve("exports");
        Files.createDirectories(directory);
        Path target = uniqueTarget(directory,
            safeName(blank(name) ? "AutoSync-Pack" : name) + "-"
                + safeName(blank(version) ? "1.0.0" : version) + ".mrpack");
        try {
            write(target, index, overrides, listener);
        } catch (Exception exception) {
            Files.deleteIfExists(target);
            throw exception;
        }
        result.file = target;
        return result;
    }

    private static void write(Path target, JsonObject index, List<OverrideEntry> overrides,
                              ProgressListener listener) throws IOException {
        try (OutputStream raw = Files.newOutputStream(target);
             ZipOutputStream zip = new ZipOutputStream(raw)) {
            ZipEntry indexEntry = new ZipEntry("modrinth.index.json");
            zip.putNextEntry(indexEntry);
            zip.write(Json.write(index).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            int done = 0;
            for (OverrideEntry override : overrides) {
                done++;
                if (listener != null) {
                    listener.update("Упаковка: " + override.path, done, overrides.size());
                }
                ZipEntry entry = new ZipEntry("overrides/" + override.path);
                zip.putNextEntry(entry);
                copy(override.source, zip);
                zip.closeEntry();
            }
        }
    }

    private static void copy(Path source, ZipOutputStream zip) throws IOException {
        try (InputStream input = Files.newInputStream(source)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                zip.write(buffer, 0, read);
            }
        }
    }

    private static Path uniqueTarget(Path directory, String fileName) {
        Path target = directory.resolve(fileName);
        if (!Files.exists(target)) {
            return target;
        }
        String base = fileName.endsWith(".mrpack")
            ? fileName.substring(0, fileName.length() - ".mrpack".length()) : fileName;
        for (int index = 2; index < 1000; index++) {
            Path candidate = directory.resolve(base + "-" + index + ".mrpack");
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        return directory.resolve(base + "-" + System.currentTimeMillis() + ".mrpack");
    }

    private static String loaderKey(String loader) {
        String value = loader == null ? "" : loader.toLowerCase(Locale.ROOT);
        if (value.contains("neo")) {
            return "neoforge";
        }
        if (value.contains("forge")) {
            return "forge";
        }
        return "fabric-loader";
    }

    private static boolean isJar(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jar");
    }

    private static String safeName(String value) {
        String cleaned = value.trim().replaceAll("[^A-Za-z0-9._-]+", "-")
            .replaceAll("^-+", "").replaceAll("-+$", "");
        if (cleaned.isEmpty()) {
            cleaned = "pack";
        }
        return cleaned.length() > 60 ? cleaned.substring(0, 60) : cleaned;
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static boolean notFound(Exception exception) {
        return message(exception).startsWith("HTTP 404");
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null
            ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    private static void pause() {
        try {
            Thread.sleep(LOOKUP_PAUSE_MS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class OverrideEntry {
        private final String path;
        private final Path source;

        private OverrideEntry(String path, Path source) {
            this.path = path;
            this.source = source;
        }
    }

    public static final class Result {
        public Path file;
        public int totalMods;
        public int indexedMods;
        public int overrideMods;
        public int configFiles;
        public final List<String> unresolved = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
    }
}
