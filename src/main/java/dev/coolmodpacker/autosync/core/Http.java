package dev.coolmodpacker.autosync.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;

public final class Http {

    private static final long MAX_TEXT_BYTES = 16L * 1024 * 1024;
    private static final long MAX_DOWNLOAD_BYTES = 512L * 1024 * 1024;
    private static final HttpClient CLIENT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(20))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    private Http() {
    }

    public static String getString(String url) throws IOException, InterruptedException {
        HttpRequest request = request(url)
            .header("Accept", "application/json, text/plain, */*")
            .GET()
            .build();
        HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        checkStatus(url, response.statusCode());
        if (response.body().length() > MAX_TEXT_BYTES) {
            throw new IOException("Ответ слишком большой: " + url);
        }
        return response.body();
    }

    public static String postJson(String url, String body) throws IOException, InterruptedException {
        HttpRequest request = request(url)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            .build();
        HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        checkStatus(url, response.statusCode());
        if (response.body().length() > MAX_TEXT_BYTES) {
            throw new IOException("Ответ слишком большой: " + url);
        }
        return response.body();
    }

    public static byte[] getBytes(String url, long maxBytes) throws IOException, InterruptedException {
        HttpRequest request = request(url)
            .header("Accept", "*/*")
            .GET()
            .build();
        HttpResponse<byte[]> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofByteArray());
        checkStatus(url, response.statusCode());
        if (response.body().length > maxBytes) {
            throw new IOException("Ответ слишком большой: " + url);
        }
        return response.body();
    }

    public static long download(String url, Path destination, ProgressListener listener, String label)
        throws IOException, InterruptedException {
        HttpRequest request = request(url)
            .header("Accept", "application/octet-stream, */*")
            .GET()
            .build();
        HttpResponse<InputStream> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
        checkStatus(url, response.statusCode());
        long total = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
        if (total > MAX_DOWNLOAD_BYTES) {
            throw new IOException("Файл слишком большой: " + url);
        }
        Path parent = destination.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        long done = 0L;
        try (InputStream input = response.body();
             OutputStream output = Files.newOutputStream(destination,
                 StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                output.write(buffer, 0, read);
                done += read;
                if (done > MAX_DOWNLOAD_BYTES) {
                    throw new IOException("Файл слишком большой: " + url);
                }
                if (listener != null) {
                    listener.update(label, done, total);
                }
            }
        }
        return done;
    }

    private static HttpRequest.Builder request(String url) throws IOException {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Некорректная ссылка: " + url, exception);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("Разрешены только HTTP и HTTPS: " + url);
        }
        return HttpRequest.newBuilder(uri)
            .timeout(Duration.ofMinutes(10))
            .header("User-Agent", "AutoSync/1.0");
    }

    private static void checkStatus(String url, int status) throws IOException {
        if (status < 200 || status >= 300) {
            throw new IOException("HTTP " + status + ": " + url);
        }
    }
}
