package dev.coolmodpacker.autosync.core.publish;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A safe publication that does not need an owner key or a GitHub pull
 * request. Every mod is downloadable from Modrinth or CurseForge and has at
 * least 5000 downloads.
 */
public final class SafePublication {

    public static final long MIN_DOWNLOADS = 5000L;
    public static final String TOO_FEW_DOWNLOADS = "Нельзя добавить: меньше 5000 загрузок";

    public int schema = 1;
    public String id;
    public String name;
    public String version = "1.0.0";
    public String description = "";
    public String author = "CoolModpacker";
    public String loader = "NeoForge";
    public String loaderVersion = "";
    public String minecraftVersion = "1.21.1";
    public String createdAt = Instant.now().toString();
    public String updatedAt = Instant.now().toString();
    public List<Mod> mods = new ArrayList<>();

    public void normalize() {
        this.schema = 1;
        this.id = trim(this.id);
        this.name = trim(this.name);
        this.version = trim(this.version);
        this.description = this.description == null ? "" : this.description.trim();
        this.author = trim(this.author);
        this.loader = trim(this.loader);
        this.loaderVersion = trim(this.loaderVersion);
        this.minecraftVersion = trim(this.minecraftVersion);
        if (this.version == null || this.version.isEmpty()) {
            this.version = "1.0.0";
        }
        if (this.loader == null || this.loader.isEmpty()) {
            this.loader = "NeoForge";
        }
        if (this.minecraftVersion == null || this.minecraftVersion.isEmpty()) {
            this.minecraftVersion = "1.21.1";
        }
        if (this.author == null || this.author.isEmpty()) {
            this.author = "CoolModpacker";
        }
        if (this.mods == null) {
            this.mods = new ArrayList<>();
        }
        if (this.createdAt == null || this.createdAt.isEmpty()) {
            this.createdAt = Instant.now().toString();
        }
        if (this.updatedAt == null || this.updatedAt.isEmpty()) {
            this.updatedAt = Instant.now().toString();
        }
    }

    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (this.id == null || !this.id.matches("[a-z0-9][a-z0-9-]{1,63}")) {
            errors.add("ID: 2–64 символа, строчные латинские буквы, цифры и дефис");
        }
        if (this.name == null || this.name.isEmpty() || this.name.length() > 80) {
            errors.add("Название: от 1 до 80 символов");
        }
        if (this.version == null || !this.version.matches("[0-9A-Za-z][0-9A-Za-z._+-]{0,31}")) {
            errors.add("Версия: до 32 символов, буквы, цифры, точка, дефис, плюс");
        }
        if (this.author != null && this.author.length() > 80) {
            errors.add("Автор: не более 80 символов");
        }
        if (this.description != null && this.description.length() > 4000) {
            errors.add("Описание: не более 4000 символов");
        }
        if (this.loader == null || this.loader.isEmpty()) {
            errors.add("Не указан загрузчик");
        }
        if (this.minecraftVersion == null || this.minecraftVersion.isEmpty()) {
            errors.add("Не указана версия Minecraft");
        }
        return errors;
    }

    public boolean containsMod(String source, String projectId) {
        if (this.mods == null || source == null || projectId == null) {
            return false;
        }
        for (Mod mod : this.mods) {
            if (mod != null && source.equalsIgnoreCase(mod.source) && projectId.equals(mod.projectId)) {
                return true;
            }
        }
        return false;
    }

    public int modCount() {
        return this.mods == null ? 0 : this.mods.size();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    public static final class Mod {
        public String source;
        public String projectId;
        public String versionId;
        public String fileId;
        public String slug;
        public String name;
        public String author = "";
        public String version = "";
        public String fileName;
        public String downloadUrl;
        public String sha1 = "";
        public String sha512 = "";
        public Long size;
        public long downloads;

        public String displayName() {
            if (this.name != null && !this.name.trim().isEmpty()) {
                return this.name.trim();
            }
            if (this.fileName != null && !this.fileName.trim().isEmpty()) {
                return this.fileName.trim();
            }
            return this.projectId == null ? "Мод" : this.projectId;
        }

        public String sourceLabel() {
            return "curseforge".equalsIgnoreCase(this.source) ? "CurseForge" : "Modrinth";
        }
    }
}
