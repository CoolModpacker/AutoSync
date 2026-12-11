package dev.coolmodpacker.autosync.core;

public final class SelfUpdate {

    public String version;
    public String url;
    public String sha512;
    public Long size;

    public SelfUpdate() {
    }

    public SelfUpdate(String version, String url, String sha512, Long size) {
        this.version = version;
        this.url = url;
        this.sha512 = sha512;
        this.size = size;
    }
}
