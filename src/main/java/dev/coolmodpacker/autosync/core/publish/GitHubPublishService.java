package dev.coolmodpacker.autosync.core.publish;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.coolmodpacker.autosync.core.GitHubUrls;
import dev.coolmodpacker.autosync.core.Http;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.Urls;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Opens pull requests to CoolModpacker/CommunityPacks with a user-supplied
 * GitHub token. The token only transports files: ownership is still proven by
 * the pack key and proof.json.
 */
public final class GitHubPublishService {

    public static final String OWNER = "CoolModpacker";
    public static final String REPO = "CommunityPacks";
    private static final String API = "https://api.github.com";

    private GitHubPublishService() {
    }

    public static String login(String token) throws IOException, InterruptedException {
        if (token == null || token.trim().isEmpty()) {
            throw new IOException("Введите GitHub token. Без него нельзя открыть PR.");
        }
        Http.Response response = request(token, "GET", "/user", null, 15_000, 30_000);
        check(response, "Не удалось проверить токен GitHub. Проверьте срок действия и права токена");
        try {
            JsonObject json = Json.object(response.body());
            String login = json.get("login") == null || json.get("login").isJsonNull()
                ? "" : json.get("login").getAsString();
            if (login.trim().isEmpty()) {
                throw new IOException("GitHub не вернул имя пользователя для токена");
            }
            return login;
        } catch (IOException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IOException("GitHub вернул некорректный ответ при проверке токена");
        }
    }

    public static Result publish(String token, PublishService.Publication publication,
                                 String title, String body, Progress progress)
        throws IOException, InterruptedException {
        String login = login(token);
        return publish(token, login, publication, title, body, progress);
    }

    /**
     * Sends the publication using an already verified login. The caller
     * performs {@link #login(String)} before modifying local pack files, so a
     * bad token never leaves a half-written pack behind.
     */
    public static Result publish(String token, String login, PublishService.Publication publication,
                                 String title, String body, Progress progress)
        throws IOException, InterruptedException {
        if (login == null || login.trim().isEmpty()) {
            throw new IOException("Не выполнен вход в GitHub");
        }
        if (publication == null || publication.files == null || publication.files.isEmpty()) {
            throw new IOException("В публикации нет файлов");
        }
        if (progress != null) {
            progress.update("GitHub: " + login, 0);
        }
        boolean sameRepo = OWNER.equalsIgnoreCase(login);
        String headOwner = sameRepo ? OWNER : login;
        if (!sameRepo) {
            ensureFork(token, login, progress);
        }
        String baseSha = branchSha(token, OWNER, REPO, "main");
        String branch = "autosync/" + publication.packId + "-" + publication.version;
        createBranch(token, headOwner, branch, baseSha, progress);

        int index = 0;
        for (Map.Entry<String, Path> entry : publication.files.entrySet()) {
            String path = "packs/" + publication.packId + "/" + entry.getKey();
            putFile(token, headOwner, path, entry.getValue(), branch, login, progress,
                ++index, publication.files.size());
        }
        Result result = openPullRequest(token, headOwner, branch, title, body);
        result.login = login;
        return result;
    }

    private static void ensureFork(String token, String login, Progress progress)
        throws IOException, InterruptedException {
        if (progress != null) {
            progress.update("Создание форка CommunityPacks...", 0);
        }
        Http.Response fork = request(token, "POST", "/repos/" + OWNER + "/" + REPO + "/forks", "{}");
        if (fork.status() != 202 && fork.status() != 200) {
            // A fork may already exist, which is fine.
            if (fork.status() != 422) {
                check(fork, "Не удалось создать форк");
            }
        }
        for (int attempt = 0; attempt < 20; attempt++) {
            Http.Response check = request(token, "GET", "/repos/" + login + "/" + REPO, null);
            if (check.status() == 200) {
                return;
            }
            sleep(1500L);
        }
        throw new IOException("Форк создаётся слишком долго. Попробуйте ещё раз через минуту.");
    }

    private static String branchSha(String token, String owner, String repo, String branch)
        throws IOException, InterruptedException {
        Http.Response response = request(token, "GET",
            "/repos/" + owner + "/" + repo + "/git/ref/heads/" + branch, null);
        check(response, "Не удалось прочитать ветку " + branch);
        return Json.object(response.body()).getAsJsonObject("object").get("sha").getAsString();
    }

    private static void createBranch(String token, String owner, String branch, String sha, Progress progress)
        throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ref", "refs/heads/" + branch);
        body.put("sha", sha);
        Http.Response response = request(token, "POST",
            "/repos/" + owner + "/" + REPO + "/git/refs", Json.write(body));
        if (response.status() != 201 && response.status() != 422) {
            check(response, "Не удалось создать ветку PR");
        }
        if (progress != null) {
            progress.update("Ветка: " + branch, 0);
        }
    }

    private static void putFile(String token, String owner, String path, Path file, String branch,
                                String login, Progress progress, int index, int total)
        throws IOException, InterruptedException {
        byte[] bytes = Files.readAllBytes(file);
        String existingSha = null;
        Http.Response existing = request(token, "GET",
            "/repos/" + owner + "/" + REPO + "/contents/" + encodePath(path) + "?ref=" + branch, null);
        if (existing.status() == 200) {
            existingSha = Json.object(existing.body()).get("sha").getAsString();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", "Add " + path);
        body.put("content", Base64.getEncoder().encodeToString(bytes));
        body.put("branch", branch);
        if (existingSha != null) {
            body.put("sha", existingSha);
        }
        Http.Response response = request(token, "PUT",
            "/repos/" + owner + "/" + REPO + "/contents/" + encodePath(path), Json.write(body));
        check(response, "Не удалось загрузить " + path);
        if (progress != null) {
            progress.update("Загружено: " + path, index);
            progress.total(total);
        }
    }

    private static Result openPullRequest(String token, String headOwner, String branch,
                                          String title, String bodyText)
        throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("head", OWNER.equalsIgnoreCase(headOwner) ? branch : headOwner + ":" + branch);
        body.put("base", "main");
        body.put("body", bodyText);
        Http.Response response = request(token, "POST",
            "/repos/" + OWNER + "/" + REPO + "/pulls", Json.write(body));
        if (response.status() == 422) {
            Http.Response existing = request(token, "GET",
                "/repos/" + OWNER + "/" + REPO + "/pulls?state=open&head="
                    + encodeQuery(headOwner + ":" + branch), null);
            if (existing.status() == 200) {
                JsonArray array = Json.object("{\"items\":" + existing.body() + "}").getAsJsonArray("items");
                if (array != null && array.size() != 0) {
                    JsonObject pr = array.get(0).getAsJsonObject();
                    Result result = new Result();
                    result.number = pr.get("number").getAsInt();
                    result.url = pr.get("html_url").getAsString();
                    result.branch = branch;
                    return result;
                }
            }
            throw new IOException("Не удалось открыть PR: " + response.body());
        }
        check(response, "Не удалось открыть PR");
        JsonObject json = Json.object(response.body());
        Result result = new Result();
        result.number = json.get("number").getAsInt();
        result.url = json.get("html_url").getAsString();
        result.branch = branch;
        return result;
    }

    private static Http.Response request(String token, String method, String path, String body)
        throws IOException, InterruptedException {
        return request(token, method, path, body, 15_000, 60_000);
    }

    private static Http.Response request(String token, String method, String path, String body,
                                         int connectTimeoutMs, int readTimeoutMs)
        throws IOException, InterruptedException {
        if (token == null || token.trim().isEmpty()) {
            throw new IOException("Введите GitHub token. Без него нельзя открыть PR.");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "application/vnd.github+json");
        headers.put("Authorization", "Bearer " + token.trim());
        headers.put("X-GitHub-Api-Version", "2022-11-28");
        if (body != null) {
            headers.put("Content-Type", "application/json");
        }
        String url = path.startsWith("http") ? path : API + path;
        return Http.request(method, url, body, headers, connectTimeoutMs, readTimeoutMs);
    }

    private static void check(Http.Response response, String message) throws IOException {
        if (response.status() < 200 || response.status() >= 300) {
            String detail = response.body();
            String apiMessage = null;
            try {
                JsonObject json = Json.object(response.body());
                if (json.get("message") != null && !json.get("message").isJsonNull()) {
                    apiMessage = json.get("message").getAsString();
                }
            } catch (Exception ignored) {
                // Not a JSON error body.
            }
            if (apiMessage != null && !apiMessage.trim().isEmpty()) {
                detail = apiMessage.trim();
            }
            if (detail != null && detail.length() > 300) {
                detail = detail.substring(0, 300);
            }
            String hint = "";
            if (response.status() == 401) {
                hint = ". Токен недействителен или истёк";
            } else if (response.status() == 403 && detail != null
                && detail.toLowerCase(java.util.Locale.ROOT).contains("rate limit")) {
                hint = ". Превышен лимит запросов GitHub, попробуйте позже";
            } else if (response.status() == 403) {
                hint = ". Токену не хватает прав (нужны public_repo или Contents/Pull requests для CommunityPacks)";
            }
            throw new IOException(message + " (HTTP " + response.status() + ")" + hint
                + (detail == null || detail.trim().isEmpty() ? "" : ": " + detail.trim()));
        }
    }

    private static String encodePath(String path) {
        return GitHubUrls.encodePath(path);
    }

    private static String encodeQuery(String value) {
        return Urls.encode(value);
    }

    private static void sleep(long millis) throws InterruptedException {
        Thread.sleep(millis);
    }

    public interface Progress {
        void update(String message, int done);

        default void total(int total) {
        }
    }

    public static final class Result {
        public int number;
        public String url;
        public String branch;
        public String login;
    }
}
