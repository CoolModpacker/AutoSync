package dev.coolmodpacker.autosync.forge;

import net.minecraftforge.fml.common.Mod;
import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.AutoSync;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

@Mod(Constants.MOD_ID)
public class AutoSyncForge {
    public AutoSyncForge() {
        PlatformHelper.setInstance(new ForgePlatformHelper());
        AutoSync.init();
    }
}
