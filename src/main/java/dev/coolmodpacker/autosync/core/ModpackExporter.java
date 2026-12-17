package dev.coolmodpacker.autosync.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.coolmodpacker.autosync.core.analyze.CurseForgeClient;
import dev.coolmodpacker.autosync.core.analyze.Fingerprints;
import dev.coolmodpacker.autosync.core.analyze.ModrinthClient;
import dev.coolmodpacker.autosync.core.export.ExportFormat;
import dev.coolmodpacker.autosync.core.export.ExportRules;
import dev.coolmodpacker.autosync.core.publish.SafePublication;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports the current instance or a safe publication in four formats:
 * a friend archive, Modrinth .mrpack, CurseForge .zip and MCBBS .zip.
 * Export never changes pack files and never creates or reads owner keys or
 * GitHub tokens; archives are written atomically through a .part file.
 */
public final class ModpackExporter {

    private static final long LOOKUP_PAUSE_MS = 180L;

    private ModpackExporter() {
    }

    /** Legacy entry point kept for older callers; exports a Modrinth .mrpack. */
    public static Result export(Path gameDir, String name, String version, String loaderVersion,
                                boolean includeConfig, String loader, String gameVersion,
                                ProgressListener listener) throws Exception {
        return export(gameDir, name, version, loaderVersion, ExportFormat.MRPACK, loader,
            gameVersion, includeConfig, listener);
    }

    public static Result export(Path gameDir, String name, String version, String loaderVersion,
                                ExportFormat format, String loader, String gameVersion,
                                ProgressListener listener) throws Exception {
        return export(gameDir, name, version, loaderVersion, format, loader, gameVersion, true,
            listener);
    }

    public static Result export(Path gameDir, String name, String version, String loaderVersion,
                                ExportFormat format, String loader, String gameVersion,
                                boolean includeConfig, ProgressListener listener) throws Exception {
        if (format == null) {
            format = ExportFormat.MRPACK;
        }
        return exportAll(gameDir, name, version, loaderVersion, Collections.singletonList(format),
            loader, gameVersion, includeConfig, listener);
    }

    public static Result exportAll(Path gameDir, String name, String version, String loaderVersion,
                                   List<ExportFormat> formats, String loader, String gameVersion,
                                   ProgressListener listener) throws Exception {
        return exportAll(gameDir, name, version, loaderVersion, formats, loader, gameVersion, true,
            listener);
    }

    public static Result exportAll(Path gameDir, String name, String version, String loaderVersion,
                                   List<ExportFormat> formats, String loader, String gameVersion,
                                   boolean includeConfig, ProgressListener listener) throws Exception {
        Path root = gameDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IOException("Папка игры не найдена: " + root);
        }
        List<ExportFormat> selected = selectedFormats(formats);
        String packName = blank(name) ? "AutoSync Pack" : name.trim();
        String packVersion = blank(version) ? "1.0.0" : version.trim();
        Result result = new Result();
        result.safe = false;
        result.format = selected.get(0);
        result.totalMods = 0;

        if (listener != null) {
            listener.update("Поиск модов для экспорта...", 0, -1);
        }
        List<Path> localFiles = ExportRules.listFiles(root, includeConfig);
        List<LocalMod> mods = new ArrayList<>();
        for (Path file : localFiles) {
            String relative = ExportRules.relative(root, file);
            if (ExportRules.isModJar(relative)) {
                LocalMod mod = new LocalMod();
                mod.file = file;
                mod.relative = relative;
                mod.fileName = file.getFileName().toString();
                mod.sha1 = Hashes.sha1(file);
                mod.sha512 = Hashes.sha512(file);
                mod.size = Files.size(file);
                try {
                    mod.fingerprint = Fingerprints.of(file);
                } catch (Exception ignored) {
                    mod.fingerprint = 0L;
                }
                mods.add(mod);
            }
        }
        mods.sort(Comparator.comparing(mod -> mod.relative.toLowerCase(Locale.ROOT)));
        result.totalMods = mods.size();

        Map<Long, CurseForgeClient.Match> curseMatches = new LinkedHashMap<>();
        List<Long> fingerprints = new ArrayList<>();
        for (LocalMod mod : mods) {
            if (mod.fingerprint != 0L) {
                fingerprints.add(mod.fingerprint);
            }
        }
        if (!fingerprints.isEmpty()) {
            if (listener != null) {
                listener.update("Поиск модов в CurseForge...", 0, mods.size());
            }
            try {
                curseMatches = CurseForgeClient.matchFingerprints(fingerprints);
            } catch (Exception exception) {
                result.warnings.add("CurseForge недоступен: " + message(exception));
            }
        }
        int lookedUp = 0;
        for (LocalMod mod : mods) {
            lookedUp++;
            if (listener != null) {
                listener.update("Проверка мода: " + mod.fileName, lookedUp, mods.size());
            }
            try {
                ModrinthClient.Latest latest = ModrinthClient.versionByHash(mod.sha512);
                if (latest != null && !blank(latest.url)) {
                    mod.modrinth = latest;
                }
            } catch (Exception exception) {
                if (!notFound(exception)) {
                    result.warnings.add("Modrinth недоступен для " + mod.fileName + ": "
                        + message(exception));
                }
            }
            if (mod.fingerprint != 0L) {
                CurseForgeClient.Match match = curseMatches.get(mod.fingerprint);
                if (match != null && match.file != null && parseId(match.projectId) > 0
                    && match.file.id > 0) {
                    mod.curse = match;
                }
            }
            pause();
        }

        Path exports = exportsDirectory(gameDir);
        String base = safeName(packName) + "-" + safeName(packVersion);
        try {
            for (ExportFormat format : selected) {
                Path target = uniqueTarget(exports, fileName(base, format), format.extension());
                Path file = writeAtomically(exports, target, zip -> {
                    switch (format) {
                        case FRIEND_ARCHIVE:
                            writeManualFriend(zip, root, localFiles, packName, packVersion, listener);
                            break;
                        case MRPACK:
                            writeManualMrpack(zip, root, localFiles, mods, packName, packVersion,
                                loaderVersion, loader, gameVersion, result, listener);
                            break;
                        case CURSEFORGE:
                            writeManualCurseforge(zip, root, localFiles, mods, packName, packVersion,
                                loaderVersion, loader, gameVersion, result, listener);
                            break;
                        case MCBBS:
                            writeManualMcbbs(zip, root, localFiles, mods, packName, packVersion,
                                loaderVersion, loader, gameVersion, result, listener);
                            break;
                        default:
                            throw new IOException("Неизвестный формат экспорта");
                    }
                }, listener);
                result.files.put(format, file);
                result.exported.add(file);
            }
        } finally {
            // Exports never modify the source instance; nothing to clean here.
        }
        result.file = result.exported.isEmpty() ? null : result.exported.get(result.exported.size() - 1);
        return result;
    }

    public static Result exportSafeAll(Path gameDir, SafePublication publication,
                                       ProgressListener listener) throws Exception {
        return exportSafe(gameDir, publication, Arrays.asList(ExportFormat.values()), listener);
    }

    public static Result exportSafe(Path gameDir, SafePublication publication, ExportFormat format,
                                    ProgressListener listener) throws Exception {
        if (format == null) {
            format = ExportFormat.FRIEND_ARCHIVE;
        }
        return exportSafe(gameDir, publication, Collections.singletonList(format), listener);
    }

    public static Result exportSafe(Path gameDir, SafePublication publication,
                                    List<ExportFormat> formats, ProgressListener listener)
        throws Exception {
        if (publication == null) {
            throw new IOException("Нет безопасной публикации для экспорта");
        }
        SafePublication snapshot = copyPublication(publication);
        snapshot.normalize();
        List<String> errors = snapshot.validate();
        if (!errors.isEmpty()) {
            throw new IOException(String.join("\n", errors));
        }
        if (snapshot.mods == null || snapshot.mods.isEmpty()) {
            throw new IOException("В безопасной публикации нет модов");
        }
        Path root = gameDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IOException("Папка игры не найдена: " + root);
        }
        List<ExportFormat> selected = selectedFormats(formats);
        Result result = new Result();
        result.safe = true;
        result.format = selected.get(0);
        result.safePublicationId = snapshot.id;
        result.totalMods = snapshot.mods.size();
        Path exports = exportsDirectory(gameDir);
        Path staging = Files.createTempDirectory(exports, ".export-");
        try {
            List<PreparedMod> prepared = downloadSafeMods(snapshot, staging, result, listener);
            List<Path> localFiles = new ArrayList<>();
            for (Path file : ExportRules.listFiles(root, true)) {
                String relative = ExportRules.relative(root, file);
                if (!relative.startsWith("mods/")) {
                    localFiles.add(file);
                }
            }
            String base = safeName(snapshot.name) + "-" + safeName(snapshot.version);
            for (ExportFormat format : selected) {
                Path target = uniqueTarget(exports, fileName(base, format), format.extension());
                Path file = writeAtomically(exports, target, zip -> {
                    switch (format) {
                        case FRIEND_ARCHIVE:
                            writeSafeFriend(zip, root, localFiles, prepared, snapshot, listener);
                            break;
                        case MRPACK:
                            writeSafeMrpack(zip, root, localFiles, prepared, snapshot, listener);
                            break;
                        case CURSEFORGE:
                            writeSafeCurseforge(zip, root, localFiles, prepared, snapshot, result,
                                listener);
                            break;
                        case MCBBS:
                            writeSafeMcbbs(zip, root, localFiles, prepared, snapshot, result,
                                listener);
                            break;
                        default:
                            throw new IOException("Неизвестный формат экспорта");
                    }
                }, listener);
                result.files.put(format, file);
                result.exported.add(file);
            }
        } finally {
            deleteRecursively(staging);
        }
        result.file = result.exported.isEmpty() ? null : result.exported.get(result.exported.size() - 1);
        return result;
    }

    /**
     * Deep copy so exportSafe never modifies the caller's publication in
     * memory. Hashes computed while downloading live only in PreparedMod.
     */
    private static SafePublication copyPublication(SafePublication source) {
        SafePublication copy = new SafePublication();
        copy.schema = source.schema;
        copy.id = source.id;
        copy.name = source.name;
        copy.version = source.version;
        copy.description = source.description;
        copy.author = source.author;
        copy.loader = source.loader;
        copy.loaderVersion = source.loaderVersion;
        copy.minecraftVersion = source.minecraftVersion;
        copy.createdAt = source.createdAt;
        copy.updatedAt = source.updatedAt;
        copy.mods = new ArrayList<>();
        if (source.mods != null) {
            for (SafePublication.Mod mod : source.mods) {
                if (mod == null) {
                    continue;
                }
                SafePublication.Mod item = new SafePublication.Mod();
                item.source = mod.source;
                item.projectId = mod.projectId;
                item.versionId = mod.versionId;
                item.fileId = mod.fileId;
                item.slug = mod.slug;
                item.name = mod.name;
                item.author = mod.author;
                item.version = mod.version;
                item.fileName = mod.fileName;
                item.downloadUrl = mod.downloadUrl;
                item.sha1 = mod.sha1;
                item.sha512 = mod.sha512;
                item.size = mod.size;
                item.downloads = mod.downloads;
                copy.mods.add(item);
            }
        }
        return copy;
    }

    private static List<PreparedMod> downloadSafeMods(SafePublication publication, Path staging,
                                                     Result result, ProgressListener listener)
        throws IOException, InterruptedException {
        Path downloads = staging.resolve("downloads");
        Files.createDirectories(downloads);
        List<PreparedMod> prepared = new ArrayList<>();
        Set<String> usedNames = new HashSet<>();
        int index = 0;
        for (SafePublication.Mod mod : publication.mods) {
            index++;
            if (mod == null) {
                continue;
            }
            if (blank(mod.downloadUrl)) {
                throw new IOException("У мода " + mod.displayName() + " нет ссылки на скачивание");
            }
            String sourceName = blank(mod.fileName) ? mod.displayName() + ".jar" : mod.fileName.trim();
            sourceName = sourceName.replace('\\', '/');
            int slash = sourceName.lastIndexOf('/');
            if (slash >= 0) {
                sourceName = sourceName.substring(slash + 1);
            }
            sourceName = safeFileName(sourceName);
            String unique = uniqueModName(sourceName, usedNames);
            Path destination = downloads.resolve(unique);
            if (listener != null) {
                listener.update("Скачивание: " + mod.displayName() + " (" + index + "/"
                    + publication.mods.size() + ")", 0, -1);
            }
            Http.download(mod.downloadUrl, destination,
                (text, done, total) -> {
                    if (listener != null) {
                        listener.update("Скачивание: " + mod.displayName(), done, total);
                    }
                }, "Скачивание: " + mod.displayName());
            long actualSize = Files.size(destination);
            String actualSha1 = Hashes.sha1(destination);
            String actualSha512 = Hashes.sha512(destination);
            if (!blank(mod.sha1) && !actualSha1.equalsIgnoreCase(mod.sha1.trim())) {
                throw new IOException("SHA-1 не совпадает: " + mod.displayName());
            }
            if (!blank(mod.sha512) && !actualSha512.equalsIgnoreCase(mod.sha512.trim())) {
                throw new IOException("SHA-512 не совпадает: " + mod.displayName());
            }
            if (mod.size != null && mod.size > 0 && mod.size != actualSize) {
                throw new IOException("Размер файла не совпадает: " + mod.displayName());
            }
            PreparedMod entry = new PreparedMod();
            entry.mod = mod;
            entry.file = destination;
            entry.fileName = unique;
            entry.projectId = mod.projectId;
            entry.fileId = mod.fileId;
            entry.version = mod.version;
            entry.author = mod.author;
            entry.source = mod.source;
            entry.url = mod.downloadUrl.trim();
            entry.sha1 = actualSha1;
            entry.sha512 = actualSha512;
            entry.size = actualSize;
            prepared.add(entry);
            pause();
        }
        if (prepared.isEmpty()) {
            throw new IOException("В безопасной публикации нет пригодных модов");
        }
        return prepared;
    }

    private static void writeManualFriend(ZipOutputStream zip, Path root, List<Path> localFiles,
                                          String name, String version, ProgressListener listener)
        throws IOException {
        int done = 0;
        int total = localFiles.size() + 1;
        for (Path file : localFiles) {
            String relative = ExportRules.relative(root, file);
            writeFile(zip, relative, file, "Упаковка: " + relative, ++done, total, listener);
        }
        writeText(zip, "README.txt", friendReadme(name, version, null), "README.txt",
            ++done, total, listener);
    }

    private static void writeSafeFriend(ZipOutputStream zip, Path root, List<Path> localFiles,
                                        List<PreparedMod> mods, SafePublication publication,
                                        ProgressListener listener) throws IOException {
        int done = 0;
        int total = localFiles.size() + mods.size() + 1;
        for (Path file : localFiles) {
            String relative = ExportRules.relative(root, file);
            writeFile(zip, relative, file, "Упаковка: " + relative, ++done, total, listener);
        }
        for (PreparedMod mod : mods) {
            String path = "mods/" + mod.fileName;
            writeFile(zip, path, mod.file, "Упаковка мода: " + mod.fileName, ++done, total, listener);
        }
        writeText(zip, "README.txt", friendReadme(publication.name, publication.version, mods),
            "README.txt", ++done, total, listener);
    }

    private static String friendReadme(String name, String version, List<PreparedMod> mods) {
        StringBuilder text = new StringBuilder();
        text.append("Сборка: ").append(name).append(" ").append(version).append("\n");
        text.append("Подготовлено AutoSync. Архив не содержит ключей, токенов и секретов.\n");
        text.append("Распакуйте архив в папку игры и запустите Minecraft.\n");
        if (mods != null) {
            text.append("\nМоды безопасной публикации (").append(mods.size()).append("):\n");
            for (PreparedMod mod : mods) {
                text.append("- ").append(mod.mod.displayName());
                if (!blank(mod.version)) {
                    text.append(" ").append(mod.version);
                }
                text.append(" [").append(mod.sourceLabel()).append("]\n");
            }
        }
        return text.toString();
    }

    private static void writeManualMrpack(ZipOutputStream zip, Path root, List<Path> localFiles,
                                          List<LocalMod> mods, String name, String version,
                                          String loaderVersion, String loader, String gameVersion,
                                          Result result, ProgressListener listener) throws IOException {
        JsonObject index = baseMrpackIndex(name, version, loaderVersion, loader, gameVersion);
        JsonArray files = new JsonArray();
        index.add("files", files);
        Map<String, Path> overrides = new LinkedHashMap<>();
        int indexed = 0;
        for (LocalMod mod : mods) {
            String downloadUrl = null;
            if (mod.modrinth != null && !blank(mod.modrinth.url)) {
                downloadUrl = mod.modrinth.url;
            } else if (mod.curse != null) {
                downloadUrl = curseDownloadUrl(mod.curse);
            }
            if (blank(downloadUrl)) {
                overrides.put("overrides/" + mod.relative, mod.file);
                result.unresolved.add(mod.fileName);
                continue;
            }
            JsonObject entry = mrpackFile(mod.relative, mod.sha1, mod.sha512, mod.size, downloadUrl);
            files.add(entry);
            indexed++;
            result.indexedMods++;
        }
        for (Path file : localFiles) {
            String relative = ExportRules.relative(root, file);
            if (relative.startsWith("mods/") && relative.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                boolean resolved = false;
                for (LocalMod mod : mods) {
                    if (mod.relative.equals(relative)) {
                        resolved = !blank(mod.modrinth != null ? mod.modrinth.url
                            : mod.curse == null ? null : curseDownloadUrl(mod.curse));
                        break;
                    }
                }
                if (resolved) {
                    continue;
                }
            }
            overrides.put("overrides/" + relative, file);
        }
        result.overrideMods += countOverrideJars(overrides, "overrides/mods/");
        writeJsonEntry(zip, "modrinth.index.json", index);
        writeOverrideEntries(zip, overrides, listener);
    }

    private static void writeSafeMrpack(ZipOutputStream zip, Path root, List<Path> localFiles,
                                        List<PreparedMod> mods, SafePublication publication,
                                        ProgressListener listener) throws IOException {
        JsonObject index = baseMrpackIndex(publication.name, publication.version,
            publication.loaderVersion, publication.loader, publication.minecraftVersion);
        if (!blank(publication.description)) {
            index.addProperty("summary", publication.description);
        }
        JsonArray files = new JsonArray();
        index.add("files", files);
        for (PreparedMod mod : mods) {
            files.add(mrpackFile("mods/" + mod.fileName, mod.sha1, mod.sha512, mod.size, mod.url));
        }
        Map<String, Path> overrides = new LinkedHashMap<>();
        for (Path file : localFiles) {
            String relative = ExportRules.relative(root, file);
            overrides.put("overrides/" + relative, file);
        }
        writeJsonEntry(zip, "modrinth.index.json", index);
        writeOverrideEntries(zip, overrides, listener);
    }

    private static JsonObject baseMrpackIndex(String name, String version, String loaderVersion,
                                              String loader, String gameVersion) {
        JsonObject index = new JsonObject();
        index.addProperty("formatVersion", 1);
        index.addProperty("game", "minecraft");
        index.addProperty("versionId", blank(version) ? "1.0.0" : version.trim());
        index.addProperty("name", blank(name) ? "AutoSync Pack" : name.trim());
        index.addProperty("summary", "Сборка AutoSync");
        JsonObject dependencies = new JsonObject();
        if (!blank(gameVersion)) {
            dependencies.addProperty("minecraft", gameVersion.trim());
        }
        if (!blank(loaderVersion)) {
            dependencies.addProperty(loaderKey(loader), loaderVersion.trim());
        }
        index.add("dependencies", dependencies);
        return index;
    }

    private static JsonObject mrpackFile(String path, String sha1, String sha512, long size,
                                         String downloadUrl) {
        JsonObject entry = new JsonObject();
        entry.addProperty("path", normalizePath(path));
        JsonObject hashes = new JsonObject();
        hashes.addProperty("sha1", sha1);
        hashes.addProperty("sha512", sha512);
        entry.add("hashes", hashes);
        JsonObject env = new JsonObject();
        env.addProperty("client", "required");
        env.addProperty("server", "required");
        entry.add("env", env);
        JsonArray downloads = new JsonArray();
        downloads.add(downloadUrl);
        entry.add("downloads", downloads);
        entry.addProperty("fileSize", size);
        return entry;
    }

    private static void writeManualCurseforge(ZipOutputStream zip, Path root, List<Path> localFiles,
                                              List<LocalMod> mods, String name, String version,
                                              String loaderVersion, String loader, String gameVersion,
                                              Result result, ProgressListener listener) throws IOException {
        JsonObject manifest = curseManifest(name, version, loaderVersion, loader, gameVersion);
        JsonArray files = new JsonArray();
        manifest.add("files", files);
        Set<String> resolvedPaths = new LinkedHashSet<>();
        for (LocalMod mod : mods) {
            if (mod.curse == null) {
                continue;
            }
            long project = parseId(mod.curse.projectId);
            long fileId = mod.curse.file == null ? 0L : mod.curse.file.id;
            if (project <= 0 || fileId <= 0) {
                continue;
            }
            files.add(curseManifestFile(project, fileId));
            resolvedPaths.add(mod.relative);
            result.indexedMods++;
        }
        writeJsonEntry(zip, "manifest.json", manifest);
        Map<String, Path> overrides = new LinkedHashMap<>();
        for (Path file : localFiles) {
            String relative = ExportRules.relative(root, file);
            if (resolvedPaths.contains(relative)) {
                continue;
            }
            overrides.put("overrides/" + relative, file);
        }
        result.overrideMods += countOverrideJars(overrides, "overrides/mods/");
        writeOverrideEntries(zip, overrides, listener);
    }

    private static void writeSafeCurseforge(ZipOutputStream zip, Path root, List<Path> localFiles,
                                           List<PreparedMod> mods, SafePublication publication,
                                           Result result, ProgressListener listener)
        throws IOException {
        JsonObject manifest = curseManifest(publication.name, publication.version,
            publication.loaderVersion, publication.loader, publication.minecraftVersion);
        JsonArray files = new JsonArray();
        manifest.add("files", files);
        Map<String, Path> overrides = new LinkedHashMap<>();
        for (Path file : localFiles) {
            String relative = ExportRules.relative(root, file);
            overrides.put("overrides/" + relative, file);
        }
        for (PreparedMod mod : mods) {
            if ("curseforge".equalsIgnoreCase(mod.source)) {
                long project = parseId(mod.projectId);
                long fileId = parseId(mod.fileId);
                if (project <= 0 || fileId <= 0) {
                    throw new IOException("У мода CurseForge " + mod.mod.displayName()
                        + " нет projectID/fileID");
                }
                files.add(curseManifestFile(project, fileId));
                result.indexedMods++;
            } else {
                overrides.put("overrides/mods/" + mod.fileName, mod.file);
            }
        }
        writeJsonEntry(zip, "manifest.json", manifest);
        result.overrideMods += countOverrideJars(overrides, "overrides/mods/");
        writeOverrideEntries(zip, overrides, listener);
    }

    private static JsonObject curseManifest(String name, String version, String loaderVersion,
                                            String loader, String gameVersion) {
        JsonObject manifest = new JsonObject();
        manifest.addProperty("manifestType", "minecraftModpack");
        manifest.addProperty("manifestVersion", 1);
        manifest.addProperty("name", blank(name) ? "AutoSync Pack" : name.trim());
        manifest.addProperty("version", blank(version) ? "1.0.0" : version.trim());
        manifest.addProperty("author", "AutoSync");
        manifest.addProperty("overrides", "overrides");
        if (loaderVersion != null || loader != null || gameVersion != null) {
            manifest.addProperty("author", "CoolModpacker");
        }
        JsonObject minecraft = new JsonObject();
        minecraft.addProperty("version", blank(gameVersion) ? "1.21.1" : gameVersion.trim());
        JsonArray loaders = new JsonArray();
        JsonObject loaderEntry = new JsonObject();
        String id = loaderId(loader);
        if (!blank(loaderVersion)) {
            id += "-" + loaderVersion.trim();
        }
        loaderEntry.addProperty("id", id);
        loaderEntry.addProperty("primary", true);
        loaders.add(loaderEntry);
        minecraft.add("modLoaders", loaders);
        manifest.add("minecraft", minecraft);
        return manifest;
    }

    private static JsonObject curseManifestFile(long projectId, long fileId) {
        JsonObject entry = new JsonObject();
        entry.addProperty("projectID", projectId);
        entry.addProperty("fileID", fileId);
        entry.addProperty("required", true);
        return entry;
    }

    private static void writeManualMcbbs(ZipOutputStream zip, Path root, List<Path> localFiles,
                                         List<LocalMod> mods, String name, String version,
                                         String loaderVersion, String loader, String gameVersion,
                                         Result result, ProgressListener listener) throws IOException {
        JsonObject manifest = curseManifest(name, version, loaderVersion, loader, gameVersion);
        JsonArray manifestFiles = new JsonArray();
        manifest.add("files", manifestFiles);
        JsonArray packFiles = new JsonArray();
        Set<String> resolvedPaths = new LinkedHashSet<>();
        Set<Long> usedIds = new HashSet<>();
        long[] nextSynthetic = new long[] {900_000_001L};
        for (LocalMod mod : mods) {
            if (mod.curse != null) {
                long project = parseId(mod.curse.projectId);
                long fileId = mod.curse.file == null ? 0L : mod.curse.file.id;
                if (project > 0 && fileId > 0) {
                    manifestFiles.add(curseManifestFile(project, fileId));
                    packFiles.add(mcbbsCurseFile(project, fileId, mod.fileName,
                        curseDownloadUrl(mod.curse)));
                    usedIds.add(project);
                    usedIds.add(fileId);
                    resolvedPaths.add(mod.relative);
                    result.indexedMods++;
                    continue;
                }
            }
            if (mod.modrinth != null && !blank(mod.modrinth.url)) {
                long[] ids = syntheticIds(usedIds, nextSynthetic);
                long project = ids[0];
                long fileId = ids[1];
                String fileName = mod.fileName;
                packFiles.add(mcbbsCurseFile(project, fileId, fileName, mod.modrinth.url));
                usedIds.add(project);
                usedIds.add(fileId);
                result.indexedMods++;
            }
        }
        writeJsonEntry(zip, "manifest.json", manifest);
        writeJsonEntry(zip, "mcbbs.packmeta",
            mcbbsPackmeta(name, version, loaderVersion, loader, gameVersion, packFiles));
        Map<String, Path> overrides = new LinkedHashMap<>();
        for (Path file : localFiles) {
            String relative = ExportRules.relative(root, file);
            if (resolvedPaths.contains(relative)) {
                continue;
            }
            overrides.put("overrides/" + relative, file);
        }
        result.overrideMods += countOverrideJars(overrides, "overrides/mods/");
        writeOverrideEntries(zip, overrides, listener);
    }

    private static void writeSafeMcbbs(ZipOutputStream zip, Path root, List<Path> localFiles,
                                       List<PreparedMod> mods, SafePublication publication,
                                       Result result, ProgressListener listener) throws IOException {
        JsonObject manifest = curseManifest(publication.name, publication.version,
            publication.loaderVersion, publication.loader, publication.minecraftVersion);
        JsonArray manifestFiles = new JsonArray();
        manifest.add("files", manifestFiles);
        JsonArray packFiles = new JsonArray();
        Map<String, Path> overrides = new LinkedHashMap<>();
        for (Path file : localFiles) {
            String relative = ExportRules.relative(root, file);
            overrides.put("overrides/" + relative, file);
        }
        Set<Long> usedIds = new HashSet<>();
        long[] nextSynthetic = new long[] {900_000_001L};
        for (PreparedMod mod : mods) {
            if ("curseforge".equalsIgnoreCase(mod.source)) {
                long project = parseId(mod.projectId);
                long fileId = parseId(mod.fileId);
                if (project <= 0 || fileId <= 0) {
                    throw new IOException("У мода CurseForge " + mod.mod.displayName()
                        + " нет projectID/fileID");
                }
                manifestFiles.add(curseManifestFile(project, fileId));
                packFiles.add(mcbbsCurseFile(project, fileId, mod.fileName, mod.url));
                usedIds.add(project);
                usedIds.add(fileId);
                result.indexedMods++;
            } else {
                long[] ids = syntheticIds(usedIds, nextSynthetic);
                long project = ids[0];
                long fileId = ids[1];
                packFiles.add(mcbbsCurseFile(project, fileId, mod.fileName, mod.url));
                usedIds.add(project);
                usedIds.add(fileId);
                overrides.put("overrides/mods/" + mod.fileName, mod.file);
            }
        }
        writeJsonEntry(zip, "manifest.json", manifest);
        writeJsonEntry(zip, "mcbbs.packmeta", mcbbsPackmeta(publication.name,
            publication.version, publication.loaderVersion, publication.loader,
            publication.minecraftVersion, packFiles));
        result.overrideMods += countOverrideJars(overrides, "overrides/mods/");
        writeOverrideEntries(zip, overrides, listener);
    }

    private static long[] syntheticIds(Set<Long> used, long[] next) {
        long project = next[0];
        while (project <= 0 || project > 2_000_000_000L || used.contains(project)) {
            project++;
            if (project > 2_000_000_000L) {
                project = 900_000_001L;
            }
        }
        long fileId = project + 1;
        while (fileId <= 0 || fileId > 2_000_000_000L || used.contains(fileId)) {
            fileId++;
            if (fileId > 2_000_000_000L) {
                fileId = 900_000_002L;
            }
        }
        next[0] = Math.max(project, fileId) + 1;
        return new long[] {project, fileId};
    }

    private static JsonObject mcbbsCurseFile(long projectId, long fileId, String fileName,
                                             String url) {
        JsonObject file = new JsonObject();
        file.addProperty("type", "curse");
        file.addProperty("force", false);
        file.addProperty("projectID", projectId);
        file.addProperty("fileID", fileId);
        file.addProperty("fileName", fileName == null ? "" : fileName);
        file.addProperty("url", url == null ? "" : url);
        return file;
    }

    private static JsonObject mcbbsPackmeta(String name, String version, String loaderVersion,
                                            String loader, String gameVersion, JsonArray files) {
        JsonObject meta = new JsonObject();
        meta.addProperty("manifestType", "minecraftModpack");
        meta.addProperty("manifestVersion", 1);
        meta.addProperty("name", blank(name) ? "AutoSync Pack" : name.trim());
        meta.addProperty("version", blank(version) ? "1.0.0" : version.trim());
        meta.addProperty("author", "CoolModpacker");
        meta.addProperty("description", "Сборка AutoSync");
        meta.addProperty("url", "");
        meta.addProperty("forceUpdate", false);
        JsonArray addons = new JsonArray();
        JsonObject minecraft = new JsonObject();
        minecraft.addProperty("id", "minecraft");
        minecraft.addProperty("version", blank(gameVersion) ? "1.21.1" : gameVersion.trim());
        addons.add(minecraft);
        JsonObject loaderAddon = new JsonObject();
        loaderAddon.addProperty("id", loaderId(loader));
        loaderAddon.addProperty("version", blank(loaderVersion) ? "latest" : loaderVersion.trim());
        addons.add(loaderAddon);
        meta.add("addons", addons);
        meta.add("files", files);
        JsonObject settings = new JsonObject();
        settings.addProperty("install_mods", true);
        settings.addProperty("install_resourcepack", true);
        meta.add("settings", settings);
        JsonObject launch = new JsonObject();
        launch.addProperty("minMemory", 0);
        launch.add("supportJava", new JsonArray());
        launch.add("launchArgument", new JsonArray());
        launch.add("javaArgument", new JsonArray());
        meta.add("launchInfo", launch);
        return meta;
    }

    private static String curseDownloadUrl(CurseForgeClient.Match match) {
        if (match == null || match.file == null) {
            return null;
        }
        if (!blank(match.file.downloadUrl)) {
            return match.file.downloadUrl;
        }
        return CurseForgeClient.cdnUrl(match.file.id, match.file.fileName);
    }

    private static void writeOverrideEntries(ZipOutputStream zip, Map<String, Path> entries,
                                             ProgressListener listener) throws IOException {
        int done = 0;
        int total = entries.size();
        for (Map.Entry<String, Path> entry : entries.entrySet()) {
            writeFile(zip, entry.getKey(), entry.getValue(), "Упаковка: " + entry.getKey(),
                ++done, total, listener);
        }
    }

    private static int countOverrideJars(Map<String, Path> entries, String prefix) {
        int count = 0;
        for (String path : entries.keySet()) {
            if (path.startsWith(prefix) && path.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                count++;
            }
        }
        return count;
    }

    private static void writeJsonEntry(ZipOutputStream zip, String path, JsonObject object)
        throws IOException {
        writeText(zip, path, Json.write(object) + "\n", path, 0, -1, null);
    }

    private static void writeText(ZipOutputStream zip, String path, String text, String label,
                                  int done, int total, ProgressListener listener) throws IOException {
        if (listener != null) {
            listener.update("Упаковка: " + label, done, total);
        }
        zip.putNextEntry(new ZipEntry(normalizePath(path)));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static void writeFile(ZipOutputStream zip, String path, Path source, String label,
                                  int done, int total, ProgressListener listener) throws IOException {
        if (listener != null) {
            listener.update(label, done, total);
        }
        zip.putNextEntry(new ZipEntry(normalizePath(path)));
        try (InputStream input = Files.newInputStream(source)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                zip.write(buffer, 0, read);
            }
        }
        zip.closeEntry();
    }

    private static Path writeAtomically(Path exports, Path target, ZipWriter writer,
                                        ProgressListener listener) throws IOException {
        Files.createDirectories(exports);
        Path temp = target.resolveSibling(target.getFileName().toString() + ".part-"
            + System.nanoTime());
        boolean success = false;
        try {
            try (OutputStream raw = Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW,
                     StandardOpenOption.WRITE);
                 ZipOutputStream zip = new ZipOutputStream(raw)) {
                writer.write(zip);
            }
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException unsupported) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            success = true;
            return target;
        } finally {
            if (!success) {
                Files.deleteIfExists(temp);
            }
        }
    }

    private static Path exportsDirectory(Path gameDir) throws IOException {
        Path directory = StateStore.directory(gameDir).toAbsolutePath().normalize().resolve("exports");
        Files.createDirectories(directory);
        return directory;
    }

    private static Path uniqueTarget(Path directory, String fileName, String extension) {
        String name = fileName.endsWith("." + extension) ? fileName : fileName + "." + extension;
        Path candidate = directory.resolve(name);
        if (!Files.exists(candidate)) {
            return candidate;
        }
        String base = name.substring(0, name.length() - ("." + extension).length());
        for (int index = 2; index < 1000; index++) {
            candidate = directory.resolve(base + "-" + index + "." + extension);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        return directory.resolve(base + "-" + System.currentTimeMillis() + "." + extension);
    }

    private static String fileName(String base, ExportFormat format) {
        String suffix = format.suffix();
        if (format == ExportFormat.MRPACK || format == ExportFormat.MCBBS
            || format == ExportFormat.CURSEFORGE || format == ExportFormat.FRIEND_ARCHIVE) {
            return base + "-" + suffix + "." + format.extension();
        }
        return base + "." + format.extension();
    }

    private static List<ExportFormat> selectedFormats(List<ExportFormat> formats) {
        if (formats == null || formats.isEmpty()) {
            return Collections.singletonList(ExportFormat.FRIEND_ARCHIVE);
        }
        List<ExportFormat> result = new ArrayList<>();
        for (ExportFormat format : formats) {
            if (format != null && !result.contains(format)) {
                result.add(format);
            }
        }
        if (result.isEmpty()) {
            result.add(ExportFormat.FRIEND_ARCHIVE);
        }
        return result;
    }

    private static String uniqueModName(String sourceName, Set<String> used) {
        String name = safeFileName(sourceName);
        if (used.add(name.toLowerCase(Locale.ROOT))) {
            return name;
        }
        String base = name;
        String extension = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            extension = name.substring(dot);
        }
        for (int index = 2; index < 1000; index++) {
            String candidate = base + "-" + index + extension;
            if (used.add(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
        }
        String candidate = base + "-" + System.nanoTime() + extension;
        used.add(candidate.toLowerCase(Locale.ROOT));
        return candidate;
    }

    private static String safeFileName(String value) {
        String name = value == null ? "" : value.trim().replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[^A-Za-z0-9._ -]+", "_").replaceAll("\\s+", "-");
        while (name.startsWith(".")) {
            name = name.substring(1);
        }
        if (name.isEmpty()) {
            name = "mod.jar";
        }
        return name.length() > 100 ? name.substring(name.length() - 100) : name;
    }

    private static String safeName(String value) {
        String cleaned = value == null ? "" : value.trim().replaceAll("[^A-Za-z0-9._-]+", "-")
            .replaceAll("^-+", "").replaceAll("-+$", "");
        if (cleaned.isEmpty()) {
            cleaned = "pack";
        }
        return cleaned.length() > 60 ? cleaned.substring(0, 60) : cleaned;
    }

    private static String normalizePath(String path) {
        String value = path == null ? "" : path.replace('\\', '/');
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        return value;
    }

    private static String loaderKey(String loader) {
        String value = loader == null ? "" : loader.toLowerCase(Locale.ROOT);
        if (value.contains("neo")) {
            return "neoforge";
        }
        if (value.contains("quilt")) {
            return "quilt-loader";
        }
        if (value.contains("forge")) {
            return "forge";
        }
        return "fabric-loader";
    }

    private static String loaderId(String loader) {
        String value = loader == null ? "" : loader.toLowerCase(Locale.ROOT);
        if (value.contains("neo")) {
            return "neoforge";
        }
        if (value.contains("quilt")) {
            return "quilt";
        }
        if (value.contains("forge")) {
            return "forge";
        }
        return "fabric";
    }

    private static long parseId(String value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException exception) {
            return 0L;
        }
    }

    private static boolean notFound(Exception exception) {
        return message(exception).startsWith("HTTP 404");
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty()
            ? exception.getClass().getSimpleName() : text;
    }

    private static void pause() {
        try {
            Thread.sleep(LOOKUP_PAUSE_MS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static void deleteRecursively(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(path)) {
            List<Path> paths = new ArrayList<>();
            stream.sorted(Comparator.reverseOrder()).forEach(paths::add);
            for (Path item : paths) {
                try {
                    Files.deleteIfExists(item);
                } catch (IOException ignored) {
                    // Best effort cleanup of the temporary staging folder.
                }
            }
        } catch (IOException ignored) {
            // Best effort cleanup.
        }
    }

    private interface ZipWriter {
        void write(ZipOutputStream zip) throws IOException;
    }

    private static final class LocalMod {
        Path file;
        String relative;
        String fileName;
        String sha1;
        String sha512;
        long size;
        long fingerprint;
        ModrinthClient.Latest modrinth;
        CurseForgeClient.Match curse;
    }

    private static final class PreparedMod {
        SafePublication.Mod mod;
        Path file;
        String source;
        String projectId;
        String fileId;
        String version;
        String author;
        String fileName;
        String url;
        String sha1;
        String sha512;
        long size;

        String sourceLabel() {
            return "curseforge".equalsIgnoreCase(this.source) ? "CurseForge" : "Modrinth";
        }
    }

    public static final class Result {
        public Path file;
        public ExportFormat format;
        public boolean safe;
        public String safePublicationId;
        public int totalMods;
        public int indexedMods;
        public int overrideMods;
        public int configFiles;
        public final List<String> unresolved = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
        public final List<Path> exported = new ArrayList<>();
        public final Map<ExportFormat, Path> files = new LinkedHashMap<>();

        public List<Path> files() {
            return this.exported;
        }
    }
}
