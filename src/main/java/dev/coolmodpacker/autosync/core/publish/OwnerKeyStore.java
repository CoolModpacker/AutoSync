package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.PackService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

/**
 * File layout used by the publishing screens. Key files live in the pack
 * folder, next to pack.json, and never inside mods/.
 */
public final class OwnerKeyStore {

    public static final String KEY_FILE = "autosync-owner.key";
    public static final String KEY_JSON = "key.json";
    public static final String ESCROW_FILE = "escrow.bin";
    public static final String PROOF_FILE = "proof.json";

    private OwnerKeyStore() {
    }

    public static Path keyPath(Path packDir) {
        return packDir.resolve(KEY_FILE);
    }

    public static Path keyJsonPath(Path packDir) {
        return packDir.resolve(KEY_JSON);
    }

    public static Path escrowPath(Path packDir) {
        return packDir.resolve(ESCROW_FILE);
    }

    public static Path proofPath(Path packDir) {
        return packDir.resolve(PROOF_FILE);
    }

    public static boolean hasOwnerKey(Path packDir) {
        return Files.isRegularFile(keyPath(packDir));
    }

    public static OwnerKey load(Path packDir, char[] password) throws IOException, GeneralSecurityException {
        return OwnerKey.load(keyPath(packDir), password);
    }

    public static PackService.KeyFile readKeyJson(Path packDir) throws IOException {
        Path path = keyJsonPath(packDir);
        if (!Files.isRegularFile(path)) {
            return null;
        }
        return Json.read(Json.object(Files.readString(path, StandardCharsets.UTF_8)),
            PackService.KeyFile.class);
    }

    public static PackService.ProofFile readProof(Path packDir) throws IOException {
        Path path = proofPath(packDir);
        if (!Files.isRegularFile(path)) {
            return null;
        }
        return Json.read(Json.object(Files.readString(path, StandardCharsets.UTF_8)),
            PackService.ProofFile.class);
    }

    public static void writeKeyJson(Path packDir, OwnerKey key, String contact) throws IOException {
        PackService.KeyFile file = new PackService.KeyFile();
        file.schema = 1;
        file.packId = key.packId();
        file.keyId = key.keyId();
        file.algorithm = OwnerKey.ALGORITHM;
        file.publicKey = key.publicKeyBase64();
        file.contact = contact;
        file.createdAt = key.createdAt();
        file.status = "active";
        write(packDir.resolve(KEY_JSON), Json.write(file));
    }

    public static void writeProof(Path packDir, PackService.ProofFile proof) throws IOException {
        write(proofPath(packDir), Json.write(proof));
    }

    public static void writeEscrow(Path packDir, OwnerKey key) throws IOException, GeneralSecurityException {
        Escrow.write(escrowPath(packDir), key);
    }

    public static void deleteLocalOnlyFiles(Path packDir) throws IOException {
        // escrow.bin is only needed until the PR is opened. It is never published.
        Files.deleteIfExists(escrowPath(packDir));
    }

    private static void write(Path path, String text) throws IOException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, text + "\n", StandardCharsets.UTF_8);
    }
}
