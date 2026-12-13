/*
 * Portions adapted from Auto-Modpacker by A Simple Block (SimpleBlockDev).
 * https://github.com/SimpleBlockDev/Auto-Modpacker
 * Licensed under the MIT License. See THIRD_PARTY_NOTICES.txt.
 */
package dev.coolmodpacker.autosync.core.analyze;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolmodpacker.autosync.core.Hashes;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.PackFile;
import dev.coolmodpacker.autosync.core.PackManifest;
import dev.coolmodpacker.autosync.core.ProgressListener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import dev.coolmodpacker.autosync.core.Io;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Builds manifests/<loader>-<mc>.json from a scanned pack. Download URLs come
 * from Modrinth (matched by SHA-512) or from autosync/publish/sources.json.
 */
public final class ManifestExporter {

    private static final long MAX_CONFIG_BYTES = 4L * 1024 * 1024;
    private static final long MAX_CONFIG_TOTAL = 16L * 1024 * 1024;

    private ManifestExporter() {
    }

    public static Result export(Path gameDir, AnalysisResult analysis, String version, String loader,
                                String gameVersion, ProgressListener listener) throws Exception {
        Result result = new Result();
        Path mods = gameDir.resolve("mods");
        Map<String, Source> sources = loadSources(gameDir);
        PackManifest manifest = new PackManifest();
        manifest.schema = 1;
        manifest.version = version;
        manifest.minecraft = gameVersion;
        manifest.loader = loader;
        manifest.allowedRoots = Arrays.asList("mods", "config");

        int index = 0;
        for (AnalysisResult.ModInfo mod : analysis.mods) {
            index++;
            if (listener != null) {
                listener.update("Манифест: " + mod.name, index, analysis.mods.size());
            }
            if (mod.file == null || mod.modId == null) {
                result.unresolved.add(mod.file == null ? "?" : mod.file);
                continue;
            }
            Source source = sources.get(mod.file);
            if (source == null) {
                source = sources.get(mod.modId);
            }
            String url = source == null ? null : source.url;
            String sha512 = source == null ? null : source.sha512;
            if (url == null) {
                try {
                    ModrinthClient.Latest latest = ModrinthClient.versionByHash(mod.sha512);
                    if (latest != null) {
                        url = latest.url;
                        sha512 = latest.sha512;
                    }
                } catch (Exception ignored) {
                    // Not on Modrinth or temporarily unavailable.
                }
            }
            if (url == null) {
                result.unresolved.add(mod.file);
                continue;
            }
            PackFile file = new PackFile();
            file.path = "mods/" + mod.file;
            file.url = url;
            file.sha512 = sha512 == null ? mod.sha512 : sha512;
            file.size = mod.size;
            file.modId = mod.modId;
            manifest.files.add(file);
        }

        Path config = gameDir.resolve("config");
        long configTotal = 0L;
        if (Files.isDirectory(config)) {
            try (Stream<Path> stream = Files.walk(config)) {
                List<Path> files = stream.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
                for (Path file : files) {
                    long size = Files.size(file);
                    if (size > MAX_CONFIG_BYTES || configTotal + size > MAX_CONFIG_TOTAL) {
                        result.warnings.add("Пропущен большой конфиг: "
                            + gameDir.relativize(file).toString().replace('\\', '/'));
                        continue;
                    }
                    byte[] bytes = Files.readAllBytes(file);
                    PackFile configFile = new PackFile();
                    configFile.path = gameDir.relativize(file).toString().replace('\\', '/');
                    configFile.content = Base64.getEncoder().encodeToString(bytes);
                    configFile.encoding = "base64";
                    configFile.sha512 = Hashes.sha512(bytes);
                    configFile.size = (long) bytes.length;
                    manifest.files.add(configFile);
                    configTotal += bytes.length;
                }
            }
        }

        Path directory = gameDir.resolve("manifests");
        Files.createDirectories(directory);
        Path target = directory.resolve(loader + "-" + gameVersion + ".json");
        Io.write(target, Json.write(manifest) + "\n");
        result.path = target;
        result.complete = result.unresolved.isEmpty();
        result.modCount = manifest.files.size();
        return result;
    }

    private static Map<String, Source> loadSources(Path gameDir) {
        Map<String, Source> result = new LinkedHashMap<>();
        Path path = gameDir.resolve("autosync").resolve("publish").resolve("sources.json");
        if (!Files.isRegularFile(path)) {
            return result;
        }
        try {
            JsonObject root = Json.object(Io.read(path));
            JsonObject sources = root.has("sources") && root.get("sources").isJsonObject()
                ? root.getAsJsonObject("sources") : root;
            for (Map.Entry<String, JsonElement> entry : sources.entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject object = entry.getValue().getAsJsonObject();
                Source source = new Source();
                source.url = object.has("url") ? object.get("url").getAsString() : null;
                source.sha512 = object.has("sha512") ? object.get("sha512").getAsString() : null;
                if (source.url != null) {
                    result.put(entry.getKey(), source);
                }
            }
        } catch (Exception ignored) {
            // A broken sources file simply falls back to Modrinth.
        }
        return result;
    }

    public static final class Result {
        public Path path;
        public boolean complete;
        public int modCount;
        public final List<String> unresolved = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
    }

    private static final class Source {
        String url;
        String sha512;
    }
}
