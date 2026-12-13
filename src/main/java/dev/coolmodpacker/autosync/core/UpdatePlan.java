package dev.coolmodpacker.autosync.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class UpdatePlan {

    public final List<PlannedFile> files = new ArrayList<>();
    public final Set<String> deletes = new LinkedHashSet<>();
    public long totalBytes;
    public boolean hasJarChanges;

    public int changeCount() {
        return files.size() + deletes.size();
    }

    public static UpdatePlan create(Path gameDir, List<String> roots, PackManifest manifest, State state)
        throws IOException {
        UpdatePlan plan = new UpdatePlan();
        Set<String> targets = new LinkedHashSet<>();
        if (manifest.files != null) {
            for (PackFile file : manifest.files) {
                if (file == null) {
                    continue;
                }
                Path target = PathGuard.resolve(gameDir, file.path, roots);
                String relative = PathGuard.relative(gameDir, target);
                if (!targets.add(relative)) {
                    throw new IOException("Дубликат пути в сборке: " + relative);
                }
                String expected = expectedHash(file);
                InstalledFile installed = state.installed == null ? null : state.installed.get(relative);
                boolean present = Files.isRegularFile(target);
                boolean upToDate = present
                    && installed != null
                    && Hashes.matches(expected, installed.sha512);
                if (!upToDate) {
                    PlannedFile planned = new PlannedFile(file, relative, present);
                    plan.files.add(planned);
                    if (file.size != null && file.size > 0) {
                        plan.totalBytes += file.size;
                    }
                    if (PathGuard.isJar(relative) && relative.startsWith("mods/")) {
                        plan.hasJarChanges = true;
                    }
                }
            }
        }
        if (manifest.delete != null) {
            for (String entry : manifest.delete) {
                Path target = PathGuard.resolve(gameDir, entry, roots);
                String relative = PathGuard.relative(gameDir, target);
                if (!targets.contains(relative)) {
                    plan.deletes.add(relative);
                }
            }
        }
        return plan;
    }

    public static String expectedHash(PackFile file) throws IOException {
        if (file.content != null) {
            return Hashes.sha512(contentBytes(file));
        }
        if (file.sha512 == null || file.sha512.trim().isEmpty()) {
            throw new IOException("Для файла не указан SHA-512: " + file.path);
        }
        return file.sha512.trim();
    }

    public static byte[] contentBytes(PackFile file) throws IOException {
        if (file.content == null) {
            throw new IOException("У файла нет содержимого: " + file.path);
        }
        if ("base64".equalsIgnoreCase(file.encoding)) {
            try {
                return Base64.getDecoder().decode(file.content.trim());
            } catch (IllegalArgumentException exception) {
                throw new IOException("Некорректный base64: " + file.path, exception);
            }
        }
        return file.content.getBytes(StandardCharsets.UTF_8);
    }

    public static final class PlannedFile {
        public final PackFile spec;
        public final String path;
        public final boolean replace;

        public PlannedFile(PackFile spec, String path, boolean replace) {
            this.spec = spec;
            this.path = path;
            this.replace = replace;
        }
    }
}
