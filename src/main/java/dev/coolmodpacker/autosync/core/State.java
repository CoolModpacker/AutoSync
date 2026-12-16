package dev.coolmodpacker.autosync.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class State {

    public int schema = 1;
    public String selectedPack;
    public String selectedVariant;
    public String installedPackVersion;
    public boolean firstRunShown;
    public Map<String, List<String>> ignored = new LinkedHashMap<>();
    public Map<String, InstalledFile> installed = new LinkedHashMap<>();
    public Map<String, RemovedFile> removed = new LinkedHashMap<>();

    public boolean isIgnored(String key, String version) {
        if (key == null || version == null || ignored == null) {
            return false;
        }
        List<String> versions = ignored.get(key);
        return versions != null && versions.contains(version);
    }

    public void ignore(String key, String version) {
        if (key == null || version == null) {
            return;
        }
        if (ignored == null) {
            ignored = new LinkedHashMap<>();
        }
        List<String> versions = ignored.computeIfAbsent(key, ignoredKey -> new ArrayList<>());
        if (!versions.contains(version)) {
            versions.add(version);
        }
    }

    public void clearIgnore(String key) {
        if (ignored != null) {
            ignored.remove(key);
        }
    }

    public String selectedPackKey() {
        return selectedPack == null ? null : "pack:" + selectedPack;
    }

    public static final class RemovedFile {
        public String file;
        public String path;
        public String removedAt;
        public String sha512;
        public Long size;
    }
}
