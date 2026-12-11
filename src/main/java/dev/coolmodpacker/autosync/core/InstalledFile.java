package dev.coolmodpacker.autosync.core;

public final class InstalledFile {

    public String sha512;
    public String modId;
    public String version;
    public String packId;

    public InstalledFile() {
    }

    public InstalledFile(String sha512, String modId, String version, String packId) {
        this.sha512 = sha512;
        this.modId = modId;
        this.version = version;
        this.packId = packId;
    }
}
