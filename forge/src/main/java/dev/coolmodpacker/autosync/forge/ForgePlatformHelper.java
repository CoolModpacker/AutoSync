package dev.coolmodpacker.autosync.forge;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.platform.PlatformHelper;

import java.nio.file.Path;

public class ForgePlatformHelper implements PlatformHelper {
    @Override
    public String getPlatformName() {
        return "Forge";
    }

    @Override
    public boolean isModLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return !FMLEnvironment.production;
    }

    @Override
    public boolean isClient() {
        return FMLEnvironment.dist == Dist.CLIENT;
    }

    @Override
    public boolean isServer() {
        return FMLEnvironment.dist == Dist.DEDICATED_SERVER;
    }

    @Override
    public String getModVersion() {
        return ModList.get()
            .getModContainerById(Constants.MOD_ID)
            .map(container -> container.getModInfo().getVersion().toString())
            .orElse("unknown");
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
        //? if <1.17 {
        /*net.minecraftforge.fml.loading.moddiscovery.ModFileInfo file =
            ModList.get().getModFileById(Constants.MOD_ID);
        *///?} else {
        var file = ModList.get().getModFileById(Constants.MOD_ID);
        //?}
        return file == null ? null : file.getFile().getFilePath();
    }
}
