package dev.coolmodpacker.autosync.core.publish;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolmodpacker.autosync.core.Http;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.ProgressListener;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads pull request states and closure reasons through the public GitHub
 * API. A token is optional: it only raises the rate limit and lets private
 * helper endpoints work, but status checks also work without one.
 */
public final class GitHubStatusService {

    public static final String OWNER = GitHubPublishService.OWNER;
    public static final String REPO = GitHubPublishService.REPO;
    private static final String API = "https://api.github.com";
    private static final int MAX_REASON = 500;
    private static final Pattern PR_NUMBER = Pattern.compile("/pulls?/(\\d+)");
    private static final Pattern TRAILING_NUMBER = Pattern.compile("(\\d+)/?$");

    private GitHubStatusService() {
    }

    public static Status checkPull(int prNumber, String token)
        throws IOException, InterruptedException {
        if (prNumber <= 0) {
            throw new IOException("Не указан номер PR");
        }
        JsonObject pull = getObject("/repos/" + OWNER + "/" + REPO + "/pulls/" + prNumber, token);
        Status status = new Status();
        status.checkedAt = Instant.now().toString();
        boolean merged = bool(pull, "merged");
        String state = string(pull, "state");
        String stateReason = string(pull, "state_reason");
        if (merged) {
            status.status = "merged";
            status.reason = "PR принят и объединён с main.";
            return status;
        }
        if ("open".equalsIgnoreCase(state)) {
            status.status = "open";
            status.reason = null;
            return status;
        }
        status.status = "closed";
        status.reason = closureReason(prNumber, pull, stateReason, token);
        return status;
    }

    private static String closureReason(int prNumber, JsonObject pull, String stateReason,
                                        String token) {
        List<String> parts = new ArrayList<>();
        String mapped = mapStateReason(stateReason);
        if (mapped != null) {
            parts.add(mapped);
        }
        String fromComments = null;
        try {
            fromComments = latestBody("/repos/" + OWNER + "/" + REPO + "/issues/" + prNumber
                + "/comments?per_page=100", token);
        } catch (Exception ignored) {
            // Comments may be unavailable without a token or due to rate limits.
        }
        if (fromComments == null) {
            try {
                fromComments = latestBody("/repos/" + OWNER + "/" + REPO + "/pulls/" + prNumber
                    + "/reviews?per_page=100", token);
            } catch (Exception ignored) {
                // Reviews are optional.
            }
        }
        if (fromComments == null) {
            try {
                fromComments = latestBody("/repos/" + OWNER + "/" + REPO + "/pulls/" + prNumber
                    + "/comments?per_page=100", token);
            } catch (Exception ignored) {
                // Review comments are optional.
            }
        }
        if (fromComments == null) {
            String body = clean(string(pull, "body"));
            if (!body.isEmpty()) {
                fromComments = body;
            }
        }
        if (fromComments != null && !fromComments.trim().isEmpty()) {
            parts.add(fromComments.trim());
        }
        if (parts.isEmpty()) {
            return "PR закрыт без указания причины.";
        }
        StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (result.length() > 0) {
                result.append(" ");
            }
            result.append(part);
        }
        return truncate(result.toString(), MAX_REASON);
    }

    private static String mapStateReason(String reason) {
        if (reason == null || reason.trim().isEmpty()) {
            return null;
        }
        String value = reason.trim().toLowerCase(Locale.ROOT);
        if ("not_planned".equals(value)) {
            return "PR закрыт как не планируемый к принятию.";
        }
        if ("duplicate".equals(value)) {
            return "PR закрыт как дубликат.";
        }
        if ("completed".equals(value)) {
            return "PR закрыт как выполненный.";
        }
        if ("reopened".equals(value)) {
            return null;
        }
        return "Причина: " + reason.trim();
    }

    private static String latestBody(String path, String token)
        throws IOException, InterruptedException {
        JsonArray array = getArray(path, token);
        if (array == null) {
            return null;
        }
        String latest = null;
        for (JsonElement element : array) {
            if (element == null || !element.isJsonObject()) {
                continue;
            }
            String body = clean(string(element.getAsJsonObject(), "body"));
            if (!body.isEmpty()) {
                latest = body;
            }
        }
        return latest;
    }

    /**
     * Refreshes every stored custom publication that has a PR. Network
     * failures for one PR never discard the others; the problems are
     * returned as warnings and shown by the publications screen.
     */
    public static RefreshResult refreshAll(Path gameDir, String token, ProgressListener listener) {
        RefreshResult result = new RefreshResult();
        List<PublicationStore.Record> records = PublicationStore.load(gameDir);
        int total = 0;
        for (PublicationStore.Record record : records) {
            if (record != null && PublicationStore.TYPE_CUSTOM.equals(record.type)
                && prNumber(record) > 0) {
                total++;
            }
        }
        int done = 0;
        boolean changed = false;
        String checkedAt = Instant.now().toString();
        for (PublicationStore.Record record : records) {
            if (record == null || !PublicationStore.TYPE_CUSTOM.equals(record.type)) {
                continue;
            }
            int number = prNumber(record);
            if (number <= 0) {
                continue;
            }
            done++;
            if (listener != null) {
                listener.update("Проверка PR #" + number + "...", done, total);
            }
            try {
                Status status = checkPull(number, token);
                record.status = PublicationStore.normalizeStatus(status.status);
                record.statusReason = status.reason;
                record.statusCheckedAt = status.checkedAt;
                result.checked++;
                changed = true;
            } catch (Exception exception) {
                result.warnings.add("PR #" + number + ": " + message(exception));
            }
        }
        if (changed) {
            try {
                PublicationStore.save(gameDir, records);
            } catch (IOException exception) {
                result.warnings.add("Не удалось сохранить статусы: " + message(exception));
            }
        }
        result.updatedAt = checkedAt;
        return result;
    }

    public static int prNumber(PublicationStore.Record record) {
        if (record == null) {
            return 0;
        }
        if (record.prNumber > 0) {
            return record.prNumber;
        }
        String url = record.prUrl;
        if (url == null || url.trim().isEmpty()) {
            return 0;
        }
        Matcher matcher = PR_NUMBER.matcher(url.trim());
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // Fall through to the trailing number check.
            }
        }
        Matcher trailing = TRAILING_NUMBER.matcher(url.trim());
        if (trailing.find()) {
            try {
                return Integer.parseInt(trailing.group(1));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static JsonObject getObject(String path, String token)
        throws IOException, InterruptedException {
        Http.Response response = request(path, token);
        try {
            return Json.object(response.body());
        } catch (Exception exception) {
            throw new IOException("GitHub вернул некорректный ответ");
        }
    }

    private static JsonArray getArray(String path, String token)
        throws IOException, InterruptedException {
        Http.Response response = request(path, token);
        try {
            return new com.google.gson.JsonParser().parse(response.body()).getAsJsonArray();
        } catch (Exception exception) {
            throw new IOException("GitHub вернул некорректный ответ");
        }
    }

    private static Http.Response request(String path, String token)
        throws IOException, InterruptedException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "application/vnd.github+json");
        headers.put("X-GitHub-Api-Version", "2022-11-28");
        if (token != null && !token.trim().isEmpty()) {
            headers.put("Authorization", "Bearer " + token.trim());
        }
        Http.Response response = Http.request("GET", API + path, null, headers, 15_000, 30_000);
        if (response.status() < 200 || response.status() >= 300) {
            throw new IOException(messageFor(response, "Не удалось получить статус PR"));
        }
        return response;
    }

    private static String messageFor(Http.Response response, String prefix) {
        String detail = null;
        try {
            JsonObject object = Json.object(response.body());
            detail = string(object, "message");
        } catch (Exception ignored) {
            // Not JSON or no message field.
        }
        StringBuilder result = new StringBuilder(prefix).append(" (HTTP ")
            .append(response.status()).append(")");
        if (detail != null && !detail.trim().isEmpty()) {
            result.append(": ").append(detail.trim());
        }
        if (response.status() == 403) {
            result.append(" Проверьте лимит GitHub API или добавьте токен.");
        }
        return result.toString();
    }

    private static String clean(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max - 1) + "…";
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

    private static boolean bool(JsonObject object, String key) {
        if (object == null) {
            return false;
        }
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return false;
        }
        try {
            return element.getAsBoolean();
        } catch (Exception exception) {
            return false;
        }
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty()
            ? exception.getClass().getSimpleName() : text;
    }

    public static final class Status {
        public String status;
        public String reason;
        public String checkedAt;
    }

    public static final class RefreshResult {
        public int checked;
        public String updatedAt;
        public final List<String> warnings = new ArrayList<>();
    }
}
