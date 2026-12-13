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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Modrinth lookup used for update checks and manifest export. CurseForge is
 * intentionally not queried here because its API requires a private key.
 */
public final class ModrinthClient {

    private static final String API = "https://api.modrinth.com/v2";
    private static final long PAUSE_MS = 260L;

    private ModrinthClient() {
    }

    public static void checkUpdates(AnalysisResult result, String loader, String gameVersion,
                                    ProgressListener listener) {
        List<AnalysisResult.ModInfo> mods = new ArrayList<>(result.mods);
        for (int i = 0; i < mods.size(); i++) {
            AnalysisResult.ModInfo mod = mods.get(i);
            if (listener != null) {
                listener.update("Проверка обновлений: " + mod.name, i + 1, mods.size());
            }
            if (mod.modId == null || mod.modId.isBlank()) {
                continue;
            }
            try {
                Latest latest = latest(mod.modId, loader, gameVersion);
                if (latest == null) {
                    continue;
                }
                result.projectIds.put(mod.modId, mod.modId);
                if (Version.isNewer(latest.version, mod.version)) {
                    AnalysisResult.UpdateInfo update = new AnalysisResult.UpdateInfo();
                    update.modId = mod.modId;
                    update.currentVersion = mod.version;
                    update.latestVersion = latest.version;
                    update.downloadUrl = latest.url;
                    update.fileName = latest.fileName;
                    update.sha512 = latest.sha512;
                    update.size = latest.size;
                    update.projectId = mod.modId;
                    result.updates.add(update);
                }
            } catch (Exception exception) {
                String message = exception.getMessage();
                if (message != null && message.contains("HTTP 404")) {
                    continue;
                }
                AnalysisResult.UpdateInfo update = new AnalysisResult.UpdateInfo();
                update.modId = mod.modId;
                update.currentVersion = mod.version;
                update.error = message == null ? exception.getClass().getSimpleName() : message;
                result.updates.add(update);
            }
            pause();
        }
        result.stats.updateable = result.updates.size();
    }

    public static Latest latest(String projectId, String loader, String gameVersion) throws Exception {
        String url = API + "/project/" + encode(projectId) + "/version?loaders="
            + encode("[\"" + loader + "\"]") + "&game_versions=" + encode("[\"" + gameVersion + "\"]");
        JsonArray versions = JsonParserHelper.array(Http.getString(url));
        if (versions.isEmpty()) {
            return null;
        }
        JsonObject version = versions.get(0).getAsJsonObject();
        Latest latest = new Latest();
        latest.version = string(version, "version_number");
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
     * Finds the exact Modrinth version for a local file hash. Used when the
     * file name does not match the project slug.
     */
    public static String projectByHash(String sha512) throws Exception {
        String body = "{\"hashes\":[\"" + sha512.replace("\"", "") + "\"],\"algorithm\":\"sha512\"}";
        String response = Http.postJson(API + "/version_files", body);
        JsonObject json = Json.object(response);
        JsonElement version = json.get(sha512.toLowerCase(Locale.ROOT));
        if (version == null || !version.isJsonObject()) {
            version = json.get(sha512);
        }
        if (version == null || !version.isJsonObject()) {
            return null;
        }
        return string(version.getAsJsonObject(), "project_id");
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
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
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
            JsonElement element = com.google.gson.JsonParser.parseString(text);
            return element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
        }
    }
}
