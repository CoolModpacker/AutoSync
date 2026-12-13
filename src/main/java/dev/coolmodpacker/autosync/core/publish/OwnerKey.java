package dev.coolmodpacker.autosync.core.publish;

import com.google.gson.JsonObject;
import dev.coolmodpacker.autosync.core.Json;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Per-pack RSA-3072 owner key. The private key never leaves the pack folder in
 * clear text: it is stored inside an AES-256-GCM container protected by a
 * PBKDF2-HMAC-SHA256 password.
 */
public final class OwnerKey {

    public static final String MAGIC = "AUTOSYNC-KEY-1";
    public static final String ALGORITHM = "RSA-3072";
    public static final String SIGNATURE_ALGORITHM = "SHA256withRSA";
    private static final int ITERATIONS = 600_000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String packId;
    private final String keyId;
    private final PrivateKey privateKey;
    private final PublicKey publicKey;
    private final String createdAt;

    private OwnerKey(String packId, String keyId, PrivateKey privateKey, PublicKey publicKey, String createdAt) {
        this.packId = packId;
        this.keyId = keyId;
        this.privateKey = privateKey;
        this.publicKey = publicKey;
        this.createdAt = createdAt;
    }

    public static OwnerKey generate(String packId) throws GeneralSecurityException {
        if (packId == null || packId.isBlank()) {
            throw new GeneralSecurityException("Не указан идентификатор сборки");
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(3072, RANDOM);
        KeyPair pair = generator.generateKeyPair();
        String keyId = keyId(pair.getPublic());
        return new OwnerKey(packId, keyId, pair.getPrivate(), pair.getPublic(), Instant.now().toString());
    }

    public static OwnerKey load(Path path, char[] password) throws IOException, GeneralSecurityException {
        String text = Files.readString(path, StandardCharsets.UTF_8);
        Map<String, String> fields = parseContainer(text);
        if (!MAGIC.equals(fields.get("format"))) {
            throw new GeneralSecurityException("Неизвестный формат ключа");
        }
        String packId = required(fields, "pack");
        String expectedKeyId = required(fields, "keyId");
        String kdf = fields.getOrDefault("kdf", "PBKDF2WithHmacSHA256");
        int iterations = parseInt(fields.getOrDefault("iterations", String.valueOf(ITERATIONS)), "iterations");
        byte[] salt = decode(required(fields, "salt"));
        byte[] iv = decode(required(fields, "iv"));
        byte[] data = decode(required(fields, "data"));

        SecretKey key = derive(password, salt, iterations, kdf);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] clear = cipher.doFinal(data);
        JsonObject json = Json.object(new String(clear, StandardCharsets.UTF_8));
        byte[] privateBytes = Base64.getDecoder().decode(json.get("privateKey").getAsString());
        byte[] publicBytes = Base64.getDecoder().decode(json.get("publicKey").getAsString());
        KeyFactory factory = KeyFactory.getInstance("RSA");
        PrivateKey privateKey = factory.generatePrivate(new PKCS8EncodedKeySpec(privateBytes));
        PublicKey publicKey = factory.generatePublic(new X509EncodedKeySpec(publicBytes));
        String actualKeyId = keyId(publicKey);
        if (!actualKeyId.equals(expectedKeyId) || !actualKeyId.equals(json.get("keyId").getAsString())) {
            throw new GeneralSecurityException("Идентификатор ключа не совпадает");
        }
        if (!packId.equals(json.get("packId").getAsString())) {
            throw new GeneralSecurityException("Ключ принадлежит другой сборке");
        }
        return new OwnerKey(packId, actualKeyId, privateKey, publicKey,
            json.has("createdAt") ? json.get("createdAt").getAsString() : Instant.now().toString());
    }

    public void save(Path path, char[] password) throws IOException, GeneralSecurityException {
        if (password == null || password.length < 8) {
            throw new GeneralSecurityException("Пароль ключа должен содержать не менее 8 символов");
        }
        byte[] salt = randomBytes(SALT_BYTES);
        byte[] iv = randomBytes(IV_BYTES);
        SecretKey key = derive(password, salt, ITERATIONS, "PBKDF2WithHmacSHA256");

        JsonObject json = new JsonObject();
        json.addProperty("schema", 1);
        json.addProperty("packId", this.packId);
        json.addProperty("keyId", this.keyId);
        json.addProperty("algorithm", ALGORITHM);
        json.addProperty("privateKey", Base64.getEncoder().encodeToString(this.privateKey.getEncoded()));
        json.addProperty("publicKey", publicKeyBase64());
        json.addProperty("createdAt", this.createdAt);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] encrypted = cipher.doFinal(Json.write(json).getBytes(StandardCharsets.UTF_8));

        StringBuilder out = new StringBuilder();
        out.append(MAGIC).append('\n');
        out.append("pack: ").append(this.packId).append('\n');
        out.append("keyId: ").append(this.keyId).append('\n');
        out.append("kdf: PBKDF2WithHmacSHA256\n");
        out.append("iterations: ").append(ITERATIONS).append('\n');
        out.append("salt: ").append(Base64.getEncoder().encodeToString(salt)).append('\n');
        out.append("cipher: AES-256-GCM\n");
        out.append("iv: ").append(Base64.getEncoder().encodeToString(iv)).append('\n');
        out.append("data: ").append(Base64.getEncoder().encodeToString(encrypted)).append('\n');

        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, out.toString(), StandardCharsets.UTF_8,
            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        restrict(path);
    }

    public byte[] sign(byte[] data) throws GeneralSecurityException {
        Signature signature = Signature.getInstance(SIGNATURE_ALGORITHM);
        signature.initSign(this.privateKey);
        signature.update(data);
        return signature.sign();
    }

    public boolean verify(byte[] data, byte[] signatureBytes) throws GeneralSecurityException {
        Signature signature = Signature.getInstance(SIGNATURE_ALGORITHM);
        signature.initVerify(this.publicKey);
        signature.update(data);
        return signature.verify(signatureBytes);
    }

    public String packId() {
        return packId;
    }

    public String keyId() {
        return keyId;
    }

    public String createdAt() {
        return createdAt;
    }

    public PublicKey publicKey() {
        return publicKey;
    }

    public PrivateKey privateKey() {
        return privateKey;
    }

    public String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(publicKey.getEncoded());
    }

    public static String keyId(PublicKey publicKey) throws GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return "sha256:" + hex(digest.digest(publicKey.getEncoded()));
    }

    public static String publicKeyBase64(PublicKey publicKey) {
        return Base64.getEncoder().encodeToString(publicKey.getEncoded());
    }

    public static PublicKey parsePublicKey(String base64) throws GeneralSecurityException {
        byte[] bytes = Base64.getDecoder().decode(base64);
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(bytes));
    }

    public static boolean verify(String publicKeyBase64, byte[] data, byte[] signatureBytes)
        throws GeneralSecurityException {
        Signature signature = Signature.getInstance(SIGNATURE_ALGORITHM);
        signature.initVerify(parsePublicKey(publicKeyBase64));
        signature.update(data);
        return signature.verify(signatureBytes);
    }

    private static SecretKey derive(char[] password, byte[] salt, int iterations, String kdf)
        throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(kdf);
            return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
        } finally {
            spec.clearPassword();
        }
    }

    private static Map<String, String> parseContainer(String text) throws GeneralSecurityException {
        if (text == null || text.isBlank()) {
            throw new GeneralSecurityException("Файл ключа пуст");
        }
        Map<String, String> fields = new LinkedHashMap<>();
        String[] lines = text.split("\\R");
        if (lines.length == 0 || !MAGIC.equals(lines[0].trim())) {
            throw new GeneralSecurityException("Неизвестный формат ключа");
        }
        fields.put("format", lines[0].trim());
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new GeneralSecurityException("Некорректная строка ключа: " + i);
            }
            String key = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if (fields.putIfAbsent(key, value) != null) {
                throw new GeneralSecurityException("Повторяющееся поле ключа: " + key);
            }
        }
        return fields;
    }

    private static String required(Map<String, String> fields, String key) throws GeneralSecurityException {
        String value = fields.get(key);
        if (value == null || value.isBlank()) {
            throw new GeneralSecurityException("В ключе нет поля " + key);
        }
        return value;
    }

    private static int parseInt(String value, String field) throws GeneralSecurityException {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new GeneralSecurityException("Некорректное поле " + field);
        }
    }

    private static byte[] decode(String value) {
        return Base64.getDecoder().decode(value);
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    private static String hex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2];
        char[] alphabet = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xff;
            chars[i * 2] = alphabet[value >>> 4];
            chars[i * 2 + 1] = alphabet[value & 0x0f];
        }
        return new String(chars);
    }

    private static void restrict(Path path) {
        try {
            Set<PosixFilePermission> permissions = EnumSet.of(
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(path, permissions);
        } catch (Exception ignored) {
            // Non-POSIX file systems cannot restrict permissions.
        }
    }
}
