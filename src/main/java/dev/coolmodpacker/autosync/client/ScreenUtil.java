package dev.coolmodpacker.autosync.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

public final class ScreenUtil {

    private ScreenUtil() {
    }

    public static void setScreen(Screen screen) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            //? if >=26.2 {
            minecraft.gui.setScreen(screen);
            //?} else {
            /*minecraft.setScreen(screen);
            *///?}
        }
    }

    public static Screen currentScreen() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return null;
        }
        //? if >=26.2 {
        return minecraft.gui.screen();
        //?} else {
        /*return minecraft.screen;
        *///?}
    }
}
