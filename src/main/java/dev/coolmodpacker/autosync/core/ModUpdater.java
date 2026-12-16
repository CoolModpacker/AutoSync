package dev.coolmodpacker.autosync.core;

import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Downloads and installs selected Modrinth mod updates into the mods folder.
 * Every file is verified by SHA-512 and the replaced jars are backed up first.
 */
public final class ModUpdater {

    private static final List<String> MODS_ROOT = Collections.singletonList("mods");

    private ModUpdater() {
    }

    public static ApplyResult apply(PlatformHelper platform, State state, AnalysisResult analysis,
                                    List<AnalysisResult.UpdateInfo> updates, ProgressListener listener)
        throws Exception {
        if (updates == null || updates.isEmpty()) {
            throw new IOException("Не выбрано ни одного мода для обновления");
        }
        Path gameDir = platform.getGameDir();
        Path modsDir = platform.getModsDir();
        Files.createDirectories(modsDir);
        List<String> warnings = new ArrayList<>();
        Path backupDir = null;
        if (state.installed == null) {
            state.installed = new LinkedHashMap<>();
        }
        int total = updates.size();
        int changed = 0;
        for (int index = 0; index < updates.size(); index++) {
            AnalysisResult.UpdateInfo update = updates.get(index);
            String label = update == null || update.modId == null ? "мод" : update.modId;
            if (listener != null) {
                listener.update("Обновление: " + label, index, total);
            }
            Path temporary = null;
            try {
                if (update == null) {
                    throw new IOException("нет данных об обновлении");
                }
                if (update.downloadUrl == null || update.downloadUrl.trim().isEmpty()) {
                    throw new IOException("нет ссылки на скачивание");
                }
                if (update.sha512 == null || update.sha512.trim().isEmpty()) {
                    throw new IOException("нет SHA-512 нового файла");
                }
                String newName = safeJarName(update.fileName);
                String localFile = update.localFile;
                if (localFile == null || localFile.trim().isEmpty()) {
                    localFile = findLocalFile(analysis, update.modId);
                }
                if (localFile == null || localFile.trim().isEmpty()) {
                    throw new IOException("не найден установленный файл мода");
                }
                Path oldTarget = PathGuard.resolve(gameDir, "mods/" + localFile.replace('\\', '/'), MODS_ROOT);
                Path oldParent = oldTarget.getParent();
                if (oldParent == null) {
                    throw new IOException("не удалось определить папку мода");
                }
                String parentRelative = PathGuard.relative(gameDir, oldParent);
                Path newTarget = PathGuard.resolve(gameDir, parentRelative + "/" + newName, MODS_ROOT);
                String oldRelative = PathGuard.relative(gameDir, oldTarget);
                String newRelative = PathGuard.relative(gameDir, newTarget);
                if (!oldRelative.startsWith("mods/") || !newRelative.startsWith("mods/")) {
                    throw new IOException("файл вне папки mods");
                }
                if (update.fileName != null && !update.fileName.equals(newName)) {
                    warnings.add("Имя файла " + label + " сокращено до " + newName);
                }
                temporary = temporaryFile(gameDir);
                Http.download(update.downloadUrl, temporary, listener, newName);
                String actualHash = Hashes.sha512(temporary);
                if (!Hashes.matches(update.sha512, actualHash)) {
                    throw new IOException("SHA-512 не совпадает: " + newName);
                }
                if (update.size != null && update.size > 0 && Files.size(temporary) != update.size) {
                    throw new IOException("размер файла не совпадает: " + newName);
                }
                boolean samePath = oldRelative.equals(newRelative);
                boolean newExisted = !samePath && Files.isRegularFile(newTarget);
                if (backupDir == null) {
                    backupDir = BackupManager.create(gameDir, "mods");
                }
                BackupManager.backup(gameDir, backupDir, oldTarget);
                if (newExisted) {
                    BackupManager.backup(gameDir, backupDir, newTarget);
                }
                move(temporary, newTarget);
                temporary = null;
                if (!samePath) {
                    try {
                        Files.deleteIfExists(oldTarget);
                    } catch (IOException exception) {
                        try {
                            if (newExisted) {
                                Path backup = backupDir
                                    .resolve(PathGuard.relative(gameDir, newTarget)).normalize();
                                if (Files.isRegularFile(backup)) {
                                    Files.copy(backup, newTarget, StandardCopyOption.REPLACE_EXISTING);
                                }
                            } else {
                                Files.deleteIfExists(newTarget);
                            }
                        } catch (IOException rollbackError) {
                            exception.addSuppressed(rollbackError);
                        }
                        throw new IOException("не удалось удалить старый файл: " + oldRelative, exception);
                    }
                }
                InstalledFile previous = state.installed.remove(oldRelative);
                if (!samePath) {
                    InstalledFile existingNew = state.installed.get(newRelative);
                    InstalledFile source = previous != null ? previous : existingNew;
                    state.installed.put(newRelative,
                        new InstalledFile(actualHash, update.modId, update.latestVersion,
                            source == null ? null : source.packId));
                } else {
                    state.installed.put(newRelative,
                        new InstalledFile(actualHash, update.modId, update.latestVersion,
                            previous == null ? null : previous.packId));
                }
                changed++;
            } catch (Exception exception) {
                String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
                warnings.add("Не обновлён " + label + ": " + message);
                Constants.LOGGER.warn("Не удалось обновить мод " + label, exception);
            } finally {
                if (temporary != null) {
                    try {
                        Files.deleteIfExists(temporary);
                    } catch (IOException ignored) {
                        // The temporary folder is cleaned up by the next launch.
                    }
                }
            }
            if (listener != null) {
                listener.update("Проверено: " + (index + 1) + " из " + total, index + 1, total);
            }
        }
        if (changed > 0) {
            try {
                StateStore.save(gameDir, state);
            } catch (IOException exception) {
                String detail = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
                warnings.add("Не удалось сохранить autosync/state.json: " + detail);
            }
        }
        if (backupDir != null) {
            BackupManager.prune(gameDir);
        }
        if (changed == 0) {
            String first = warnings.isEmpty() ? "" : ": " + warnings.get(0);
            throw new IOException("Не удалось обновить выбранные моды" + first);
        }
        return new ApplyResult(true, changed, "Обновлено модов: " + changed,
            warnings, backupDir, false, null);
    }

    /**
     * Installs new dependency jars. Unlike {@link #apply}, there is no old
     * local file: the target is the mods folder itself. Existing files with
     * a different hash are backed up before replacement.
     */
    public static ApplyResult install(PlatformHelper platform, State state,
                                      List<AnalysisResult.UpdateInfo> installs,
                                      ProgressListener listener) throws Exception {
        if (installs == null || installs.isEmpty()) {
            throw new IOException("Не выбрано ни одной зависимости для установки");
        }
        Path gameDir = platform.getGameDir();
        Path modsDir = platform.getModsDir();
        Files.createDirectories(modsDir);
        List<String> warnings = new ArrayList<>();
        Path backupDir = null;
        if (state.installed == null) {
            state.installed = new LinkedHashMap<>();
        }
        int total = installs.size();
        int changed = 0;
        boolean stateTouched = false;
        for (int index = 0; index < total; index++) {
            AnalysisResult.UpdateInfo update = installs.get(index);
            String label = update == null || update.modId == null ? "зависимость" : update.modId;
            if (listener != null) {
                listener.update("Установка: " + label, index, total);
            }
            Path temporary = null;
            try {
                if (update == null) {
                    throw new IOException("нет данных о зависимости");
                }
                if (update.downloadUrl == null || update.downloadUrl.trim().isEmpty()) {
                    throw new IOException("нет ссылки на скачивание");
                }
                if (update.sha512 == null || update.sha512.trim().isEmpty()) {
                    throw new IOException("нет SHA-512 нового файла");
                }
                String name = safeJarName(update.fileName);
                Path target = PathGuard.resolve(gameDir, "mods/" + name, MODS_ROOT);
                String relative = PathGuard.relative(gameDir, target);
                if (!relative.startsWith("mods/")) {
                    throw new IOException("файл вне папки mods");
                }
                InstalledFile previous = state.installed.get(relative);
                if (Files.isRegularFile(target)) {
                    String existing = Hashes.sha512(target);
                    if (Hashes.matches(update.sha512, existing)) {
                        if (previous == null || !Hashes.matches(previous.sha512, existing)) {
                            state.installed.put(relative,
                                new InstalledFile(existing, update.modId, update.latestVersion,
                                    previous == null ? null : previous.packId));
                            stateTouched = true;
                        }
                        warnings.add(label + " уже установлен: " + name);
                        continue;
                    }
                    if (backupDir == null) {
                        backupDir = BackupManager.create(gameDir, "dependencies");
                    }
                    BackupManager.backup(gameDir, backupDir, target);
                }
                temporary = temporaryFile(gameDir);
                Http.download(update.downloadUrl, temporary, listener, name);
                String actualHash = Hashes.sha512(temporary);
                if (!Hashes.matches(update.sha512, actualHash)) {
                    throw new IOException("SHA-512 не совпадает: " + name);
                }
                if (update.size != null && update.size > 0 && Files.size(temporary) != update.size) {
                    throw new IOException("размер файла не совпадает: " + name);
                }
                move(temporary, target);
                temporary = null;
                state.installed.put(relative,
                    new InstalledFile(actualHash, update.modId, update.latestVersion,
                        previous == null ? null : previous.packId));
                stateTouched = true;
                changed++;
            } catch (Exception exception) {
                String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
                warnings.add("Не установлена " + label + ": " + message);
                Constants.LOGGER.warn("Не удалось установить зависимость " + label, exception);
            } finally {
                if (temporary != null) {
                    try {
                        Files.deleteIfExists(temporary);
                    } catch (IOException ignored) {
                        // The temporary folder is cleaned up by the next launch.
                    }
                }
            }
            if (listener != null) {
                listener.update("Проверено: " + (index + 1) + " из " + total, index + 1, total);
            }
        }
        if (stateTouched) {
            try {
                StateStore.save(gameDir, state);
            } catch (IOException exception) {
                String detail = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
                warnings.add("Не удалось сохранить autosync/state.json: " + detail);
            }
        }
        if (backupDir != null) {
            BackupManager.prune(gameDir);
        }
        if (changed == 0) {
            boolean failed = false;
            for (String warning : warnings) {
                if (warning.startsWith("Не установлена")) {
                    failed = true;
                    break;
                }
            }
            if (failed) {
                throw new IOException("Не удалось установить зависимости: " + warnings.get(0));
            }
            return new ApplyResult(false, 0, "Зависимости уже установлены",
                warnings, backupDir, false, null);
        }
        return new ApplyResult(true, changed, "Установлено зависимостей: " + changed,
            warnings, backupDir, false, null);
    }

    private static String safeJarName(String fileName) throws IOException {
        if (fileName == null) {
            throw new IOException("не указано имя нового файла");
        }
        String normalized = fileName.trim().replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String name = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            throw new IOException("некорректное имя файла: " + fileName);
        }
        if (!name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IOException("новый файл не является jar: " + name);
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 32 || c == 127) {
                throw new IOException("некорректное имя файла: " + fileName);
            }
        }
        return name;
    }

    private static String findLocalFile(AnalysisResult analysis, String modId) {
        if (analysis == null || modId == null) {
            return null;
        }
        for (AnalysisResult.ModInfo mod : analysis.mods) {
            if (mod.modId != null && mod.modId.equalsIgnoreCase(modId)
                && mod.file != null && !mod.file.trim().isEmpty()) {
                return mod.file;
            }
        }
        return null;
    }

    private static Path temporaryFile(Path gameDir) throws IOException {
        Path directory = StateStore.directory(gameDir).resolve("tmp");
        Files.createDirectories(directory);
        return Files.createTempFile(directory, "autosync-mod-", ".part");
    }

    private static void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
