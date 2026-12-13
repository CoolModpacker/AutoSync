package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.StateStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

public final class AutoSyncClient {

    private static boolean firstRunPrompted;

    private AutoSyncClient() {
    }

    public static State loadState() {
        return StateStore.load(PlatformHelper.getInstance().getGameDir());
    }

    public static void open(Screen parent) {
        State state = loadState();
        if (state.selectedPack == null || state.selectedPack.trim().isEmpty()) {
            ScreenUtil.setScreen(new PackSelectScreen(parent, state));
        } else {
            ScreenUtil.setScreen(new AutoSyncScreen(parent, state));
        }
    }

    public static void openPacks(Screen parent) {
        ScreenUtil.setScreen(new PacksScreen(parent, loadState()));
    }

    public static void maybePromptFirstRun(Screen titleScreen) {
        if (firstRunPrompted) {
            return;
        }
        State state = loadState();
        if (state.selectedPack != null && !state.selectedPack.trim().isEmpty()) {
            return;
        }
        firstRunPrompted = true;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.execute(() -> ScreenUtil.setScreen(new PackSelectScreen(titleScreen, state)));
        }
    }
}
