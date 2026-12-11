package dev.coolmodpacker.autosync.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PackDefinition {

    public int schema;
    public String id;
    public String name;
    public Map<String, PackVariant> variants = new LinkedHashMap<>();
    public List<String> allowedRoots;

    public PackVariant variant(String key) {
        return variants == null ? null : variants.get(key);
    }

    public String displayName() {
        return name == null || name.isBlank() ? id : name;
    }
}
