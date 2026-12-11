package dev.coolmodpacker.autosync.fabric;

import net.fabricmc.api.ModInitializer;
import dev.coolmodpacker.autosync.AutoSync;

public class AutoSyncFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        AutoSync.init();
    }
}
