/*
 * Portions adapted from Auto-Modpacker by A Simple Block (SimpleBlockDev).
 * https://github.com/SimpleBlockDev/Auto-Modpacker
 * Licensed under the MIT License. See THIRD_PARTY_NOTICES.txt.
 */
package dev.coolmodpacker.autosync.core.analyze;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolmodpacker.autosync.core.Http;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.ProgressListener;
import dev.coolmodpacker.autosync.core.Version;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Modrinth lookup used for update checks and manifest export. CurseForge is
 * intentionally not queried here because its API requires a private key.
 */
public final class ModrinthClient {

    private static final String API = "https://api.modrinth.com/v2";
    private static final long PAUSE_MS = 260L;
    private static final int HASH_BATCH = 100;

    private ModrinthClient() {
    }

    public static void checkUpdates(AnalysisResult result, String loader, String gameVersion,
                                    ProgressListener listener) {
        result.updates.clear();
        result.projectIds.clear();
        result.stats.updateable = 0;
        List<AnalysisResult.ModInfo> mods = new ArrayList<>(result.mods);
        if (listener != null) {
            listener.update("Поиск модов на Modrinth...", 0, mods.size());
        }
        Map<String, String> projects = new LinkedHashMap<>();
        List<String> hashes = new ArrayList<>();
        for (AnalysisResult.ModInfo mod : mods) {
            if (mod.sha512 != null && !mod.sha512.trim().isEmpty()) {
                hashes.add(mod.sha512);
            }
        }
        try {
            projects.putAll(projectsByHashes(hashes));
        } catch (Exception exception) {
            // The per-project lookup below still works without the hash map.
            projects.clear();
        }
        for (int i = 0; i < mods.size(); i++) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            AnalysisResult.ModInfo mod = mods.get(i);
            if (listener != null) {
                listener.update("Проверка обновлений: "
                    + (mod.name == null || mod.name.trim().isEmpty() ? mod.modId : mod.name),
                    i + 1, mods.size());
            }
            if (mod.modId == null || mod.modId.trim().isEmpty()) {
                continue;
            }
            try {
                String projectId = null;
                if (mod.sha512 != null) {
                    projectId = projects.get(mod.sha512.trim().toLowerCase(Locale.ROOT));
                }
                if (projectId == null || projectId.trim().isEmpty()) {
                    projectId = mod.modId;
                }
                Latest latest = latest(projectId, loader, gameVersion);
                if (latest == null) {
                    pause();
                    continue;
                }
                result.projectIds.put(mod.modId, projectId);
                if (Version.isNewer(latest.version, mod.version)) {
                    AnalysisResult.UpdateInfo update = new AnalysisResult.UpdateInfo();
                    update.modId = mod.modId;
                    update.currentVersion = mod.version;
                    update.latestVersion = latest.version;
                    update.downloadUrl = latest.url;
                    update.fileName = latest.fileName;
                    update.sha512 = latest.sha512;
                    update.size = latest.size;
                    update.projectId = projectId;
                    update.localFile = mod.file;
                    result.updates.add(update);
                    result.stats.updateable++;
                }
            } catch (Exception exception) {
                String message = exception.getMessage();
                if (message != null && message.contains("HTTP 404")) {
                    pause();
                    continue;
                }
                AnalysisResult.UpdateInfo update = new AnalysisResult.UpdateInfo();
                update.modId = mod.modId;
                update.currentVersion = mod.version;
                update.projectId = mod.modId;
                update.localFile = mod.file;
                update.error = message == null ? exception.getClass().getSimpleName() : message;
                result.updates.add(update);
            }
            pause();
        }
    }

    /**
     * Resolves many local SHA-512 hashes to Modrinth project ids in batches.
     * One batch request replaces one request per mod and keeps the update
     * check inside the public API rate limit.
     */
    public static Map<String, String> projectsByHashes(List<String> hashes) throws Exception {
        Map<String, String> projects = new LinkedHashMap<>();
        if (hashes == null || hashes.isEmpty()) {
            return projects;
        }
        List<String> unique = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String hash : hashes) {
            if (hash == null) {
                continue;
            }
            String value = hash.trim().toLowerCase(Locale.ROOT);
            if (!value.matches("[0-9a-f]{128}") || !seen.add(value)) {
                continue;
            }
            unique.add(value);
        }
        for (int from = 0; from < unique.size(); from += HASH_BATCH) {
            if (Thread.currentThread().isInterrupted()) {
                return projects;
            }
            int to = Math.min(unique.size(), from + HASH_BATCH);
            JsonObject payload = new JsonObject();
            JsonArray array = new JsonArray();
            for (int i = from; i < to; i++) {
                array.add(unique.get(i));
            }
            payload.add("hashes", array);
            payload.addProperty("algorithm", "sha512");
            JsonObject response = Json.object(Http.postJson(API + "/version_files", payload.toString()));
            for (int i = from; i < to; i++) {
                String hash = unique.get(i);
                JsonElement element = response.get(hash);
                if (element == null || !element.isJsonObject()) {
                    continue;
                }
                String projectId = string(element.getAsJsonObject(), "project_id");
                if (projectId != null && !projectId.trim().isEmpty()) {
                    projects.put(hash, projectId);
                }
            }
            pause();
        }
        return projects;
    }

    public static Latest latest(String projectId, String loader, String gameVersion) throws Exception {
        String loaderName = loader == null ? "" : loader.toLowerCase(Locale.ROOT);
        String url = API + "/project/" + encode(projectId) + "/version?loaders="
            + encode("[\"" + loaderName + "\"]") + "&game_versions=" + encode("[\"" + gameVersion + "\"]");
        JsonArray versions = JsonParserHelper.array(Http.getString(url));
        if (versions.size() == 0) {
            return null;
        }
        JsonObject version = versions.get(0).getAsJsonObject();
        Latest latest = new Latest();
        latest.version = string(version, "version_number");
        latest.projectId = string(version, "project_id");
        if (latest.projectId == null || latest.projectId.trim().isEmpty()) {
            latest.projectId = projectId;
        }
        JsonArray files = version.getAsJsonArray("files");
        if (files == null) {
            return latest;
        }
        JsonObject chosen = null;
        for (JsonElement element : files) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject file = element.getAsJsonObject();
            if (file.has("primary") && file.get("primary").getAsBoolean()) {
                chosen = file;
                break;
            }
            if (chosen == null) {
                chosen = file;
            }
        }
        if (chosen == null) {
            return latest;
        }
        latest.url = string(chosen, "url");
        latest.fileName = string(chosen, "filename");
        if (chosen.has("size")) {
            latest.size = chosen.get("size").getAsLong();
        }
        JsonObject hashes = chosen.getAsJsonObject("hashes");
        if (hashes != null) {
            latest.sha512 = string(hashes, "sha512");
        }
        return latest;
    }

    /**
     * Finds a project by mod id or name. Used for dependencies whose id is
     * not a Modrinth slug, for example a display name written in mods.toml.
     */
    public static String searchProject(String query, String loader, String gameVersion) throws Exception {
        if (query == null || query.trim().isEmpty()) {
            return null;
        }
        String loaderName = loader == null ? "" : loader.toLowerCase(Locale.ROOT);
        String facets = "[[\"project_type:mod\"],[\"categories:" + loaderName + "\"],"
            + "[\"versions:" + gameVersion + "\"]]";
        String url = API + "/search?query=" + encode(query) + "&limit=5&facets=" + encode(facets);
        JsonObject response = Json.object(Http.getString(url));
        JsonArray hits = response.getAsJsonArray("hits");
        if (hits == null || hits.size() == 0) {
            return null;
        }
        String first = null;
        for (JsonElement element : hits) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject hit = element.getAsJsonObject();
            String projectId = string(hit, "project_id");
            String slug = string(hit, "slug");
            if (projectId == null) {
                continue;
            }
            if (first == null) {
                first = projectId;
            }
            if (slug != null && slug.equalsIgnoreCase(query)) {
                return projectId;
            }
        }
        return first;
    }

    public static Latest versionByHash(String sha512) throws Exception {
        String url = API + "/version_file/" + encode(sha512) + "?algorithm=sha512";
        JsonObject version = Json.object(Http.getString(url));
        Latest latest = new Latest();
        latest.version = string(version, "version_number");
        latest.projectId = string(version, "project_id");
        JsonArray files = version.getAsJsonArray("files");
        if (files == null) {
            return latest;
        }
        JsonObject chosen = null;
        for (JsonElement element : files) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject file = element.getAsJsonObject();
            if (file.has("primary") && file.get("primary").getAsBoolean()) {
                chosen = file;
                break;
            }
            if (chosen == null) {
                chosen = file;
            }
        }
        if (chosen == null) {
            return latest;
        }
        latest.url = string(chosen, "url");
        latest.fileName = string(chosen, "filename");
        if (chosen.has("size")) {
            latest.size = chosen.get("size").getAsLong();
        }
        JsonObject hashes = chosen.getAsJsonObject("hashes");
        if (hashes != null) {
            latest.sha512 = string(hashes, "sha512");
        }
        return latest;
    }

    private static String encode(String value) {
        return dev.coolmodpacker.autosync.core.Urls.encode(value);
    }

    private static String string(JsonObject object, String key) {
        JsonElement element = object == null ? null : object.get(key);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    private static void pause() {
        try {
            Thread.sleep(PAUSE_MS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    public static final class Latest {
        public String version;
        public String url;
        public String fileName;
        public String sha512;
        public Long size;
        public String projectId;
    }

    private static final class JsonParserHelper {
        private static JsonArray array(String text) {
            JsonElement element = new com.google.gson.JsonParser().parse(text);
            return element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
        }
    }
}
