package dev.coolmodpacker.autosync.platform;

import java.nio.file.Path;

public interface PlatformHelper {

    /**
     * Registers the loader-specific implementation. Every loader entrypoint calls
     * this before the shared code starts, so the mod does not depend on
     * {@link java.util.ServiceLoader} at runtime.
     */
    static void setInstance(PlatformHelper helper) {
        PlatformHelperImpl.set(helper);
    }

    static PlatformHelper getInstance() {
        return PlatformHelperImpl.get();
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

    /**
     * Version of the mod loader reported by the platform, when available.
     */
    default String getLoaderVersion() {
        return "";
    }
}
