package dev.coolmodpacker.autosync.platform;

import java.util.Iterator;
import java.util.ServiceLoader;

final class PlatformHelperImpl {
    static final PlatformHelper INSTANCE = load();

    private PlatformHelperImpl() {
    }

    private static PlatformHelper load() {
        Iterator<PlatformHelper> iterator = ServiceLoader.load(PlatformHelper.class).iterator();
        if (iterator.hasNext()) {
            return iterator.next();
        }
        throw new RuntimeException("No PlatformHelper implementation found! Ensure your loader module provides one.");
    }
}
