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
        //? if <1.21.11
        //return !FMLEnvironment.production;
        //? if >=1.21.11
        return !FMLEnvironment.isProduction();
    }

    @Override
    public boolean isClient() {
        //? if <1.21.11
        //return FMLEnvironment.dist.isClient();
        //? if >=1.21.11
        return FMLEnvironment.getDist().isClient();
    }

    @Override
    public boolean isServer() {
        //? if <1.21.11
        //return FMLEnvironment.dist.isDedicatedServer();
        //? if >=1.21.11
        return FMLEnvironment.getDist().isDedicatedServer();
    }

    @Override
    public String getModVersion() {
        return ModList.get().getModFileById(Constants.MOD_ID).versionString();
    }

    @Override
    public String getMinecraftVersion() {
        return ModList.get()
            .getModContainerById("minecraft")
            .map(container -> container.getModInfo().getVersion().toString())
            .orElse("unknown");
    }

    @Override
    public Path getGameDir() {
        return FMLPaths.GAMEDIR.get();
    }

    @Override
    public Path getModsDir() {
        return FMLPaths.MODSDIR.get();
    }

    @Override
    public Path getConfigDir() {
        return FMLPaths.CONFIGDIR.get();
    }

    @Override
    public Path getSelfJar() {
        var file = ModList.get().getModFileById(Constants.MOD_ID);
        return file == null ? null : file.getFile().getFilePath();
    }

    @Override
    public String getLoaderVersion() {
        try {
            return ModList.get().getModContainerById("neoforge")
                .map(container -> container.getModInfo().getVersion().toString())
                .orElse("");
        } catch (Exception exception) {
            return "";
        }
    }
}
