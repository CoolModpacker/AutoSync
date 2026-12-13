package dev.coolmodpacker.autosync.neoforge;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.AutoSync;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

@Mod(Constants.MOD_ID)
public class AutoSyncNeoForge {
    public AutoSyncNeoForge(IEventBus modEventBus) {
        PlatformHelper.setInstance(new NeoForgePlatformHelper());
        AutoSync.init();
    }
}
