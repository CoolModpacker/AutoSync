package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.StateStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public final class PublicationStore {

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
            Records records = Json.read(Json.object(Files.readString(path, StandardCharsets.UTF_8)),
                Records.class);
            return records.packs == null ? new ArrayList<>() : records.packs;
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
        Files.writeString(path, Json.write(data) + "\n", StandardCharsets.UTF_8);
    }

    public static void add(Path gameDir, Record record) throws IOException {
        List<Record> records = load(gameDir);
        records.removeIf(existing -> existing.packId != null && existing.packId.equals(record.packId)
            && existing.version != null && existing.version.equals(record.version));
        records.add(0, record);
        save(gameDir, records);
    }

    public static void updateStatus(Path gameDir, String packId, String version, String status) {
        try {
            List<Record> records = load(gameDir);
            for (Record record : records) {
                if (packId.equals(record.packId) && version.equals(record.version)) {
                    record.status = status;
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

    public static String loadToken(Path gameDir) {
        Path path = Path.of(tokenPath(gameDir));
        try {
            return Files.isRegularFile(path) ? Files.readString(path, StandardCharsets.UTF_8).trim() : null;
        } catch (IOException exception) {
            return null;
        }
    }

    public static void saveToken(Path gameDir, String token) throws IOException {
        Path path = Path.of(tokenPath(gameDir));
        Files.createDirectories(path.getParent());
        Files.writeString(path, token == null ? "" : token.trim(), StandardCharsets.UTF_8);
        try {
            Set<PosixFilePermission> permissions = EnumSet.of(
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(path, permissions);
        } catch (Exception ignored) {
            // Non-POSIX file systems are handled by the OS.
        }
    }

    public static final class Records {
        public int schema;
        public List<Record> packs = new ArrayList<>();
    }

    public static final class Record {
        public String packId;
        public String name;
        public String version;
        public String prUrl;
        public int prNumber;
        public String branch;
        public String createdAt = Instant.now().toString();
        public String status = "open";
    }
}
