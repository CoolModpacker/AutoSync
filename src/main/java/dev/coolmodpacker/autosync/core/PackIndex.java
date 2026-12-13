package dev.coolmodpacker.autosync.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PackIndex {

    public int schema;
    public List<PackInfo> packs = new ArrayList<>();

    public PackInfo find(String id) {
        if (id == null || packs == null) {
            return null;
        }
        for (PackInfo pack : packs) {
            if (pack != null && id.equals(pack.id)) {
                return pack;
            }
        }
        return null;
    }

    public List<String> authors() {
        Map<String, Boolean> seen = new LinkedHashMap<>();
        if (packs != null) {
            for (PackInfo pack : packs) {
                if (pack != null) {
                    seen.putIfAbsent(pack.authorName(), Boolean.TRUE);
                }
            }
        }
        return new ArrayList<>(seen.keySet());
    }

    public void normalize() {
        if (packs == null) {
            packs = new ArrayList<>();
        }
        for (PackInfo pack : packs) {
            if (pack != null) {
                pack.normalize();
            }
        }
    }
}
