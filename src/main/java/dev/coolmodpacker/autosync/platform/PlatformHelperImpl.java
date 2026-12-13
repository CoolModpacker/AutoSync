package dev.coolmodpacker.autosync.platform;

final class PlatformHelperImpl {
    private static volatile PlatformHelper instance;

    private PlatformHelperImpl() {
    }

    static PlatformHelper get() {
        PlatformHelper current = instance;
        if (current == null) {
            throw new IllegalStateException(
                "PlatformHelper is not registered. The loader entrypoint must call PlatformHelper.setInstance first.");
        }
        return current;
    }

    static void set(PlatformHelper helper) {
        if (helper == null) {
            throw new IllegalArgumentException("PlatformHelper implementation must not be null");
        }
        instance = helper;
    }
}
