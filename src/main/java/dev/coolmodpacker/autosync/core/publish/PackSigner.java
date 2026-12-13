package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.PackService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Base64;
import dev.coolmodpacker.autosync.core.Io;

/**
 * Creates and verifies the public key.json, escrow.bin and proof.json triplet.
 */
public final class PackSigner {

    private PackSigner() {
    }

    public static PackService.ProofFile sign(Path packDir, OwnerKey key, String version, String contact)
        throws IOException, GeneralSecurityException {
        if (!Files.isRegularFile(packDir.resolve("pack.json"))) {
            throw new IOException("В папке сборки нет pack.json");
        }
        OwnerKeyStore.writeKeyJson(packDir, key, contact);
        OwnerKeyStore.writeEscrow(packDir, key);
        PackService.ProofFile proof = Proof.create(packDir, key.packId(), version, key);
        OwnerKeyStore.writeProof(packDir, proof);
        return proof;
    }

    public static VerifyResult verify(Path packDir) throws IOException {
        VerifyResult result = new VerifyResult();
        PackService.KeyFile keyFile = OwnerKeyStore.readKeyJson(packDir);
        PackService.ProofFile proof = OwnerKeyStore.readProof(packDir);
        if (keyFile == null) {
            result.message = "В сборке нет key.json";
            return result;
        }
        if (proof == null) {
            result.message = "В сборке нет proof.json";
            return result;
        }
        try {
            if (!OwnerKey.keyId(OwnerKey.parsePublicKey(keyFile.publicKey)).equals(keyFile.keyId)) {
                result.message = "keyId не совпадает с публичным ключом";
                return result;
            }
            if (!proof.packId.equals(keyFile.packId)) {
                result.message = "proof.json относится к другой сборке";
                return result;
            }
            if (!proof.keyId.equals(keyFile.keyId)) {
                result.message = "proof.json подписан другим ключом";
                return result;
            }
            if (!Proof.verify(proof, keyFile.publicKey)) {
                result.message = "Подпись proof.json неверна";
                return result;
            }
            Proof.verifyFiles(packDir, proof);
            result.ok = true;
            result.keyId = keyFile.keyId;
            result.message = "Подпись и файлы в порядке";
            return result;
        } catch (GeneralSecurityException | IOException exception) {
            result.message = exception.getMessage() == null
                ? exception.getClass().getSimpleName()
                : exception.getMessage();
            return result;
        }
    }

    public static byte[] signatureBytes(PackService.ProofFile proof) {
        return proof == null || proof.signature == null ? null : Base64.getDecoder().decode(proof.signature);
    }

    public static String readText(Path path) throws IOException {
        return Files.isRegularFile(path) ? Io.read(path) : null;
    }

    public static final class VerifyResult {
        public boolean ok;
        public String keyId;
        public String message;
    }
}
