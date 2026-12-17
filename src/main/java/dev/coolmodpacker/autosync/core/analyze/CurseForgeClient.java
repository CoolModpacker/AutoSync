package dev.coolmodpacker.autosync.core.analyze;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolmodpacker.autosync.core.Http;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.Urls;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Public CurseForge catalogue access through the Curse.Tools proxy
 * (api.curse.tools). No private API key is required.
 */
public final class CurseForgeClient {

    public static final String API = "https://api.curse.tools/v1";
    public static final int GAME_MINECRAFT = 432;
    public static final int CLASS_MODS = 6;
    public static final int LOADER_FORGE = 1;
    public static final int LOADER_FABRIC = 4;
    public static final int LOADER_QUILT = 5;
    public static final int LOADER_NEOFORGE = 6;

    private CurseForgeClient() {
    }

    public static SearchResult search(String query, String loader, String gameVersion,
                                      int pageSize, int offset)
        throws IOException, InterruptedException {
        int limit = Math.max(1, Math.min(50, pageSize));
        int index = Math.max(0, offset);
        StringBuilder url = new StringBuilder(API).append("/mods/search?gameId=")
            .append(GAME_MINECRAFT)
            .append("&classId=").append(CLASS_MODS)
            .append("&sortField=2&sortOrder=desc")
            .append("&pageSize=").append(limit)
            .append("&index=").append(index);
        if (query != null && !query.trim().isEmpty()) {
            url.append("&searchFilter=").append(encode(query.trim()));
        }
        Integer loaderType = loaderType(loader);
        if (loaderType != null) {
            url.append("&modLoaderType=").append(loaderType);
        }
        if (gameVersion != null && !gameVersion.trim().isEmpty()) {
            url.append("&gameVersion=").append(encode(gameVersion.trim()));
        }
        JsonObject response = Json.object(Http.getString(url.toString()));
        SearchResult result = new SearchResult();
        JsonObject pagination = object(response, "pagination");
        if (pagination != null) {
            result.total = intValue(pagination, "totalCount");
        }
        JsonArray data = array(response, "data");
        if (data == null) {
            return result;
        }
        for (JsonElement element : data) {
            if (element == null || !element.isJsonObject()) {
                continue;
            }
            JsonObject object = element.getAsJsonObject();
            Hit hit = new Hit();
            hit.projectId = string(object, "id");
            hit.name = string(object, "name");
            hit.slug = string(object, "slug");
            hit.description = string(object, "summary");
            hit.author = authors(object);
            hit.downloads = longValue(object, "downloadCount");
            JsonObject logo = object(object, "logo");
            hit.iconUrl = logo == null ? null : string(logo, "thumbnailUrl");
            if (hit.iconUrl == null || hit.iconUrl.trim().isEmpty()) {
                hit.iconUrl = logo == null ? null : string(logo, "url");
            }
            Boolean allowed = bool(object, "allowModDistribution");
            hit.distributionAllowed = allowed == null || allowed;
            if (hit.projectId != null && !hit.projectId.trim().isEmpty()) {
                result.hits.add(hit);
            }
        }
        return result;
    }

    public static Project project(String projectId) throws IOException, InterruptedException {
        if (projectId == null || projectId.trim().isEmpty()) {
            throw new IOException("Не указан ID проекта CurseForge");
        }
        JsonObject response = Json.object(Http.getString(API + "/mods/" + encode(projectId.trim())));
        JsonObject data = object(response, "data");
        if (data == null) {
            throw new IOException("CurseForge не вернул описание проекта " + projectId);
        }
        Project project = new Project();
        project.id = string(data, "id");
        project.name = string(data, "name");
        project.slug = string(data, "slug");
        project.description = string(data, "summary");
        project.author = authors(data);
        project.downloads = longValue(data, "downloadCount");
        project.allowModDistribution = bool(data, "allowModDistribution");
        return project;
    }

    public static List<FileEntry> files(String projectId, String loader, String gameVersion)
        throws IOException, InterruptedException {
        if (projectId == null || projectId.trim().isEmpty()) {
            throw new IOException("Не указан ID проекта CurseForge");
        }
        StringBuilder url = new StringBuilder(API).append("/mods/")
            .append(encode(projectId.trim())).append("/files?pageSize=50");
        Integer loaderType = loaderType(loader);
        if (loaderType != null) {
            url.append("&modLoaderType=").append(loaderType);
        }
        if (gameVersion != null && !gameVersion.trim().isEmpty()) {
            url.append("&gameVersion=").append(encode(gameVersion.trim()));
        }
        JsonObject response = Json.object(Http.getString(url.toString()));
        JsonArray data = array(response, "data");
        List<FileEntry> result = new ArrayList<>();
        if (data == null) {
            return result;
        }
        String wantedLoader = loaderName(loader);
        String wantedVersion = gameVersion == null ? "" : gameVersion.trim();
        for (JsonElement element : data) {
            if (element == null || !element.isJsonObject()) {
                continue;
            }
            FileEntry entry = parseFile(element.getAsJsonObject());
            if (entry == null) {
                continue;
            }
            if (!entry.gameVersions.isEmpty()) {
                boolean versionOk = wantedVersion.isEmpty() || entry.gameVersions.contains(wantedVersion);
                boolean loaderOk = wantedLoader == null || containsIgnoreCase(entry.gameVersions, wantedLoader);
                if (!versionOk || !loaderOk) {
                    continue;
                }
            }
            result.add(entry);
        }
        return result;
    }

    /**
     * Batch lookup of local jar fingerprints. Returns matches keyed by the
     * file fingerprint value returned by the API.
     */
    public static Map<Long, Match> matchFingerprints(List<Long> fingerprints)
        throws IOException, InterruptedException {
        Map<Long, Match> result = new LinkedHashMap<>();
        if (fingerprints == null || fingerprints.isEmpty()) {
            return result;
        }
        List<Long> unique = new ArrayList<>();
        for (Long value : fingerprints) {
            if (value != null && value != 0L && !unique.contains(value)) {
                unique.add(value);
            }
        }
        int batchSize = 100;
        for (int from = 0; from < unique.size(); from += batchSize) {
            int to = Math.min(unique.size(), from + batchSize);
            JsonObject payload = new JsonObject();
            JsonArray array = new JsonArray();
            for (int i = from; i < to; i++) {
                array.add(unique.get(i));
            }
            payload.add("fingerprints", array);
            JsonObject response = Json.object(Http.postJson(API + "/fingerprints", payload.toString()));
            JsonObject data = object(response, "data");
            JsonArray matches = data == null ? null : array(data, "exactMatches");
            if (matches == null) {
                continue;
            }
            for (JsonElement element : matches) {
                if (element == null || !element.isJsonObject()) {
                    continue;
                }
                JsonObject object = element.getAsJsonObject();
                String projectId = string(object, "id");
                JsonObject fileObject = object(object, "file");
                if (projectId == null || fileObject == null) {
                    continue;
                }
                FileEntry entry = parseFile(fileObject);
                if (entry == null) {
                    continue;
                }
                Match match = new Match();
                match.projectId = projectId;
                match.file = entry;
                long key = entry.fingerprint != null && entry.fingerprint != 0L
                    ? entry.fingerprint : entry.id;
                result.put(key, match);
            }
        }
        return result;
    }

    public static String cdnUrl(long fileId, String fileName) {
        if (fileId <= 0 || fileName == null || fileName.trim().isEmpty()) {
            return null;
        }
        String digits = Long.toString(fileId);
        while (digits.length() < 7) {
            digits = "0" + digits;
        }
        String prefix = digits.substring(0, digits.length() - 3);
        String suffix = digits.substring(digits.length() - 3);
        return "https://edge.forgecdn.net/files/" + prefix + "/" + suffix + "/"
            + encode(fileName.trim()).replace("+", "%20");
    }

    private static FileEntry parseFile(JsonObject object) {
        if (object == null) {
            return null;
        }
        FileEntry entry = new FileEntry();
        String id = string(object, "id");
        if (id == null || id.trim().isEmpty()) {
            return null;
        }
        try {
            entry.id = Long.parseLong(id.trim());
        } catch (NumberFormatException exception) {
            return null;
        }
        entry.displayName = string(object, "displayName");
        entry.fileName = string(object, "fileName");
        entry.releaseType = intValue(object, "releaseType");
        entry.fileDate = string(object, "fileDate");
        entry.fileLength = longValue(object, "fileLength");
        entry.downloadUrl = string(object, "downloadUrl");
        entry.gameVersions.clear();
        entry.gameVersions.addAll(stringList(array(object, "gameVersions")));
        JsonArray hashes = array(object, "hashes");
        if (hashes != null) {
            for (JsonElement element : hashes) {
                if (element == null || !element.isJsonObject()) {
                    continue;
                }
                JsonObject hash = element.getAsJsonObject();
                int algo = intValue(hash, "algo");
                String value = string(hash, "value");
                if (value == null || value.trim().isEmpty()) {
                    continue;
                }
                if (algo == 1) {
                    entry.sha1 = value.trim().toLowerCase(Locale.ROOT);
                } else if (algo == 2) {
                    entry.md5 = value.trim().toLowerCase(Locale.ROOT);
                }
            }
        }
        long fingerprint = longValue(object, "fileFingerprint");
        entry.fingerprint = fingerprint == 0L ? null : fingerprint;
        if (entry.fileName == null || entry.fileName.trim().isEmpty()) {
            return null;
        }
        return entry;
    }

    public static Integer loaderType(String loader) {
        if (loader == null) {
            return null;
        }
        String value = loader.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty() || "any".equals(value)) {
            return null;
        }
        if (value.contains("neo")) {
            return LOADER_NEOFORGE;
        }
        if (value.contains("quilt")) {
            return LOADER_QUILT;
        }
        if (value.contains("fabric")) {
            return LOADER_FABRIC;
        }
        if (value.contains("forge")) {
            return LOADER_FORGE;
        }
        return null;
    }

    private static String loaderName(String loader) {
        Integer type = loaderType(loader);
        if (type == null) {
            return null;
        }
        switch (type) {
            case LOADER_NEOFORGE:
                return "NeoForge";
            case LOADER_FABRIC:
                return "Fabric";
            case LOADER_QUILT:
                return "Quilt";
            default:
                return "Forge";
        }
    }

    private static boolean containsIgnoreCase(List<String> values, String wanted) {
        for (String value : values) {
            if (value != null && value.equalsIgnoreCase(wanted)) {
                return true;
            }
        }
        return false;
    }

    private static String authors(JsonObject object) {
        JsonArray array = array(object, "authors");
        if (array == null) {
            return "";
        }
        List<String> names = new ArrayList<>();
        for (JsonElement element : array) {
            if (element != null && element.isJsonObject()) {
                String name = string(element.getAsJsonObject(), "name");
                if (name != null && !name.trim().isEmpty()) {
                    names.add(name.trim());
                }
            }
        }
        return join(names, ", ");
    }

    private static String join(List<String> values, String separator) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                result.append(separator);
            }
            result.append(values.get(i));
        }
        return result.toString();
    }

    private static String encode(String value) {
        return Urls.encode(value == null ? "" : value);
    }

    private static JsonObject object(JsonObject object, String key) {
        if (object == null) {
            return null;
        }
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() || !element.isJsonObject()
            ? null : element.getAsJsonObject();
    }

    private static JsonArray array(JsonObject object, String key) {
        if (object == null) {
            return null;
        }
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() || !element.isJsonArray()
            ? null : element.getAsJsonArray();
    }

    private static List<String> stringList(JsonArray array) {
        List<String> values = new ArrayList<>();
        if (array == null) {
            return values;
        }
        for (JsonElement element : array) {
            if (element != null && !element.isJsonNull()) {
                try {
                    values.add(element.getAsString());
                } catch (Exception ignored) {
                    // Ignore non-string values.
                }
            }
        }
        return values;
    }

    private static String string(JsonObject object, String key) {
        if (object == null) {
            return null;
        }
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        try {
            return element.getAsString();
        } catch (Exception exception) {
            return null;
        }
    }

    private static long longValue(JsonObject object, String key) {
        if (object == null) {
            return 0L;
        }
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return 0L;
        }
        try {
            return element.getAsLong();
        } catch (Exception exception) {
            return 0L;
        }
    }

    private static int intValue(JsonObject object, String key) {
        return (int) longValue(object, key);
    }

    private static Boolean bool(JsonObject object, String key) {
        if (object == null) {
            return null;
        }
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        try {
            return element.getAsBoolean();
        } catch (Exception exception) {
            return null;
        }
    }

    public static final class SearchResult {
        public int total;
        public final List<Hit> hits = new ArrayList<>();
    }

    public static final class Hit {
        public String projectId;
        public String name;
        public String slug;
        public String description;
        public String author;
        public String iconUrl;
        public long downloads;
        public boolean distributionAllowed = true;
    }

    public static final class Project {
        public String id;
        public String name;
        public String slug;
        public String description;
        public String author;
        public long downloads;
        public Boolean allowModDistribution;
    }

    public static final class FileEntry {
        public long id;
        public String displayName;
        public String fileName;
        public int releaseType;
        public String fileDate;
        public long fileLength;
        public String downloadUrl;
        public String sha1 = "";
        public String md5 = "";
        public Long fingerprint;
        public final List<String> gameVersions = new ArrayList<>();
    }

    public static final class Match {
        public String projectId;
        public FileEntry file;
    }
}
