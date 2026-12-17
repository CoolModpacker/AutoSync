package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.analyze.CurseForgeClient;
import dev.coolmodpacker.autosync.core.analyze.ModrinthClient;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Searches Modrinth and CurseForge for mods that can be added to a safe
 * publication, and resolves a downloadable file for the selected mod.
 */
public final class SafeModService {

    public static final String SOURCE_MODRINTH = "modrinth";
    public static final String SOURCE_CURSEFORGE = "curseforge";
    public static final String DISTRIBUTION_BLOCKED =
        "Нельзя добавить: автор запретил распространение через API";

    private SafeModService() {
    }

    public static SearchResult search(String query, String loader, String gameVersion,
                                      String source, int limit) {
        SearchResult result = new SearchResult();
        String wanted = source == null ? "all" : source.trim().toLowerCase(Locale.ROOT);
        int size = Math.max(1, Math.min(50, limit));
        if (wanted.isEmpty() || "all".equals(wanted) || "modrinth".equals(wanted)) {
            try {
                ModrinthClient.SearchResult found = ModrinthClient.search(query, loader, gameVersion,
                    "any", "downloads", size, 0);
                for (ModrinthClient.Hit hit : found.hits) {
                    if (hit == null || hit.projectId == null || hit.projectId.trim().isEmpty()) {
                        continue;
                    }
                    Hit mapped = new Hit();
                    mapped.source = SOURCE_MODRINTH;
                    mapped.projectId = hit.projectId;
                    mapped.slug = hit.slug;
                    mapped.name = hit.title;
                    mapped.author = hit.author;
                    mapped.description = hit.description;
                    mapped.iconUrl = hit.iconUrl;
                    mapped.downloads = hit.downloads;
                    mapped.total = found.total;
                    result.hits.add(mapped);
                }
                result.totalModrinth = found.total;
            } catch (Exception exception) {
                result.warnings.add("Modrinth: " + message(exception));
            }
        }
        if (wanted.isEmpty() || "all".equals(wanted) || "curseforge".equals(wanted)) {
            try {
                CurseForgeClient.SearchResult found = CurseForgeClient.search(query, loader,
                    gameVersion, size, 0);
                for (CurseForgeClient.Hit hit : found.hits) {
                    if (hit == null || hit.projectId == null || hit.projectId.trim().isEmpty()) {
                        continue;
                    }
                    Hit mapped = new Hit();
                    mapped.source = SOURCE_CURSEFORGE;
                    mapped.projectId = hit.projectId;
                    mapped.slug = hit.slug;
                    mapped.name = hit.name;
                    mapped.author = hit.author;
                    mapped.description = hit.description;
                    mapped.iconUrl = hit.iconUrl;
                    mapped.downloads = hit.downloads;
                    mapped.total = found.total;
                    mapped.distributionAllowed = hit.distributionAllowed;
                    result.hits.add(mapped);
                }
                result.totalCurseforge = found.total;
            } catch (Exception exception) {
                result.warnings.add("CurseForge: " + message(exception));
            }
        }
        Collections.sort(result.hits, new Comparator<Hit>() {
            @Override
            public int compare(Hit first, Hit second) {
                return Long.compare(second.downloads, first.downloads);
            }
        });
        return result;
    }

    public static AddResult add(SafePublication publication, Hit hit) {
        if (publication == null) {
            return AddResult.fail("Нет публикации для добавления мода");
        }
        if (hit == null) {
            return AddResult.fail("Мод не выбран");
        }
        if (hit.downloads < SafePublication.MIN_DOWNLOADS) {
            return AddResult.fail(SafePublication.TOO_FEW_DOWNLOADS);
        }
        try {
            publication.normalize();
            SafePublication.Mod mod;
            if (SOURCE_CURSEFORGE.equalsIgnoreCase(hit.source)) {
                mod = resolveCurseForge(publication, hit);
            } else {
                mod = resolveModrinth(publication, hit);
            }
            if (mod == null) {
                return AddResult.fail("Не удалось получить данные мода");
            }
            List<SafePublication.Mod> kept = new ArrayList<>();
            for (SafePublication.Mod existing : publication.mods) {
                if (existing != null && equalsIgnoreCase(existing.source, mod.source)
                    && equalsIgnoreCase(existing.projectId, mod.projectId)) {
                    continue;
                }
                kept.add(existing);
            }
            kept.add(mod);
            publication.mods = kept;
            publication.updatedAt = Instant.now().toString();
            return AddResult.ok(mod);
        } catch (Exception exception) {
            return AddResult.fail(message(exception));
        }
    }

    private static SafePublication.Mod resolveModrinth(SafePublication publication, Hit hit)
        throws Exception {
        ModrinthClient.Project project = ModrinthClient.project(hit.projectId);
        if (project.downloads < SafePublication.MIN_DOWNLOADS) {
            throw new IOException(SafePublication.TOO_FEW_DOWNLOADS);
        }
        ModrinthClient.Latest latest = ModrinthClient.latest(project.id, publication.loader,
            publication.minecraftVersion);
        if (latest == null) {
            throw new IOException("Нет версии для " + text(publication.loader) + " "
                + text(publication.minecraftVersion));
        }
        if (blank(latest.url) || blank(latest.fileName)) {
            throw new IOException("У версии Modrinth нет файла для скачивания");
        }
        if (blank(latest.sha512)) {
            throw new IOException("У файла Modrinth нет SHA-512");
        }
        SafePublication.Mod mod = new SafePublication.Mod();
        mod.source = SOURCE_MODRINTH;
        mod.projectId = project.id;
        mod.versionId = latest.versionId == null ? "" : latest.versionId;
        mod.fileId = "";
        mod.slug = blank(project.slug) ? hit.slug : project.slug;
        mod.name = blank(project.title) ? hit.name : project.title;
        mod.author = blank(hit.author) ? "" : hit.author;
        mod.version = blank(latest.version) ? "" : latest.version;
        mod.fileName = latest.fileName;
        mod.downloadUrl = latest.url;
        mod.sha1 = blank(latest.sha1) ? "" : latest.sha1.toLowerCase(Locale.ROOT);
        mod.sha512 = latest.sha512.toLowerCase(Locale.ROOT);
        mod.size = latest.size;
        mod.downloads = project.downloads;
        return mod;
    }

    private static SafePublication.Mod resolveCurseForge(SafePublication publication, Hit hit)
        throws Exception {
        CurseForgeClient.Project project = CurseForgeClient.project(hit.projectId);
        if (project.downloads < SafePublication.MIN_DOWNLOADS) {
            throw new IOException(SafePublication.TOO_FEW_DOWNLOADS);
        }
        if (Boolean.FALSE.equals(project.allowModDistribution)) {
            throw new IOException(DISTRIBUTION_BLOCKED);
        }
        List<CurseForgeClient.FileEntry> files = CurseForgeClient.files(project.id,
            publication.loader, publication.minecraftVersion);
        CurseForgeClient.FileEntry chosen = chooseFile(files);
        if (chosen == null) {
            throw new IOException("Нет файла для " + text(publication.loader) + " "
                + text(publication.minecraftVersion));
        }
        String url = chosen.downloadUrl;
        if (blank(url)) {
            url = CurseForgeClient.cdnUrl(chosen.id, chosen.fileName);
        }
        if (blank(url)) {
            throw new IOException("У файла CurseForge нет ссылки на скачивание");
        }
        SafePublication.Mod mod = new SafePublication.Mod();
        mod.source = SOURCE_CURSEFORGE;
        mod.projectId = project.id;
        mod.versionId = "";
        mod.fileId = Long.toString(chosen.id);
        mod.slug = blank(project.slug) ? hit.slug : project.slug;
        mod.name = blank(project.name) ? hit.name : project.name;
        mod.author = blank(project.author) ? hit.author : project.author;
        mod.version = blank(chosen.displayName) ? chosen.fileName : chosen.displayName;
        mod.fileName = chosen.fileName;
        mod.downloadUrl = url;
        mod.sha1 = chosen.sha1 == null ? "" : chosen.sha1.toLowerCase(Locale.ROOT);
        mod.sha512 = "";
        mod.size = chosen.fileLength > 0 ? chosen.fileLength : null;
        mod.downloads = project.downloads;
        return mod;
    }

    private static CurseForgeClient.FileEntry chooseFile(List<CurseForgeClient.FileEntry> files) {
        if (files == null || files.isEmpty()) {
            return null;
        }
        List<CurseForgeClient.FileEntry> jars = new ArrayList<>();
        for (CurseForgeClient.FileEntry file : files) {
            if (file == null || blank(file.fileName)) {
                continue;
            }
            if (file.fileName.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                jars.add(file);
            }
        }
        if (jars.isEmpty()) {
            return null;
        }
        Collections.sort(jars, new Comparator<CurseForgeClient.FileEntry>() {
            @Override
            public int compare(CurseForgeClient.FileEntry first, CurseForgeClient.FileEntry second) {
                int releaseFirst = Integer.compare(releaseRank(first), releaseRank(second));
                if (releaseFirst != 0) {
                    return releaseFirst;
                }
                String firstDate = first.fileDate == null ? "" : first.fileDate;
                String secondDate = second.fileDate == null ? "" : second.fileDate;
                int date = secondDate.compareTo(firstDate);
                if (date != 0) {
                    return date;
                }
                return Long.compare(second.id, first.id);
            }
        });
        return jars.get(0);
    }

    private static int releaseRank(CurseForgeClient.FileEntry file) {
        return file.releaseType == 1 ? 0 : file.releaseType == 2 ? 1 : 2;
    }

    private static boolean equalsIgnoreCase(String first, String second) {
        if (first == null || second == null) {
            return false;
        }
        return first.equalsIgnoreCase(second);
    }

    private static String text(String value) {
        return blank(value) ? "?" : value.trim();
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String message(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.trim().isEmpty()
            ? exception.getClass().getSimpleName() : message;
    }

    public static final class Hit {
        public String source;
        public String projectId;
        public String slug;
        public String name;
        public String author;
        public String description;
        public String iconUrl;
        public long downloads;
        public int total;
        public boolean distributionAllowed = true;

        public String sourceLabel() {
            return SOURCE_CURSEFORGE.equalsIgnoreCase(this.source) ? "CurseForge" : "Modrinth";
        }

        public boolean canAdd() {
            return this.downloads >= SafePublication.MIN_DOWNLOADS && this.distributionAllowed;
        }

        public String blockedReason() {
            if (this.downloads < SafePublication.MIN_DOWNLOADS) {
                return SafePublication.TOO_FEW_DOWNLOADS;
            }
            if (!this.distributionAllowed) {
                return DISTRIBUTION_BLOCKED;
            }
            return null;
        }

        public String displayName() {
            if (this.name != null && !this.name.trim().isEmpty()) {
                return this.name.trim();
            }
            return this.projectId == null ? "Мод" : this.projectId;
        }
    }

    public static final class SearchResult {
        public int totalModrinth;
        public int totalCurseforge;
        public final List<Hit> hits = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
    }

    public static final class AddResult {
        public boolean ok;
        public String error;
        public SafePublication.Mod mod;

        private static AddResult ok(SafePublication.Mod mod) {
            AddResult result = new AddResult();
            result.ok = true;
            result.mod = mod;
            return result;
        }

        private static AddResult fail(String error) {
            AddResult result = new AddResult();
            result.ok = false;
            result.error = error;
            return result;
        }
    }
}
