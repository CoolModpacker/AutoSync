package dev.coolmodpacker.autosync.fabric;

import net.fabricmc.api.ModInitializer;
import dev.coolmodpacker.autosync.AutoSync;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

public class AutoSyncFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        PlatformHelper.setInstance(new FabricPlatformHelper());
        AutoSync.init();
    }
}
