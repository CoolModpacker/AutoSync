package dev.coolmodpacker.autosync.core.export;

public enum ExportFormat {
    FRIEND_ARCHIVE("Архив для друга", "zip", "friend",
        "ZIP со всей папкой сборки без ключей и секретов"),
    MRPACK("Modrinth .mrpack", "mrpack", "mrpack",
        "Формат Modrinth: моды в индексе, конфиги в overrides"),
    CURSEFORGE("CurseForge .zip", "zip", "curseforge",
        "Manifest CurseForge; моды Modrinth кладутся в overrides/mods"),
    MCBBS("MCBBS .zip", "zip", "mcbbs",
        "Mcbbs packmeta + manifest.json для лаунчеров HMCL");

    private final String label;
    private final String extension;
    private final String suffix;
    private final String description;

    ExportFormat(String label, String extension, String suffix, String description) {
        this.label = label;
        this.extension = extension;
        this.suffix = suffix;
        this.description = description;
    }

    public String label() {
        return this.label;
    }

    public String extension() {
        return this.extension;
    }

    public String suffix() {
        return this.suffix;
    }

    public String description() {
        return this.description;
    }

    public ExportFormat next() {
        ExportFormat[] values = values();
        return values[(this.ordinal() + 1) % values.length];
    }
}
