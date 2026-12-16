/*
 * Portions adapted from Auto-Modpacker by A Simple Block (SimpleBlockDev).
 * https://github.com/SimpleBlockDev/Auto-Modpacker
 * Licensed under the MIT License. See THIRD_PARTY_NOTICES.txt.
 */
package dev.coolmodpacker.autosync.core.analyze;

import dev.coolmodpacker.autosync.core.ProgressListener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves missing required dependencies against Modrinth. The result is a
 * list of files that can be installed by {@code ModUpdater.install}.
 */
public final class DependencyService {

    private static final long PAUSE_MS = 260L;

    private DependencyService() {
    }

    public static Result resolve(AnalysisResult analysis, String loader, String gameVersion,
                                 ProgressListener listener) {
        Result result = new Result();
        if (analysis == null || analysis.missingDependencies == null) {
            return result;
        }
        Map<String, AnalysisResult.MissingDependency> unique = new LinkedHashMap<>();
        for (AnalysisResult.MissingDependency dependency : analysis.missingDependencies) {
            if (dependency == null || dependency.modId == null
                || dependency.modId.trim().isEmpty()) {
                continue;
            }
            String key = dependency.modId.trim().toLowerCase(Locale.ROOT);
            if (!unique.containsKey(key)) {
                unique.put(key, dependency);
            }
        }
        result.missing = unique.size();
        int index = 0;
        for (AnalysisResult.MissingDependency dependency : unique.values()) {
            if (Thread.currentThread().isInterrupted()) {
                return result;
            }
            index++;
            if (listener != null) {
                listener.update("Поиск зависимости: " + dependency.modId, index, unique.size());
            }
            try {
                ModrinthClient.Latest latest = null;
                try {
                    latest = ModrinthClient.latest(dependency.modId, loader, gameVersion);
                } catch (Exception ignored) {
                    // A dependency id is not always a Modrinth slug, so fall
                    // back to a search with loader and game version facets.
                }
                if (latest == null) {
                    String projectId = ModrinthClient.searchProject(dependency.modId,
                        loader, gameVersion);
                    if (projectId != null) {
                        latest = ModrinthClient.latest(projectId, loader, gameVersion);
                    }
                }
                if (latest == null || isEmpty(latest.url) || isEmpty(latest.sha512)
                    || isEmpty(latest.fileName)) {
                    result.failed.add(dependency.modId + ": не найден на Modrinth");
                } else {
                    AnalysisResult.UpdateInfo update = new AnalysisResult.UpdateInfo();
                    update.modId = dependency.modId;
                    update.latestVersion = latest.version;
                    update.downloadUrl = latest.url;
                    update.fileName = latest.fileName;
                    update.sha512 = latest.sha512;
                    update.size = latest.size;
                    update.projectId = latest.projectId == null
                        ? dependency.modId : latest.projectId;
                    update.localFile = null;
                    result.installs.add(update);
                }
            } catch (Exception exception) {
                String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
                result.failed.add(dependency.modId + ": " + message);
            }
            sleep();
        }
        return result;
    }

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static void sleep() {
        try {
            Thread.sleep(PAUSE_MS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    public static final class Result {
        public int missing;
        public final List<AnalysisResult.UpdateInfo> installs = new ArrayList<>();
        public final List<String> failed = new ArrayList<>();
    }
}
