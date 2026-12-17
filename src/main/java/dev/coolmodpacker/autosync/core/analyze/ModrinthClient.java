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
                addUpdateError(result, mod, "в jar не указан modId");
                continue;
            }
            if (mod.version == null || mod.version.trim().isEmpty()) {
                addUpdateError(result, mod, "в jar не указана версия мода");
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
                    addUpdateError(result, mod, "нет версии для "
                        + (loader == null || loader.trim().isEmpty() ? "загрузчика" : loader.trim())
                        + " " + (gameVersion == null || gameVersion.trim().isEmpty()
                            ? "" : gameVersion.trim()));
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
                    addUpdateError(result, mod, "не найден на Modrinth (HTTP 404)");
                    pause();
                    continue;
                }
                addUpdateError(result, mod,
                    message == null ? exception.getClass().getSimpleName() : message);
            }
            pause();
        }
    }

    private static void addUpdateError(AnalysisResult result, AnalysisResult.ModInfo mod,
                                       String reason) {
        AnalysisResult.UpdateInfo update = new AnalysisResult.UpdateInfo();
        update.modId = mod.modId;
        update.currentVersion = mod.version;
        update.projectId = mod.modId;
        update.localFile = mod.file;
        update.error = reason;
        result.updates.add(update);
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
        return parseVersion(versions.get(0).getAsJsonObject(), projectId);
    }

    public static Project project(String projectId) throws Exception {
        if (projectId == null || projectId.trim().isEmpty()) {
            throw new IllegalArgumentException("Не указан ID проекта Modrinth");
        }
        JsonObject object = Json.object(Http.getString(API + "/project/" + encode(projectId.trim())));
        Project project = new Project();
        project.id = string(object, "id");
        project.slug = string(object, "slug");
        project.title = string(object, "title");
        project.description = string(object, "description");
        project.downloads = longValue(object, "downloads");
        if (project.id == null || project.id.trim().isEmpty()) {
            project.id = projectId.trim();
        }
        return project;
    }

    public static Latest versionById(String versionId) throws Exception {
        if (versionId == null || versionId.trim().isEmpty()) {
            return null;
        }
        JsonObject version = Json.object(Http.getString(API + "/version/" + encode(versionId)));
        return parseVersion(version, null);
    }

    public static SearchResult search(String query, String loader, String gameVersion,
                                      String side, String sort, int limit, int offset)
        throws Exception {
        int pageSize = Math.max(1, Math.min(50, limit));
        int pageOffset = Math.max(0, offset);
        JsonArray facets = new JsonArray();
        facets.add(facet("project_type:mod"));
        String loaderName = loaderKey(loader);
        if (loaderName != null) {
            facets.add(facet("categories:" + loaderName));
        }
        if (gameVersion != null && !gameVersion.trim().isEmpty()
            && !"any".equalsIgnoreCase(gameVersion.trim())) {
            facets.add(facet("versions:" + gameVersion.trim()));
        }
        String sideName = side == null ? "" : side.trim().toLowerCase(Locale.ROOT);
        if ("client".equals(sideName)) {
            facets.add(sideFacet("client_side"));
        } else if ("server".equals(sideName)) {
            facets.add(sideFacet("server_side"));
        } else if ("both".equals(sideName)) {
            facets.add(facet("client_side:required"));
            facets.add(facet("server_side:required"));
        }
        String index = sortKey(sort);
        String url = API + "/search?query=" + encode(query == null ? "" : query.trim())
            + "&limit=" + pageSize + "&offset=" + pageOffset
            + "&index=" + encode(index)
            + "&facets=" + encode(facets.toString());
        JsonObject response = Json.object(Http.getString(url));
        SearchResult result = new SearchResult();
        result.limit = pageSize;
        result.offset = pageOffset;
        JsonElement total = response.get("total_hits");
        result.total = total == null || total.isJsonNull() ? 0 : total.getAsInt();
        JsonArray hits = response.getAsJsonArray("hits");
        if (hits == null) {
            return result;
        }
        for (JsonElement element : hits) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject object = element.getAsJsonObject();
            Hit hit = new Hit();
            hit.projectId = string(object, "project_id");
            hit.slug = string(object, "slug");
            hit.title = string(object, "title");
            hit.description = string(object, "description");
            hit.author = string(object, "author");
            hit.iconUrl = string(object, "icon_url");
            hit.clientSide = string(object, "client_side");
            hit.serverSide = string(object, "server_side");
            hit.downloads = longValue(object, "downloads");
            hit.follows = longValue(object, "follows");
            hit.categories = stringList(object.getAsJsonArray("categories"));
            if (hit.projectId != null && !hit.projectId.trim().isEmpty()) {
                result.hits.add(hit);
            }
        }
        return result;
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
        return parseVersion(version, null);
    }

    private static Latest parseVersion(JsonObject version, String fallbackProjectId) {
        Latest latest = new Latest();
        latest.versionId = string(version, "id");
        latest.version = string(version, "version_number");
        latest.projectId = string(version, "project_id");
        if ((latest.projectId == null || latest.projectId.trim().isEmpty())
            && fallbackProjectId != null && !fallbackProjectId.trim().isEmpty()) {
            latest.projectId = fallbackProjectId;
        }
        latest.loaders = stringList(version.getAsJsonArray("loaders"));
        latest.gameVersions = stringList(version.getAsJsonArray("game_versions"));
        latest.dependencies = dependencies(version.getAsJsonArray("dependencies"));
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
            latest.sha1 = string(hashes, "sha1");
            latest.sha512 = string(hashes, "sha512");
        }
        return latest;
    }

    private static List<VersionDependency> dependencies(JsonArray array) {
        List<VersionDependency> dependencies = new ArrayList<>();
        if (array == null) {
            return dependencies;
        }
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject object = element.getAsJsonObject();
            VersionDependency dependency = new VersionDependency();
            dependency.projectId = string(object, "project_id");
            dependency.versionId = string(object, "version_id");
            dependency.fileName = string(object, "file_name");
            dependency.type = string(object, "dependency_type");
            if (dependency.projectId != null || dependency.versionId != null) {
                dependencies.add(dependency);
            }
        }
        return dependencies;
    }

    private static JsonArray facet(String value) {
        JsonArray group = new JsonArray();
        group.add(value);
        return group;
    }

    private static JsonArray sideFacet(String key) {
        JsonArray group = new JsonArray();
        group.add(key + ":required");
        group.add(key + ":optional");
        return group;
    }

    private static String loaderKey(String loader) {
        if (loader == null) {
            return null;
        }
        String value = loader.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty() || "any".equals(value) || "любой".equals(value)) {
            return null;
        }
        if (value.contains("neo")) {
            return "neoforge";
        }
        if (value.contains("fabric") || value.contains("quilt")) {
            return "fabric";
        }
        if (value.contains("forge")) {
            return "forge";
        }
        return value;
    }

    private static String sortKey(String sort) {
        if (sort == null) {
            return "relevance";
        }
        String value = sort.trim().toLowerCase(Locale.ROOT);
        if ("downloads".equals(value) || "follows".equals(value)
            || "newest".equals(value) || "updated".equals(value)) {
            return value;
        }
        return "relevance";
    }

    private static List<String> stringList(JsonArray array) {
        List<String> values = new ArrayList<>();
        if (array == null) {
            return values;
        }
        for (JsonElement element : array) {
            if (element != null && !element.isJsonNull()) {
                values.add(element.getAsString());
            }
        }
        return values;
    }

    private static long longValue(JsonObject object, String key) {
        JsonElement element = object == null ? null : object.get(key);
        return element == null || element.isJsonNull() ? 0L : element.getAsLong();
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
        public String versionId;
        public String version;
        public String url;
        public String fileName;
        public String sha1;
        public String sha512;
        public Long size;
        public String projectId;
        public List<String> loaders = new ArrayList<>();
        public List<String> gameVersions = new ArrayList<>();
        public List<VersionDependency> dependencies = new ArrayList<>();
    }

    public static final class Project {
        public String id;
        public String slug;
        public String title;
        public String description;
        public long downloads;
    }

    public static final class VersionDependency {
        public String projectId;
        public String versionId;
        public String fileName;
        public String type;
    }

    public static final class Hit {
        public String projectId;
        public String slug;
        public String title;
        public String description;
        public String author;
        public String iconUrl;
        public String clientSide;
        public String serverSide;
        public long downloads;
        public long follows;
        public List<String> categories = new ArrayList<>();
    }

    public static final class SearchResult {
        public int total;
        public int offset;
        public int limit;
        public final List<Hit> hits = new ArrayList<>();
    }

    private static final class JsonParserHelper {
        private static JsonArray array(String text) {
            JsonElement element = new com.google.gson.JsonParser().parse(text);
            return element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
        }
    }
}
