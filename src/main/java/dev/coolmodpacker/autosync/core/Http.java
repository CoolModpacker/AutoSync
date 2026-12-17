package dev.coolmodpacker.autosync.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Http {

    private static final long MAX_TEXT_BYTES = 16L * 1024 * 1024;
    private static final long MAX_DOWNLOAD_BYTES = 512L * 1024 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 20_000;
    private static final int READ_TIMEOUT_MS = 10 * 60 * 1000;
    private static final int MAX_REDIRECTS = 5;
    private static final String USER_AGENT = "AutoSync/1.0";

    private Http() {
    }

    public static String getString(String url) throws IOException, InterruptedException {
        HttpURLConnection connection = open(url, "GET", null, "application/json, text/plain, */*");
        try {
            int status = connection.getResponseCode();
            checkStatus(url, status);
            long length = contentLength(connection);
            if (length > MAX_TEXT_BYTES) {
                throw new IOException("Ответ слишком большой: " + url);
            }
            return readText(url, connection.getInputStream(), MAX_TEXT_BYTES);
        } finally {
            connection.disconnect();
        }
    }

    public static String postJson(String url, String body) throws IOException, InterruptedException {
        HttpURLConnection connection = open(url, "POST", body, "application/json");
        try {
            int status = connection.getResponseCode();
            checkStatus(url, status);
            long length = contentLength(connection);
            if (length > MAX_TEXT_BYTES) {
                throw new IOException("Ответ слишком большой: " + url);
            }
            return readText(url, connection.getInputStream(), MAX_TEXT_BYTES);
        } finally {
            connection.disconnect();
        }
    }

    public static Response request(String method, String url, String body, Map<String, String> headers)
        throws IOException, InterruptedException {
        return request(method, url, body, headers, CONNECT_TIMEOUT_MS, 60_000);
    }

    public static Response request(String method, String url, String body, Map<String, String> headers,
                                   int connectTimeoutMs, int readTimeoutMs)
        throws IOException, InterruptedException {
        HttpURLConnection connection = open(url, method, body, headers, connectTimeoutMs, readTimeoutMs);
        try {
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String text = stream == null ? "" : readText(url, stream, MAX_TEXT_BYTES);
            return new Response(status, text);
        } finally {
            connection.disconnect();
        }
    }

    public static byte[] getBytes(String url, long maxBytes) throws IOException, InterruptedException {
        HttpURLConnection connection = open(url, "GET", null, "*/*");
        try {
            int status = connection.getResponseCode();
            checkStatus(url, status);
            long length = contentLength(connection);
            if (length > maxBytes) {
                throw new IOException("Ответ слишком большой: " + url);
            }
            return readBytes(url, connection.getInputStream(), maxBytes);
        } finally {
            connection.disconnect();
        }
    }

    public static long download(String url, Path destination, ProgressListener listener, String label)
        throws IOException, InterruptedException {
        HttpURLConnection connection = open(url, "GET", null, "application/octet-stream, */*");
        try {
            int status = connection.getResponseCode();
            checkStatus(url, status);
            long total = contentLength(connection);
            if (total > MAX_DOWNLOAD_BYTES) {
                throw new IOException("Файл слишком большой: " + url);
            }
            Path parent = destination.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            long done = 0L;
            try (InputStream input = connection.getInputStream();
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
        } finally {
            connection.disconnect();
        }
    }

    private static HttpURLConnection open(String url, String method, String body, String accept)
        throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", accept);
        return open(url, method, body, headers);
    }

    private static HttpURLConnection open(String url, String method, String body, Map<String, String> headers)
        throws IOException {
        return open(url, method, body, headers, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
    }

    private static HttpURLConnection open(String url, String method, String body,
                                           Map<String, String> headers, int connectTimeoutMs,
                                           int readTimeoutMs) throws IOException {
        URL current = target(url);
        String currentMethod = method;
        String currentBody = body;
        Map<String, String> currentHeaders = new LinkedHashMap<>(headers);
        int redirects = 0;
        while (true) {
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setConnectTimeout(connectTimeoutMs);
            connection.setReadTimeout(readTimeoutMs);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            for (Map.Entry<String, String> header : currentHeaders.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            connection.setRequestMethod(currentMethod);
            if (currentBody != null) {
                byte[] bytes = currentBody.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                if (currentHeaders.get("Content-Type") == null) {
                    connection.setRequestProperty("Content-Type", "application/json");
                }
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }
            }
            int status = connection.getResponseCode();
            if (!isRedirect(status)) {
                return connection;
            }
            String location = connection.getHeaderField("Location");
            connection.disconnect();
            if (location == null || location.isEmpty()) {
                throw new IOException("HTTP " + status + " без заголовка Location: " + current);
            }
            if (redirects >= MAX_REDIRECTS) {
                throw new IOException("Слишком много перенаправлений: " + url);
            }
            redirects++;
            URL next;
            try {
                next = new URL(current, location);
            } catch (MalformedURLException exception) {
                throw new IOException("Некорректное перенаправление: " + location, exception);
            }
            if ("https".equalsIgnoreCase(current.getProtocol())
                && "http".equalsIgnoreCase(next.getProtocol())) {
                throw new IOException("Запрещено перенаправление с HTTPS на HTTP: " + next);
            }
            if (!current.getHost().equalsIgnoreCase(next.getHost())) {
                currentHeaders.remove("Authorization");
            }
            current = target(next.toString());
            if (status == 303 || ((status == 301 || status == 302) && !"GET".equals(currentMethod))) {
                currentMethod = "GET";
                currentBody = null;
            }
        }
    }

    private static URL target(String url) throws IOException {
        URL parsed;
        try {
            parsed = new URL(url);
        } catch (MalformedURLException exception) {
            throw new IOException("Некорректная ссылка: " + url, exception);
        }
        String scheme = parsed.getProtocol();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
            throw new IOException("Разрешены только HTTP и HTTPS: " + url);
        }
        if (parsed.getHost() == null || parsed.getHost().isEmpty()) {
            throw new IOException("Некорректная ссылка: " + url);
        }
        return parsed;
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static long contentLength(HttpURLConnection connection) {
        return connection.getHeaderFieldLong("Content-Length", -1L);
    }

    private static String readText(String url, InputStream input, long maxBytes) throws IOException {
        return new String(readBytes(url, input, maxBytes), StandardCharsets.UTF_8);
    }

    private static byte[] readBytes(String url, InputStream input, long maxBytes) throws IOException {
        try (InputStream stream = input) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            long total = 0L;
            int read;
            while ((read = stream.read(buffer)) >= 0) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Ответ слишком большой: " + url);
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private static void checkStatus(String url, int status) throws IOException {
        if (status < 200 || status >= 300) {
            throw new IOException("HTTP " + status + ": " + url);
        }
    }

    public static final class Response {
        private final int status;
        private final String body;

        public Response(int status, String body) {
            this.status = status;
            this.body = body;
        }

        public int status() {
            return this.status;
        }

        public String body() {
            return this.body;
        }
    }
}
