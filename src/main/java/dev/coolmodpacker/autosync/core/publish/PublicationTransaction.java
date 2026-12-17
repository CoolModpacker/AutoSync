package dev.coolmodpacker.autosync.core.publish;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Snapshots every file a custom publication may modify so a failed pull
 * request can be rolled back completely: pack.json, key files, proof,
 * escrow and the history directory. Mods and configs are never touched by
 * publishing and are not copied.
 */
public final class PublicationTransaction {

    private static final String[] ROOT_FILES = {
        "pack.json", OwnerKeyStore.KEY_JSON, OwnerKeyStore.PROOF_FILE,
        OwnerKeyStore.ESCROW_FILE, OwnerKeyStore.KEY_FILE
    };
    private static final String[] ROOT_DIRS = {
        HistoryService.DIRECTORY
    };

    private final Path packDir;
    private final Path snapshotDir;
    private final List<String> entries = new ArrayList<>();
    private boolean finished;

    private PublicationTransaction(Path packDir, Path snapshotDir) {
        this.packDir = packDir;
        this.snapshotDir = snapshotDir;
    }

    public static PublicationTransaction begin(Path packDir) throws IOException {
        Path root = packDir.toAbsolutePath().normalize();
        Path parent = root.resolve("autosync").resolve("transactions");
        Files.createDirectories(parent);
        Path snapshot = Files.createTempDirectory(parent, "publish-");
        PublicationTransaction transaction = new PublicationTransaction(root, snapshot);
        for (String name : ROOT_FILES) {
            transaction.snapshotEntry(name);
        }
        for (String name : ROOT_DIRS) {
            transaction.snapshotEntry(name);
        }
        return transaction;
    }

    private void snapshotEntry(String relative) throws IOException {
        Path source = this.packDir.resolve(relative);
        if (!Files.exists(source) && !Files.isSymbolicLink(source)) {
            return;
        }
        Path target = this.snapshotDir.resolve(relative);
        copyRecursively(source, target);
        this.entries.add(relative);
    }

    public void commit() {
        if (this.finished) {
            return;
        }
        this.finished = true;
        deleteQuietly(this.snapshotDir);
    }

    public void rollback() {
        if (this.finished) {
            return;
        }
        this.finished = true;
        try {
            for (String relative : ROOT_FILES) {
                deleteQuietly(this.packDir.resolve(relative));
            }
            for (String relative : ROOT_DIRS) {
                deleteQuietly(this.packDir.resolve(relative));
            }
            for (String relative : this.entries) {
                Path saved = this.snapshotDir.resolve(relative);
                if (Files.exists(saved)) {
                    copyRecursively(saved, this.packDir.resolve(relative));
                }
            }
        } catch (IOException ignored) {
            // The original exception is more useful; a leftover snapshot stays in autosync/transactions.
        } finally {
            deleteQuietly(this.snapshotDir);
        }
    }

    private static void copyRecursively(Path source, Path target) throws IOException {
        if (Files.isDirectory(source)) {
            Files.createDirectories(target);
            try (Stream<Path> stream = Files.walk(source)) {
                List<Path> children = new ArrayList<>();
                stream.sorted().forEach(children::add);
                for (Path child : children) {
                    if (child.equals(source)) {
                        continue;
                    }
                    Path destination = target.resolve(source.relativize(child).toString());
                    if (Files.isDirectory(child)) {
                        Files.createDirectories(destination);
                    } else {
                        Files.createDirectories(destination.getParent());
                        Files.copy(child, destination, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.COPY_ATTRIBUTES);
                    }
                }
            }
        } else {
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.COPY_ATTRIBUTES);
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try {
            if (Files.isDirectory(path)) {
                try (Stream<Path> stream = Files.walk(path)) {
                    List<Path> paths = new ArrayList<>();
                    stream.sorted(Comparator.reverseOrder()).forEach(paths::add);
                    for (Path item : paths) {
                        try {
                            Files.deleteIfExists(item);
                        } catch (IOException ignored) {
                            // Best effort cleanup.
                        }
                    }
                }
            } else {
                Files.deleteIfExists(path);
            }
        } catch (IOException ignored) {
            // Best effort cleanup.
        }
    }
}
