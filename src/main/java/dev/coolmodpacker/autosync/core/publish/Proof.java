package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.Hashes;
import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.PackService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import dev.coolmodpacker.autosync.core.Io;

/**
 * Signed manifest of critical pack files. The signature covers the pack id,
 * version, key id, timestamp and SHA-512 of every listed file.
 */
public final class Proof {

    public static final String PREFIX = "autosync-pack-proof-v1";

    private Proof() {
    }

    public static PackService.ProofFile create(Path base, String packId, String version, OwnerKey key)
        throws IOException, GeneralSecurityException {
        Map<String, String> files = collectFiles(base);
        return create(packId, version, key, files);
    }

    public static PackService.ProofFile create(String packId, String version, OwnerKey key,
                                               Map<String, String> files)
        throws IOException, GeneralSecurityException {
        PackService.ProofFile proof = new PackService.ProofFile();
        proof.schema = 1;
        proof.packId = packId;
        proof.version = version;
        proof.keyId = key.keyId();
        proof.signedAt = Instant.now().toString();
        proof.algorithm = OwnerKey.SIGNATURE_ALGORITHM;
        proof.files = new LinkedHashMap<>(files);
        String canonical = canonical(proof);
        proof.signature = Base64.getEncoder().encodeToString(
            key.sign(canonical.getBytes(StandardCharsets.UTF_8)));
        return proof;
    }

    public static boolean verify(PackService.ProofFile proof, String publicKeyBase64)
        throws GeneralSecurityException {
        if (proof == null || proof.signature == null || proof.files == null) {
            return false;
        }
        if (proof.algorithm != null && !OwnerKey.SIGNATURE_ALGORITHM.equalsIgnoreCase(proof.algorithm)) {
            return false;
        }
        byte[] signature;
        try {
            signature = Base64.getDecoder().decode(proof.signature);
        } catch (IllegalArgumentException exception) {
            return false;
        }
        return OwnerKey.verify(publicKeyBase64,
            canonical(proof).getBytes(StandardCharsets.UTF_8), signature);
    }

    public static void verifyFiles(Path base, PackService.ProofFile proof) throws IOException {
        if (proof == null || proof.files == null) {
            throw new IOException("В proof.json нет списка файлов");
        }
        for (Map.Entry<String, String> entry : proof.files.entrySet()) {
            Path file = base.resolve(entry.getKey()).normalize();
            if (!file.startsWith(base.normalize())) {
                throw new IOException("proof.json содержит путь за пределами сборки: " + entry.getKey());
            }
            if (!Files.isRegularFile(file)) {
                throw new IOException("Файл из proof.json отсутствует: " + entry.getKey());
            }
            String actual = Hashes.sha512(file);
            if (!Hashes.matches(entry.getValue(), actual)) {
                throw new IOException("SHA-512 не совпадает: " + entry.getKey());
            }
        }
    }

    public static String canonical(PackService.ProofFile proof) {
        List<String> paths = new ArrayList<>(proof.files.keySet());
        Collections.sort(paths);
        StringBuilder builder = new StringBuilder();
        builder.append(PREFIX).append('\n');
        builder.append(nullToEmpty(proof.packId)).append('\n');
        builder.append(nullToEmpty(proof.version)).append('\n');
        builder.append(nullToEmpty(proof.keyId)).append('\n');
        builder.append(nullToEmpty(proof.signedAt)).append('\n');
        for (String path : paths) {
            builder.append(path).append(':').append(nullToEmpty(proof.files.get(path))).append('\n');
        }
        return builder.toString();
    }

    /**
     * Hashes publishable files only. Game data such as mods, saves and logs is
     * intentionally excluded: those files are described by manifests.
     */
    public static Map<String, String> collectFiles(Path base) throws IOException {
        Path root = base.toAbsolutePath().normalize();
        Set<String> roots = new LinkedHashSet<>();
        roots.add("pack.json");
        roots.add("key.json");
        roots.add("manifests");
        roots.add("meta");
        roots.add("config");
        roots.add("history");
        roots.add("icon.png");
        roots.add("banner.png");
        roots.add("screenshots");

        Map<String, String> result = new LinkedHashMap<>();
        for (String entry : roots) {
            Path path = root.resolve(entry).normalize();
            if (!path.startsWith(root) || !Files.exists(path)) {
                continue;
            }
            if (Files.isDirectory(path)) {
                try (Stream<Path> stream = Files.walk(path)) {
                    List<Path> files = new ArrayList<>();
                    stream.filter(Files::isRegularFile).forEach(files::add);
                    Collections.sort(files);
                    for (Path file : files) {
                        addFile(root, file, result);
                    }
                }
            } else if (Files.isRegularFile(path)) {
                addFile(root, path, result);
            }
        }
        addDefinitionImages(root, result);
        return result;
    }

    /**
     * Images may live in a subfolder, so their paths are read from pack.json
     * instead of assuming the fixed catalogue names.
     */
    private static void addDefinitionImages(Path root, Map<String, String> result) throws IOException {
        Path definitionPath = root.resolve("pack.json");
        if (!Files.isRegularFile(definitionPath)) {
            return;
        }
        try {
            dev.coolmodpacker.autosync.core.PackDefinition definition = Json.read(
                Json.object(Io.read(definitionPath)),
                dev.coolmodpacker.autosync.core.PackDefinition.class);
            List<String> images = new ArrayList<>();
            if (definition.icon != null) {
                images.add(definition.icon);
            }
            if (definition.banner != null) {
                images.add(definition.banner);
            }
            if (definition.screenshots != null) {
                images.addAll(definition.screenshots);
            }
            for (String image : images) {
                if (image == null || image.trim().isEmpty() || image.startsWith("http://")
                    || image.startsWith("https://")) {
                    continue;
                }
                Path file = root.resolve(image.replace('\\', '/')).normalize();
                if (file.startsWith(root) && Files.isRegularFile(file)) {
                    addFile(root, file, result);
                }
            }
        } catch (Exception ignored) {
            // pack.json is validated elsewhere; publication fails before signing.
        }
    }

    private static void addFile(Path root, Path file, Map<String, String> result) throws IOException {
        String relative = root.relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
        if (relative.equals("autosync-owner.key") || relative.equals("escrow.bin")
            || relative.equals("proof.json") || relative.startsWith("autosync/")
            || relative.startsWith(".git/")) {
            return;
        }
        if (Files.isSymbolicLink(file)) {
            return;
        }
        if (Files.size(file) > 64L * 1024 * 1024) {
            throw new IOException("Файл слишком большой для proof.json: " + relative);
        }
        result.put(relative, Hashes.sha512(file));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
