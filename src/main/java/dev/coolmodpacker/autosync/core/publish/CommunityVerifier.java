package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.GitHubUrls;
import dev.coolmodpacker.autosync.core.Hashes;
import dev.coolmodpacker.autosync.core.Http;
import dev.coolmodpacker.autosync.core.PackDefinition;
import dev.coolmodpacker.autosync.core.PackInfo;
import dev.coolmodpacker.autosync.core.PackManifest;
import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.PackVariant;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/**
 * Client-side verification of community packs. It checks the self-signed
 * key.json, the proof signature and the hashes of pack.json and the selected
 * manifest. Individual mod files are then checked against the manifest.
 */
public final class CommunityVerifier {

    private static final long MAX_FILE = 16L * 1024 * 1024;

    private CommunityVerifier() {
    }

    public static Result verify(PackInfo info, PackDefinition definition, String variantKey,
                                PackManifest manifest) {
        Result result = new Result();
        if (info == null || !info.community) {
            result.ok = true;
            result.message = "Официальная сборка";
            return result;
        }
        try {
            String keyText = PackService.fetchText(info, "key.json");
            String proofText = PackService.fetchText(info, "proof.json");
            if (keyText == null || proofText == null) {
                result.message = "У сборки сообщества нет key.json или proof.json";
                return result;
            }
            PackService.KeyFile key = dev.coolmodpacker.autosync.core.Json.read(
                dev.coolmodpacker.autosync.core.Json.object(keyText), PackService.KeyFile.class);
            PackService.ProofFile proof = dev.coolmodpacker.autosync.core.Json.read(
                dev.coolmodpacker.autosync.core.Json.object(proofText), PackService.ProofFile.class);
            if (key.publicKey == null || key.keyId == null) {
                result.message = "key.json неполный";
                return result;
            }
            String computed = OwnerKey.keyId(OwnerKey.parsePublicKey(key.publicKey));
            if (!computed.equals(key.keyId)) {
                result.message = "keyId не совпадает с публичным ключом";
                return result;
            }
            if (!info.id.equals(proof.packId) || !proof.keyId.equals(key.keyId)) {
                result.message = "proof.json относится к другой сборке или ключу";
                return result;
            }
            if (!Proof.verify(proof, key.publicKey)) {
                result.message = "Подпись proof.json неверна";
                return result;
            }
            String manifestPath = manifestPath(definition, variantKey);
            if (!proof.files.containsKey("pack.json")) {
                result.message = "proof.json не защищает pack.json";
                return result;
            }
            if (!proof.files.containsKey(manifestPath)) {
                result.message = "proof.json не защищает манифест " + manifestPath;
                return result;
            }
            byte[] packBytes = Http.getBytes(GitHubUrls.resolve(info.baseRoot(), "pack.json"), MAX_FILE);
            byte[] manifestBytes = Http.getBytes(GitHubUrls.resolve(info.baseRoot(), manifestPath), MAX_FILE);
            if (!Hashes.matches(proof.files.get("pack.json"), Hashes.sha512(packBytes))) {
                result.message = "pack.json изменён после подписи";
                return result;
            }
            if (!Hashes.matches(proof.files.get(manifestPath), Hashes.sha512(manifestBytes))) {
                result.message = "Манифест изменён после подписи";
                return result;
            }
            result.ok = true;
            result.keyId = key.keyId;
            result.contact = key.contact;
            result.message = "Подпись сборки проверена";
            return result;
        } catch (IOException | InterruptedException | GeneralSecurityException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            result.message = exception.getMessage() == null
                ? exception.getClass().getSimpleName()
                : exception.getMessage();
            return result;
        }
    }

    private static String manifestPath(PackDefinition definition, String variantKey) {
        if (definition != null) {
            PackVariant variant = definition.variant(variantKey);
            if (variant != null && variant.manifest != null && !variant.manifest.trim().isEmpty()) {
                return variant.manifest;
            }
        }
        return "manifests/" + variantKey + ".json";
    }

    public static final class Result {
        public boolean ok;
        public String keyId;
        public String contact;
        public String message;
    }
}
