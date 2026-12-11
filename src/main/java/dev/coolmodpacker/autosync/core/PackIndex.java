package dev.coolmodpacker.autosync.core;

import java.util.ArrayList;
import java.util.List;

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
}
