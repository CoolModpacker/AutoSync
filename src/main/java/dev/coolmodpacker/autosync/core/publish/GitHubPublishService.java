package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.GitHubUrls;
import dev.coolmodpacker.autosync.core.Json;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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
    private static final HttpClient CLIENT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(20))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    private GitHubPublishService() {
    }

    public static String login(String token) throws IOException, InterruptedException {
        HttpResponse<String> response = request(token, "GET", "/user", null);
        check(response, "Не удалось проверить токен GitHub");
        return Json.object(response.body()).get("login").getAsString();
    }

    public static Result publish(String token, PublishService.Publication publication,
                                 String title, String body, Progress progress)
        throws IOException, InterruptedException {
        String login = login(token);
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
        HttpResponse<String> fork = request(token, "POST", "/repos/" + OWNER + "/" + REPO + "/forks", "{}");
        if (fork.statusCode() != 202 && fork.statusCode() != 200) {
            // A fork may already exist, which is fine.
            if (fork.statusCode() != 422) {
                check(fork, "Не удалось создать форк");
            }
        }
        for (int attempt = 0; attempt < 20; attempt++) {
            HttpResponse<String> check = request(token, "GET", "/repos/" + login + "/" + REPO, null);
            if (check.statusCode() == 200) {
                return;
            }
            sleep(1500L);
        }
        throw new IOException("Форк создаётся слишком долго. Попробуйте ещё раз через минуту.");
    }

    private static String branchSha(String token, String owner, String repo, String branch)
        throws IOException, InterruptedException {
        HttpResponse<String> response = request(token, "GET",
            "/repos/" + owner + "/" + repo + "/git/ref/heads/" + branch, null);
        check(response, "Не удалось прочитать ветку " + branch);
        return Json.object(response.body()).getAsJsonObject("object").get("sha").getAsString();
    }

    private static void createBranch(String token, String owner, String branch, String sha, Progress progress)
        throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ref", "refs/heads/" + branch);
        body.put("sha", sha);
        HttpResponse<String> response = request(token, "POST",
            "/repos/" + owner + "/" + REPO + "/git/refs", Json.write(body));
        if (response.statusCode() != 201 && response.statusCode() != 422) {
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
        HttpResponse<String> existing = request(token, "GET",
            "/repos/" + owner + "/" + REPO + "/contents/" + encodePath(path) + "?ref=" + branch, null);
        if (existing.statusCode() == 200) {
            existingSha = Json.object(existing.body()).get("sha").getAsString();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", "Add " + path);
        body.put("content", Base64.getEncoder().encodeToString(bytes));
        body.put("branch", branch);
        if (existingSha != null) {
            body.put("sha", existingSha);
        }
        HttpResponse<String> response = request(token, "PUT",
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
        HttpResponse<String> response = request(token, "POST",
            "/repos/" + OWNER + "/" + REPO + "/pulls", Json.write(body));
        if (response.statusCode() == 422) {
            HttpResponse<String> existing = request(token, "GET",
                "/repos/" + OWNER + "/" + REPO + "/pulls?state=open&head="
                    + encodeQuery(headOwner + ":" + branch), null);
            if (existing.statusCode() == 200) {
                var array = Json.object("{\"items\":" + existing.body() + "}").getAsJsonArray("items");
                if (array != null && !array.isEmpty()) {
                    var pr = array.get(0).getAsJsonObject();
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
        var json = Json.object(response.body());
        Result result = new Result();
        result.number = json.get("number").getAsInt();
        result.url = json.get("html_url").getAsString();
        result.branch = branch;
        return result;
    }

    private static HttpResponse<String> request(String token, String method, String path, String body)
        throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(
                path.startsWith("http") ? path : API + path))
            .timeout(Duration.ofSeconds(60))
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer " + token)
            .header("User-Agent", "AutoSync/1.0")
            .header("X-GitHub-Api-Version", "2022-11-28");
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        }
        return CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static void check(HttpResponse<String> response, String message) throws IOException {
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String detail = response.body();
            if (detail != null && detail.length() > 300) {
                detail = detail.substring(0, 300);
            }
            throw new IOException(message + " (HTTP " + response.statusCode() + "): " + detail);
        }
    }

    private static String encodePath(String path) {
        return GitHubUrls.encodePath(path);
    }

    private static String encodeQuery(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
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
