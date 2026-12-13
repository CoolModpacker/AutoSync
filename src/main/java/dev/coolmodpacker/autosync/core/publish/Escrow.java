package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.Json;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import dev.coolmodpacker.autosync.core.Io;

/**
 * Encrypted key escrow. The author's private key is wrapped with a random
 * AES-256-GCM key; that AES key is wrapped with CoolModpacker's offline
 * RSA-4096 public key. Only the offline private key can open it.
 */
public final class Escrow {

    public static final String MAGIC = "AUTOSYNC-ESCROW-1";
    public static final String PUBLIC_KEY_BASE64 =
        "MIICIjANBgkqhkiG9w0BAQEFAAOCAg8AMIICCgKCAgEAwrX29h0cuE7xDYmku2YuyWnUTF8Gmk9Bv6PiP7NX2I8M1wyOmACs6xNQg+0KzM3lxBTmJHygmOaRpIRZE/n4y4Q/e2a+61+NgsV2AEVoPXzajRwo/FqfQbNSoO85y7EdRRz5/TWQPP/1cZJ2H8F5y8Do+/5SWvd3qAmMrHI6TSArk4d2rgtFfmHMrBvWKdfemHbXLLZW+MJaeBaZ6uaIwJIpbuKPcSS+KvZRLIonT5xj8J02ad3PgXzTChWf997VL1ZBpsnKBgkkUJmBPe0/LeUKwSbKJZ1ntYoQaRh7fP03wQYtsuVY6mAYZsmdV0fa495BC8GCQhaw2VQ93WCcUpAY32hnPD81ARio96IF+zLsrs6DsVIzzAWe1kWeV9WG74dA37MQfgxPAyeypBO/KQa8owyyVYD0Vqhm63suvme1fxbyJk2w1KsyQD5nCa1qUGE+U3rnMedzwHBRhwmP8TjhyNjRY4qDBV+nmP3wSAjTIw925LM+ceYWwrDuPUGfchA9aHchQ3GxyW3tS6lc0WSBD0lU4aCyMkDl4Mjksooq/cK0beygxR4tttqAbyg4rBo3dTlQ5EXDls29igD3nWqaRhmyqCKijMX9xVlMEKzGPkYBp9KQzkzr/C0UZYpJmSMO+qXjTJIqRRWZLvx6hd6EfUxRc7h05p59+vpyqyMCAwEAAQ==";

    private static final SecureRandom RANDOM = new SecureRandom();

    private Escrow() {
    }

    public static byte[] encrypt(OwnerKey ownerKey) throws GeneralSecurityException {
        byte[] aesKey = new byte[32];
        RANDOM.nextBytes(aesKey);
        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);

        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(128, iv));
        byte[] data = aes.doFinal(ownerKey.privateKey().getEncoded());

        Cipher rsa = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        rsa.init(Cipher.ENCRYPT_MODE, escrowPublicKey(), oaep());
        byte[] wrapped = rsa.doFinal(aesKey);

        StringBuilder out = new StringBuilder();
        out.append(MAGIC).append('\n');
        out.append("escrowKeyId: ").append(escrowKeyId()).append('\n');
        out.append("pack: ").append(ownerKey.packId()).append('\n');
        out.append("keyId: ").append(ownerKey.keyId()).append('\n');
        out.append("rsa: ").append(Base64.getEncoder().encodeToString(wrapped)).append('\n');
        out.append("iv: ").append(Base64.getEncoder().encodeToString(iv)).append('\n');
        out.append("data: ").append(Base64.getEncoder().encodeToString(data)).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static void write(Path path, OwnerKey ownerKey) throws IOException, GeneralSecurityException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(path, encrypt(ownerKey), StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    public static byte[] decrypt(byte[] container, PrivateKey escrowPrivateKey) throws GeneralSecurityException {
        Map<String, String> fields = parse(new String(container, StandardCharsets.UTF_8));
        byte[] wrapped = Base64.getDecoder().decode(required(fields, "rsa"));
        byte[] iv = Base64.getDecoder().decode(required(fields, "iv"));
        byte[] data = Base64.getDecoder().decode(required(fields, "data"));

        Cipher rsa = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        rsa.init(Cipher.DECRYPT_MODE, escrowPrivateKey, oaep());
        byte[] aesKey = rsa.doFinal(wrapped);

        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(128, iv));
        return aes.doFinal(data);
    }

    public static PublicKey escrowPublicKey() throws GeneralSecurityException {
        byte[] bytes = Base64.getDecoder().decode(PUBLIC_KEY_BASE64);
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(bytes));
    }

    public static String escrowKeyId() throws GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(escrowPublicKey().getEncoded());
        StringBuilder result = new StringBuilder("sha256:");
        for (byte value : hash) {
            result.append(String.format("%02x", value & 0xff));
        }
        return result.toString();
    }

    public static PrivateKey readPrivateKey(Path path) throws IOException, GeneralSecurityException {
        String text = Io.read(path);
        String base64 = text
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replaceAll("\\s+", "");
        byte[] bytes = Base64.getDecoder().decode(base64);
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(bytes));
    }

    private static OAEPParameterSpec oaep() {
        return new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256,
            PSource.PSpecified.DEFAULT);
    }

    private static Map<String, String> parse(String text) throws GeneralSecurityException {
        String[] lines = text.split("\\R");
        if (lines.length == 0 || !MAGIC.equals(lines[0].trim())) {
            throw new GeneralSecurityException("Неизвестный формат escrow");
        }
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new GeneralSecurityException("Некорректная строка escrow: " + i);
            }
            String key = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if (fields.putIfAbsent(key, value) != null) {
                throw new GeneralSecurityException("Повторяющееся поле escrow: " + key);
            }
        }
        return fields;
    }

    private static String required(Map<String, String> fields, String key) throws GeneralSecurityException {
        String value = fields.get(key);
        if (value == null || value.trim().isEmpty()) {
            throw new GeneralSecurityException("В escrow нет поля " + key);
        }
        return value;
    }

    /**
     * Convenience for the offline recovery tool and tests. The returned JSON
     * contains the pack id, key id and the PKCS#8 private key.
     */
    public static String describeDecrypted(byte[] pkcs8) {
        com.google.gson.JsonObject json = new com.google.gson.JsonObject();
        json.addProperty("privateKey", Base64.getEncoder().encodeToString(pkcs8));
        return Json.write(json);
    }
}
