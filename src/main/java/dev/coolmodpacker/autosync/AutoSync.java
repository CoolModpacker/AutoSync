package dev.coolmodpacker.autosync;

import dev.coolmodpacker.autosync.platform.PlatformHelper;

public final class AutoSync {

    public static void init() {
        Constants.LOGGER.info("{} {} initializing on {}", Constants.MOD_NAME,
            PlatformHelper.getInstance().getModVersion(),
            PlatformHelper.getInstance().getPlatformName());
    }

    private AutoSync() {
    }
}
