package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.Io;
import dev.coolmodpacker.autosync.core.ProgressListener;
import dev.coolmodpacker.autosync.core.StateStore;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes a prepared publication to {@code autosync/exports} without using
 * GitHub. The folder and zip are ready to upload to CommunityPacks manually,
 * so no token is needed for this step.
 */
public final class PublishExporter {

    private PublishExporter() {
    }

    public static Result export(Path gameDir, PublishService.Publication publication,
                                ProgressListener listener) throws IOException {
        if (publication == null || blank(publication.packId)) {
            throw new IOException("Нет данных публикации для экспорта");
        }
        if (publication.files == null || publication.files.isEmpty()) {
            throw new IOException("В публикации нет файлов");
        }
        Path exports = StateStore.directory(gameDir).toAbsolutePath().normalize().resolve("exports");
        Files.createDirectories(exports);
        String base = safe(publication.packId) + "-" + safe(publication.version) + "-publish";
        Path folder = uniqueDirectory(exports, base);
        Path packRoot = folder.resolve("packs").resolve(safe(publication.packId));
        Files.createDirectories(packRoot);

        int done = 0;
        int total = publication.files.size();
        for (Map.Entry<String, Path> entry : publication.files.entrySet()) {
            done++;
            String relative = entry.getKey() == null ? "" : entry.getKey().replace('\\', '/');
            validateRelative(relative);
            Path target = packRoot.resolve(relative).normalize();
            if (!target.startsWith(packRoot)) {
                throw new IOException("Путь экспорта выходит за пределы папки: " + relative);
            }
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.copy(entry.getValue(), target, StandardCopyOption.REPLACE_EXISTING);
            if (listener != null) {
                listener.update("Экспорт: " + relative, done, total);
            }
        }

        Io.write(folder.resolve("UPLOAD.txt"), instructions(publication));
        Path zip = folder.resolveSibling(folder.getFileName().toString() + ".zip");
        writeZip(zip, folder, listener);
        return new Result(folder, zip, total);
    }

    private static String instructions(PublishService.Publication publication) {
        String id = publication.packId;
        return "AutoSync: экспорт модпака " + id + " " + text(publication.version) + "\n\n"
            + "Файлов: " + publication.files.size() + "\n\n"
            + "Как опубликовать без токена:\n"
            + "1. Откройте https://github.com/CoolModpacker/CommunityPacks\n"
            + "2. Нажмите Fork и создайте форк.\n"
            + "3. В форке откройте папку packs и загрузите папку " + id
            + " из этого экспорта.\n"
            + "   Файлы с теми же именами замените.\n"
            + "4. Откройте Pull request из вашего форка в CoolModpacker/CommunityPacks, ветка main.\n"
            + "5. Файл escrow.bin останется в PR. Модератор перенесёт его в PackKeys/escrow/"
            + id + ".bin.\n\n"
            + "Токен GitHub для экспорта не нужен.\n"
            + "Если GitHub не даёт загрузить папку целиком, загрузите файлы по одному.\n";
    }

    private static void writeZip(Path zipFile, Path folder, ProgressListener listener) throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(folder)) {
            stream.filter(Files::isRegularFile).sorted().forEach(files::add);
        }
        try (OutputStream raw = Files.newOutputStream(zipFile);
             ZipOutputStream zip = new ZipOutputStream(raw)) {
            int done = 0;
            for (Path file : files) {
                done++;
                String name = folder.relativize(file).toString().replace('\\', '/');
                zip.putNextEntry(new ZipEntry(name));
                copy(file, zip);
                zip.closeEntry();
                if (listener != null) {
                    listener.update("Архив: " + name, done, files.size());
                }
            }
        }
    }

    private static void copy(Path source, ZipOutputStream zip) throws IOException {
        try (InputStream input = Files.newInputStream(source)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                zip.write(buffer, 0, read);
            }
        }
    }

    private static void validateRelative(String relative) throws IOException {
        if (blank(relative)) {
            throw new IOException("Пустой путь в публикации");
        }
        if (relative.startsWith("/") || relative.matches("^[A-Za-z]:.*")) {
            throw new IOException("Абсолютные пути запрещены: " + relative);
        }
        for (String part : relative.split("/")) {
            if ("..".equals(part)) {
                throw new IOException("Выход за пределы папки запрещён: " + relative);
            }
        }
    }

    private static Path uniqueDirectory(Path parent, String base) {
        Path candidate = parent.resolve(base);
        for (int index = 2; Files.exists(candidate) && index < 1000; index++) {
            candidate = parent.resolve(base + "-" + index);
        }
        if (Files.exists(candidate)) {
            candidate = parent.resolve(base + "-" + System.currentTimeMillis());
        }
        return candidate;
    }

    private static String safe(String value) {
        String cleaned = value == null ? "" : value.trim().replaceAll("[^A-Za-z0-9._-]+", "-")
            .replaceAll("^-+", "").replaceAll("-+$", "");
        if (cleaned.isEmpty()) {
            cleaned = "pack";
        }
        return cleaned.length() > 60 ? cleaned.substring(0, 60) : cleaned;
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String text(String value) {
        return blank(value) ? "1.0.0" : value;
    }

    public static final class Result {
        private final Path folder;
        private final Path zip;
        private final int fileCount;

        private Result(Path folder, Path zip, int fileCount) {
            this.folder = folder;
            this.zip = zip;
            this.fileCount = fileCount;
        }

        public Path folder() {
            return this.folder;
        }

        public Path zip() {
            return this.zip;
        }

        public int fileCount() {
            return this.fileCount;
        }
    }
}
