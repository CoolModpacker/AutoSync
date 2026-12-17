package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.CheckResult;
import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.SelfUpdate;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.StateStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

public final class AutoSyncClient {

    private static boolean selfUpdateStarted;
    private static boolean selfUpdatePromptOpen;
    private static boolean suppressNextOffer;
    private static SelfUpdate pendingSelfUpdate;
    private static String pendingCurrentVersion;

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

    /**
     * Checks latest.json once per game session and offers a newer AutoSync
     * version on the title screen. A network error does not mark the check
     * as finished forever: the next title screen retries it. «Позже» hides
     * the prompt now, and returning to the title screen offers the pending
     * update again; «Не предлагать версию» stores state.ignore("mod", version).
     * Development runs never prompt.
     */
    public static void maybeOfferSelfUpdate(Screen titleScreen) {
        PlatformHelper platform = PlatformHelper.getInstance();
        if (platform.isDevelopmentEnvironment()) {
            return;
        }
        if (suppressNextOffer) {
            suppressNextOffer = false;
            return;
        }
        if (selfUpdatePromptOpen) {
            return;
        }
        if (pendingSelfUpdate != null) {
            SelfUpdate update = pendingSelfUpdate;
            String current = pendingCurrentVersion;
            if (loadState().isIgnored("mod", update.version)) {
                clearPendingSelfUpdate();
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> showSelfUpdatePrompt(titleScreen, current, update));
            }
            return;
        }
        if (selfUpdateStarted) {
            return;
        }
        selfUpdateStarted = true;
        Thread thread = new Thread(() -> {
            CheckResult check;
            try {
                check = PackService.checkSelfUpdate(platform, loadState());
            } catch (Exception exception) {
                selfUpdateStarted = false;
                return;
            }
            if (check.selfStatus == CheckResult.Status.ERROR) {
                selfUpdateStarted = false;
                return;
            }
            if (check.selfStatus != CheckResult.Status.UPDATE_AVAILABLE || check.selfUpdate == null) {
                return;
            }
            pendingSelfUpdate = check.selfUpdate;
            pendingCurrentVersion = check.currentModVersion;
            SelfUpdate update = check.selfUpdate;
            String current = check.currentModVersion;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> showSelfUpdatePrompt(titleScreen, current, update));
            }
        }, "AutoSync-self-check");
        thread.setDaemon(true);
        thread.start();
    }

    private static void showSelfUpdatePrompt(Screen titleScreen, String currentVersion,
                                             SelfUpdate update) {
        if (selfUpdatePromptOpen) {
            return;
        }
        if (ScreenUtil.currentScreen() != titleScreen) {
            return;
        }
        selfUpdatePromptOpen = true;
        ScreenUtil.setScreen(new SelfUpdatePromptScreen(titleScreen, loadState(),
            currentVersion, update));
    }

    public static void selfUpdatePromptClosed() {
        selfUpdatePromptOpen = false;
    }

    /**
     * «Позже» returns to the parent screen. When that parent is the title
     * screen itself, suppress the offer for that one immediate re-init while
     * keeping the pending update so a later return to the title offers it again.
     */
    public static void selfUpdatePromptPostponed(Screen parent) {
        selfUpdatePromptOpen = false;
        suppressNextOffer = parent instanceof net.minecraft.client.gui.screens.TitleScreen;
    }

    public static void clearPendingSelfUpdate() {
        pendingSelfUpdate = null;
        pendingCurrentVersion = null;
        suppressNextOffer = false;
    }
}
