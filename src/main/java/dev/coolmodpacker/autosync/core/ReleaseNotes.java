package dev.coolmodpacker.autosync.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Loads the human-readable release description from GitHub for the
 * self-update prompt. Any network or parsing error falls back to the
 * release page link so the player always sees where to read more.
 */
public final class ReleaseNotes {

    public static final String RELEASES = "https://github.com/CoolModpacker/AutoSync/releases/tag/";

    private ReleaseNotes() {
    }

    public static String url(String version) {
        String tag = version == null || version.trim().isEmpty() ? "" : version.trim();
        return RELEASES + "v" + tag;
    }

    public static Info fetch(String version) {
        String value = version == null ? "" : version.trim();
        Info info = new Info();
        info.version = value;
        info.url = url(value);
        info.title = "AutoSync " + value;
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Accept", "application/vnd.github+json");
            headers.put("X-GitHub-Api-Version", "2022-11-28");
            String api = "https://api.github.com/repos/CoolModpacker/AutoSync/releases/tags/v"
                + Urls.encode(value);
            Http.Response response = Http.request("GET", api, null, headers, 12_000, 20_000);
            if (response.status() < 200 || response.status() >= 300) {
                throw new IOException("HTTP " + response.status());
            }
            JsonObject object = Json.object(response.body());
            String name = string(object, "name");
            String body = string(object, "body");
            String htmlUrl = string(object, "html_url");
            if (name != null && !name.trim().isEmpty()) {
                info.title = name.trim();
            }
            if (htmlUrl != null && !htmlUrl.trim().isEmpty()
                && htmlUrl.trim().startsWith("https://")) {
                info.url = htmlUrl.trim();
            }
            info.notes = body == null ? "" : body.trim();
            info.loaded = true;
        } catch (Exception exception) {
            info.notes = "";
            info.error = exception.getMessage() == null
                ? exception.getClass().getSimpleName() : exception.getMessage();
        }
        return info;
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

    public static final class Info {
        public String version;
        public String title;
        public String url;
        public String notes = "";
        public String error;
        public boolean loaded;
    }
}
