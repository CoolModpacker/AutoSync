package dev.coolmodpacker.autosync.core;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class GitHubUrls {

    private GitHubUrls() {
    }

    public static String rawRoot(String repo, String branch) {
        return "https://raw.githubusercontent.com/" + repo + "/" + Branch.of(branch);
    }

    public static String raw(String repo, String branch, String path) {
        return rawRoot(repo, branch) + "/" + encodePath(path);
    }

    public static String resolve(String baseRoot, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            return trimmed;
        }
        String root = baseRoot == null ? "" : baseRoot;
        while (root.endsWith("/")) {
            root = root.substring(0, root.length() - 1);
        }
        return root + "/" + encodePath(trimmed);
    }

    public static String encodePath(String path) {
        String normalized = path == null ? "" : path.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        StringBuilder result = new StringBuilder();
        String[] parts = normalized.split("/", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                result.append('/');
            }
            result.append(URLEncoder.encode(parts[i], StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return result.toString();
    }

    private static final class Branch {
        private static String of(String branch) {
            return branch == null || branch.isBlank() ? "main" : branch;
        }
    }
}
