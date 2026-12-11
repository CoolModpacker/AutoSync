package dev.coolmodpacker.autosync.platform;

import java.nio.file.Path;

public interface PlatformHelper {

    static PlatformHelper getInstance() {
        return PlatformHelperImpl.INSTANCE;
    }

    String getPlatformName();

    boolean isModLoaded(String modId);

    boolean isDevelopmentEnvironment();

    boolean isClient();

    boolean isServer();

    String getModVersion();

    String getMinecraftVersion();

    Path getGameDir();

    Path getModsDir();

    Path getConfigDir();

    /**
     * The jar that is currently running, or {@code null} when the loader cannot report it.
     */
    Path getSelfJar();
}
