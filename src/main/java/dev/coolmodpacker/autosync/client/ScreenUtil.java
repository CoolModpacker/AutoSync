package dev.coolmodpacker.autosync.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

public final class ScreenUtil {

    private ScreenUtil() {
    }

    public static void setScreen(Screen screen) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.setScreen(screen);
        }
    }

    public static Screen currentScreen() {
        return Minecraft.getInstance() == null ? null : Minecraft.getInstance().screen;
    }
}
