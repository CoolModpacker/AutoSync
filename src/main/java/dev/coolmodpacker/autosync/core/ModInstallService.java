package dev.coolmodpacker.autosync.core;

import dev.coolmodpacker.autosync.core.analyze.AnalysisResult;
import dev.coolmodpacker.autosync.core.analyze.Analyzer;
import dev.coolmodpacker.autosync.core.analyze.ModrinthClient;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Resolves selected Modrinth projects into an install plan. Required
 * dependencies are added recursively, optional ones are left out. The plan is
 * then passed to {@link ModUpdater#install} which verifies SHA-512 and keeps
 * backups.
 */
public final class ModInstallService {

    private static final int MAX_DEPTH = 12;
    private static final long PAUSE_MS = 260L;

    private ModInstallService() {
    }

    public static Plan plan(List<ModrinthClient.Hit> selected, String loader, String gameVersion,
                            ProgressListener listener) {
        Plan plan = new Plan();
        if (selected == null || selected.isEmpty()) {
            return plan;
        }
        Map<String, AnalysisResult.UpdateInfo> installs = new LinkedHashMap<>();
        Set<String> visiting = new HashSet<>();
        int total = selected.size();
        for (int index = 0; index < selected.size(); index++) {
            ModrinthClient.Hit hit = selected.get(index);
            if (hit == null || hit.projectId == null || hit.projectId.trim().isEmpty()) {
                continue;
            }
            if (listener != null) {
                listener.update("Поиск мода: " + label(hit), index + 1, total);
            }
            try {
                resolveProject(hit.projectId, loader, gameVersion, installs, visiting,
                    plan.warnings, 0, hit.slug);
            } catch (Exception exception) {
                plan.warnings.add(label(hit) + ": " + message(exception));
            }
            pause();
        }
        plan.installs.addAll(installs.values());
        return plan;
    }

    public static ApplyResult install(PlatformHelper platform, State state,
                                      List<ModrinthClient.Hit> selected,
                                      ProgressListener listener) throws Exception {
        String loader = platform.getPlatformName();
        String gameVersion = platform.getMinecraftVersion();
        Plan plan = plan(selected, loader, gameVersion, listener);
        return installPlan(platform, state, plan, listener);
    }

    /**
     * Installs an already resolved plan. Kept separate from {@link #plan} so
     * the file pipeline can be tested without network access.
     */
    public static ApplyResult installPlan(PlatformHelper platform, State state, Plan plan,
                                          ProgressListener listener) throws Exception {
        if (plan == null || plan.installs.isEmpty()) {
            String detail = plan == null || plan.warnings.isEmpty()
                ? "" : ": " + plan.warnings.get(0);
            throw new IOException("Не удалось подготовить моды для установки" + detail);
        }

        List<String> warnings = new ArrayList<>(plan.warnings);
        List<AnalysisResult.UpdateInfo> replacements = new ArrayList<>();
        List<AnalysisResult.UpdateInfo> fresh = new ArrayList<>();
        AnalysisResult local = scanLocal(platform, listener, warnings);
        Map<String, AnalysisResult.ModInfo> installed = installedProjects(local, warnings);
        for (AnalysisResult.UpdateInfo update : plan.installs) {
            AnalysisResult.ModInfo existing = installed.get(normalize(update.projectId));
            if (existing == null) {
                existing = installedByModId(local, update.modId);
            }
            if (existing == null) {
                fresh.add(update);
            } else if (Hashes.matches(existing.sha512, update.sha512)) {
                warnings.add(label(update) + " уже установлен");
            } else {
                update.localFile = existing.file;
                replacements.add(update);
            }
        }
        if (replacements.isEmpty() && fresh.isEmpty()) {
            return new ApplyResult(false, 0, "Выбранные моды уже установлены",
                warnings, null, false, null);
        }

        int changed = 0;
        Path backupDir = null;
        if (!replacements.isEmpty()) {
            try {
                ApplyResult replaced = ModUpdater.apply(platform, state, local, replacements,
                    listener);
                merge(warnings, replaced);
                changed += replaced.changedFiles;
                if (replaced.backupDir != null) {
                    backupDir = replaced.backupDir;
                }
            } catch (Exception exception) {
                warnings.add("Не удалось заменить старые версии: " + message(exception));
            }
        }
        if (!fresh.isEmpty()) {
            try {
                ApplyResult installedResult = ModUpdater.install(platform, state, fresh, listener);
                merge(warnings, installedResult);
                changed += installedResult.changedFiles;
                if (installedResult.backupDir != null) {
                    backupDir = installedResult.backupDir;
                }
            } catch (Exception exception) {
                warnings.add("Не удалось установить новые моды: " + message(exception));
            }
        }
        if (changed == 0) {
            String detail = warnings.isEmpty() ? "" : ": " + warnings.get(0);
            throw new IOException("Не удалось установить выбранные моды" + detail);
        }
        return new ApplyResult(true, changed, "Установлено модов: " + changed,
            warnings, backupDir, false, null);
    }

    private static AnalysisResult scanLocal(PlatformHelper platform, ProgressListener listener,
                                            List<String> warnings) {
        try {
            if (listener != null) {
                listener.update("Проверка установленных модов...", 0, -1);
            }
            return Analyzer.scan(platform.getGameDir(), null);
        } catch (Exception exception) {
            warnings.add("Не удалось прочитать установленные моды: " + message(exception));
            return null;
        }
    }

    private static Map<String, AnalysisResult.ModInfo> installedProjects(AnalysisResult local,
                                                                         List<String> warnings) {
        Map<String, AnalysisResult.ModInfo> installed = new LinkedHashMap<>();
        if (local == null) {
            return installed;
        }
        List<String> hashes = new ArrayList<>();
        for (AnalysisResult.ModInfo mod : local.mods) {
            if (mod.sha512 != null && !mod.sha512.trim().isEmpty()) {
                hashes.add(mod.sha512);
            }
        }
        Map<String, String> projects = new LinkedHashMap<>();
        try {
            projects.putAll(ModrinthClient.projectsByHashes(hashes));
        } catch (Exception exception) {
            warnings.add("Не удалось сопоставить установленные моды с Modrinth: "
                + message(exception));
        }
        for (AnalysisResult.ModInfo mod : local.mods) {
            String projectId = mod.sha512 == null ? null
                : projects.get(mod.sha512.trim().toLowerCase(Locale.ROOT));
            if (projectId != null) {
                installed.put(normalize(projectId), mod);
            }
        }
        return installed;
    }

    private static AnalysisResult.ModInfo installedByModId(AnalysisResult local, String modId) {
        if (local == null || modId == null) {
            return null;
        }
        for (AnalysisResult.ModInfo mod : local.mods) {
            if (mod.modId != null && mod.modId.equalsIgnoreCase(modId)) {
                return mod;
            }
        }
        return null;
    }

    private static void merge(List<String> warnings, ApplyResult result) {
        if (result.warnings != null) {
            warnings.addAll(result.warnings);
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String label(AnalysisResult.UpdateInfo update) {
        return update == null || update.modId == null ? "мод" : update.modId;
    }

    private static void resolveProject(String projectId, String loader, String gameVersion,
                                       Map<String, AnalysisResult.UpdateInfo> installs,
                                       Set<String> visiting, List<String> warnings, int depth,
                                       String label) {
        if (projectId == null || projectId.trim().isEmpty()) {
            return;
        }
        String key = projectId.trim();
        if (installs.containsKey(key) || visiting.contains(key)) {
            return;
        }
        if (depth > MAX_DEPTH) {
            warnings.add("Слишком глубокая цепочка зависимостей: " + key);
            return;
        }
        try {
            ModrinthClient.Latest latest = ModrinthClient.latest(projectId, loader, gameVersion);
            if (latest == null) {
                warnings.add(key + ": нет версии для " + loader + " " + gameVersion);
                return;
            }
            resolveVersion(latest, key, loader, gameVersion, installs, visiting, warnings, depth,
                label);
        } catch (Exception exception) {
            warnings.add(key + ": " + message(exception));
        }
    }

    private static void resolveVersion(ModrinthClient.Latest latest, String fallbackKey,
                                       String loader, String gameVersion,
                                       Map<String, AnalysisResult.UpdateInfo> installs,
                                       Set<String> visiting, List<String> warnings, int depth,
                                       String label) {
        String key = latest.projectId == null || latest.projectId.trim().isEmpty()
            ? fallbackKey : latest.projectId.trim();
        if (key == null || key.trim().isEmpty()) {
            warnings.add("Зависимость без project_id пропущена");
            return;
        }
        if (installs.containsKey(key) || visiting.contains(key)) {
            return;
        }
        if (latest.url == null || latest.url.trim().isEmpty()
            || latest.fileName == null || latest.fileName.trim().isEmpty()
            || latest.sha512 == null || latest.sha512.trim().isEmpty()) {
            warnings.add(key + ": на Modrinth нет готового jar");
            return;
        }
        visiting.add(key);
        AnalysisResult.UpdateInfo update = new AnalysisResult.UpdateInfo();
        update.modId = label == null || label.trim().isEmpty() ? key : label.trim();
        update.latestVersion = latest.version;
        update.downloadUrl = latest.url;
        update.fileName = latest.fileName;
        update.sha512 = latest.sha512;
        update.size = latest.size;
        update.projectId = key;
        update.localFile = null;
        installs.put(key, update);
        for (ModrinthClient.VersionDependency dependency : latest.dependencies) {
            if (dependency == null || !isRequired(dependency.type)) {
                continue;
            }
            String target = dependency.projectId;
            if (target != null && target.equalsIgnoreCase(key)) {
                continue;
            }
            try {
                ModrinthClient.Latest resolved = null;
                if (dependency.versionId != null && !dependency.versionId.trim().isEmpty()) {
                    resolved = ModrinthClient.versionById(dependency.versionId);
                    if (resolved != null && !compatible(resolved, loader, gameVersion)) {
                        resolved = null;
                    }
                }
                if (resolved == null && dependency.projectId != null
                    && !dependency.projectId.trim().isEmpty()) {
                    resolved = ModrinthClient.latest(dependency.projectId, loader, gameVersion);
                }
                if (resolved == null) {
                    warnings.add(key + ": не найдена зависимость "
                        + (dependency.projectId == null ? dependency.versionId : dependency.projectId));
                    continue;
                }
                resolveVersion(resolved, target, loader, gameVersion, installs, visiting,
                    warnings, depth + 1, null);
            } catch (Exception exception) {
                warnings.add(key + ": зависимость " + target + ": " + message(exception));
            }
            pause();
        }
        visiting.remove(key);
    }

    private static boolean compatible(ModrinthClient.Latest latest, String loader, String gameVersion) {
        if (latest == null) {
            return false;
        }
        String loaderKey = loaderKey(loader);
        if (!latest.loaders.isEmpty() && loaderKey != null) {
            boolean found = false;
            for (String value : latest.loaders) {
                if (loaderKey.equalsIgnoreCase(value)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        if (!latest.gameVersions.isEmpty() && gameVersion != null) {
            boolean found = false;
            for (String value : latest.gameVersions) {
                if (gameVersion.equalsIgnoreCase(value)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static boolean isRequired(String type) {
        return type == null || type.trim().isEmpty() || "required".equalsIgnoreCase(type.trim());
    }

    private static String loaderKey(String loader) {
        if (loader == null) {
            return null;
        }
        String value = loader.trim().toLowerCase(Locale.ROOT);
        if (value.contains("neo")) {
            return "neoforge";
        }
        if (value.contains("forge")) {
            return "forge";
        }
        if (value.contains("fabric") || value.contains("quilt")) {
            return "fabric";
        }
        return value.isEmpty() ? null : value;
    }

    private static String label(ModrinthClient.Hit hit) {
        if (hit.title != null && !hit.title.trim().isEmpty()) {
            return hit.title;
        }
        return hit.projectId == null ? "мод" : hit.projectId;
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null
            ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    private static void pause() {
        try {
            Thread.sleep(PAUSE_MS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    public static final class Plan {
        public final List<AnalysisResult.UpdateInfo> installs = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
    }
}
