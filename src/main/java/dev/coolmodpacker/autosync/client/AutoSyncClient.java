package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.Constants;
import dev.coolmodpacker.autosync.core.CheckResult;
import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.SelfUpdate;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.StateStore;
import dev.coolmodpacker.autosync.core.UpdateEngine;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class AutoSyncClient {

    private static boolean firstRunPrompted;
    private static boolean selfUpdateStarted;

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
        if (state.firstRunShown) {
            return;
        }
        boolean hasPack = state.selectedPack != null && !state.selectedPack.trim().isEmpty();
        firstRunPrompted = true;
        state.firstRunShown = true;
        saveQuietly(state);
        if (hasPack) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.execute(() -> ScreenUtil.setScreen(new PackSelectScreen(titleScreen, state)));
        }
    }

    private static void saveQuietly(State state) {
        try {
            StateStore.save(PlatformHelper.getInstance().getGameDir(), state);
        } catch (IOException exception) {
            Constants.LOGGER.warn("Не удалось сохранить отметку первого запуска AutoSync", exception);
        }
    }

    /**
     * Silently checks latest.json once per game session and offers a newer
     * AutoSync version on the title screen. The player can update right away
     * or postpone the offer. Development runs never prompt.
     */
    public static void maybeOfferSelfUpdate(Screen titleScreen) {
        if (selfUpdateStarted) {
            return;
        }
        PlatformHelper platform = PlatformHelper.getInstance();
        if (platform.isDevelopmentEnvironment()) {
            return;
        }
        selfUpdateStarted = true;
        Thread thread = new Thread(() -> {
            CheckResult check;
            try {
                check = PackService.checkSelfUpdate(platform, loadState());
            } catch (Exception exception) {
                return;
            }
            if (check.selfStatus != CheckResult.Status.UPDATE_AVAILABLE || check.selfUpdate == null) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> showSelfUpdatePrompt(titleScreen, check));
            }
        }, "AutoSync-self-check");
        thread.setDaemon(true);
        thread.start();
    }

    private static void showSelfUpdatePrompt(Screen titleScreen, CheckResult check) {
        if (ScreenUtil.currentScreen() != titleScreen) {
            return;
        }
        SelfUpdate update = check.selfUpdate;
        List<String> lines = new ArrayList<>();
        lines.add("Текущая версия: " + text(check.currentModVersion));
        lines.add("Новая версия: " + text(update.version));
        if (update.size != null && update.size > 0) {
            lines.add("Размер: " + formatBytes(update.size));
        }
        lines.add("После замены jar игру нужно перезапустить.");
        ScreenUtil.setScreen(new ConfirmScreen(titleScreen,
            "Доступно обновление AutoSync", lines, "Обновить", "Позже",
            () -> startSelfUpdate(titleScreen, update),
            () -> ScreenUtil.setScreen(titleScreen)));
    }

    private static void startSelfUpdate(Screen titleScreen, SelfUpdate update) {
        PlatformHelper platform = PlatformHelper.getInstance();
        State state = loadState();
        ScreenUtil.setScreen(new ProgressScreen(titleScreen, state, "Обновление AutoSync",
            listener -> UpdateEngine.applySelf(platform, update, listener)));
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? "нет" : value;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f КБ", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }
}
