/*
 * Portions adapted from Auto-Modpacker by A Simple Block (SimpleBlockDev).
 * https://github.com/SimpleBlockDev/Auto-Modpacker
 * Licensed under the MIT License. See THIRD_PARTY_NOTICES.txt.
 */
package dev.coolmodpacker.autosync.core.analyze;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.coolmodpacker.autosync.core.Hashes;
import dev.coolmodpacker.autosync.core.ProgressListener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Read-only mod jar analyzer. It inspects metadata, dependencies, conflicts,
 * duplicates and broken archives. No mod code is loaded or executed.
 */
public final class Analyzer {

    private static final long MAX_METADATA_BYTES = 4L * 1024 * 1024;
    private static final Set<String> BUILTIN = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "minecraft", "forge", "neoforge", "fabricloader", "fabric-loader", "fabric",
        "fabric-api", "fabric_api", "java", "quilt_loader", "quiltloader",
        "quilted_fabric_api", "quilt_loader", "javafml", "lowcodefml", "mcp")));

    private Analyzer() {
    }

    public static AnalysisResult scan(Path gameDir, ProgressListener listener) {
        AnalysisResult result = new AnalysisResult();
        result.generatedAt = Instant.now().toString();
        result.gameDir = gameDir.toAbsolutePath().normalize().toString();
        Path mods = gameDir.resolve("mods");
        List<Path> jars = listJars(mods, result);
        int index = 0;
        for (Path jar : jars) {
            index++;
            String label = mods.relativize(jar).toString().replace('\\', '/');
            if (listener != null) {
                listener.update("Анализ: " + label, index, jars.size());
            }
            AnalysisResult.ModInfo info = inspect(jar, label, result);
            if (info != null) {
                result.mods.add(info);
            }
        }
        result.mods.sort(Comparator.comparing(mod -> mod.file == null ? "" : mod.file));
        checkDuplicates(result);
        checkDependencies(result);
        fillStats(result);
        return result;
    }

    private static List<Path> listJars(Path mods, AnalysisResult result) {
        List<Path> jars = new ArrayList<>();
        if (!Files.isDirectory(mods)) {
            result.issues.add(new AnalysisResult.Issue("error", "mods",
                "Папка mods не найдена", "mods"));
            return jars;
        }
        try (Stream<Path> stream = Files.walk(mods)) {
            stream.filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                .filter(path -> !path.toString().replace('\\', '/').contains("/update/"))
                .sorted()
                .limit(2000)
                .forEach(jars::add);
        } catch (IOException exception) {
            result.issues.add(new AnalysisResult.Issue("error", "mods",
                "Не удалось прочитать mods: " + exception.getMessage(), "mods"));
        }
        return jars;
    }

    private static AnalysisResult.ModInfo inspect(Path jar, String label, AnalysisResult result) {
        AnalysisResult.ModInfo info = new AnalysisResult.ModInfo();
        info.file = label;
        try {
            info.size = Files.size(jar);
            info.sha512 = Hashes.sha512(jar);
        } catch (IOException exception) {
            info.error = exception.getMessage();
            result.issues.add(new AnalysisResult.Issue("error", "file",
                "Не удалось прочитать файл: " + exception.getMessage(), label));
            result.stats.broken++;
            return info;
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            countEntries(zip, info);
            if (readFabric(zip, info)) {
                return info;
            }
            if (readQuilt(zip, info)) {
                return info;
            }
            if (readForge(zip, info, "META-INF/neoforge.mods.toml", "neoforge")) {
                return info;
            }
            if (readForge(zip, info, "META-INF/mods.toml", "forge")) {
                return info;
            }
            if (readMcmodInfo(zip, info)) {
                return info;
            }
            info.side = "unknown";
            info.error = "Нет метаданных мода";
            result.issues.add(new AnalysisResult.Issue("warn", "metadata",
                "JAR без известных метаданных (fabric.mod.json, mods.toml, mcmod.info)", label));
            return info;
        } catch (Exception exception) {
            info.error = "Повреждённый JAR: " + exception.getMessage();
            result.stats.broken++;
            result.issues.add(new AnalysisResult.Issue("error", "jar",
                "Не удалось открыть JAR: " + exception.getMessage(), label));
            return info;
        }
    }

    private static boolean readFabric(ZipFile zip, AnalysisResult.ModInfo info) throws IOException {
        JsonObject json = readJson(zip, "fabric.mod.json");
        if (json == null) {
            return false;
        }
        info.loader = "fabric";
        info.modId = string(json, "id");
        info.name = string(json, "name");
        info.version = string(json, "version");
        String environment = string(json, "environment");
        info.side = "client".equalsIgnoreCase(environment) ? "client"
            : "server".equalsIgnoreCase(environment) ? "server" : "both";
        readFabricDependencies(json.getAsJsonObject("depends"), info.dependencies,
            true, "required");
        readFabricDependencies(json.getAsJsonObject("recommends"), info.dependencies,
            false, "optional");
        readFabricDependencies(json.getAsJsonObject("suggests"), info.dependencies,
            false, "optional");
        readFabricDependencies(json.getAsJsonObject("breaks"), info.breaks,
            false, "incompatible");
        return true;
    }

    private static void readFabricDependencies(JsonObject object, List<AnalysisResult.Dependency> target,
                                               boolean mandatory, String type) {
        if (object == null) {
            return;
        }
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            AnalysisResult.Dependency dependency = new AnalysisResult.Dependency();
            dependency.modId = entry.getKey();
            dependency.mandatory = mandatory;
            dependency.type = type;
            dependency.versionRange = valueString(entry.getValue());
            target.add(dependency);
        }
    }

    private static void countEntries(ZipFile zip, AnalysisResult.ModInfo info) {
        java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".class")) {
                info.classes++;
            }
            if (name.startsWith("assets/")) {
                info.assets++;
            }
            if (name.startsWith("data/")) {
                info.data++;
            }
            if (name.endsWith(".json") && name.contains("mixin")) {
                info.mixins++;
            }
        }
    }

    private static boolean readQuilt(ZipFile zip, AnalysisResult.ModInfo info) throws IOException {
        JsonObject json = readJson(zip, "quilt.mod.json");
        if (json == null) {
            return false;
        }
        JsonObject loader = json.getAsJsonObject("quilt_loader");
        if (loader == null) {
            return false;
        }
        info.loader = "quilt";
        info.modId = string(loader, "id");
        info.version = string(loader, "version");
        JsonObject metadata = loader.getAsJsonObject("metadata");
        info.name = metadata == null ? info.modId : string(metadata, "name");
        info.side = "both";
        JsonElement depends = loader.get("depends");
        if (depends != null && depends.isJsonArray()) {
            for (JsonElement element : depends.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject dependency = element.getAsJsonObject();
                AnalysisResult.Dependency infoDependency = new AnalysisResult.Dependency();
                infoDependency.modId = string(dependency, "id");
                infoDependency.versionRange = valueString(dependency.get("versions"));
                infoDependency.mandatory = true;
                info.dependencies.add(infoDependency);
            }
        }
        return true;
    }

    private static boolean readForge(ZipFile zip, AnalysisResult.ModInfo info, String entry, String loader)
        throws IOException {
        String text = readText(zip, entry);
        if (text == null) {
            return false;
        }
        List<TomlLite.Block> blocks = TomlLite.parse(text);
        Map<String, AnalysisResult.ModInfo> mods = new LinkedHashMap<>();
        for (TomlLite.Block block : blocks) {
            if (!"mods".equals(block.section)) {
                continue;
            }
            AnalysisResult.ModInfo mod = new AnalysisResult.ModInfo();
            mod.loader = loader;
            mod.modId = TomlLite.str(block.values, "modId", null);
            mod.name = TomlLite.str(block.values, "displayName", mod.modId);
            mod.version = TomlLite.str(block.values, "version", null);
            boolean clientOnly = TomlLite.bool(block.values, "clientSideOnly", false);
            boolean serverOnly = TomlLite.bool(block.values, "serverSideOnly", false);
            String displayTest = TomlLite.str(block.values, "displayTest", "");
            if (clientOnly || "IGNORE_ALL_VERSION".equalsIgnoreCase(displayTest)) {
                mod.side = "client";
            } else if (serverOnly) {
                mod.side = "server";
            } else {
                mod.side = "both";
            }
            if (mod.modId != null) {
                mods.put(mod.modId, mod);
            }
        }
        if (mods.isEmpty()) {
            return false;
        }
        for (TomlLite.Block block : blocks) {
            if (!block.section.startsWith("dependencies.")) {
                continue;
            }
            String owner = block.section.substring("dependencies.".length()).trim();
            AnalysisResult.ModInfo mod = mods.get(owner);
            if (mod == null) {
                continue;
            }
            String target = TomlLite.str(block.values, "modId", null);
            if (target == null) {
                continue;
            }
            AnalysisResult.Dependency dependency = new AnalysisResult.Dependency();
            dependency.modId = target;
            dependency.versionRange = TomlLite.str(block.values, "versionRange", null);
            dependency.mandatory = TomlLite.bool(block.values, "mandatory", true);
            dependency.type = TomlLite.str(block.values, "type", "required");
            dependency.side = TomlLite.str(block.values, "side", "BOTH");
            if ("incompatible".equalsIgnoreCase(dependency.type)) {
                mod.breaks.add(dependency);
            } else {
                mod.dependencies.add(dependency);
            }
        }
        AnalysisResult.ModInfo first = mods.values().iterator().next();
        info.loader = loader;
        info.modId = first.modId;
        info.name = first.name;
        info.version = first.version;
        info.side = first.side;
        if (mods.size() > 1) {
            // A jar may contain several mod ids. Keep the first as the main entry and
            // remember the rest as aliases through the project map.
            for (String id : mods.keySet()) {
                if (!id.equals(info.modId)) {
                    info.dependencies.addAll(mods.get(id).dependencies);
                    info.breaks.addAll(mods.get(id).breaks);
                }
            }
        }
        info.dependencies.addAll(first.dependencies);
        info.breaks.addAll(first.breaks);
        return true;
    }

    private static boolean readMcmodInfo(ZipFile zip, AnalysisResult.ModInfo info) throws IOException {
        String text = readText(zip, "mcmod.info");
        if (text == null) {
            return false;
        }
        JsonElement element = new JsonParser().parse(text);
        JsonArray array;
        if (element.isJsonArray()) {
            array = element.getAsJsonArray();
        } else if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            JsonElement list = object.get("modList");
            array = list != null && list.isJsonArray() ? list.getAsJsonArray() : new JsonArray();
            if (array.size() == 0) {
                array.add(object);
            }
        } else {
            return false;
        }
        if (array.size() == 0) {
            return false;
        }
        JsonObject mod = array.get(0).getAsJsonObject();
        info.loader = "legacy";
        info.modId = string(mod, "modid");
        info.name = string(mod, "name");
        info.version = string(mod, "version");
        boolean clientOnly = bool(mod, "clientSideOnly");
        boolean serverOnly = bool(mod, "serverSideOnly");
        info.side = clientOnly ? "client" : serverOnly ? "server" : "both";
        JsonElement required = mod.get("requiredMods");
        if (required != null && required.isJsonArray()) {
            for (JsonElement dependency : required.getAsJsonArray()) {
                ParsedDependency parsed = parseDependency(dependency.getAsString());
                AnalysisResult.Dependency entry = new AnalysisResult.Dependency();
                entry.modId = parsed.id;
                entry.versionRange = parsed.range;
                entry.mandatory = true;
                info.dependencies.add(entry);
            }
        }
        return true;
    }

    private static ParsedDependency parseDependency(String value) {
        if (value == null) {
            return new ParsedDependency(null, null);
        }
        int at = value.indexOf('@');
        if (at < 0) {
            return new ParsedDependency(value.trim(), null);
        }
        return new ParsedDependency(value.substring(0, at).trim(), value.substring(at + 1).trim());
    }

    private static void checkDuplicates(AnalysisResult result) {
        Map<String, List<AnalysisResult.ModInfo>> ids = new LinkedHashMap<>();
        Map<String, List<AnalysisResult.ModInfo>> hashes = new LinkedHashMap<>();
        for (AnalysisResult.ModInfo mod : result.mods) {
            if (mod.modId != null && !mod.modId.trim().isEmpty()) {
                ids.computeIfAbsent(mod.modId, key -> new ArrayList<>()).add(mod);
            }
            if (mod.sha512 != null) {
                hashes.computeIfAbsent(mod.sha512, key -> new ArrayList<>()).add(mod);
            }
        }
        for (Map.Entry<String, List<AnalysisResult.ModInfo>> entry : ids.entrySet()) {
            if (entry.getValue().size() > 1) {
                result.stats.duplicateIds++;
                List<String> files = new ArrayList<>();
                for (AnalysisResult.ModInfo mod : entry.getValue()) {
                    files.add(mod.file);
                }
                result.issues.add(new AnalysisResult.Issue("error", "duplicate-id",
                    "Дубликат modId " + entry.getKey() + ": " + String.join(", ", files),
                    entry.getValue().get(0).file));
            }
        }
        for (List<AnalysisResult.ModInfo> group : hashes.values()) {
            if (group.size() > 1) {
                result.stats.duplicateFiles++;
                List<String> files = new ArrayList<>();
                for (AnalysisResult.ModInfo mod : group) {
                    files.add(mod.file);
                }
                result.issues.add(new AnalysisResult.Issue("warn", "duplicate-file",
                    "Одинаковые JAR по SHA-512: " + String.join(", ", files), group.get(0).file));
            }
        }
    }

    private static void checkDependencies(AnalysisResult result) {
        Set<String> found = new LinkedHashSet<>();
        Set<String> missingSeen = new HashSet<>();
        for (AnalysisResult.ModInfo mod : result.mods) {
            if (mod.modId != null) {
                found.add(mod.modId.toLowerCase(Locale.ROOT));
            }
        }
        for (AnalysisResult.ModInfo mod : result.mods) {
            for (AnalysisResult.Dependency dependency : mod.dependencies) {
                if (dependency.modId == null || isBuiltin(dependency.modId)) {
                    continue;
                }
                if (dependency.type != null && dependency.type.equalsIgnoreCase("incompatible")) {
                    continue;
                }
                if (!found.contains(dependency.modId.toLowerCase(Locale.ROOT)) && dependency.mandatory) {
                    String key = dependency.modId.toLowerCase(Locale.ROOT) + "|"
                        + (mod.file == null ? "" : mod.file);
                    if (missingSeen.add(key)) {
                        result.stats.missingDependencies++;
                        result.issues.add(new AnalysisResult.Issue("warn", "missing-dependency",
                            "Не найдена зависимость " + dependency.modId
                                + (dependency.versionRange == null ? "" : " " + dependency.versionRange)
                                + " для " + mod.name,
                            mod.file));
                        AnalysisResult.MissingDependency missing = new AnalysisResult.MissingDependency();
                        missing.modId = dependency.modId;
                        missing.versionRange = dependency.versionRange;
                        missing.requiredBy = mod.name == null ? mod.modId : mod.name;
                        missing.file = mod.file;
                        missing.side = dependency.side;
                        result.missingDependencies.add(missing);
                    }
                }
            }
            for (AnalysisResult.Dependency conflict : mod.breaks) {
                if (conflict.modId != null && found.contains(conflict.modId.toLowerCase(Locale.ROOT))) {
                    result.stats.conflicts++;
                    result.issues.add(new AnalysisResult.Issue("error", "conflict",
                        "Конфликт: " + mod.name + " несовместим с " + conflict.modId,
                        mod.file));
                }
            }
        }
    }

    private static void fillStats(AnalysisResult result) {
        result.stats.total = result.mods.size();
        for (AnalysisResult.ModInfo mod : result.mods) {
            switch (mod.side == null ? "unknown" : mod.side) {
                case "client":
                    result.stats.client++;
                    break;
                case "server":
                    result.stats.server++;
                    break;
                case "both":
                    result.stats.both++;
                    break;
                default:
                    result.stats.unknown++;
                    break;
            }
        }
    }

    static boolean isBuiltin(String modId) {
        return BUILTIN.contains(modId.toLowerCase(Locale.ROOT));
    }

    private static JsonObject readJson(ZipFile zip, String entry) throws IOException {
        String text = readText(zip, entry);
        if (text == null) {
            return null;
        }
        JsonElement element = new JsonParser().parse(text);
        return element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static String readText(ZipFile zip, String entry) throws IOException {
        ZipEntry zipEntry = zip.getEntry(entry);
        if (zipEntry == null || zipEntry.isDirectory()) {
            return null;
        }
        if (zipEntry.getSize() > MAX_METADATA_BYTES) {
            throw new IOException("Слишком большой файл метаданных: " + entry);
        }
        try (InputStream input = zip.getInputStream(zipEntry)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                output.write(buffer, 0, read);
                if (output.size() > MAX_METADATA_BYTES) {
                    throw new IOException("Слишком большой файл метаданных: " + entry);
                }
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String string(JsonObject json, String key) {
        JsonElement element = json == null ? null : json.get(key);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    private static boolean bool(JsonObject json, String key) {
        JsonElement element = json == null ? null : json.get(key);
        return element != null && !element.isJsonNull() && element.getAsBoolean();
    }

    private static String valueString(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (element.isJsonArray()) {
            List<String> values = new ArrayList<>();
            for (JsonElement item : element.getAsJsonArray()) {
                values.add(item.getAsString());
            }
            return String.join(", ", values);
        }
        return element.getAsString();
    }

    private static final class ParsedDependency {
        private final String id;
        private final String range;

        private ParsedDependency(String id, String range) {
            this.id = id;
            this.range = range;
        }
    }
}
