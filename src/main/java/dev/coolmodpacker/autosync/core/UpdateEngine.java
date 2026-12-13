package dev.coolmodpacker.autosync.core;

import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class UpdateEngine {

    private UpdateEngine() {
    }

    public static ApplyResult applyPack(PlatformHelper platform, State state, PackUpdate update,
                                        ProgressListener listener) throws Exception {
        if (update == null || update.info == null || update.manifest == null) {
            throw new IOException("Нет данных для обновления сборки");
        }
        Path gameDir = platform.getGameDir();
        List<String> roots = PathGuard.rootsOr(update.manifest.allowedRoots != null
            ? update.manifest.allowedRoots
            : update.definition == null ? null : update.definition.allowedRoots);
        List<String> warnings = new ArrayList<>();
        Map<String, ModMeta> metas = loadMetas(update, warnings);
        mergeMeta(update.manifest, metas);

        UpdatePlan plan = UpdatePlan.create(gameDir, roots, update.manifest, state);
        Path backupDir = BackupManager.create(gameDir, "pack-" + update.info.id + "-" + versionOf(update));

        Map<String, Path> targets = new LinkedHashMap<>();
        for (PackFile file : update.manifest.files) {
            Path target = PathGuard.resolve(gameDir, file.path, roots);
            targets.put(PathGuard.relative(gameDir, target), target);
        }

        if (state.installed == null) {
            state.installed = new LinkedHashMap<>();
        }
        int done = 0;
        int total = Math.max(1, plan.files.size());
        for (UpdatePlan.PlannedFile planned : plan.files) {
            PackFile spec = planned.spec;
            ModMeta meta = metaFor(spec, metas);
            String url = firstNonBlank(spec.url, meta == null ? null : meta.url);
            String expectedHash = firstNonBlank(spec.sha512, meta == null ? null : meta.sha512);
            String modId = firstNonBlank(spec.modId, meta == null ? null : meta.id);
            String version = meta == null ? null : meta.version;
            Path target = PathGuard.resolve(gameDir, planned.path, roots);
            Path temporary = null;
            try {
                if (spec.content != null) {
                    byte[] bytes = UpdatePlan.contentBytes(spec);
                    String actualHash = Hashes.sha512(bytes);
                    if (expectedHash == null || expectedHash.trim().isEmpty()) {
                        expectedHash = actualHash;
                    }
                    if (!Hashes.matches(expectedHash, actualHash)) {
                        throw new IOException("SHA-512 не совпадает: " + planned.path);
                    }
                    temporary = temporaryFile(gameDir);
                    Files.write(temporary, bytes);
                } else {
                    if (url == null || url.trim().isEmpty()) {
                        throw new IOException("Нет ссылки на файл: " + planned.path);
                    }
                    if (expectedHash == null || expectedHash.trim().isEmpty()) {
                        throw new IOException("Нет SHA-512 для файла: " + planned.path);
                    }
                    url = GitHubUrls.resolve(update.info.baseRoot(), url);
                    temporary = temporaryFile(gameDir);
                    Http.download(url, temporary, listener, planned.path);
                    String actualHash = Hashes.sha512(temporary);
                    if (!Hashes.matches(expectedHash, actualHash)) {
                        throw new IOException("SHA-512 не совпадает: " + planned.path);
                    }
                    expectedHash = actualHash;
                }
                BackupManager.backup(gameDir, backupDir, target);
                Path parent = target.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                move(temporary, target);
                temporary = null;
                state.installed.put(planned.path,
                    new InstalledFile(expectedHash, modId, version, update.info.id));
                done++;
                listener.update("Установлено: " + planned.path, done, total);
            } finally {
                if (temporary != null) {
                    Files.deleteIfExists(temporary);
                }
            }
        }

        Set<String> deletes = new LinkedHashSet<>();
        if (update.manifest.delete != null) {
            for (String entry : update.manifest.delete) {
                deletes.add(PathGuard.relative(gameDir, PathGuard.resolve(gameDir, entry, roots)));
            }
        }
        for (PackFile file : update.manifest.files) {
            ModMeta meta = metaFor(file, metas);
            if (meta == null || meta.delete == null) {
                continue;
            }
            for (String entry : meta.delete) {
                try {
                    Path target = PathGuard.resolveDelete(gameDir, file.path, entry, roots);
                    deletes.add(PathGuard.relative(gameDir, target));
                } catch (IOException exception) {
                    warnings.add("Пропущено удаление '" + entry + "': " + exception.getMessage());
                }
            }
        }
        for (Map.Entry<String, InstalledFile> entry : new ArrayList<>(state.installed.entrySet())) {
            if (!targets.containsKey(entry.getKey())) {
                deletes.add(entry.getKey());
            }
        }
        deletes.removeAll(targets.keySet());

        boolean deletedJar = false;
        for (String relative : deletes) {
            Path target;
            try {
                target = PathGuard.resolve(gameDir, relative, roots);
            } catch (IOException exception) {
                warnings.add("Пропущен путь удаления '" + relative + "': " + exception.getMessage());
                continue;
            }
            if (!Files.exists(target)) {
                state.installed.remove(relative);
                continue;
            }
            BackupManager.backup(gameDir, backupDir, target);
            Files.delete(target);
            state.installed.remove(relative);
            if (PathGuard.isJar(relative) && relative.startsWith("mods/")) {
                deletedJar = true;
            }
            done++;
            listener.update("Удалено: " + relative, done, Math.max(total, done));
        }

        state.selectedPack = update.info.id;
        state.selectedVariant = update.variantKey;
        state.installedPackVersion = versionOf(update);
        StateStore.save(gameDir, state);
        BackupManager.prune(gameDir);

        for (String warning : warnings) {
            Constants.LOGGER.warn(warning);
        }
        int changed = plan.files.size() + deletes.size();
        return new ApplyResult(plan.hasJarChanges || deletedJar, changed,
            "Сборка обновлена до " + state.installedPackVersion,
            warnings, backupDir, false, null);
    }

    public static ApplyResult applySelf(PlatformHelper platform, SelfUpdate update, ProgressListener listener)
        throws Exception {
        if (update == null || update.url == null || update.sha512 == null) {
            throw new IOException("Нет данных для обновления AutoSync");
        }
        Path gameDir = platform.getGameDir();
        Path temporary = temporaryFile(gameDir);
        try {
            listener.update("Скачивание AutoSync " + update.version, 0, -1);
            Http.download(update.url, temporary, listener, "AutoSync " + update.version);
            String actualHash = Hashes.sha512(temporary);
            if (!Hashes.matches(update.sha512, actualHash)) {
                throw new IOException("SHA-512 AutoSync не совпадает");
            }
            Path backupDir = BackupManager.create(gameDir, "self-" + update.version);
            Path current = platform.getSelfJar();
            Path root = gameDir.toAbsolutePath().normalize();
            if (current == null || !Files.isRegularFile(current)
                || !current.toAbsolutePath().normalize().startsWith(root)) {
                return installToUpdateFolder(platform, temporary, backupDir, update);
            }
            BackupManager.backup(gameDir, backupDir, current);
            try {
                move(temporary, current);
                temporary = null;
                return new ApplyResult(true, 1, "AutoSync обновлён до " + update.version,
                    new ArrayList<>(), backupDir, false, null);
            } catch (IOException exception) {
                Constants.LOGGER.warn("Не удалось заменить jar AutoSync, кладу его в mods/update", exception);
                return installToUpdateFolder(platform, temporary, backupDir, update);
            }
        } finally {
            if (temporary != null) {
                Files.deleteIfExists(temporary);
            }
        }
    }

    private static ApplyResult installToUpdateFolder(PlatformHelper platform, Path temporary, Path backupDir,
                                                     SelfUpdate update) throws IOException {
        Path target = platform.getModsDir().resolve("update").resolve("AutoSync-" + update.version + ".jar");
        Files.createDirectories(target.getParent());
        Files.copy(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        return new ApplyResult(true, 1,
            "Новый jar AutoSync " + update.version + " лежит в mods/update. Замените старый jar вручную.",
            new ArrayList<>(), backupDir, true, target);
    }

    private static Map<String, ModMeta> loadMetas(PackUpdate update, List<String> warnings) {
        Map<String, ModMeta> result = new LinkedHashMap<>();
        if (update.manifest.files == null) {
            return result;
        }
        for (PackFile file : update.manifest.files) {
            if (file.meta == null || file.meta.trim().isEmpty() || result.containsKey(file.meta)) {
                continue;
            }
            try {
                ModMeta meta = PackService.fetchMeta(update.info, file.meta);
                if (meta != null) {
                    result.put(file.meta, meta);
                }
            } catch (Exception exception) {
                warnings.add("Не прочитан meta-файл " + file.meta + ": " + message(exception));
            }
        }
        return result;
    }

    private static void mergeMeta(PackManifest manifest, Map<String, ModMeta> metas) {
        if (manifest.files == null) {
            return;
        }
        for (PackFile file : manifest.files) {
            ModMeta meta = metaFor(file, metas);
            if (meta == null) {
                continue;
            }
            if (file.url == null || file.url.trim().isEmpty()) {
                file.url = meta.url;
            }
            if (file.sha512 == null || file.sha512.trim().isEmpty()) {
                file.sha512 = meta.sha512;
            }
            if (file.size == null) {
                file.size = meta.size;
            }
            if (file.modId == null || file.modId.trim().isEmpty()) {
                file.modId = meta.id;
            }
        }
    }

    private static ModMeta metaFor(PackFile file, Map<String, ModMeta> metas) {
        return file == null || file.meta == null ? null : metas.get(file.meta);
    }

    private static String versionOf(PackUpdate update) {
        if (update.variant != null && update.variant.version != null && !update.variant.version.trim().isEmpty()) {
            return update.variant.version;
        }
        return update.manifest.version;
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.trim().isEmpty()) {
            return first;
        }
        return second == null || second.trim().isEmpty() ? null : second;
    }

    private static Path temporaryFile(Path gameDir) throws IOException {
        Path directory = StateStore.directory(gameDir).resolve("tmp");
        Files.createDirectories(directory);
        return Files.createTempFile(directory, "autosync-", ".part");
    }

    private static void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String message(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.trim().isEmpty() ? exception.getClass().getSimpleName() : message;
    }
}
