package dev.coolmodpacker.autosync.neoforge;

import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

import java.nio.file.Path;

public class NeoForgePlatformHelper implements PlatformHelper {
    @Override
    public String getPlatformName() {
        return "NeoForge";
    }

    @Override
    public boolean isModLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        //? if <26.1
        //return !FMLEnvironment.production;
        //? if >=26.1
        return !FMLEnvironment.isProduction();
    }

    @Override
    public boolean isClient() {
        //? if <26.1
        //return FMLEnvironment.dist.isClient();
        //? if >=26.1
        return FMLEnvironment.getDist().isClient();
    }

    @Override
    public boolean isServer() {
        //? if <26.1
        //return FMLEnvironment.dist.isDedicatedServer();
        //? if >=26.1
        return FMLEnvironment.getDist().isDedicatedServer();
    }

    @Override
    public String getModVersion() {
        return ModList.get().getModFileById(Constants.MOD_ID).versionString();
    }

    @Override
    public Path getConfigDir() {
        return FMLPaths.CONFIGDIR.get();
    }
}
