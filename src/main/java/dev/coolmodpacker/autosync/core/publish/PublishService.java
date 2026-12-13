package dev.coolmodpacker.autosync.core.publish;

import dev.coolmodpacker.autosync.core.Json;
import dev.coolmodpacker.autosync.core.PackDefinition;
import dev.coolmodpacker.autosync.core.PackManifest;
import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.PackVariant;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import dev.coolmodpacker.autosync.core.Io;
import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Collectors;

/**
 * Builds the files that go into a CommunityPacks pull request.
 */
public final class PublishService {

    public static final String COMMUNITY_REPO = "CoolModpacker/CommunityPacks";

    private PublishService() {
    }

    public static Publication firstPublication(Path packDir, PublishForm form, State state,
                                               PlatformHelper platform, char[] password)
        throws IOException, GeneralSecurityException {
        List<String> errors = form.validate();
        if (!errors.isEmpty()) {
            throw new IOException(String.join("\n", errors));
        }
        validateImages(packDir, form);
        if (OwnerKeyStore.hasOwnerKey(packDir)) {
            throw new IOException("В папке уже есть autosync-owner.key. Используйте обновление публикации.");
        }
        PackDefinition definition = readOrCreateDefinition(packDir, form, platform);
        applyForm(definition, form);
        definition.updatedAt = Instant.now().toString();
        String variantKey = PackService.platformKey(platform);
        ensureVariant(packDir, definition, variantKey, form.version, platform);
        writeDefinition(packDir, definition);

        OwnerKey ownerKey = OwnerKey.generate(form.id);
        ownerKey.save(OwnerKeyStore.keyPath(packDir), password);
        OwnerKeyStore.writeKeyJson(packDir, ownerKey, form.contact);
        OwnerKeyStore.writeEscrow(packDir, ownerKey);

        HistoryService.HistoryEntry history = HistoryService.build(form.version, Collections.emptyList(),
            HistoryService.modsFromInstalled(state), new LinkedHashMap<>(),
            HistoryService.configHashes(packDir));
        HistoryService.write(packDir, history);

        PackService.ProofFile proof = Proof.create(packDir, form.id, form.version, ownerKey);
        OwnerKeyStore.writeProof(packDir, proof);

        return packageOf(packDir, form.id, form.version, true);
    }

    public static Publication updatePublication(Path packDir, PublishForm form, State state,
                                                PlatformHelper platform, char[] password)
        throws IOException, GeneralSecurityException {
        List<String> errors = form.validate();
        if (!errors.isEmpty()) {
            throw new IOException(String.join("\n", errors));
        }
        validateImages(packDir, form);
        if (!OwnerKeyStore.hasOwnerKey(packDir)) {
            throw new IOException("В папке нет autosync-owner.key. Без ключа обновление невозможно.");
        }
        OwnerKey ownerKey = OwnerKeyStore.load(packDir, password);
        PackService.KeyFile keyFile = OwnerKeyStore.readKeyJson(packDir);
        if (keyFile == null || !ownerKey.keyId().equals(keyFile.keyId)) {
            throw new IOException("key.json не совпадает с локальным ключом");
        }
        if (!ownerKey.packId().equals(form.id)) {
            throw new IOException("Ключ принадлежит сборке " + ownerKey.packId());
        }

        PackDefinition definition = readDefinition(packDir);
        applyForm(definition, form);
        definition.updatedAt = Instant.now().toString();
        String variantKey = PackService.platformKey(platform);
        ensureVariant(packDir, definition, variantKey, form.version, platform);
        writeDefinition(packDir, definition);

        List<HistoryService.HistoryEntry> history = HistoryService.list(packDir);
        List<HistoryService.ModEntry> previousMods = history.isEmpty()
            ? Collections.emptyList()
            : history.get(0).mods;
        Map<String, String> previousConfigs = new LinkedHashMap<>();
        if (!history.isEmpty()) {
            // Config hashes are not stored in history; treat unchanged config names as a hint only.
            for (String path : history.get(0).configChanges) {
                previousConfigs.put(path, "changed");
            }
        }
        HistoryService.HistoryEntry entry = HistoryService.build(form.version, previousMods,
            HistoryService.modsFromInstalled(state), previousConfigs, HistoryService.configHashes(packDir));
        HistoryService.write(packDir, entry);

        OwnerKeyStore.writeKeyJson(packDir, ownerKey, form.contact);
        PackService.ProofFile proof = Proof.create(packDir, form.id, form.version, ownerKey);
        OwnerKeyStore.writeProof(packDir, proof);

        return packageOf(packDir, form.id, form.version, false);
    }

    public static Publication packageOf(Path packDir, String packId, String version, boolean includeEscrow)
        throws IOException {
        Publication publication = new Publication();
        publication.packId = packId;
        publication.version = version;
        Path root = packDir.toAbsolutePath().normalize();
        List<String> roots = new ArrayList<>(Arrays.asList("pack.json", "key.json", "proof.json", "manifests", "meta",
            "config", "history", "icon.png", "banner.png", "screenshots"));
        Path proofPath = root.resolve(OwnerKeyStore.PROOF_FILE);
        if (Files.isRegularFile(proofPath)) {
            try {
                PackService.ProofFile proof = Json.read(Json.object(
                    Io.read(proofPath)), PackService.ProofFile.class);
                if (proof.files != null) {
                    roots.addAll(proof.files.keySet());
                }
            } catch (Exception ignored) {
                // Fall back to the fixed roots; signing validates the proof later.
            }
        }
        for (String entry : roots) {
            Path path = root.resolve(entry).normalize();
            if (!path.startsWith(root) || !Files.exists(path)) {
                continue;
            }
            if (Files.isDirectory(path)) {
                try (Stream<Path> stream = Files.walk(path)) {
                    List<Path> files = stream.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
                    for (Path file : files) {
                        add(publication, root, file);
                    }
                }
            } else {
                add(publication, root, path);
            }
        }
        if (includeEscrow) {
            Path escrow = OwnerKeyStore.escrowPath(packDir);
            if (Files.isRegularFile(escrow)) {
                publication.files.put(OwnerKeyStore.ESCROW_FILE, escrow);
            }
        }
        return publication;
    }

    private static void add(Publication publication, Path root, Path file) throws IOException {
        String relative = root.relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
        if (relative.equals(OwnerKeyStore.KEY_FILE) || relative.equals(OwnerKeyStore.ESCROW_FILE)) {
            return;
        }
        publication.files.put(relative, file);
    }

    private static PackDefinition readOrCreateDefinition(Path packDir, PublishForm form,
                                                         PlatformHelper platform) throws IOException {
        PackDefinition definition = readDefinition(packDir);
        if (definition.id == null || definition.id.trim().isEmpty()) {
            definition.id = form.id;
        }
        if (definition.variants == null || definition.variants.isEmpty()) {
            String variantKey = PackService.platformKey(platform);
            Path manifest = packDir.resolve("manifests").resolve(variantKey + ".json");
            if (!Files.isRegularFile(manifest)) {
                throw new IOException("Нет manifests/" + variantKey
                    + ".json. Подготовьте манифест через AM или добавьте его вручную.");
            }
            PackVariant variant = new PackVariant();
            variant.version = form.version;
            variant.manifest = "manifests/" + variantKey + ".json";
            definition.variants = new LinkedHashMap<>();
            definition.variants.put(variantKey, variant);
        }
        return definition;
    }

    private static PackDefinition readDefinition(Path packDir) throws IOException {
        Path path = packDir.resolve("pack.json");
        if (!Files.isRegularFile(path)) {
            PackDefinition definition = new PackDefinition();
            definition.schema = 1;
            return definition;
        }
        PackDefinition definition = Json.read(Json.object(Io.read(path)),
            PackDefinition.class);
        definition.normalize();
        return definition;
    }

    private static void ensureVariant(Path packDir, PackDefinition definition, String variantKey,
                                      String version, PlatformHelper platform) throws IOException {
        PackVariant variant = definition.variant(variantKey);
        String manifestPath = "manifests/" + variantKey + ".json";
        if (variant == null) {
            Path manifest = packDir.resolve(manifestPath);
            if (!Files.isRegularFile(manifest)) {
                throw new IOException("Нет манифеста " + manifestPath + " для текущей платформы");
            }
            variant = new PackVariant();
            variant.manifest = manifestPath;
            definition.variants.put(variantKey, variant);
        }
        variant.version = version;
        if (variant.manifest == null || variant.manifest.trim().isEmpty()) {
            variant.manifest = manifestPath;
        }
        if (!definition.minecraft.contains(platform.getMinecraftVersion())) {
            definition.minecraft.add(platform.getMinecraftVersion());
        }
        if (!definition.loaders.contains(platform.getPlatformName())) {
            definition.loaders.add(platform.getPlatformName());
        }
    }

    private static void applyForm(PackDefinition definition, PublishForm form) {
        definition.schema = 1;
        definition.id = form.id;
        definition.name = form.name;
        definition.description = form.description == null ? "" : form.description;
        definition.author = form.author;
        definition.contact = form.contact;
        definition.license = form.license == null ? "" : form.license;
        if (form.icon != null && !form.icon.trim().isEmpty()) {
            definition.icon = form.icon;
        }
        if (form.banner != null && !form.banner.trim().isEmpty()) {
            definition.banner = form.banner;
        }
        if (form.screenshots != null && !form.screenshots.isEmpty()) {
            definition.screenshots = new ArrayList<>(form.screenshots);
        }
        if (form.minecraft != null && !form.minecraft.isEmpty()) {
            definition.minecraft = new ArrayList<>(form.minecraft);
        }
        if (form.loaders != null && !form.loaders.isEmpty()) {
            definition.loaders = new ArrayList<>(form.loaders);
        }
        if (form.version != null) {
            definition.version = form.version;
        }
    }

    private static void writeDefinition(Path packDir, PackDefinition definition) throws IOException {
        Io.write(packDir.resolve("pack.json"), Json.write(definition) + "\n");
    }

    private static final long ICON_LIMIT = 1L * 1024 * 1024;
    private static final long BANNER_LIMIT = 4L * 1024 * 1024;
    private static final long SCREENSHOT_LIMIT = 8L * 1024 * 1024;
    private static final long IMAGE_TOTAL_LIMIT = 32L * 1024 * 1024;

    /**
     * Enforces the catalogue image limits before anything is signed or sent to
     * GitHub: icon 1 MB, banner 4 MB, one screenshot 8 MB, 32 MB per pack.
     */
    private static void validateImages(Path packDir, PublishForm form) throws IOException {
        List<String> errors = new ArrayList<>();
        long total = 0L;
        total += checkImage(packDir, form.icon, "Иконка", ICON_LIMIT, errors);
        total += checkImage(packDir, form.banner, "Баннер", BANNER_LIMIT, errors);
        if (form.screenshots != null) {
            for (String screenshot : form.screenshots) {
                total += checkImage(packDir, screenshot, "Скриншот", SCREENSHOT_LIMIT, errors);
            }
        }
        if (total > IMAGE_TOTAL_LIMIT) {
            errors.add("Суммарный размер изображений сборки превышает 32 МБ");
        }
        if (!errors.isEmpty()) {
            throw new IOException(String.join("\n", errors));
        }
    }

    private static long checkImage(Path packDir, String value, String label, long limit,
                                   List<String> errors) {
        if (value == null || value.trim().isEmpty()) {
            return 0L;
        }
        String path = value.trim();
        if (path.startsWith("http://") || path.startsWith("https://")) {
            errors.add(label + ": укажите файл внутри папки сборки, а не ссылку");
            return 0L;
        }
        Path root = packDir.toAbsolutePath().normalize();
        Path file = root.resolve(path.replace('\\', '/')).normalize();
        if (!file.startsWith(root) || path.contains("..")) {
            errors.add(label + ": путь выходит за пределы сборки");
            return 0L;
        }
        if (!file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
            errors.add(label + ": поддерживается только PNG");
            return 0L;
        }
        if (!Files.isRegularFile(file)) {
            errors.add(label + ": файл не найден — " + path);
            return 0L;
        }
        try {
            long size = Files.size(file);
            if (size > limit) {
                errors.add(label + ": " + path + " больше " + (limit / (1024 * 1024)) + " МБ");
            }
            if (!hasPngSignature(file)) {
                errors.add(label + ": файл не является PNG — " + path);
            }
            return size;
        } catch (IOException exception) {
            errors.add(label + ": не удалось прочитать " + path);
            return 0L;
        }
    }

    private static boolean hasPngSignature(Path file) throws IOException {
        byte[] signature = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        try (java.io.InputStream input = Files.newInputStream(file)) {
            byte[] head = new byte[signature.length];
            int total = 0;
            while (total < head.length) {
                int read = input.read(head, total, head.length - total);
                if (read < 0) {
                    break;
                }
                total += read;
            }
            return total == head.length && java.util.Arrays.equals(head, signature);
        }
    }

    public static final class Publication {
        public String packId;
        public String version;
        public final Map<String, Path> files = new LinkedHashMap<>();
    }
}
