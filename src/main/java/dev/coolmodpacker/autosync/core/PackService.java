package dev.coolmodpacker.autosync.core;

import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class PackService {

    public static final String REGISTRY_REPO = "CoolModpacker/Packs";
    public static final String REGISTRY_BRANCH = "main";
    public static final String REGISTRY_PATH = "index.json";

    public static final String COMMUNITY_REPO = "CoolModpacker/CommunityPacks";
    public static final String COMMUNITY_BRANCH = "main";
    public static final String COMMUNITY_INDEX_PATH = "index.json";

    public static final String SELF_REPO = "CoolModpacker/AutoSync";
    public static final String SELF_BRANCH = "main";
    public static final String SELF_PATH = "latest.json";

    private PackService() {
    }

    public static String platformKey(PlatformHelper platform) {
        return platform.getPlatformName().toLowerCase(Locale.ROOT) + "-" + platform.getMinecraftVersion();
    }

    /**
     * Loads both registries: the official packs from {@code CoolModpacker/Packs} and the
     * community catalogue from {@code CoolModpacker/CommunityPacks}. A broken community
     * registry never hides official packs.
     */
    public static PackIndex fetchIndex() throws IOException, InterruptedException {
        PackIndex result = new PackIndex();
        Map<String, Boolean> seen = new LinkedHashMap<>();

        PackIndex official = fetchOfficialIndex();
        for (PackInfo pack : official.packs) {
            if (pack == null || !pack.isValid()) {
                continue;
            }
            pack.official = true;
            pack.community = false;
            if (pack.author == null || pack.author.trim().isEmpty()) {
                pack.author = "CoolModpacker";
            }
            if (seen.putIfAbsent(pack.id, Boolean.TRUE) == null) {
                result.packs.add(pack);
            }
        }

        try {
            PackIndex community = fetchCommunityIndex();
            for (PackInfo pack : community.packs) {
                if (pack == null || !pack.isValid()) {
                    continue;
                }
                pack.official = false;
                pack.community = true;
                if (pack.repo == null || pack.repo.trim().isEmpty()) {
                    pack.repo = COMMUNITY_REPO;
                }
                if (pack.branch == null || pack.branch.trim().isEmpty()) {
                    pack.branch = COMMUNITY_BRANCH;
                }
                if (seen.putIfAbsent(pack.id, Boolean.TRUE) == null) {
                    result.packs.add(pack);
                }
            }
        } catch (Exception exception) {
            Constants.LOGGER.warn("Каталог сообщества недоступен: {}", message(exception));
        }

        result.normalize();
        return result;
    }

    public static PackIndex fetchOfficialIndex() throws IOException, InterruptedException {
        String url = GitHubUrls.raw(REGISTRY_REPO, REGISTRY_BRANCH, REGISTRY_PATH);
        PackIndex index = Json.read(Json.object(Http.getString(url)), PackIndex.class);
        index.normalize();
        return index;
    }

    public static PackIndex fetchCommunityIndex() throws IOException, InterruptedException {
        String url = GitHubUrls.raw(COMMUNITY_REPO, COMMUNITY_BRANCH, COMMUNITY_INDEX_PATH);
        PackIndex index = Json.read(Json.object(Http.getString(url)), PackIndex.class);
        index.normalize();
        return index;
    }

    public static PackDefinition fetchDefinition(PackInfo info) throws IOException, InterruptedException {
        if (info == null || !info.isValid()) {
            throw new IOException("Некорректное описание сборки");
        }
        String url = GitHubUrls.resolve(info.baseRoot(), "pack.json");
        PackDefinition definition = Json.read(Json.object(Http.getString(url)), PackDefinition.class);
        definition.normalize();
        return definition;
    }

    public static PackManifest fetchManifest(PackInfo info, PackVariant variant, String variantKey)
        throws IOException, InterruptedException {
        String path = variant == null ? null : variant.manifest;
        if (path == null || path.trim().isEmpty()) {
            path = "manifests/" + variantKey + ".json";
        }
        String url = GitHubUrls.resolve(info.baseRoot(), path);
        PackManifest manifest = Json.read(Json.object(Http.getString(url)), PackManifest.class);
        if (manifest.files == null) {
            manifest.files = new java.util.ArrayList<>();
        }
        if (manifest.delete == null) {
            manifest.delete = new java.util.ArrayList<>();
        }
        return manifest;
    }

    public static ModMeta fetchMeta(PackInfo info, String path) throws IOException, InterruptedException {
        if (path == null || path.trim().isEmpty()) {
            return null;
        }
        String url = GitHubUrls.resolve(info.baseRoot(), path);
        return Json.read(Json.object(Http.getString(url)), ModMeta.class);
    }

    public static String fetchText(PackInfo info, String path) throws IOException, InterruptedException {
        if (info == null || path == null || path.trim().isEmpty()) {
            return null;
        }
        return Http.getString(GitHubUrls.resolve(info.baseRoot(), path));
    }

    public static KeyFile fetchKey(PackInfo info) throws IOException, InterruptedException {
        String text = fetchText(info, "key.json");
        return text == null ? null : Json.read(Json.object(text), KeyFile.class);
    }

    public static ProofFile fetchProof(PackInfo info) throws IOException, InterruptedException {
        String text = fetchText(info, "proof.json");
        return text == null ? null : Json.read(Json.object(text), ProofFile.class);
    }

    public static CheckResult check(PlatformHelper platform, State state) {
        CheckResult result = new CheckResult();
        result.currentModVersion = platform.getModVersion();
        checkSelf(platform, state, result);
        checkPack(platform, state, result);
        return result;
    }

    /**
     * Checks only the AutoSync update from {@code latest.json}. Unlike
     * {@link #check(PlatformHelper, State)} this does not touch the pack
     * registries, so it is safe to call from the title screen.
     */
    public static CheckResult checkSelfUpdate(PlatformHelper platform, State state) {
        CheckResult result = new CheckResult();
        result.currentModVersion = platform.getModVersion();
        result.packStatus = CheckResult.Status.NO_SELECTED_PACK;
        checkSelf(platform, state, result);
        return result;
    }

    private static void checkSelf(PlatformHelper platform, State state, CheckResult result) {
        try {
            String url = GitHubUrls.raw(SELF_REPO, SELF_BRANCH, SELF_PATH);
            LatestFile latest = Json.read(Json.object(Http.getString(url)), LatestFile.class);
            if (latest.version == null || latest.version.trim().isEmpty()) {
                throw new IOException("В latest.json не указана версия AutoSync");
            }
            if (!Version.isNewer(latest.version, result.currentModVersion)) {
                result.selfStatus = CheckResult.Status.UP_TO_DATE;
                return;
            }
            if (state.isIgnored("mod", latest.version)) {
                result.selfStatus = CheckResult.Status.IGNORED;
                return;
            }
            String key = platformKey(platform);
            LatestAsset asset = latest.assets == null ? null : latest.assets.get(key);
            if (asset == null) {
                result.selfStatus = CheckResult.Status.NO_VARIANT;
                result.errors.add("Нет файла AutoSync для " + key);
                return;
            }
            if (asset.url == null || asset.url.trim().isEmpty() || asset.sha512 == null || asset.sha512.trim().isEmpty()) {
                throw new IOException("В latest.json нет ссылки или SHA-512 для " + key);
            }
            result.selfUpdate = new SelfUpdate(latest.version, asset.url, asset.sha512, asset.size);
            result.selfStatus = CheckResult.Status.UPDATE_AVAILABLE;
        } catch (Exception exception) {
            result.selfStatus = CheckResult.Status.ERROR;
            result.errors.add("AutoSync: " + message(exception));
            Constants.LOGGER.warn("Не удалось проверить обновление AutoSync", exception);
        }
    }

    private static void checkPack(PlatformHelper platform, State state, CheckResult result) {
        if (state.selectedPack == null || state.selectedPack.trim().isEmpty()) {
            result.packStatus = CheckResult.Status.NO_SELECTED_PACK;
            return;
        }
        result.hasSelectedPack = true;
        result.currentPackVersion = state.installedPackVersion;
        try {
            PackIndex index = fetchIndex();
            PackInfo info = index.find(state.selectedPack);
            if (info == null) {
                throw new IOException("Сборка '" + state.selectedPack + "' не найдена в реестре");
            }
            result.selectedPackName = info.displayName();
            PackDefinition definition = fetchDefinition(info);
            String key = platformKey(platform);
            PackVariant variant = definition.variant(key);
            if (variant == null) {
                result.packStatus = CheckResult.Status.NO_VARIANT;
                result.errors.add("Для " + key + " нет варианта сборки " + info.displayName());
                return;
            }
            String targetVersion = variant.version;
            if (targetVersion == null || targetVersion.trim().isEmpty()) {
                PackManifest manifest = fetchManifest(info, variant, key);
                targetVersion = manifest.version;
            }
            if (targetVersion == null || targetVersion.trim().isEmpty()) {
                throw new IOException("В сборке не указана версия");
            }
            if (!Version.isNewer(targetVersion, state.installedPackVersion)) {
                result.packStatus = CheckResult.Status.UP_TO_DATE;
                return;
            }
            if (state.isIgnored("pack:" + info.id, targetVersion)) {
                result.packStatus = CheckResult.Status.IGNORED;
                return;
            }
            if (variant.minModVersion != null
                && Version.isNewer(variant.minModVersion, result.currentModVersion)) {
                result.packStatus = CheckResult.Status.BLOCKED;
                result.errors.add("Сначала обновите AutoSync до " + variant.minModVersion);
                return;
            }
            PackManifest manifest = fetchManifest(info, variant, key);
            if (manifest.version != null && !manifest.version.trim().isEmpty()
                && !targetVersion.equals(manifest.version)) {
                throw new IOException("Версия манифеста не совпадает с pack.json");
            }
            PackUpdate update = new PackUpdate();
            update.info = info;
            update.definition = definition;
            update.variant = variant;
            update.manifest = manifest;
            update.currentVersion = state.installedPackVersion;
            update.variantKey = key;
            result.packUpdate = update;
            result.packStatus = CheckResult.Status.UPDATE_AVAILABLE;
        } catch (Exception exception) {
            result.packStatus = CheckResult.Status.ERROR;
            result.errors.add("Сборка: " + message(exception));
            Constants.LOGGER.warn("Не удалось проверить обновление сборки", exception);
        }
    }

    private static String message(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.trim().isEmpty() ? exception.getClass().getSimpleName() : message;
    }

    private static final class LatestFile {
        private int schema;
        private String version;
        private Map<String, LatestAsset> assets = new LinkedHashMap<>();
    }

    private static final class LatestAsset {
        private String url;
        private String sha512;
        private Long size;
    }

    public static final class KeyFile {
        public int schema;
        public String packId;
        public String keyId;
        public String algorithm;
        public String publicKey;
        public String contact;
        public String createdAt;
        public String status;
    }

    public static final class ProofFile {
        public int schema;
        public String packId;
        public String version;
        public String keyId;
        public String signedAt;
        public String algorithm;
        public Map<String, String> files = new LinkedHashMap<>();
        public String signature;
    }
}
