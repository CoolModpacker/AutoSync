package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.Io;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.StateStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public final class PublicationStore {

    public static final String TYPE_CUSTOM = "custom";
    public static final String TYPE_PUBLICATION = "publication";

    private static final String FILE = "publications.json";

    private PublicationStore() {
    }

    public static Path path(Path gameDir) {
        return StateStore.directory(gameDir).resolve(FILE);
    }

    public static List<Record> load(Path gameDir) {
        Path path = path(gameDir);
        if (!Files.isRegularFile(path)) {
            return new ArrayList<>();
        }
        try {
            Records records = Json.read(Json.object(Io.read(path)), Records.class);
            List<Record> result = records.packs == null ? new ArrayList<>() : records.packs;
            for (Record record : result) {
                normalize(record);
            }
            return result;
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
    }

    public static void save(Path gameDir, List<Record> records) throws IOException {
        Records data = new Records();
        data.schema = 1;
        data.packs = records;
        Path path = path(gameDir);
        Files.createDirectories(path.getParent());
        Io.write(path, Json.write(data) + "\n");
    }

    public static void add(Path gameDir, Record record) throws IOException {
        normalize(record);
        List<Record> records = load(gameDir);
        List<Record> kept = new ArrayList<>();
        for (Record existing : records) {
            if (sameRecord(existing, record)) {
                continue;
            }
            kept.add(existing);
        }
        kept.add(0, record);
        save(gameDir, kept);
    }

    /**
     * A safe publication is stored by its id, so changing its version replaces
     * the old record instead of leaving stale copies in the list.
     */
    public static void upsertSafe(Path gameDir, Record record) throws IOException {
        normalize(record);
        record.type = TYPE_PUBLICATION;
        List<Record> records = load(gameDir);
        List<Record> kept = new ArrayList<>();
        for (Record existing : records) {
            if (TYPE_PUBLICATION.equals(existing.type)
                && ((record.safePublicationId != null && record.safePublicationId.equals(existing.safePublicationId))
                || (record.packId != null && record.packId.equals(existing.packId)))) {
                continue;
            }
            kept.add(existing);
        }
        kept.add(0, record);
        save(gameDir, kept);
    }

    /**
     * Keeps the combined publication list in sync with a saved safe
     * publication. Export marks and timestamps are preserved.
     */
    public static void syncSafe(Path gameDir, SafePublication publication) throws IOException {
        if (publication == null) {
            return;
        }
        publication.normalize();
        if (publication.id == null || publication.id.trim().isEmpty()) {
            return;
        }
        List<Record> records = load(gameDir);
        Record target = null;
        List<Record> kept = new ArrayList<>();
        for (Record existing : records) {
            if (existing != null && TYPE_PUBLICATION.equals(existing.type)
                && (eq(publication.id, existing.safePublicationId) || eq(publication.id, existing.packId))) {
                if (target == null) {
                    target = existing;
                }
                continue;
            }
            kept.add(existing);
        }
        if (target == null) {
            target = new Record();
            target.type = TYPE_PUBLICATION;
            target.safePublicationId = publication.id;
            target.packId = publication.id;
            target.createdAt = publication.createdAt;
            target.status = "saved";
        }
        target.type = TYPE_PUBLICATION;
        target.packId = publication.id;
        target.safePublicationId = publication.id;
        target.name = publication.name;
        target.version = publication.version;
        target.modCount = publication.modCount();
        if (target.status == null || target.status.trim().isEmpty()) {
            target.status = "saved";
        }
        normalize(target);
        kept.add(0, target);
        save(gameDir, kept);
    }

    public static void markSafeExported(Path gameDir, String id, String format) throws IOException {
        if (id == null || id.trim().isEmpty()) {
            return;
        }
        List<Record> records = load(gameDir);
        boolean changed = false;
        for (Record record : records) {
            if (record != null && TYPE_PUBLICATION.equals(record.type)
                && (eq(id, record.safePublicationId) || eq(id, record.packId))) {
                record.exportedAt = Instant.now().toString();
                record.exportFormat = format == null ? "" : format.trim();
                if (record.status == null || record.status.trim().isEmpty()
                    || "saved".equalsIgnoreCase(record.status)) {
                    record.status = "exported";
                }
                changed = true;
            }
        }
        if (changed) {
            save(gameDir, records);
        }
    }

    public static boolean updatePrStatus(Path gameDir, String packId, String version,
                                         String status, String reason, String checkedAt) {
        try {
            List<Record> records = load(gameDir);
            boolean changed = false;
            for (Record record : records) {
                if (record != null && TYPE_CUSTOM.equals(record.type)
                    && eq(packId, record.packId) && eq(version, record.version)) {
                    record.status = normalizeStatus(status);
                    record.statusReason = reason == null ? null : reason.trim();
                    record.statusCheckedAt = checkedAt == null
                        ? Instant.now().toString() : checkedAt;
                    changed = true;
                }
            }
            if (changed) {
                save(gameDir, records);
            }
            return changed;
        } catch (IOException ignored) {
            return false;
        }
    }

    public static boolean updateRecord(Path gameDir, Record updated) {
        if (updated == null) {
            return false;
        }
        normalize(updated);
        try {
            List<Record> records = load(gameDir);
            boolean replaced = false;
            for (int i = 0; i < records.size(); i++) {
                Record existing = records.get(i);
                if (sameRecord(existing, updated)) {
                    records.set(i, updated);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                records.add(0, updated);
            }
            save(gameDir, records);
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    public static void updateStatus(Path gameDir, String packId, String version, String status) {
        try {
            List<Record> records = load(gameDir);
            for (Record record : records) {
                if (eq(packId, record.packId) && eq(version, record.version)
                    && TYPE_CUSTOM.equals(record.type)) {
                    record.status = normalizeStatus(status);
                }
            }
            save(gameDir, records);
        } catch (IOException ignored) {
            // Status is cosmetic; the PR page is the source of truth.
        }
    }

    public static String tokenPath(Path gameDir) {
        return StateStore.directory(gameDir).resolve("github.token").toString();
    }

    /**
     * Reads the saved GitHub token. Unlike the earlier version, read failures
     * are reported to the caller instead of silently looking like no token.
     */
    public static String loadToken(Path gameDir) throws IOException {
        Path path = StateStore.directory(gameDir).resolve("github.token");
        if (!Files.exists(path)) {
            return null;
        }
        if (!Files.isRegularFile(path)) {
            throw new IOException("github.token не является файлом");
        }
        return Io.read(path).trim();
    }

    public static void saveToken(Path gameDir, String token) throws IOException {
        Path path = StateStore.directory(gameDir).resolve("github.token");
        Files.createDirectories(path.getParent());
        Io.write(path, token == null ? "" : token.trim());
        try {
            Set<PosixFilePermission> permissions = EnumSet.of(
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(path, permissions);
        } catch (Exception ignored) {
            // Non-POSIX file systems are handled by the OS.
        }
    }

    public static void clearToken(Path gameDir) throws IOException {
        Files.deleteIfExists(StateStore.directory(gameDir).resolve("github.token"));
    }

    public static void normalize(Record record) {
        if (record == null) {
            return;
        }
        if (record.type == null || record.type.trim().isEmpty()) {
            record.type = TYPE_CUSTOM;
        }
        record.type = record.type.trim().toLowerCase(java.util.Locale.ROOT);
        if (record.createdAt == null || record.createdAt.trim().isEmpty()) {
            record.createdAt = Instant.now().toString();
        }
        if (TYPE_CUSTOM.equals(record.type)) {
            record.status = normalizeStatus(record.status);
        } else {
            if (record.status == null || record.status.trim().isEmpty()) {
                record.status = "saved";
            }
            if (record.safePublicationId == null || record.safePublicationId.trim().isEmpty()) {
                record.safePublicationId = record.packId;
            }
        }
    }

    public static String normalizeStatus(String status) {
        if (status == null || status.trim().isEmpty()) {
            return "open";
        }
        String value = status.trim().toLowerCase(java.util.Locale.ROOT);
        if (value.contains("merge") || value.contains("принят") || value.contains("слит")) {
            return "merged";
        }
        if (value.contains("closed") || value.contains("закрыт") || value.contains("отклон")) {
            return "closed";
        }
        return "open";
    }

    public static boolean sameRecord(Record first, Record second) {
        if (first == null || second == null) {
            return false;
        }
        normalize(first);
        normalize(second);
        if (!eq(first.type, second.type) || !eq(first.packId, second.packId)) {
            return false;
        }
        if (TYPE_PUBLICATION.equals(second.type)) {
            return eq(first.safePublicationId, second.safePublicationId)
                || eq(first.packId, second.packId);
        }
        return eq(first.version, second.version);
    }

    private static boolean eq(String first, String second) {
        return first == null ? second == null : first.equals(second);
    }

    public static final class Records {
        public int schema;
        public List<Record> packs = new ArrayList<>();
    }

    public static final class Record {
        public String type = TYPE_CUSTOM;
        public String packId;
        public String name;
        public String version;
        public String prUrl;
        public int prNumber;
        public String branch;
        public String createdAt = Instant.now().toString();
        public String status = "open";
        public String statusReason;
        public String statusCheckedAt;
        public String safePublicationId;
        public int modCount;
        public String exportedAt;
        public String exportFormat;
    }
}
