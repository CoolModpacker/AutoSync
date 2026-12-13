package dev.coolmodpacker.autosync.core;

import java.util.ArrayList;
import java.util.List;

public final class PackInfo {

    public String id;
    public String name;
    public String description;
    public String repo;
    public String branch;
    /**
     * Directory inside the repository that contains pack.json and all pack files.
     * Empty for repositories where the pack lives at the root.
     */
    public String basePath;
    public String icon;
    public String banner;
    public List<String> screenshots = new ArrayList<>();
    public String author;
    public String contact;
    public String version;
    public String updatedAt;
    public List<String> minecraft = new ArrayList<>();
    public List<String> loaders = new ArrayList<>();
    public boolean official;
    public boolean community;

    public String branchOrDefault() {
        return branch == null || branch.trim().isEmpty() ? "main" : branch;
    }

    public String displayName() {
        return name == null || name.trim().isEmpty() ? id : name;
    }

    public String authorName() {
        if (author != null && !author.trim().isEmpty()) {
            return author;
        }
        if (repo != null && repo.contains("/")) {
            return repo.substring(0, repo.indexOf('/'));
        }
        return "Неизвестный автор";
    }

    public String basePathOrRoot() {
        if (basePath == null) {
            return "";
        }
        String value = basePath.replace('\\', '/');
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    public String baseRoot() {
        String root = GitHubUrls.rawRoot(repo, branchOrDefault());
        String path = basePathOrRoot();
        return path.isEmpty() ? root : root + "/" + GitHubUrls.encodePath(path);
    }

    public String iconUrl() {
        return GitHubUrls.resolve(baseRoot(), icon);
    }

    public String bannerUrl() {
        return GitHubUrls.resolve(baseRoot(), banner);
    }

    public List<String> screenshotUrls() {
        List<String> result = new ArrayList<>();
        if (screenshots == null) {
            return result;
        }
        for (String screenshot : screenshots) {
            String url = GitHubUrls.resolve(baseRoot(), screenshot);
            if (url != null) {
                result.add(url);
            }
        }
        return result;
    }

    public boolean isValid() {
        if (id == null || id.trim().isEmpty() || repo == null
            || !repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) {
            return false;
        }
        if (basePathOrRoot().contains("..")) {
            return false;
        }
        if (!official && !community) {
            // Entries without an explicit origin are treated as official only when they belong
            // to the project account. Everything else must be explicitly marked as community.
            return repo.toLowerCase(java.util.Locale.ROOT).startsWith("coolmodpacker/");
        }
        if (official) {
            return repo.toLowerCase(java.util.Locale.ROOT).startsWith("coolmodpacker/");
        }
        return true;
    }

    public void normalize() {
        if (screenshots == null) {
            screenshots = new ArrayList<>();
        }
        if (minecraft == null) {
            minecraft = new ArrayList<>();
        }
        if (loaders == null) {
            loaders = new ArrayList<>();
        }
        if (official && !community) {
            community = false;
        }
    }
}
