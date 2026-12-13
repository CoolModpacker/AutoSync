package dev.coolmodpacker.autosync.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PackDefinition {

    public int schema;
    public String id;
    public String name;
    public String description;
    public String author;
    public String contact;
    public String icon;
    public String banner;
    public List<String> screenshots = new ArrayList<>();
    public List<String> minecraft = new ArrayList<>();
    public List<String> loaders = new ArrayList<>();
    public String version;
    public String updatedAt;
    public String license;
    public String website;
    public Map<String, PackVariant> variants = new LinkedHashMap<>();
    public List<String> allowedRoots;

    public PackVariant variant(String key) {
        return variants == null ? null : variants.get(key);
    }

    public String displayName() {
        return name == null || name.trim().isEmpty() ? id : name;
    }

    public void normalize() {
        if (variants == null) {
            variants = new LinkedHashMap<>();
        }
        if (screenshots == null) {
            screenshots = new ArrayList<>();
        }
        if (minecraft == null) {
            minecraft = new ArrayList<>();
        }
        if (loaders == null) {
            loaders = new ArrayList<>();
        }
    }
}
